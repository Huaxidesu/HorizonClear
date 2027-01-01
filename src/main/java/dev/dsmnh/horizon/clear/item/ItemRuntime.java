package dev.dsmnh.horizon.clear.item;

import dev.dsmnh.horizon.clear.util.CleanupWarningState;
import dev.dsmnh.horizon.clear.util.PolicyMath;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Painting;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

/** Production-aligned cleanup, dense alerts and the public 肥猫的大胃袋. */
public final class ItemRuntime implements Listener {
    private static final String P = "§b[肥猫的大胃袋] §f";
    private final JavaPlugin plugin;
    private final java.io.File cfgFile;
    private YamlConfiguration cfg;
    private SalvageStore store;

    private boolean cleanEnabled, denseEnabled, autoPurge, salvageEnabled;
    private boolean binEnabled, tipsTotal, debugEnabled;
    private boolean clearFrames, clearBoats, clearExp, clearFalling, clearPaintings, clearMinecarts, clearArrows, clearSnowballs;
    private int periodSeconds, minAgeSeconds, budgetMs, alertThreshold, autoThreshold, recheckEveryTicks, alertCooldownSeconds;
    private int maxStacks, purgeBatch, nearbyRadius, maxNearbyNames, binClearInterval, cleanCycles;
    private final Set<String> protectedTypes = new HashSet<String>();
    private final List<String> binNameWhitelist = new ArrayList<String>();
    private final Map<String,String> debugOverrides = new java.util.LinkedHashMap<String,String>();
    private long nextSweepAt;
    private final CleanupWarningState warnings = new CleanupWarningState();
    private final Map<ChunkKey,Integer> estimates = new HashMap<ChunkKey,Integer>();
    private final Map<ChunkKey,Long> lastQueued = new HashMap<ChunkKey,Long>();
    private final Set<ChunkKey> inQueue = new HashSet<ChunkKey>();
    private final ConcurrentLinkedQueue<ChunkKey> queue = new ConcurrentLinkedQueue<ChunkKey>();
    private final ArrayDeque<Purge> purges = new ArrayDeque<Purge>();
    private final Set<ChunkKey> queuedPurges = new HashSet<ChunkKey>();
    private final Map<ChunkKey,Long> lastAlertUntil = new HashMap<ChunkKey,Long>();
    private Sweep active;
    private Location lastAlert;
    private int lastAlertCount;
    private Purge retryPurge; private long retryPurgeAt;
    private int alertsSent, lastRecheckCount, totalRemoved, totalSalvaged, totalDestroyed, spawnEvents, digests;

    private static final class ChunkKey {
        final UUID world; final int x,z;
        ChunkKey(UUID w,int x,int z){world=w;this.x=x;this.z=z;}
        public int hashCode(){return (world.hashCode()*31+x)*31+z;}
        public boolean equals(Object o){if(!(o instanceof ChunkKey))return false;ChunkKey k=(ChunkKey)o;return x==k.x&&z==k.z&&world.equals(k.world);}
    }
    private static final class Purge {
        final UUID world; final int x,z; final CommandSender requester; final boolean automatic;
        Purge(UUID w,int x,int z,CommandSender who,boolean auto){world=w;this.x=x;this.z=z;this.requester=who;this.automatic=auto;}
    }
    private static final class Sweep {
        World[] worlds; int wi, ci; ChunkKey only; org.bukkit.Chunk[] chunks;
        final boolean preview; final CommandSender sender; final boolean automatic;
        int scanned,removed,would,young,protectedCount,salvaged,salvagedStacks,destroyed;
        boolean saved; Location sample;
        final Map<String,Integer> byWorld = new HashMap<String,Integer>();
        Sweep(boolean p,CommandSender s,boolean a){preview=p;sender=s;automatic=a;}
    }

    public ItemRuntime(JavaPlugin plugin) {
        this.plugin=plugin;
        this.cfgFile=new java.io.File(plugin.getDataFolder(),"items.yml");
        dev.dsmnh.horizon.clear.PluginResources.ensure(plugin,"items.yml");
        reload();
        this.store=new SalvageStore(plugin,maxStacks,raw("PublicDustbin.Name","&c&l肥猫的大胃袋"),raw("PublicDustbin.PrePageName","&9上一页"),raw("PublicDustbin.PrePageDes","&9点此上一页"),raw("PublicDustbin.NextPageName","&9下一页"),raw("PublicDustbin.NextPageDes","&9点此下一页"));
        Bukkit.getPluginManager().registerEvents(this,plugin);
        new BukkitRunnable(){public void run(){tick();}}.runTaskTimer(plugin,1L,1L);
    }

    private String raw(String path,String fallback){String v=cfg.getString(path,fallback);return v==null?fallback:v;}
    private String text(String path,String fallback){return ChatColor.translateAlternateColorCodes('&',raw(path,fallback));}
    private static String color(String s){return ChatColor.translateAlternateColorCodes('&',s==null?"":s);}
    private String worldAlias(String name){String v=cfg.getString("CleaningTips.WorldAlias."+name);return v==null?name:v;}

    public void reload() {
        cfg=YamlConfiguration.loadConfiguration(cfgFile); debugOverrides.clear();
        budgetMs=Math.max(1,Math.min(50,cfg.getInt("Runtime.CleanupBudgetMs",3)));
        recheckEveryTicks=Math.max(1,cfg.getInt("Runtime.DenseRecheckBatch",4));
        salvageEnabled=cfg.getBoolean("Runtime.SalvageEnabled",true);
        maxNearbyNames=Math.max(1,cfg.getInt("Runtime.MaxNearbyNames",2));
        debugEnabled=cfg.getBoolean("debug.enabled",false);
        // Conservative production defaults for messages and modes.
        clearFrames=cfg.getBoolean("ClearItem.ItemFrame",false); clearBoats=cfg.getBoolean("ClearItem.Boat",false); clearExp=cfg.getBoolean("ClearItem.ExpBall",true); clearFalling=cfg.getBoolean("ClearItem.FallingBlock",true); clearPaintings=cfg.getBoolean("ClearItem.Painting",false); clearMinecarts=cfg.getBoolean("ClearItem.Minecart",true); clearArrows=cfg.getBoolean("ClearItem.Arrow",true); clearSnowballs=cfg.getBoolean("ClearItem.Snowball",true);
        binEnabled=cfg.getBoolean("PublicDustbin.Enable",true); tipsTotal=cfg.getBoolean("CleaningTips.Enable",true);
        purgeBatch=Math.max(1,cfg.getInt("DenseDrop.PurgeBatch",500)); nearbyRadius=Math.max(0,cfg.getInt("DenseDrop.NearbyRadius",32)); binClearInterval=Math.max(0,cfg.getInt("PublicDustbin.ClearInterval",4));
        protectedTypes.clear(); binNameWhitelist.clear();
        if(cfg.contains("ClearItem.Time")){
            for(String w:cfg.getStringList("PublicDustbin.WhiteListName"))if(w!=null&&w.length()>0)binNameWhitelist.add(w);
            periodSeconds=Math.max(0,cfg.getInt("ClearItem.Time",600)); cleanEnabled=periodSeconds>0;
            minAgeSeconds=Math.max(0,cfg.getInt("ClearItem.MinAge",60));
            for(String s:cfg.getStringList("ClearItem.WhiteList"))protectedTypes.add(s.toUpperCase(Locale.ROOT));
            denseEnabled=cfg.getBoolean("DenseDrop.Enable",true); alertThreshold=Math.max(1,cfg.getInt("DenseDrop.Threshold",1000));
            autoThreshold=Math.max(0,cfg.getInt("ClearItem.ChunkMaxItems",10000)); autoPurge=autoThreshold>0;
            alertCooldownSeconds=Math.max(0,cfg.getInt("DenseDrop.AlertCooldown",180));
            int slots=Math.max(9,cfg.getInt("PublicDustbin.Size",162));int fullPages=slots/54,rest=slots%54;int configuredPages=Math.max(1,fullPages+((((rest+5)/9)*9)!=0?1:0));maxStacks=configuredPages*45;
        }else{
            // Compatibility with the 0.3.x items.yml layout.
            cleanEnabled=cfg.getBoolean("cleanup.enabled",false); periodSeconds=Math.max(1,cfg.getInt("cleanup.period-seconds",300)); minAgeSeconds=Math.max(0,cfg.getInt("cleanup.min-age-seconds",30));
            budgetMs=Math.max(1,Math.min(50,cfg.getInt("cleanup.budget-ms",3))); for(String s:cfg.getStringList("cleanup.protected-types"))protectedTypes.add(s.toUpperCase(Locale.ROOT));
            denseEnabled=cfg.getBoolean("dense.enabled",true); autoPurge=cfg.getBoolean("dense.auto-purge",false); salvageEnabled=cfg.getBoolean("bins.salvage-enabled",true); alertThreshold=Math.max(1,cfg.getInt("dense.alert-threshold",200)); autoThreshold=Math.max(alertThreshold+1,cfg.getInt("dense.auto-purge-threshold",500)); recheckEveryTicks=Math.max(1,cfg.getInt("dense.recheck-batch",4)); alertCooldownSeconds=Math.max(0,cfg.getInt("dense.alert-cooldown-seconds",60)); maxStacks=Math.max(45,cfg.getInt("bins.max-public-stacks",270));
        }
        warnings.reset(); nextSweepAt=System.nanoTime()+Math.max(1,periodSeconds)*1000000000L;
    }

    public int minAgeSeconds(){return minAgeSeconds;}
    private ItemStack stack(Item e){try{return e.getItemStack();}catch(Throwable t){return null;}}
    private boolean binBlocked(ItemStack st){if(binNameWhitelist.isEmpty()||st==null||!st.hasItemMeta())return false;String n=st.getItemMeta().getDisplayName();if(n==null)return false;for(String w:binNameWhitelist)if(n.contains(w))return true;return false;}
    private int triggerThreshold(){int t=denseEnabled?alertThreshold:Integer.MAX_VALUE;if(autoPurge&&autoThreshold>0)t=Math.min(t,autoThreshold);return t;}

    @EventHandler(priority=EventPriority.MONITOR)
    public void onItemSpawn(ItemSpawnEvent e){
        if(!denseEnabled&&!autoPurge)return; spawnEvents++;
        Location l=e.getLocation();ChunkKey k=new ChunkKey(l.getWorld().getUID(),l.getBlockX()>>4,l.getBlockZ()>>4);int n=1;Integer old=estimates.get(k);if(old!=null)n=old+1;estimates.put(k,n);
        if(n>=triggerThreshold() && inQueue.add(k)){lastQueued.put(k,Long.valueOf(System.currentTimeMillis()));if(queue.size()<20000)queue.add(k);else inQueue.remove(k);}
    }

    private void tick(){
        long now=System.nanoTime();
        if(cleanEnabled&&active==null&&purges.isEmpty()&&now>=nextSweepAt){
            startSweep(null,false,true,null);broadcast(text("ClearItem.Message.ClearStart","&c[警告] &6大肥猫正在开始吃饭，请保管好您的贵重物品，注意安全!"));
            nextSweepAt=now+Math.max(1,periodSeconds)*1000000000L;warnings.reset();
            if(active==null)return;
        }
        if(cleanEnabled&&active==null&&now<nextSweepAt){
            long rem=(nextSweepAt-now+999999999L)/1000000000L;
            if(warnings.takeLongWarning(rem))broadcast(text("ClearItem.Message.ClearPre","&c[警告] &6大肥猫将会在 &e%time%秒 &6后开始吃饭，请及时捡起掉落物!").replace("%time%",String.valueOf(rem)));
            if(warnings.takeShortWarning(rem))broadcast(text("ClearItem.Message.ClearPre","&c[警告] &6大肥猫将会在 &e%time%秒 &6后开始吃饭，请及时捡起掉落物!").replace("%time%",String.valueOf(rem)));
        }
        if(retryPurge!=null&&now>=retryPurgeAt){purges.add(retryPurge);retryPurge=null;}
        if(active==null&&!purges.isEmpty()){
            Purge p=purges.poll();ChunkKey k=new ChunkKey(p.world,p.x,p.z);queuedPurges.remove(k);World w=Bukkit.getWorld(p.world);if(w!=null&&w.isChunkLoaded(p.x,p.z))startSweep(p.requester,false,p.automatic,w.getChunkAt(p.x,p.z));
        }
        if(active!=null)processActive(now);
        if(denseEnabled||autoPurge)processRechecks();
    }

    private void processRechecks(){
        long now=System.currentTimeMillis();
        for(int i=0;i<recheckEveryTicks;i++){
            ChunkKey k=queue.poll();if(k==null)break;inQueue.remove(k);lastQueued.put(k,Long.valueOf(now));
            World w=Bukkit.getWorld(k.world);if(w==null||!w.isChunkLoaded(k.x,k.z)){estimates.remove(k);continue;}
            int count=0;Location sample=null;
            for(Entity e:w.getChunkAt(k.x,k.z).getEntities())if(e instanceof Item){count++;if(sample==null)sample=e.getLocation().clone();}
            estimates.put(k,Integer.valueOf(count));lastRecheckCount=count;
            boolean auto=autoPurge&&autoThreshold>0&&count>=autoThreshold;
            if(auto&&queuedPurges.add(k)){purges.add(new Purge(k.world,k.x,k.z,null,true));estimateAudit(k,count);}
            if(!auto&&denseEnabled&&count>=alertThreshold){
                Long until=lastAlertUntil.get(k);long n=System.nanoTime();
                if(until==null||n>=until.longValue()){
                    if(sample==null)sample=new Location(w,(k.x<<4)+8,w.getHighestBlockYAt((k.x<<4)+8,(k.z<<4)+8)+1,(k.z<<4)+8);
                    lastAlertUntil.put(k,Long.valueOf(n+alertCooldownSeconds*1000000000L));emitDenseAlert(w,sample,count);
                }
            }
        }
    }
    private void estimateAudit(ChunkKey k,int count){plugin.getLogger().info("[dense-auto] chunk="+k.x+","+k.z+" items="+count+" threshold="+autoThreshold);}

    private String formatCoord(double v){return String.format(Locale.ROOT,"%.1f",Double.valueOf(v));}
    private String nearbyPlayers(World w,Location l){
        if(nearbyRadius<=0)return text("DenseDrop.Message.NoNearby","空无一人");
        Set<String> names=new LinkedHashSet<String>();double limit=(double)nearbyRadius*nearbyRadius;
        for(Player p:w.getPlayers()){Location q=p.getLocation();double dx=q.getX()-l.getX(),dy=q.getY()-l.getY(),dz=q.getZ()-l.getZ();if(dx*dx+dy*dy+dz*dz<=limit)names.add(p.getName());}
        if(names.isEmpty())return text("DenseDrop.Message.NoNearby","空无一人");
        StringBuilder b=new StringBuilder();int shown=0;for(String n:names){if(shown>=maxNearbyNames)break;if(b.length()>0)b.append(", ");b.append(n);shown++;}
        if(names.size()>shown)b.append(text("DenseDrop.Message.NearbyMore","&7等%more%人").replace("%more%",String.valueOf(names.size()-shown)));
        return b.toString();
    }
    private String replaceDense(String template,World w,Location sample,int count,String nearby){
        return template.replace("%world%",worldAlias(w.getName())).replace("%count%",String.valueOf(count)).replace("%X%",formatCoord(sample.getX())).replace("%Y%",formatCoord(sample.getY())).replace("%Z%",formatCoord(sample.getZ())).replace("%players%",nearby);
    }
    private void emitDenseAlert(World w,Location sample,int count){
        lastAlert=sample.clone();lastAlertCount=count;alertsSent++;
        String nearby=nearbyPlayers(w,sample);
        String head=replaceDense(text("DenseDrop.Message.LineHead","&3&l[肥猫的大胃袋] &a%world% &a%count% 件垃圾，肥猫开炫！"),w,sample,count,nearby);
        String coord=replaceDense(text("DenseDrop.Message.LineCoord","&7开饭点：&f%X% %Y% %Z%"),w,sample,count,nearby);
        String players=replaceDense(text("DenseDrop.Message.LinePlayers","&7围观群众：&f%players%"),w,sample,count,nearby);
        String x=formatCoord(sample.getX()),y=formatCoord(sample.getY()),z=formatCoord(sample.getZ());
        TextComponent tp=new TextComponent(text("DenseDrop.Message.TpButton"," &b[围观]"));tp.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/hclear dense tp "+w.getName()+" "+x+" "+y+" "+z));tp.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,new ComponentBuilder(text("DenseDrop.Message.TpInfo","肥猫喊你过去围观(仅管理员)")).create()));
        TextComponent clean=new TextComponent(text("DenseDrop.Message.CleanButton"," &c[喂猫]"));clean.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/hclear dense purge "+w.getName()+" "+x+" "+y+" "+z));clean.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,new ComponentBuilder(text("DenseDrop.Message.CleanInfo","把这堆垃圾喂给肥猫，一口吞进大胃袋(仅管理员)")).create()));
        for(Player p:Bukkit.getOnlinePlayers()){p.spigot().sendMessage(new TextComponent(head));p.spigot().sendMessage(new TextComponent(coord),tp,clean);p.spigot().sendMessage(new TextComponent(players));}
        String alert=replaceDense(text("DenseDrop.Message.Alert","&3&l[肥猫的大胃袋] &f%world% &a%count% 件垃圾，开炫！"),w,sample,count,nearby);
        plugin.getLogger().warning("[dense] "+ChatColor.stripColor(alert)+" at "+w.getName()+","+x+","+y+","+z);
    }

    private void startSweep(CommandSender sender,boolean preview,boolean automatic,org.bukkit.Chunk only){
        active=new Sweep(preview,sender,automatic);
        if(only!=null){active.worlds=new World[]{only.getWorld()};active.chunks=new org.bukkit.Chunk[]{only};active.only=new ChunkKey(only.getWorld().getUID(),only.getX(),only.getZ());active.wi=0;active.ci=0;}
        else active.worlds=Bukkit.getWorlds().toArray(new World[0]);
    }

    private void processActive(long startNanos){
        Sweep s=active;long budget=budgetMs*1000000L;int targetedThisTick=0;
        while(true){
            if(s.wi>=s.worlds.length){finish(s);return;}
            if(s.chunks==null){s.chunks=s.worlds[s.wi].getLoadedChunks();s.ci=0;}
            if(s.ci>=s.chunks.length){s.wi++;s.chunks=null;s.ci=0;continue;}
            org.bukkit.Chunk chunk=s.chunks[s.ci++];
            for(Entity e:chunk.getEntities()){
                if(e instanceof Item){
                    s.scanned++;ItemStack st=stack((Item)e);if(st==null)continue;
                    if(!PolicyMath.oldEnough(((Item)e).getTicksLived(),minAgeSeconds)){s.young++;continue;}
                    if(protectedTypes.contains(st.getType().name())){s.protectedCount++;continue;}
                    if(s.preview){s.would++;continue;}
                    int amt=st.getAmount();if(e.isValid())e.remove();s.sample=(s.sample==null?e.getLocation().clone():s.sample);
                    s.removed++;incWorld(s,chunk.getWorld().getName());
                    if(salvageEnabled&&binEnabled&&!binBlocked(st)&&store.addPublic(st,false)){s.salvaged+=amt;s.salvagedStacks++;s.saved=true;}else{s.destroyed+=amt;totalDestroyed+=amt;}
                    ChunkKey k=new ChunkKey(chunk.getWorld().getUID(),chunk.getX(),chunk.getZ());Integer cnt=estimates.get(k);if(cnt!=null){cnt=Integer.valueOf(cnt.intValue()-1);if(cnt.intValue()<=0)estimates.remove(k);else estimates.put(k,cnt);}
                    if(s.only!=null)targetedThisTick++;
                }else{
                    boolean take=(e instanceof ItemFrame&&clearFrames)||(e instanceof Boat&&clearBoats)||(e instanceof ExperienceOrb&&clearExp)||(e instanceof FallingBlock&&clearFalling)||(e instanceof Painting&&clearPaintings)||(e instanceof Minecart&&clearMinecarts)||(e instanceof Arrow&&clearArrows)||(e instanceof Snowball&&clearSnowballs);
                    if(!take)continue;s.scanned++;if(s.preview){s.would++;continue;}
                    if(e.isValid())e.remove();s.sample=(s.sample==null?e.getLocation().clone():s.sample);s.removed++;incWorld(s,chunk.getWorld().getName());if(s.only!=null)targetedThisTick++;
                }
                if(s.only!=null&&targetedThisTick>=purgeBatch)break;
                if(!s.preview&&System.nanoTime()-startNanos>budget)break;
            }
            if(s.only!=null&&targetedThisTick>=purgeBatch)break;
            if(System.nanoTime()-startNanos>budget)break;
        }
    }
    private void incWorld(Sweep s,String w){Integer old=s.byWorld.get(w);s.byWorld.put(w,Integer.valueOf(old==null?1:old.intValue()+1));}

    private void finish(Sweep s){
        active=null;
        if(s.only!=null&&!s.preview&&s.young>0){retryPurge=new Purge(s.only.world,s.only.x,s.only.z,s.sender,s.automatic);retryPurgeAt=System.nanoTime()+(minAgeSeconds+1)*1000000000L;}
        if(s.saved&&!s.preview)store.save();
        if(s.preview){msg(s.sender,P+"预览完成：扫描 §e"+s.scanned+" §f个对象，可清理 §a"+s.would+" §f个，年龄保护 §7"+s.young+"§f，类型保护 §7"+s.protectedCount);plugin.getLogger().info("[items-preview] scanned="+s.scanned+" wouldRemove="+s.would+" young="+s.young+" protected="+s.protectedCount);return;}
        totalRemoved+=s.removed;totalSalvaged+=s.salvaged;
        plugin.getLogger().info("[items] trigger="+(s.automatic?"scheduled":s.only!=null?"dense":"manual")+" scanned="+s.scanned+" removed="+s.removed+" salvagedStacks="+s.salvagedStacks+" destroyed="+s.destroyed+" young="+s.young+" protected="+s.protectedCount);
        if(s.only!=null){
            if(s.automatic){if(s.removed>0){String m=chunkClearedText(s.chunks!=null&&s.chunks.length>0?s.chunks[0]:null,s);broadcast(m);}}
            else if(s.sender!=null){String m=text("DenseDrop.Message.PurgeResult","&3&l[肥猫的大胃袋] &f一口气吞了 &e%count% &f件，&e%dustbin% &f件进袋").replace("%count%",String.valueOf(s.removed)).replace("%dustbin%",String.valueOf(s.salvagedStacks)).replace("%world%",worldAlias(sampleWorldName(s))).replace("%chunkX%",String.valueOf(s.only.x)).replace("%chunkZ%",String.valueOf(s.only.z));msg(s.sender,m);}
        }else if(s.automatic){
            if(!tipsTotal){for(Map.Entry<String,Integer> en:s.byWorld.entrySet())broadcast(text("ClearItem.Message.ClearWorld","&d[提示] &6地图 &e%world% &6被大肥猫吃掉了 &e%count% &6件掉落物.").replace("%world%",worldAlias(en.getKey())).replace("%count%",String.valueOf(en.getValue())));}
            if(binEnabled)sendBinReminder(s.salvagedStacks);
            if(tipsTotal)broadcast(text("ClearItem.Message.Clear","&d[提示] &6本次大肥猫共吃掉了 &e%count% &6件掉落物.").replace("%count%",String.valueOf(s.removed)));
            if(binEnabled&&binClearInterval>0){cleanCycles++;if(cleanCycles%binClearInterval==0){int removed=store.clearAll();digests++;broadcast(text("PublicDustbin.Message.Clear","&3&l[肥猫的大胃袋] &a避免垃圾过多, 大胃袋消化完毕!"));plugin.getLogger().info("[bins] digest removedStacks="+removed+" cycle="+cleanCycles);}}
        }else if(s.sender!=null){msg(s.sender,P+"清理完成：移除 §e"+s.removed+" §f件，装袋 §a"+s.salvagedStacks+" §f堆，保留(年龄/类型) §7"+s.young+"/"+s.protectedCount);}
        if(binEnabled)store.compactAfterCleanup();
    }
    private String sampleWorldName(Sweep s){return s.sample==null?"":s.sample.getWorld().getName();}
    private String chunkClearedText(org.bukkit.Chunk chunk,Sweep s){
        Location l=s.sample;if(l==null){World w=s.only==null?null:Bukkit.getWorld(s.only.world);l=new Location(w,(s.only.x<<4)+8,64,(s.only.z<<4)+8);}
        return text("ClearItem.Message.ClearChunkMaxItems","&4[警告] &b世界：%world%  &e坐标：%X% %Y% %Z%  &4附近出现大量掉落物，肥猫全部吃掉了&d(请勿乱扔垃圾)").replace("%world%",worldAlias(l.getWorld().getName())).replace("%X%",formatCoord(l.getX())).replace("%Y%",formatCoord(l.getY())).replace("%Z%",formatCoord(l.getZ())).replace("%count%",String.valueOf(s.removed));
    }
    private void sendBinReminder(int stacks){
        for(Player p:Bukkit.getOnlinePlayers()){
            TextComponent reminder=new TextComponent(text("PublicDustbin.Message.Reminder","&3&l[肥猫的大胃袋] &a大胃袋突然多出 &e%amount% &a件垃圾&7").replace("%amount%",String.valueOf(stacks)));
            TextComponent button=new TextComponent(text("PublicDustbin.Message.Button","&b[&e点此打开肥猫的大胃袋&b]"));button.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/hclear open"));button.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,new ComponentBuilder(text("PublicDustbin.Message.ButtonInfo","这是个肥猫的大胃袋")).create()));p.spigot().sendMessage(reminder,button);
        }
    }
    private void msg(CommandSender s,String m){if(s!=null)s.sendMessage(m);}
    private void broadcast(String m){Bukkit.getServer().broadcastMessage(m);}
    private boolean admin(CommandSender s){return !(s instanceof Player)||s.isOp()||s.hasPermission("horizonclear.admin");}

    public boolean handle(CommandSender s,String[] a){
        if(a.length==0||"help".equalsIgnoreCase(a[0])){help(s);return true;}
        if("open".equalsIgnoreCase(a[0])){
            if(!(s instanceof Player)){s.sendMessage(P+"只有玩家可以打开肥猫的大胃袋");return true;}
            if(!binEnabled){s.sendMessage(P+"肥猫的大胃袋暂未开启");return true;}
            int page=0;if(a.length>=2)try{page=Math.max(0,Integer.parseInt(a[1])-1);}catch(Exception bad){s.sendMessage(P+"页码应为正整数，例如 /hclear open 2");return true;}
            s.sendMessage(text("PublicDustbin.Action","&b打开了")+raw("PublicDustbin.Name","&c&l肥猫的大胃袋"));store.open((Player)s,page);return true;
        }
        if(!admin(s)){if(a.length>=2&&"dense".equalsIgnoreCase(a[0]))s.sendMessage(text("DenseDrop.Message.NoPermission","&c肥猫只认管理员，你还不够格"));else s.sendMessage("§c你没有权限使用这个指令");return true;}
        if("status".equalsIgnoreCase(a[0])){
            Runtime r=Runtime.getRuntime();long used=(r.totalMemory()-r.freeMemory())/1048576;
            s.sendMessage(P+"清理="+cleanEnabled+" 间隔="+periodSeconds+"s MinAge="+minAgeSeconds+"s 装袋="+(salvageEnabled&&binEnabled)+" 大胃袋="+store.publicStacks()+"/"+store.capacity()+" 整理次数="+store.compactCount()+" 最近回收堆数="+store.lastReclaimedStacks());
            s.sendMessage("§f密集提醒="+denseEnabled+" 阈值="+alertThreshold+" 即时清理阈值="+autoThreshold+" 自动="+(autoPurge&&autoThreshold>0)+" 事件="+spawnEvents+" 最近复核="+lastRecheckCount+" 提醒="+alertsSent);
            s.sendMessage("§f已用堆≈"+used+"MB 累计移除="+totalRemoved+" 入袋堆数="+totalSalvaged+"件 销毁="+totalDestroyed+" 大胃袋消化次数="+digests+" 轮次="+cleanCycles);
            s.sendMessage("§f大胃袋存储="+(store.nativeCodec()?"原生NBT分页":"兼容编码分页")+" 待写页="+store.dirtyPageCount()+" 写入排队="+store.pendingWrites()+" 已写页="+store.writeCount()+" 写失败="+store.writeFailures());
            s.sendMessage("§f调试="+debugEnabled+(debugOverrides.isEmpty()?"":" 覆盖="+debugOverrides));return true;
        }
        if("gc".equalsIgnoreCase(a[0])){Runtime r=Runtime.getRuntime();long before=r.totalMemory()-r.freeMemory();runtimeGc();long after=r.totalMemory()-r.freeMemory();s.sendMessage(P+"已触发服务端垃圾回收；已用堆估算 "+before/1048576+"MB → "+after/1048576+"MB");plugin.getLogger().info("[gc] beforeUsed="+before+" afterUsed="+after+" requested=true");return true;}
        if("reload".equalsIgnoreCase(a[0])){reload();s.sendMessage(P+"items.yml 已重载（大胃袋容量与外观重启生效，调试覆盖已清空）");return true;}
        if("items".equalsIgnoreCase(a[0])){
            if(a.length<2){s.sendMessage("§c用法: /hclear items preview|now");return true;}
            if(active!=null){s.sendMessage(P+"当前已有清理任务运行，请稍后再试");return true;}
            boolean preview="preview".equalsIgnoreCase(a[1]),now="now".equalsIgnoreCase(a[1]);if(!preview&&!now){s.sendMessage("§c用法: /hclear items preview|now");return true;}
            startSweep(s,preview,false,null);s.sendMessage(P+"已提交"+(preview?"只读预览":"手动清理")+"，扫描当前已加载区块");return true;
        }
        if("dense".equalsIgnoreCase(a[0]))return dense(s,a);
        if("debug".equalsIgnoreCase(a[0]))return debug(s,a);
        s.sendMessage(P+"未知子命令，输入 /hclear help 查看帮助");return true;
    }
    private void help(CommandSender s){s.sendMessage("§3§l========== §c§l肥猫的大胃袋 §3§l==========");s.sendMessage("§b/hclear open [页] §f或 §b/hc open [页] §7打开肥猫的大胃袋");s.sendMessage("§b/hclear status §7查看运行状态和内存概况");if(admin(s)){s.sendMessage("§b/hclear items preview|now §7只读预览｜立即清理掉落物");s.sendMessage("§b/hclear dense status|tp|purge §7密集掉落物状态｜围观｜喂猫");s.sendMessage("§b/hclear gc §7手动触发垃圾回收并查看堆估算");s.sendMessage("§b/hclear reload §7重载配置");s.sendMessage("§b/hclear mobs now|all|key <实体ID> §7生物清理");if(debugEnabled)s.sendMessage("§b/hclear debug fillpages <页数>|clearbin|alert [world x y z [count]]|override <项目> <值>|reset §7调试工具");}}
    private Location target(CommandSender s,String[] a,int start){
        if(a.length>=start+4){World w=Bukkit.getWorld(a[start]);if(w==null)return null;try{double x=Double.parseDouble(a[start+1]),y=Double.parseDouble(a[start+2]),z=Double.parseDouble(a[start+3]);if(Double.isNaN(x)||Double.isNaN(y)||Double.isNaN(z)||Double.isInfinite(x)||Double.isInfinite(y)||Double.isInfinite(z))return null;return new Location(w,x,y,z);}catch(Exception bad){return null;}}
        if(start==2&&a.length==2&&s instanceof Player)return ((Player)s).getLocation().clone();return lastAlert==null?null:lastAlert.clone();
    }
    private boolean dense(CommandSender s,String[] a){
        String sub=a.length>1?a[1]:"status";
        if("status".equals(sub)){s.sendMessage(P+"密集估算条目="+estimates.size()+" 待复检="+queue.size()+" 待喂猫="+purges.size()+" 最近复检="+lastRecheckCount+" 提醒="+alertsSent+" 最近热点="+(lastAlert==null?"无":lastAlert.getWorld().getName()+" "+formatCoord(lastAlert.getX())+","+formatCoord(lastAlert.getY())+","+formatCoord(lastAlert.getZ()))+" 告警数="+lastAlertCount);return true;}
        if("tp".equals(sub)){
            if(!(s instanceof Player)){s.sendMessage(P+"只有玩家可以传送去看热闹");return true;}
            Location t=target(s,a,2);if(t==null){s.sendMessage(text("DenseDrop.Message.BadTarget","&c肥猫找不到这个饭点"));return true;}((Player)s).teleport(t);s.sendMessage(text("DenseDrop.Message.TpSuccess","&a到饭点了，围观愉快"));return true;
        }
        if("purge".equals(sub)){
            Location t=target(s,a,2);if(t==null){s.sendMessage(text("DenseDrop.Message.BadTarget","&c肥猫找不到这个饭点"));return true;}ChunkKey k=new ChunkKey(t.getWorld().getUID(),t.getBlockX()>>4,t.getBlockZ()>>4);if(queuedPurges.add(k))purges.add(new Purge(k.world,k.x,k.z,s,false));s.sendMessage(P+"已让肥猫去这个区块开饭，清理结果稍后播报");return true;
        }
        s.sendMessage("§c用法: /hclear dense status|tp|purge");return true;
    }

    private static boolean bool(String v)throws IllegalArgumentException{if("true".equalsIgnoreCase(v)||"on".equalsIgnoreCase(v)||"1".equals(v))return true;if("false".equalsIgnoreCase(v)||"off".equalsIgnoreCase(v)||"0".equals(v))return false;throw new IllegalArgumentException("需要 true|false");}
    private boolean override(String key,String value)throws IllegalArgumentException{
        String k=key.toLowerCase(Locale.ROOT);
        if("cleanup.enabled".equals(k)){cleanEnabled=bool(value);if(cleanEnabled){warnings.reset();nextSweepAt=System.nanoTime()+Math.max(1,periodSeconds)*1000000000L;}}
        else if("cleanup.period-seconds".equals(k)){periodSeconds=Math.max(1,Integer.parseInt(value));nextSweepAt=System.nanoTime()+periodSeconds*1000000000L;warnings.reset();}
        else if("cleanup.min-age-seconds".equals(k))minAgeSeconds=Math.max(0,Integer.parseInt(value));
        else if("cleanup.budget-ms".equals(k))budgetMs=Math.max(1,Math.min(50,Integer.parseInt(value)));
        else if("dense.enabled".equals(k))denseEnabled=bool(value);
        else if("dense.threshold".equals(k))alertThreshold=Math.max(1,Integer.parseInt(value));
        else if("dense.auto-threshold".equals(k)){autoThreshold=Math.max(0,Integer.parseInt(value));autoPurge=autoThreshold>0;}
        else if("dense.auto-purge".equals(k))autoPurge=bool(value);
        else if("dense.cooldown-seconds".equals(k))alertCooldownSeconds=Math.max(0,Integer.parseInt(value));
        else if("dense.recheck-batch".equals(k))recheckEveryTicks=Math.max(1,Integer.parseInt(value));
        else if("bins.salvage-enabled".equals(k)||"runtime.salvageenabled".equals(k))salvageEnabled=bool(value);
        else if("bins.clear-interval".equals(k))binClearInterval=Math.max(0,Integer.parseInt(value));
        else return false;
        debugOverrides.put(k,value);return true;
    }
    private boolean debug(CommandSender s,String[] a){
        if(!debugEnabled){s.sendMessage(P+"调试功能未开启（items.yml 的 debug.enabled: false）");return true;}
        String sub=a.length>1?a[1].toLowerCase(Locale.ROOT):"status";
        if("status".equals(sub)||"help".equals(sub)){s.sendMessage(P+"调试已开启；覆盖="+(debugOverrides.isEmpty()?"无":debugOverrides));s.sendMessage("§f/hclear debug fill <总堆数> | fillpages <页数> [134/135等] | clearbin");s.sendMessage("§f/hclear debug alert [world x y z [count]] | override <项目> <值> | reset");s.sendMessage("§7可覆盖: cleanup.enabled, cleanup.period-seconds, cleanup.min-age-seconds, cleanup.budget-ms, dense.enabled, dense.threshold, dense.auto-threshold, dense.auto-purge, dense.cooldown-seconds, dense.recheck-batch, bins.salvage-enabled, bins.clear-interval");return true;}
        if("fill".equals(sub)||"fillpages".equals(sub)||"fillpage".equals(sub)){
            if(a.length<3)return false;
            try{int n=Integer.parseInt(a[2]);int target="fill".equals(sub)?n:n*45;if(target<1)throw new IllegalArgumentException("数量过小");int before=store.publicStacks();int added=store.debugFill(target,Material.DIAMOND);s.sendMessage(P+"调试填充完成：原有 "+before+" 堆，新增 "+added+" 堆，现有 "+store.publicStacks()+"/"+store.capacity()+" 堆");return true;}catch(Exception bad){s.sendMessage("§c数量必须是正整数；fillpages 每页最多45堆，可填 1~"+((store.capacity()+44)/45)+" 页");return true;}
        }
        if("clearbin".equals(sub)){int n=store.clearAll();s.sendMessage(P+"调试清空大胃袋：移除 "+n+" 堆（已排队写盘）");return true;}
        if("alert".equals(sub)){
            Location l=target(s,a,2);if(l==null){s.sendMessage("§c用法: /hclear debug alert <world> <x> <y> <z> [count]，玩家可用 /hclear debug alert 在当前脚下触发");return true;}
            int count=lastAlertThresholdDefault();if(a.length>=7){try{count=Integer.parseInt(a[6]);}catch(Exception bad){s.sendMessage("§ccount 必须是整数");return true;}}
            emitDenseAlert(l.getWorld(),l,Math.max(1,count));s.sendMessage(P+"已在该位置触发密集告警并设为最近热点");return true;
        }
        if("override".equals(sub)||"set".equals(sub)){
            if(a.length<4){s.sendMessage("§c用法: /hclear debug override <项目> <值>");return true;}try{if(override(a[2],a[3])){s.sendMessage(P+"已临时覆盖 "+a[2]+" = "+a[3]);plugin.getLogger().info("[debug] override "+a[2]+"="+a[3]+" by "+s.getName());}else s.sendMessage("§c未知覆盖项目，见 /hclear debug status");}catch(Exception bad){s.sendMessage("§c覆盖值无效: "+bad.getMessage());}return true;
        }
        if("reset".equals(sub)){reload();s.sendMessage(P+"调试覆盖已清除，配置重新载入");return true;}
        s.sendMessage("§c未知调试子命令，见 /hclear debug status");return true;
    }
    private int lastAlertThresholdDefault(){return denseEnabled&&alertThreshold>0?alertThreshold:Math.max(1,autoThreshold>0?autoThreshold:1);}
    public void shutdown(){if(store!=null)store.shutdown();}
    private static void runtimeGc(){Runtime.getRuntime().gc();}
}
