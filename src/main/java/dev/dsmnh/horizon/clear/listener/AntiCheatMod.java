package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Opt-in legacy client control-code sender. Each player is scheduled independently on the server thread. */
public final class AntiCheatMod implements Listener {
    private final HorizonClear plugin;
    public AntiCheatMod(HorizonClear plg){ this.plugin=plg; plg.getServer().getPluginManager().registerEvents(this,plg); }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onPlayerJoin(final PlayerJoinEvent e){
        final Player joined=e.getPlayer();
        if(joined.hasPermission("horizonclear.nocheck")||joined.hasPermission("HorizonClear.NoCheck"))return;
        final List<String> codes=HorizonClear.AntiCheatModCode; if(codes==null||codes.isEmpty())return;
        final List<String> snapshot=new ArrayList<String>(codes); final UUID id=joined.getUniqueId();
        plugin.getServer().getScheduler().runTaskLater(plugin,new Runnable(){ public void run(){
            Player p=Bukkit.getPlayer(id); if(p==null||!p.isOnline())return;
            for(String code:snapshot) if(code!=null&&!code.isEmpty())p.sendMessage(ChatColor.translateAlternateColorCodes('&',code));
        }},20L);
    }
}
