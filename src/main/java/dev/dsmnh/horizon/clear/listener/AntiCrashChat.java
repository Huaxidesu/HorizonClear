/*
 * Decompiled with CFR 0.152.
 */
package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.plugin.Plugin;

public class AntiCrashChat
implements Listener {
    HorizonClear plugin;

    public AntiCrashChat(HorizonClear plg) {
        this.plugin = plg;
        plg.getServer().getPluginManager().registerEvents((Listener)this, (Plugin)plg);
    }

    @EventHandler
    public void OnChat(AsyncPlayerChatEvent e) {
        if (e.isCancelled()) {
            return;
        }
        if (e.getMessage() == null) {
            return;
        }
        if (e.getMessage().contains("\u0130")) {
            e.setCancelled(true);
        }
    }
}

