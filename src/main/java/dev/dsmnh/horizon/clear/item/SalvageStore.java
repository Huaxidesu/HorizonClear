package dev.dsmnh.horizon.clear.item;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Persistent public bin only. Items live in stable slots grouped into independent compressed
 * native-NBT pages. The server thread mutates memory and marks dirty pages; one ordered I/O
 * worker writes them atomically. Player-facing titles and navigation labels are configurable.
 */
public final class SalvageStore implements Listener {
    public static final int PAGE_SIZE = 45;
    private static final int MAGIC = 0x48435047; // HCPG
    private static final int FORMAT = 2;
    private static final int LEGACY_COMPACT_LAYOUT = 1;
    private boolean legacyLayout;
    private static final int MAX_ITEM_BYTES = 16 * 1024 * 1024;
    private final JavaPlugin plugin;
    private final File pagesDir;
    private final File legacyFile;
    private final TreeMap<Integer,ItemStack> pub = new TreeMap<Integer,ItemStack>();
    private final List<Inventory> bins = new ArrayList<Inventory>();
    private final TreeSet<Integer> freeIds = new TreeSet<Integer>();
    private final Map<Integer,byte[]> encoded = new HashMap<Integer,byte[]>();
    private final ItemBlobCodec codec = new ItemBlobCodec();
    private final Set<Integer> dirtyPages = java.util.Collections.newSetFromMap(new ConcurrentHashMap<Integer,Boolean>());
    private final ConcurrentLinkedQueue<Integer> retryPages = new ConcurrentLinkedQueue<Integer>();
    private final AtomicInteger pendingWrites = new AtomicInteger();
    private final ExecutorService io;
    private final int maxStacks;
    private final String title;
    private final String prePageName, prePageDes, nextPageName, nextPageDes;
    private final BogoSortGuard sorterGuard;
    private volatile boolean stopping;
    private volatile int writeCount, writeFailures;

    public SalvageStore(JavaPlugin plugin, int maxStacks, String title, String prePageName, String prePageDes, String nextPageName, String nextPageDes) {
        this.plugin=plugin; this.maxStacks=Math.max(PAGE_SIZE,maxStacks);
        this.title=color(title); this.prePageName=color(prePageName); this.prePageDes=color(prePageDes); this.nextPageName=color(nextPageName); this.nextPageDes=color(nextPageDes);
        this.pagesDir=new File(plugin.getDataFolder(),"binstore");
        this.legacyFile=new File(plugin.getDataFolder(),"binstore.yml");
        this.sorterGuard=new BogoSortGuard(plugin);
        for(int i=0;i<this.maxStacks;i++)freeIds.add(Integer.valueOf(i));
        this.io=Executors.newSingleThreadExecutor(new ThreadFactory(){public Thread newThread(Runnable r){Thread t=new Thread(r,"HorizonClear-BinIO");t.setDaemon(true);return t;}});
        load();
        initializeInventories();
        Bukkit.getPluginManager().registerEvents(this,plugin);
        Bukkit.getScheduler().runTaskTimer(plugin,new Runnable(){public void run(){save();}},1L,1L);
        plugin.getLogger().info("[bins] 肥猫的大胃袋分页存储="+(codec.nativeAvailable()?"原生NBT":"兼容YAML编码")+" 页数="+pageCount()+" 已存="+pub.size()+" 容量="+this.maxStacks);
    }
    private static String color(String text){return org.bukkit.ChatColor.translateAlternateColorCodes('&',text==null?"":text);}

    public int publicStacks(){return pub.size();}
    public int capacity(){return maxStacks;}
    public boolean isFull(){return freeIds.isEmpty();}
    public int pendingWrites(){return pendingWrites.get();}
    public int writeCount(){return writeCount;}
    public int writeFailures(){return writeFailures;}
    public boolean nativeCodec(){return codec.nativeAvailable();}
    public int dirtyPageCount(){return dirtyPages.size();}
    private int pageCount(){return (maxStacks+PAGE_SIZE-1)/PAGE_SIZE;}

    /** Encodes the incoming stack once, assigns a stable slot, and marks only its page dirty. */
    public boolean addPublic(ItemStack stack,boolean saveNow){
        if(stack==null||stack.getType()==Material.AIR||stack.getAmount()<=0||stopping)return false;
        Integer id=freeIds.pollFirst();if(id==null)return false;
        try{ItemStack copy=stack.clone();byte[] blob=codec.encode(copy);pub.put(id,copy);encoded.put(id,blob);markDirty(id.intValue());int pg=id.intValue()/PAGE_SIZE;if(bins.size()>pg)bins.get(pg).setItem(id.intValue()%PAGE_SIZE,copy.clone());if(saveNow)save();return true;}
        catch(Throwable t){freeIds.add(id);plugin.getLogger().severe("[bins] 物品编码失败，未入库: "+t);return false;}
    }
    private void markDirty(int id){dirtyPages.add(Integer.valueOf(id/PAGE_SIZE));}

    /** Non-blocking flush: capture changed pages on the server thread and enqueue writes. */
    public void save(){
        if(stopping)return;
        Integer retry;while((retry=retryPages.poll())!=null)dirtyPages.add(retry);
        if(dirtyPages.isEmpty())return;
        List<Integer> batch=new ArrayList<Integer>(dirtyPages);for(Integer page:batch)dirtyPages.remove(page);
        for(final Integer page:batch){
            final byte[] payload;try{payload=buildPayload(page.intValue());}catch(Throwable t){dirtyPages.add(page);plugin.getLogger().warning("[bins] 页 "+page+" 快照构建失败: "+t);continue;}
            pendingWrites.incrementAndGet();
            try{io.execute(new Runnable(){public void run(){try{writePage(page.intValue(),payload);writeCount++;}catch(Throwable t){writeFailures++;retryPages.add(page);if(!stopping)plugin.getLogger().warning("[bins] 页 "+page+" 异步写入失败，将重试: "+t);}finally{pendingWrites.decrementAndGet();}}});}
            catch(Throwable rejected){pendingWrites.decrementAndGet();retryPages.add(page);}
        }
    }
    private byte[] buildPayload(int page)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream(1024);DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(MAGIC);out.writeInt(FORMAT);out.writeInt(page);
        int lo=page*PAGE_SIZE,hi=lo+PAGE_SIZE;Map<Integer,ItemStack> sub=pub.subMap(Integer.valueOf(lo),true,Integer.valueOf(hi),false);
        List<Integer> ids=new ArrayList<Integer>(sub.keySet());
        out.writeInt(ids.size());
        for(Integer id:ids){byte[] blob=encoded.get(id);if(blob==null){blob=codec.encode(sub.get(id));encoded.put(id,blob);}out.writeInt(id.intValue()-lo);out.writeInt(blob.length);out.write(blob);}
        out.close();return bytes.toByteArray();
    }
    private void writePage(int page,byte[] payload)throws Exception{
        if(!pagesDir.isDirectory()&&!pagesDir.mkdirs())throw new IOException("无法创建存储目录 "+pagesDir.getName());
        File target=new File(pagesDir,fileName(page)),temp=new File(pagesDir,fileName(page)+".tmp");
        FileOutputStream fos=new FileOutputStream(temp);GZIPOutputStream gz=new GZIPOutputStream(fos,8192){{def.setLevel(1);}};
        try{gz.write(payload);gz.finish();gz.flush();fos.getFD().sync();}finally{gz.close();}
        try{Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(temp.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);}
    }
    private static String fileName(int page){return String.format(Locale.ROOT,"public-%03d.hcz",Integer.valueOf(page));}

    private void load(){
        boolean loadedAny=false;
        if(pagesDir.isDirectory()){File[] files=pagesDir.listFiles();if(files!=null){for(File file:files){String n=file.getName();if(!n.startsWith("public-")||!n.endsWith(".hcz"))continue;loadedAny=true;int page;try{page=Integer.parseInt(n.substring(7,n.length()-4));}catch(Exception bad){continue;}if(page<0||page>=pageCount()){plugin.getLogger().warning("[bins] 忽略超出容量的页文件 "+n);continue;}loadPage(file,page);}}}
        if(!loadedAny&&legacyFile.isFile())migrateLegacy();
        else if(legacyLayout)reindexLegacyLayout();
    }
    /** One-time upgrade from pre-0.4.2 compacting pages to persistent fixed slots. Later gaps are never compacted. */
    private void reindexLegacyLayout(){
        TreeMap<Integer,ItemStack> rebuilt=new TreeMap<Integer,ItemStack>();Map<Integer,byte[]> blobs=new HashMap<Integer,byte[]>();int next=0;
        for(java.util.Map.Entry<Integer,ItemStack> en:pub.entrySet()){if(next>=maxStacks)break;rebuilt.put(Integer.valueOf(next),en.getValue());byte[] blob=encoded.get(en.getKey());if(blob!=null)blobs.put(Integer.valueOf(next),blob);next++;}
        pub.clear();pub.putAll(rebuilt);encoded.clear();encoded.putAll(blobs);freeIds.clear();for(int i=next;i<maxStacks;i++)freeIds.add(Integer.valueOf(i));
        dirtyPages.clear();for(int i=0;i<pageCount();i++)dirtyPages.add(Integer.valueOf(i));
        plugin.getLogger().info("[bins] 已迁移旧紧凑布局到固定槽位: stacks="+next+" 页="+pageCount());save();
    }
    private void loadPage(File file,int page){
        try{
            byte[] payload=readCompressed(file);DataInputStream in=new DataInputStream(new ByteArrayInputStream(payload));
            if(in.readInt()!=MAGIC)throw new IOException("magic mismatch");int fmt=in.readInt();if(fmt!=FORMAT&&fmt!=LEGACY_COMPACT_LAYOUT)throw new IOException("unsupported format "+fmt);if(fmt==LEGACY_COMPACT_LAYOUT)legacyLayout=true;int storedPage=in.readInt();if(storedPage!=page)throw new IOException("page id mismatch");int count=in.readInt();if(count<0||count>PAGE_SIZE)throw new IOException("invalid count "+count);
            for(int i=0;i<count;i++){int local=in.readInt(),len=in.readInt();if(local<0||local>=PAGE_SIZE||len<=0||len>MAX_ITEM_BYTES)throw new IOException("invalid record header");int id=page*PAGE_SIZE+local;if(id>=maxStacks)throw new IOException("slot beyond capacity");byte[] blob=new byte[len];in.readFully(blob);ItemStack stack=codec.decode(blob);pub.put(Integer.valueOf(id),stack);encoded.put(Integer.valueOf(id),blob);freeIds.remove(Integer.valueOf(id));}
            if(in.read()!=-1)throw new IOException("trailing bytes");
        }catch(Throwable t){File bad=new File(pagesDir,file.getName()+".corrupt."+System.currentTimeMillis());try{Files.move(file.toPath(),bad.toPath(),StandardCopyOption.REPLACE_EXISTING);}catch(IOException ignored){}plugin.getLogger().severe("[bins] 页 "+page+" 损坏，已隔离为 "+bad.getName()+"；不加载该页: "+t);}
    }
    private static byte[] readCompressed(File file)throws IOException{
        GZIPInputStream in=new GZIPInputStream(new FileInputStream(file),8192);ByteArrayOutputStream out=new ByteArrayOutputStream(2048);try{byte[] buf=new byte[8192];int n,total=0;while((n=in.read(buf))>0){total+=n;if(total>64*1024*1024)throw new IOException("page too large");out.write(buf,0,n);}}finally{in.close();}return out.toByteArray();
    }
    private void migrateLegacy(){
        try{
            YamlConfiguration y=YamlConfiguration.loadConfiguration(legacyFile);List<?> raw=y.getList("public");int total=raw==null?0:raw.size();int accepted=0,skipped=0;
            if(raw!=null)for(Object o:raw){if(o instanceof ItemStack&&addPublic((ItemStack)o,false))accepted++;else skipped++;}
            save();plugin.getLogger().info("[bins] 已读取旧公共箱 binstore.yml: 可迁移="+total+" 已接收="+accepted+" 跳过="+skipped+"；旧文件保留为备份");
        }catch(Throwable t){plugin.getLogger().severe("[bins] 旧 binstore.yml 读取失败，保留原文件: "+t);}
    }

    private void initializeInventories(){
        for(int page=0;page<pageCount();page++){
            BinHolder holder=new BinHolder(page);Inventory inv=Bukkit.createInventory(holder,54,title+" §7第§f"+(page+1)+"§7页");holder.inv=inv;bins.add(inv);sorterGuard.protect(inv);decorate(holder);
        }
        for(Map.Entry<Integer,ItemStack> en:pub.entrySet()){
            int id=en.getKey().intValue();if(id>=0&&id<maxStacks)bins.get(id/PAGE_SIZE).setItem(id%PAGE_SIZE,en.getValue().clone());
        }
    }
    private static ItemStack button(Material m,String name,String lore){
        ItemStack s=new ItemStack(m);s.setAmount(Math.max(1,m.getMaxStackSize()));ItemMeta meta=s.getItemMeta();meta.setDisplayName(name);if(lore!=null&&lore.length()>0)meta.setLore(java.util.Collections.singletonList(lore));s.setItemMeta(meta);return s;
    }
    private static ItemStack filler(){ItemStack s=new ItemStack(Material.STAINED_GLASS_PANE,Math.max(1,Material.STAINED_GLASS_PANE.getMaxStackSize()),(short)15);ItemMeta m=s.getItemMeta();m.setDisplayName("§r");s.setItemMeta(m);return s;}
    /** Bottom row belongs exclusively to controls; full placeholder stacks stop native shift-click from using those slots. */
    private void decorate(BinHolder h){
        Inventory inv=h.inv;for(int i=PAGE_SIZE;i<54;i++)inv.setItem(i,filler());inv.setItem(45,button(Material.BOOK,prePageName,prePageDes));inv.setItem(53,button(Material.BOOK,nextPageName,nextPageDes));inv.setItem(49,button(Material.CHEST,title,"§7肥猫的大胃袋 · 第 §f"+(h.page+1)+" §7页"));
    }
    private static final class BinHolder implements InventoryHolder{
        final int page;Inventory inv;BinHolder(int page){this.page=page;}public Inventory getInventory(){return inv;}
    }

    private void removeStored(int id){pub.remove(Integer.valueOf(id));encoded.remove(Integer.valueOf(id));freeIds.add(Integer.valueOf(id));markDirty(id);}
    private boolean updateStored(int id,ItemStack stack){
        try{byte[] blob=codec.encode(stack.clone());pub.put(Integer.valueOf(id),stack);encoded.put(Integer.valueOf(id),blob);markDirty(id);return true;}
        catch(Throwable t){plugin.getLogger().severe("[bins] 更新槽位编码失败: "+t);return false;}
    }
    private static boolean empty(ItemStack s){return s==null||s.getType()==Material.AIR||s.getAmount()<=0;}

    /** Mirrors native inventory changes made by Minecraft itself into the durable id-to-stack model. */
    private boolean syncPage(BinHolder h){
        boolean changed=false;
        for(int slot=0;slot<PAGE_SIZE;slot++){
            int id=h.page*PAGE_SIZE+slot;ItemStack now=h.inv.getItem(slot);ItemStack old=pub.get(Integer.valueOf(id));
            if(empty(now)){if(old!=null){removeStored(id);changed=true;}}
            else if(old==null||!old.equals(now)){if(updateStored(id,now.clone()))changed=true;}
        }
        if(changed)save();return changed;
    }

    public void open(Player p,int page){
        if(bins.isEmpty())return;if(page<0)page=0;if(page>=bins.size())page=bins.size()-1;p.openInventory(bins.get(page));
    }

    /** Only reserved control slots are cancelled. Data slots are handled natively by Minecraft, exactly like a chest. */
    @EventHandler(priority=EventPriority.LOWEST)
    public void beforeClick(InventoryClickEvent e){
        Inventory top=e.getView().getTopInventory();if(!(top.getHolder() instanceof BinHolder))return;BinHolder h=(BinHolder)top.getHolder();int raw=e.getRawSlot();if(raw<0||raw>=top.getSize())return;if(raw<PAGE_SIZE)return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player))return;
        if(raw==45||raw==53){int next=raw==45?(h.page+bins.size()-1)%bins.size():(h.page+1)%bins.size();((Player)e.getWhoClicked()).openInventory(bins.get(next));}
    }
    @EventHandler(priority=EventPriority.MONITOR)
    public void afterClick(InventoryClickEvent e){
        if(e.isCancelled())return;Inventory top=e.getView().getTopInventory();if(top.getHolder() instanceof BinHolder)syncPage((BinHolder)top.getHolder());
    }
    @EventHandler(priority=EventPriority.LOWEST)
    public void beforeDrag(InventoryDragEvent e){
        Inventory top=e.getView().getTopInventory();if(!(top.getHolder() instanceof BinHolder))return;
        for(Integer raw:e.getRawSlots())if(raw.intValue()>=PAGE_SIZE&&raw.intValue()<top.getSize()){e.setCancelled(true);return;}
    }
    @EventHandler(priority=EventPriority.MONITOR)
    public void afterDrag(InventoryDragEvent e){
        if(e.isCancelled())return;Inventory top=e.getView().getTopInventory();if(top.getHolder() instanceof BinHolder)syncPage((BinHolder)top.getHolder());
    }

    /** Empties the public bin. Used by the configured automatic digest and explicitly by debug tooling. */
    public int clearAll(){
        int count=pub.size();for(Integer id:new ArrayList<Integer>(pub.keySet()))markDirty(id.intValue());for(Inventory inv:bins)for(int slot=0;slot<PAGE_SIZE;slot++)inv.setItem(slot,null);pub.clear();encoded.clear();freeIds.clear();for(int i=0;i<maxStacks;i++)freeIds.add(Integer.valueOf(i));save();return count;
    }
    /** Adds generated full stacks until the public bin holds target stacks. Debug-only caller gates access. */
    public int debugFill(int target, Material material){
        int goal=Math.min(maxStacks,Math.max(0,target)),added=0;
        while(pub.size()<goal){ItemStack stack=new ItemStack(material,Math.max(1,material.getMaxStackSize()));if(!addPublic(stack,false))break;added++;}
        save();return added;
    }

    /** Drains ordered asynchronous writes, then synchronously persists failed or still-dirty pages. */
    public void shutdown(){
        stopping=true;
        Integer late;while((late=retryPages.poll())!=null)dirtyPages.add(late);
        Set<Integer> pages=new java.util.TreeSet<Integer>(dirtyPages);
        io.shutdown();boolean drained=false;try{drained=io.awaitTermination(15L,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        if(!drained){io.shutdownNow();plugin.getLogger().severe("[bins] 异步写盘未在15秒内结束，仍尝试同步保存脏页");}
        while((late=retryPages.poll())!=null)pages.add(late);
        for(Integer page:pages){try{writePage(page.intValue(),buildPayload(page.intValue()));writeCount++;}catch(Throwable t){writeFailures++;plugin.getLogger().severe("[bins] 停用时同步写页 "+page+" 失败: "+t);}}
        if(writeFailures>0)plugin.getLogger().warning("[bins] 写盘统计: submitted="+writeCount+" failures="+writeFailures);
    }
}
