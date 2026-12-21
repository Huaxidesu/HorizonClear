package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerListPingEvent;

/** Opt-in bounded ping throttle safe for asynchronously delivered server-list events. */
public final class AntiMotdPing implements Listener {
    private static final long WINDOW_MS=100L;
    private static final long IDLE_EVICT_MS=5000L;
    private static final int MAX_ADDRESSES=4096;
    private final ConcurrentHashMap<String,Long> lastSeen=new ConcurrentHashMap<String,Long>();

    public AntiMotdPing(HorizonClear plg){
        plg.getServer().getPluginManager().registerEvents(this,plg);
        plg.getServer().getScheduler().scheduleSyncRepeatingTask(plg,new Runnable(){ public void run(){ clear_run(); } },2400L,2400L);
    }

    @EventHandler
    public void onPing(ServerListPingEvent e){
        if(e.getAddress()==null)return;
        String ip=e.getAddress().getHostAddress(); long now=System.currentTimeMillis();
        Long previous=lastSeen.put(ip,Long.valueOf(now));
        if(previous!=null && now-previous.longValue()>=0L && now-previous.longValue()<WINDOW_MS){ e.setMotd(""); return; }
        if(lastSeen.size()>MAX_ADDRESSES){ evictExpired(now,1000L); if(lastSeen.size()>MAX_ADDRESSES) lastSeen.clear(); }
    }

    /** Drops idle addresses; bounded map prevents remote entries accumulating indefinitely. */
    public void clear_run(){ evictExpired(System.currentTimeMillis(),IDLE_EVICT_MS); if(lastSeen.size()>MAX_ADDRESSES)lastSeen.clear(); }
    private void evictExpired(long now,long idleMs){ Iterator<Map.Entry<String,Long>> it=lastSeen.entrySet().iterator(); while(it.hasNext()){ Long t=it.next().getValue(); if(t==null||now-t.longValue()>=idleMs)it.remove(); } }
    public int trackedAddresses(){ return lastSeen.size(); }
}
