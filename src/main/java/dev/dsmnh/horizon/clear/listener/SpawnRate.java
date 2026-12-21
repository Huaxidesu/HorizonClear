/*
 * Decompiled with CFR 0.152.
 */
package dev.dsmnh.horizon.clear.listener;

import java.util.Random;
import dev.dsmnh.horizon.clear.HorizonClear;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;

public class SpawnRate
implements Listener {
    HorizonClear plugin;

    public SpawnRate(HorizonClear plg) {
        this.plugin = plg;
        plg.getServer().getPluginManager().registerEvents((Listener)this, (Plugin)plg);
    }

    @EventHandler
    public void AntiRate(CreatureSpawnEvent e) {
        if (e.isCancelled()) {
            return;
        }
        String Reason = e.getSpawnReason().toString().toUpperCase();
        Random r = new Random();
        int rand = r.nextInt(100);
        switch (Reason) {
            case "CHUNK_GEN": {
                if (HorizonClear.ChunkRate > 0 && rand <= HorizonClear.ChunkRate) break;
                e.setCancelled(true);
                break;
            }
            case "SPAWNER": {
                if (HorizonClear.AntiDropExpFromSpawner.booleanValue() || HorizonClear.AntiDropFromSpawner.booleanValue()) {
                    e.getEntity().setMetadata("spanwer", (MetadataValue)new FixedMetadataValue((Plugin)this.plugin, (Object)true));
                }
                if (HorizonClear.SpawnerRate > 0 && rand <= HorizonClear.SpawnerRate) break;
                e.setCancelled(true);
                break;
            }
            case "VILLAGE_DEFENSE": {
                if (HorizonClear.IronRate > 0 && rand <= HorizonClear.IronRate) break;
                e.setCancelled(true);
                break;
            }
            case "NATURAL": {
                if (HorizonClear.CommonRate > 0 && rand <= HorizonClear.CommonRate) break;
                e.setCancelled(true);
                break;
            }
            case "NETHER_PORTAL": {
                if (HorizonClear.PortalRate > 0 && rand <= HorizonClear.PortalRate) break;
                e.setCancelled(true);
                break;
            }
            default: {
                return;
            }
        }
    }

    @EventHandler
    public void onDrop(EntityDeathEvent e) {
        if (e.getEntity().hasMetadata("spanwer")) {
            if (HorizonClear.AntiDropExpFromSpawner.booleanValue()) {
                e.setDroppedExp(0);
            }
            if (HorizonClear.AntiDropFromSpawner.booleanValue()) {
                e.getDrops().clear();
            }
        }
    }
}

