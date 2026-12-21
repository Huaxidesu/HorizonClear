package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.bukkit.World;
import org.bukkit.block.Hopper;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.plugin.Plugin;

/** Opt-in restriction for vanilla hopper pulls in Nether dimensions. */
public final class AntiNetherHopperCheat implements Listener {
    private final HorizonClear plugin;
    private final Set<String> extraWorlds = new HashSet<String>();
    public AntiNetherHopperCheat(HorizonClear plg) {
        this.plugin=plg; List<String> extra=plg.getConfig().getStringList("AntiNetherHopperCheat.ExtraWorlds");
        if(extra!=null) for(String s:extra) if(s!=null&&s.trim().length()>0) extraWorlds.add(s.trim().toLowerCase(Locale.ROOT));
        plg.getServer().getPluginManager().registerEvents(this,(Plugin)plg);
    }
    @EventHandler
    public void onHopper(InventoryMoveItemEvent e){
        if(!(e.getInitiator().getHolder() instanceof Hopper))return;
        World w=((Hopper)e.getInitiator().getHolder()).getWorld(); if(w==null)return;
        boolean nether=w.getEnvironment()==World.Environment.NETHER || extraWorlds.contains(w.getName().toLowerCase(Locale.ROOT));
        if(nether)e.setCancelled(true);
    }
}
