package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerListPingEvent;

/** Opt-in bounded ping throttle safe for asynchronously delivered server-list events. */
public final class AntiMotdPing implements Listener {
    private final dev.dsmnh.horizon.clear.util.PingWindow window=new dev.dsmnh.horizon.clear.util.PingWindow(100L,5000L,4096);

    public AntiMotdPing(HorizonClear plg){
        plg.getServer().getPluginManager().registerEvents(this,plg);
        plg.getServer().getScheduler().scheduleSyncRepeatingTask(plg,new Runnable(){ public void run(){ clear_run(); } },2400L,2400L);
    }

    @EventHandler
    public void onPing(ServerListPingEvent e){
        if(e.getAddress()==null)return;
        if(!window.allow(e.getAddress().getHostAddress(),System.currentTimeMillis()))e.setMotd("");
    }

    /** Drops idle addresses; bounded window prevents remote entries accumulating indefinitely. */
    public void clear_run(){ window.evictExpired(System.currentTimeMillis()); }
    public int trackedAddresses(){ return window.size(); }
}
