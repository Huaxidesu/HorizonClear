package dev.dsmnh.horizon.clear.item;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

/** Main-thread, budgeted item cleanup, dense-drop checks, salvage, and admin commands. */
public final class ItemRuntime implements Listener {
    private final JavaPlugin plugin;
    private final java.io.File cfgFile;
    private SalvageStore store;
    private boolean cleanEnabled, denseEnabled, autoPurge, salvageEnabled;
    private int periodSeconds, minAgeSeconds, budgetMs, autoThreshold, alertThreshold, recheckEveryTicks, alertCooldownSeconds;
    private int maxStacks, rechecksDone;
    private final Set<String> protectedTypes = new HashSet<String>();
    private long nextSweepAt; private final dev.dsmnh.horizon.clear.util.CleanupWarningState warnings = new dev.dsmnh.horizon.clear.util.CleanupWarningState();
    private final Map<ChunkKey,Integer> estimates = new HashMap<ChunkKey,Integer>();
    private final Map<ChunkKey,Long> lastQueued = new HashMap<ChunkKey,Long>();
    private final Set<ChunkKey> inQueue = new HashSet<ChunkKey>();
    private final ConcurrentLinkedQueue<ChunkKey> queue = new ConcurrentLinkedQueue<ChunkKey>();
    private final ArrayDeque<Purge> purges = new ArrayDeque<Purge>();
    private final Set<ChunkKey> queuedPurges = new HashSet<ChunkKey>();
    private Sweep active;
    private Location lastAlert;
    private Purge retryPurge; private long retryPurgeAt;
    private int alertsSent, lastRecheckCount, totalRemoved, totalSalvaged, totalDestroyed, spawnEvents;

    private static final class ChunkKey {
        final UUID world; final int x,z;
        ChunkKey(UUID w,int x,int z){world=w;this.x=x;this.z=z;}
        public int hashCode(){return (world.hashCode()*31+x)*31+z;}
        public boolean equals(Object o){if(!(o instanceof ChunkKey))return false;ChunkKey k=(ChunkKey)o;return x==k.x&&z==k.z&&world.equals(k.world);}
    }
    private static final class Purge { final UUID world; final int x,z; Purge(UUID w,int x,int z){world=w;this.x=x;this.z=z;} }
    private static final class Sweep {
        World[] worlds; int wi, ci; ChunkKey only; org.bukkit.Chunk[] chunks;
        final boolean preview; final CommandSender sender; final boolean automatic;
        int scanned,removed,would,young,protectedCount,salvaged,destroyed; boolean saved;
        Sweep(boolean p,CommandSender s,boolean a){preview=p;sender=s;automatic=a;}
    }

    public ItemRuntime(JavaPlugin plugin) {
        this.plugin = plugin;
        this.cfgFile = new java.io.File(plugin.getDataFolder(), "items.yml");
        dev.dsmnh.horizon.clear.PluginResources.ensure(plugin, "items.yml");
        reload();
        this.store = new SalvageStore(plugin, maxStacks);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        new BukkitRunnable(){ public void run(){ tick(); } }.runTaskTimer(plugin, 1L, 1L);
    }

    public void reload() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(cfgFile);
        cleanEnabled = y.getBoolean("cleanup.enabled", false);
        periodSeconds = Math.max(5, y.getInt("cleanup.period-seconds", 300));
        minAgeSeconds = Math.max(0, y.getInt("cleanup.min-age-seconds", 30));
        budgetMs = Math.max(1, Math.min(50, y.getInt("cleanup.budget-ms", 3)));
        protectedTypes.clear();
        for (String s : y.getStringList("cleanup.protected-types")) protectedTypes.add(s.toUpperCase(java.util.Locale.ROOT));
        denseEnabled = y.getBoolean("dense.enabled", true);
        autoPurge = y.getBoolean("dense.auto-purge", false);
        salvageEnabled = y.getBoolean("bins.salvage-enabled", true);
        alertThreshold = Math.max(1, y.getInt("dense.alert-threshold", 200));
        autoThreshold = Math.max(alertThreshold + 1, y.getInt("dense.auto-purge-threshold", 500));
        recheckEveryTicks = Math.max(1, y.getInt("dense.recheck-batch", 4));
        alertCooldownSeconds = Math.max(0, y.getInt("dense.alert-cooldown-seconds", 60));
        maxStacks = Math.max(45, y.getInt("bins.max-public-stacks", 270));
        nextSweepAt = System.nanoTime() + periodSeconds * 1000000000L;
    }

    public boolean isCleanEnabled(){return cleanEnabled;}
    public int minAgeSeconds(){return minAgeSeconds;}
    private ItemStack stack(Item e){try{return e.getItemStack();}catch(Throwable t){return null;}}

    @EventHandler(priority = EventPriority.MONITOR)
    public void onItemSpawn(ItemSpawnEvent e) {
        if (!denseEnabled) return;
        spawnEvents++;
        Location l=e.getLocation(); ChunkKey k=new ChunkKey(l.getWorld().getUID(),l.getBlockX()>>4,l.getBlockZ()>>4);
        int n=1; Integer old=estimates.get(k); if(old!=null)n=old+1; estimates.put(k,n);
        int trigger=autoPurge?Math.min(autoThreshold,alertThreshold):alertThreshold;
        if(n>=trigger){
            long now=System.currentTimeMillis(); Long last=lastQueued.get(k);
            if(inQueue.add(k)){ lastQueued.put(k,now); if(queue.size()<20000)queue.add(k); else inQueue.remove(k); }
        }
    }

    private void tick(){
        long now=System.nanoTime();
        if(cleanEnabled && active==null && purges.isEmpty() && now>=nextSweepAt){
            startSweep(null,false,true,null); nextSweepAt=now+periodSeconds*1000000000L; warnings.reset();
            if(active==null)return;
        }
        if(cleanEnabled && active==null && now<nextSweepAt){
            long rem=(nextSweepAt-now)/1000000000L;
            if(warnings.takeLongWarning(rem)) broadcast("§e[HorizonClear] §f掉落物清理将在 §c"+Math.max(0L,rem)+" §f秒后开始");
            if(warnings.takeShortWarning(rem)) broadcast("§e[HorizonClear] §f掉落物清理将在 §c"+Math.max(0L,rem)+" §f秒后开始");
        }
        if(retryPurge!=null && now>=retryPurgeAt){purges.add(retryPurge);retryPurge=null;}
        if(active==null && !purges.isEmpty()){
            Purge p=purges.poll(); ChunkKey k=new ChunkKey(p.world,p.x,p.z); queuedPurges.remove(k);
            World w=Bukkit.getWorld(p.world); if(w!=null && w.isChunkLoaded(p.x,p.z)) startSweep(null,false,false,w.getChunkAt(p.x,p.z));
        }
        if(active!=null) processActive(now);
        if(denseEnabled) processRechecks();
    }

    private void processRechecks(){
        long now=System.currentTimeMillis();
        for(int i=0;i<recheckEveryTicks;i++){
            ChunkKey k=queue.poll(); if(k==null)break; inQueue.remove(k); lastQueued.put(k,now);
            World w=Bukkit.getWorld(k.world); if(w==null || !w.isChunkLoaded(k.x,k.z)){estimates.remove(k);continue;}
            int count=0; for(Entity e:w.getChunkAt(k.x,k.z).getEntities()) if(e instanceof Item) count++;
            estimates.put(k,count); lastRecheckCount=count;
            if(count>=autoThreshold && autoPurge){ if(queuedPurges.add(k)) purges.add(new Purge(k.world,k.x,k.z)); }
            if(count>=alertThreshold){
                Long until=lastAlertUntil.get(k); long n=System.nanoTime();
                if(until==null || n>=until.longValue()){
                    Location loc=w.getHighestBlockAt(k.x<<4,(k.z<<4)).getLocation(); lastAlert=loc; alertsSent++; lastAlertUntil.put(k, n+alertCooldownSeconds*1000000000L);
                    broadcast("§c[HorizonClear] §f区块 §e"+k.x+", "+k.z+" §f(世界 "+w.getName()+") 堆积 §c"+count+" §f堆掉落物；管理员可用 §e/hclear dense tp §f或 §e/hclear dense purge");
                    plugin.getLogger().warning("[dense] world="+w.getName()+" chunk="+k.x+","+k.z+" items="+count+" action=alert");
                }
            }
        }
    }
    private final Map<ChunkKey,Long> lastAlertUntil = new HashMap<ChunkKey,Long>();

    private void startSweep(CommandSender sender, boolean preview, boolean automatic, org.bukkit.Chunk only){
        active=new Sweep(preview,sender,automatic);
        if(only!=null){active.worlds=new World[]{only.getWorld()};active.chunks=new org.bukkit.Chunk[]{only};active.only=new ChunkKey(only.getWorld().getUID(),only.getX(),only.getZ());active.wi=0;active.ci=0;}
        else active.worlds=Bukkit.getWorlds().toArray(new World[0]);
    }

    private void processActive(long startNanos){
        Sweep s=active; long budget=budgetMs*1000000L;
        while(true){
            if(s.wi>=s.worlds.length){finish(s);return;}
            if(s.chunks==null){s.chunks=s.worlds[s.wi].getLoadedChunks();s.ci=0;}
            if(s.ci>=s.chunks.length){s.wi++;s.chunks=null;s.ci=0;continue;}
            org.bukkit.Chunk chunk=s.chunks[s.ci++];
            for(Entity e:chunk.getEntities()){
                if(!(e instanceof Item))continue;
                s.scanned++;
                ItemStack st=stack((Item)e); if(st==null)continue;
                if(!dev.dsmnh.horizon.clear.util.PolicyMath.oldEnough(((Item)e).getTicksLived(), minAgeSeconds)){s.young++;continue;}
                if(protectedTypes.contains(st.getType().name())){s.protectedCount++;continue;}
                if(s.preview){s.would++;continue;}
                int amt=st.getAmount();
                if(!s.preview && e.isValid()) e.remove();
                s.removed++;
                if(salvageEnabled && store.addPublic(st,false)){s.salvaged+=amt;s.saved=true;}
                else {s.destroyed+=amt;totalDestroyed+=amt;}
                ChunkKey k=new ChunkKey(chunk.getWorld().getUID(),chunk.getX(),chunk.getZ());Integer cnt=estimates.get(k);if(cnt!=null){cnt=cnt-1;if(cnt<=0)estimates.remove(k);else estimates.put(k,cnt);}
                if(!s.preview && s.salvaged>0 && System.nanoTime()-startNanos>budget){break;}
            }
            if(System.nanoTime()-startNanos>budget)break;
        }
    }

    private void finish(Sweep s){
        active=null;
        if(s.sender==null && !s.automatic && s.only!=null && s.young>0){retryPurge=new Purge(s.only.world,s.only.x,s.only.z);retryPurgeAt=System.nanoTime()+(minAgeSeconds+1)*1000000000L;}
        if(s.salvaged>0 && !s.preview) store.save();
        if(s.preview){
            msg(s.sender,"§b[HorizonClear] §f预览完成：扫描 §e"+s.scanned+" §f堆，可清理 §a"+s.would+" §f堆，年龄保护 §7"+s.young+"§f，类型保护 §7"+s.protectedCount);
            plugin.getLogger().info("[items-preview] scanned="+s.scanned+" wouldRemove="+s.would+" young="+s.young+" protected="+s.protectedCount);
        }else{
            totalRemoved+=s.removed; totalSalvaged+=s.salvaged;
            String m="§b[HorizonClear] §f垃圾清理完成：移除 §e"+s.removed+" §f堆，回收 §a"+s.salvaged+" §f件，销毁 §c"+s.destroyed+" §f件，保留(年龄/类型) §7"+s.young+"/"+s.protectedCount;
            if(s.sender!=null)msg(s.sender,m); else if(s.automatic||s.removed>0)broadcast(m);
            plugin.getLogger().info("[items] trigger="+(s.sender==null?(s.automatic?"scheduled":"dense"):"manual")+" scanned="+s.scanned+" removed="+s.removed+" salvaged="+s.salvaged+" destroyed="+s.destroyed+" young="+s.young+" protected="+s.protectedCount);
        }
    }
    private void msg(CommandSender s,String m){if(s!=null)s.sendMessage(m);}
    private void broadcast(String m){Bukkit.broadcastMessage(m);}

    public boolean handle(CommandSender s,String[] a){
        if(a.length==0||"help".equalsIgnoreCase(a[0])){s.sendMessage("§b[HorizonClear] §f/hclear items preview|now | bin public|private | dense status|tp|purge | gc | reload | status");return true;}
        if("status".equalsIgnoreCase(a[0])){
            Runtime r=Runtime.getRuntime(); long used=(r.totalMemory()-r.freeMemory())/1048576;
            s.sendMessage("§b[HorizonClear] §f清理="+cleanEnabled+" 周期="+periodSeconds+"s MinAge="+minAgeSeconds+"s 回收="+salvageEnabled+" 公共箱="+store.publicStacks()+"/"+store.capacity());
            s.sendMessage("§f密集检测="+denseEnabled+" 事件="+spawnEvents+" 提醒阈值="+alertThreshold+" 自动阈值="+autoThreshold+" 自动清理="+autoPurge+" 最近数量="+lastRecheckCount+" 提醒次数="+alertsSent);
            s.sendMessage("§f已用堆≈"+used+"MB 累计移除="+totalRemoved+" 回收件数="+totalSalvaged+" 销毁件数="+totalDestroyed);
            s.sendMessage("§f公共箱存储="+(store.nativeCodec()?"原生NBT分页":"兼容编码分页")+" 待写页="+store.dirtyPageCount()+" 写入排队="+store.pendingWrites()+" 已写页="+store.writeCount()+" 写失败="+store.writeFailures());
            return true;
        }
        if("gc".equalsIgnoreCase(a[0])){
            Runtime r=Runtime.getRuntime(); long before=r.totalMemory()-r.freeMemory(); runtimeGc(); long after=r.totalMemory()-r.freeMemory();
            String m="§b[HorizonClear] §f已触发服务端垃圾回收；已用堆估算 "+before/1048576+"MB → "+after/1048576+"MB";
            s.sendMessage(m);plugin.getLogger().info("[gc] beforeUsed="+before+" afterUsed="+after+" requested=true");return true;
        }
        if("reload".equalsIgnoreCase(a[0])){reload();s.sendMessage("§b[HorizonClear] §fitems.yml 已重载（箱容量重启生效）");return true;}
        if("items".equalsIgnoreCase(a[0])){
            if(a.length<2){s.sendMessage("§c用法: /hclear items preview|now");return true;}
            if(active!=null){s.sendMessage("§c当前已有清理任务运行，请稍后重试");return true;}
            boolean preview="preview".equalsIgnoreCase(a[1]); boolean now="now".equalsIgnoreCase(a[1]);
            if(!preview&&!now){s.sendMessage("§c用法: /hclear items preview|now");return true;}
            startSweep(s,preview,false,null);s.sendMessage("§b[HorizonClear] §f已提交 "+(preview?"只读预览":"清理")+"请求，扫描当前已加载区块");return true;
        }
        if("bin".equalsIgnoreCase(a[0])){
            if(!(s instanceof Player)){s.sendMessage("§c玩家命令");return true;}
            SalvageStore.Kind kind=a.length>1&&"private".equalsIgnoreCase(a[1])?SalvageStore.Kind.PRIVATE:SalvageStore.Kind.PUBLIC;
            store.open((Player)s,kind,0);return true;
        }
        if("dense".equalsIgnoreCase(a[0])){
            String sub=a.length>1?a[1]:"status";
            if("status".equals(sub)){s.sendMessage("§b[HorizonClear] §f密集估算条目="+estimates.size()+" 待复检="+queue.size()+" 待定向清理="+purges.size()+" 最近复检="+lastRecheckCount+" 提醒="+alertsSent+" 最近热点="+(lastAlert==null?"无":lastAlert.getBlockX()+","+lastAlert.getBlockZ()));return true;}
            if("tp".equals(sub)){if(!(s instanceof Player)){s.sendMessage("§c玩家命令");return true;}if(lastAlert==null){s.sendMessage("§c暂无告警热点");return true;}((Player)s).teleport(lastAlert);return true;}
            if("purge".equals(sub)){if(lastAlert==null){s.sendMessage("§c暂无告警热点");return true;}ChunkKey k=new ChunkKey(lastAlert.getWorld().getUID(),lastAlert.getBlockX()>>4,lastAlert.getBlockZ()>>4);if(queuedPurges.add(k))purges.add(new Purge(k.world,k.x,k.z));s.sendMessage("§b[HorizonClear] §f已提交热点区块定向清理");return true;}
            s.sendMessage("§c用法: /hclear dense status|tp|purge");return true;
        }
        return false;
    }
    public void shutdown(){ if (store != null) { store.settleAll(); store.shutdown(); } }
    private static void runtimeGc(){ /** Single explicit request to the JVM backing the running server. */ Runtime.getRuntime().gc(); }
}
