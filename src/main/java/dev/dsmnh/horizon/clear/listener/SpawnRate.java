package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import dev.dsmnh.horizon.clear.util.PolicyMath;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.metadata.FixedMetadataValue;

/** Opt-in probability gate. Invoked by NaturalSpawnBlocker before quota accounting. */
public final class SpawnRate implements Listener {
    public static final String SPAWNER_ORIGIN="horizonclear.spawner_origin";
    private static HorizonClear pluginRef;
    private final HorizonClear plugin;
    public SpawnRate(HorizonClear plg){ this.plugin=plg; pluginRef=plg; plg.getServer().getPluginManager().registerEvents(this,plg); }

    /** Returns true when the event remains allowed after this gate; marks only allowed spawner-origin mobs. */
    public static boolean apply(CreatureSpawnEvent e) {
        if(e==null || e.isCancelled() || !Boolean.TRUE.equals(HorizonClear.SpawnRate)) return e!=null && !e.isCancelled();
        CreatureSpawnEvent.SpawnReason reason=e.getSpawnReason(); int rate;
        switch(reason){
            case CHUNK_GEN: rate=HorizonClear.ChunkRate; break;
            case SPAWNER: rate=HorizonClear.SpawnerRate; break;
            case VILLAGE_DEFENSE: rate=HorizonClear.IronRate; break;
            case NATURAL: rate=HorizonClear.CommonRate; break;
            case NETHER_PORTAL: rate=HorizonClear.PortalRate; break;
            default: return true;
        }
        int roll=ThreadLocalRandom.current().nextInt(100);
        if(!PolicyMath.passesPercent(rate,roll)){ e.setCancelled(true); return false; }
        if(reason==CreatureSpawnEvent.SpawnReason.SPAWNER && pluginRef!=null && e.getEntity()!=null && (Boolean.TRUE.equals(HorizonClear.AntiDropExpFromSpawner)||Boolean.TRUE.equals(HorizonClear.AntiDropFromSpawner))){
            e.getEntity().setMetadata(SPAWNER_ORIGIN,new FixedMetadataValue(pluginRef,Boolean.TRUE));
        }
        return true;
    }

    @EventHandler
    public void onDrop(EntityDeathEvent e){
        if(!e.getEntity().hasMetadata(SPAWNER_ORIGIN))return;
        if(Boolean.TRUE.equals(HorizonClear.AntiDropExpFromSpawner))e.setDroppedExp(0);
        if(Boolean.TRUE.equals(HorizonClear.AntiDropFromSpawner))e.getDrops().clear();
    }
}
