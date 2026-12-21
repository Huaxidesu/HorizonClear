/*
 * Decompiled with CFR 0.152.
 */
package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.plugin.Plugin;

public class AntiExplode
implements Listener {
    HorizonClear plugin;

    public AntiExplode(HorizonClear plg) {
        this.plugin = plg;
        plg.getServer().getPluginManager().registerEvents((Listener)this, (Plugin)plg);
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void onHIGHESTExplosion(EntityExplodeEvent e) {
        if (e.isCancelled() || CheckRedstone.pluginExplosion) {
            return;
        }
        e.blockList().clear();
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onMONITORExplosion(EntityExplodeEvent e) {
        if (e.isCancelled() || CheckRedstone.pluginExplosion) {
            return;
        }
        e.blockList().clear();
    }
}

