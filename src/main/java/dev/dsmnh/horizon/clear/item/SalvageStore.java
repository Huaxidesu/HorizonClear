package dev.dsmnh.horizon.clear.item;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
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
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Persistent public bin and transient per-player staging.
 * Public items live in stable slots grouped into independent compressed NBT pages.
 * Main thread only mutates in-memory state and captures dirty pages; one ordered I/O worker writes them.
 */
public final class SalvageStore implements Listener {
    public enum Kind { PUBLIC, PRIVATE }
    public static final int PAGE_SIZE = 45;
    private static final int MAGIC = 0x48435047; // HCPG
    private static final int FORMAT = 1;
    private static final int MAX_ITEM_BYTES = 16 * 1024 * 1024;
    private final JavaPlugin plugin;
    private final File pagesDir;
    private final File legacyFile;
    private final TreeMap<Integer,ItemStack> pub = new TreeMap<Integer,ItemStack>();
    private final TreeSet<Integer> freeIds = new TreeSet<Integer>();
    private final Map<Integer,byte[]> encoded = new HashMap<Integer,byte[]>();
    private final Map<UUID,List<ItemStack>> priv = new HashMap<UUID,List<ItemStack>>();
    private final ItemBlobCodec codec = new ItemBlobCodec();
    private final Set<Integer> dirtyPages = java.util.Collections.newSetFromMap(new ConcurrentHashMap<Integer,Boolean>());
    private final ConcurrentLinkedQueue<Integer> retryPages = new ConcurrentLinkedQueue<Integer>();
    private final AtomicInteger pendingWrites = new AtomicInteger();
    private final ExecutorService io;
    private int maxStacks;
    private volatile boolean stopping;
    private volatile int writeCount, writeFailures;

    public SalvageStore(JavaPlugin plugin, int maxStacks) {
        this.plugin=plugin; this.maxStacks=Math.max(PAGE_SIZE,maxStacks);
        this.pagesDir=new File(plugin.getDataFolder(),"binstore");
        this.legacyFile=new File(plugin.getDataFolder(),"binstore.yml");
        for(int i=0;i<this.maxStacks;i++)freeIds.add(Integer.valueOf(i));
        this.io=Executors.newSingleThreadExecutor(new ThreadFactory(){public Thread newThread(Runnable r){Thread t=new Thread(r,"HorizonClear-BinIO");t.setDaemon(true);return t;}});
        load();
        Bukkit.getPluginManager().registerEvents(this,plugin);
        Bukkit.getScheduler().runTaskTimer(plugin,new Runnable(){public void run(){save();}},1L,1L);
        plugin.getLogger().info("[bins] 公共箱分页存储="+(codec.nativeAvailable()?"原生NBT":"兼容YAML编码")+" 页数="+pageCount()+" 已存="+pub.size()+" 容量="+this.maxStacks);
    }

    public int publicStacks(){return pub.size();}
    public int capacity(){return maxStacks;}
    public boolean isFull(){return freeIds.isEmpty();}
    public int pendingWrites(){return pendingWrites.get();}
    public int writeCount(){return writeCount;}
    public int writeFailures(){return writeFailures;}
    public boolean nativeCodec(){return codec.nativeAvailable();}
    public int dirtyPageCount(){return dirtyPages.size();}
    private int pageCount(){return (maxStacks+PAGE_SIZE-1)/PAGE_SIZE;}
    private List<ItemStack> privateList(Player p){List<ItemStack> l=priv.get(p.getUniqueId());if(l==null){l=new ArrayList<ItemStack>();priv.put(p.getUniqueId(),l);}return l;}

    /** Encodes the incoming stack once, assigns a stable slot, and marks only its page dirty. */
    public boolean addPublic(ItemStack stack,boolean saveNow){
        if(stack==null||stack.getType()==Material.AIR||stack.getAmount()<=0||stopping)return false;
        Integer id=freeIds.pollFirst();if(id==null)return false;
        try{ItemStack copy=stack.clone();byte[] blob=codec.encode(copy);pub.put(id,copy);encoded.put(id,blob);markDirty(id);if(saveNow)save();return true;}
        catch(Throwable t){freeIds.add(id);plugin.getLogger().severe("[bins] 物品编码失败，未入库: "+t);return false;}
    }
    private void markDirty(int id){dirtyPages.add(Integer.valueOf(id/PAGE_SIZE));}
    public boolean addPrivate(Player p,ItemStack stack){if(stack==null||stack.getType()==Material.AIR||stack.getAmount()<=0)return false;List<ItemStack> l=privateList(p);if(l.size()>=PAGE_SIZE)return false;l.add(stack.clone());return true;}

    /** Non-blocking flush: capture changed pages on the caller (server) thread and enqueue writes. */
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
    }
    private void loadPage(File file,int page){
        try{
            byte[] payload=readCompressed(file);DataInputStream in=new DataInputStream(new ByteArrayInputStream(payload));
            if(in.readInt()!=MAGIC)throw new IOException("magic mismatch");int fmt=in.readInt();if(fmt!=FORMAT)throw new IOException("unsupported format "+fmt);int storedPage=in.readInt();if(storedPage!=page)throw new IOException("page id mismatch");int count=in.readInt();if(count<0||count>PAGE_SIZE)throw new IOException("invalid count "+count);
            for(int i=0;i<count;i++){int local=in.readInt(),len=in.readInt();if(local<0||local>=PAGE_SIZE||len<=0||len>MAX_ITEM_BYTES)throw new IOException("invalid record header");int id=page*PAGE_SIZE+local;if(id>=maxStacks)throw new IOException("slot beyond capacity");byte[] blob=new byte[len];in.readFully(blob);ItemStack stack=codec.decode(blob);pub.put(Integer.valueOf(id),stack);encoded.put(Integer.valueOf(id),blob);freeIds.remove(Integer.valueOf(id));}
            if(in.read()!=-1)throw new IOException("trailing bytes");
        }catch(Throwable t){File bad=new File(pagesDir,file.getName()+".corrupt."+System.currentTimeMillis());try{Files.move(file.toPath(),bad.toPath(),StandardCopyOption.REPLACE_EXISTING);}catch(IOException ignored){}plugin.getLogger().severe("[bins] 页 "+page+" 损坏，已隔离为 "+bad.getName()+"；不加载该页: "+t);}
    }
    private static byte[] readCompressed(File file)throws IOException{
        GZIPInputStream in=new GZIPInputStream(new java.io.FileInputStream(file),8192);ByteArrayOutputStream out=new ByteArrayOutputStream(2048);try{byte[] buf=new byte[8192];int n,total=0;while((n=in.read(buf))>0){total+=n;if(total>64*1024*1024)throw new IOException("page too large");out.write(buf,0,n);}}finally{in.close();}return out.toByteArray();
    }
    private void migrateLegacy(){
        try{
            YamlConfiguration y=YamlConfiguration.loadConfiguration(legacyFile);List<?> raw=y.getList("public");int total=raw==null?0:raw.size();int accepted=0,skipped=0;
            if(raw!=null)for(Object o:raw){if(o instanceof ItemStack&&addPublic((ItemStack)o,false))accepted++;else skipped++;}
            save();plugin.getLogger().info("[bins] 已读取旧公共箱 binstore.yml: 可迁移="+total+" 已接收="+accepted+" 跳过="+skipped+"；旧文件保留为备份");
        }catch(Throwable t){plugin.getLogger().severe("[bins] 旧 binstore.yml 读取失败，保留原文件: "+t);}
    }

    public void open(Player p,Kind kind,int page){
        List<ItemStack> data=kind==Kind.PUBLIC?new ArrayList<ItemStack>(pub.values()):privateList(p);int pages=Math.max(1,(data.size()+PAGE_SIZE-1)/PAGE_SIZE);if(page<0)page=0;if(page>=pages)page=pages-1;
        BinHolder holder=new BinHolder(kind,page,pages,maxStacks);String title=(kind==Kind.PUBLIC?"公共垃圾箱":"私人垃圾箱")+" - 第"+(page+1)+"页";Inventory inv=Bukkit.createInventory(holder,54,title);holder.inv=inv;render(holder,p);p.openInventory(inv);
    }
    private static ItemStack button(Material m,String name){ItemStack s=new ItemStack(m);ItemMeta meta=s.getItemMeta();meta.setDisplayName(name);s.setItemMeta(meta);return s;}

    /** Repaints the existing inventory in place; no close event or new inventory object is produced. */
    private void render(BinHolder h,Player p){
        List<ItemStack> list;if(h.kind==Kind.PUBLIC)list=new ArrayList<ItemStack>(pub.values());else list=privateList(p);
        h.pages=Math.max(1,(list.size()+PAGE_SIZE-1)/PAGE_SIZE);if(h.page>=h.pages)h.page=h.pages-1;if(h.page<0)h.page=0;
        Inventory inv=h.inv;for(int i=0;i<54;i++)inv.setItem(i,null);int start=h.page*PAGE_SIZE;for(int i=0;i<PAGE_SIZE&&start+i<list.size();i++)inv.setItem(i,list.get(start+i).clone());
        if(h.page>0)inv.setItem(45,button(Material.PAPER,"§9上一页"));if(h.page+1<h.pages)inv.setItem(53,button(Material.PAPER,"§9下一页"));inv.setItem(49,button(h.kind==Kind.PUBLIC?Material.CHEST:Material.ENDER_CHEST,h.kind==Kind.PUBLIC?"§e公共回收箱":"§e暂存物品后关闭界面转入公共箱"));
    }
    private static final class BinHolder implements InventoryHolder{
        final Kind kind;int page,pages;final int maxStacks;Inventory inv;BinHolder(Kind k,int page,int pages,int max){this.kind=k;this.page=page;this.pages=pages;this.maxStacks=max;}public Inventory getInventory(){return inv;}
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e){
        if(!(e.getInventory().getHolder() instanceof BinHolder))return;BinHolder h=(BinHolder)e.getInventory().getHolder();e.setCancelled(true);if(!(e.getWhoClicked() instanceof Player))return;Player p=(Player)e.getWhoClicked();
        if(e.getClickedInventory()==e.getInventory()){
            int raw=e.getRawSlot();if(raw==45&&h.page>0){h.page--;render(h,p);return;}if(raw==53&&h.page+1<h.pages){h.page++;render(h,p);return;}if(raw<0||raw>=PAGE_SIZE)return;
            if(e.getCursor()!=null&&e.getCursor().getType()!=Material.AIR)return;
            if(h.kind==Kind.PUBLIC){
                List<Integer> ids=new ArrayList<Integer>(pub.keySet());int index=h.page*PAGE_SIZE+raw;if(index>=ids.size())return;Integer id=ids.get(index);ItemStack stored=pub.remove(id);encoded.remove(id);freeIds.add(id);markDirty(id.intValue());e.setCursor(stored.clone());save();render(h,p);
            }else{
                List<ItemStack> data=privateList(p);int index=h.page*PAGE_SIZE+raw;if(index>=data.size())return;e.setCursor(data.remove(index).clone());render(h,p);
            }
            return;
        }
        if(h.kind!=Kind.PRIVATE)return;ItemStack cur=e.getCursor();if(cur!=null&&cur.getType()!=Material.AIR){if(addPrivate(p,cur)){e.setCursor(null);render(h,p);}}
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e){
        if(!(e.getInventory().getHolder() instanceof BinHolder)||!(e.getPlayer() instanceof Player))return;BinHolder h=(BinHolder)e.getInventory().getHolder();if(h.kind!=Kind.PRIVATE)return;Player p=(Player)e.getPlayer();List<ItemStack> l=priv.remove(p.getUniqueId());if(l==null)return;int[] counts=settle(l);save();if(counts[0]+counts[1]>0)p.sendMessage("§b[HorizonClear] §f私人暂存已结算：回收 §a"+counts[0]+" §f件，公共箱满销毁 §c"+counts[1]+" §f件");
    }
    private int[] settle(List<ItemStack> items){int salvaged=0,destroyed=0;for(ItemStack stack:items){if(stack==null||stack.getType()==Material.AIR)continue;if(addPublic(stack,false))salvaged+=stack.getAmount();else destroyed+=stack.getAmount();}return new int[]{salvaged,destroyed};}
    /** Completes all outstanding private sessions during an orderly plugin shutdown. */
    public int[] settleAll(){int salvaged=0,destroyed=0,sessions=0;for(UUID id:new ArrayList<UUID>(priv.keySet())){List<ItemStack> list=priv.remove(id);if(list==null)continue;int[] c=settle(list);salvaged+=c[0];destroyed+=c[1];sessions++;}if(sessions>0){save();plugin.getLogger().info("[bins] 停用结算 sessions="+sessions+" salvaged="+salvaged+" destroyed="+destroyed);}return new int[]{salvaged,destroyed};}
    /** Drains ordered asynchronous writes, then synchronously persists any failed or still-dirty pages. */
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
