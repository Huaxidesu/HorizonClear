/*
 * Decompiled with CFR 0.152.
 */
package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

public class AntiCheatMod
implements Listener {
    HorizonClear plugin;
    private String username = null;

    public AntiCheatMod(HorizonClear plg) {
        this.plugin = plg;
        this.username = null;
        plg.getServer().getPluginManager().registerEvents((Listener)this, (Plugin)plg);
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onPlayerJoin(PlayerJoinEvent e) {
        if (!e.getPlayer().hasPermission("HorizonClear.NoCheck")) {
            this.username = e.getPlayer().getName();
            Bukkit.getServer().getScheduler().runTaskLaterAsynchronously((Plugin)this.plugin, new Runnable(){

                @Override
                public void run() {
                    AntiCheatMod.this.AsyncSendTask();
                }
            }, 0L);
        }
    }

    public void AsyncSendTask() {
        if (this.username == "" || this.username == null) {
            return;
        }
        String name = this.username;
        this.username = null;
        Player p = Bukkit.getPlayer((String)name);
        if (p == null) {
            return;
        }
        for (String code : HorizonClear.AntiCheatModCode) {
            if (p.isOnline()) continue;
            p.sendMessage(ChatColor.translateAlternateColorCodes((char)'&', (String)code));
        }
    }
}

