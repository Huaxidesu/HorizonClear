/*
 * Decompiled with CFR 0.152.
 */
package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.plugin.Plugin;

public class AntiMinecraft
implements Listener {
    HorizonClear plugin;

    public AntiMinecraft(HorizonClear plg) {
        this.plugin = plg;
        plg.getServer().getPluginManager().registerEvents((Listener)this, (Plugin)plg);
    }

    @EventHandler
    public void onEntityPortal(EntityPortalEvent e) {
        if (e.getEntityType() == EntityType.MINECART || e.getEntityType() == EntityType.MINECART_CHEST || e.getEntityType() == EntityType.MINECART_FURNACE || e.getEntityType() == EntityType.MINECART_HOPPER || e.getEntityType() == EntityType.MINECART_TNT) {
            e.setCancelled(true);
        }
    }
}

