package dev.dsmnh.horizon.clear.listener;

import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.events.ConnectionSide;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.reflect.StructureModifier;
import java.lang.reflect.Method;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** ProtocolLib-backed NBT check, adapted to the 1.7.10 Crucible NMS location. */
public final class AntiInvEditorGuard {
    private Method asNms;
    private Class<?> nmsItemClass;
    private Method hasTag;
    private static Method findZeroArgBoolean(Class<?> c,String... names){ for(String n:names){ try{Method m=c.getMethod(n); if(m.getReturnType()==boolean.class||m.getReturnType()==Boolean.class)return m;}catch(NoSuchMethodException ignore){} } return null; }
    public AntiInvEditorGuard(final JavaPlugin plugin) {
        try {
            Class<?> craft=Class.forName("org.bukkit.craftbukkit.v1_7_R4.inventory.CraftItemStack");
            asNms=craft.getMethod("asNMSCopy", org.bukkit.inventory.ItemStack.class);
            nmsItemClass=asNms.getReturnType();
            if(nmsItemClass==null || !nmsItemClass.getName().equals("net.minecraft.item.ItemStack")) nmsItemClass=Class.forName("net.minecraft.item.ItemStack");
            hasTag=findZeroArgBoolean(nmsItemClass,"hasTagCompound","hasTag","func_77942_o");
            if(hasTag==null) throw new NoSuchMethodException("ItemStack NBT tag probe not found");
            ProtocolLibrary.getProtocolManager().addPacketListener(new PacketAdapter(plugin,ConnectionSide.CLIENT_SIDE,ListenerPriority.NORMAL,new Integer[]{107}){
                public void onPacketReceiving(PacketEvent e){
                    Player p=e.getPlayer(); if(p==null||p.isOp())return;
                    try {
                        StructureModifier<?> m=e.getPacket().getItemModifier();
                        Object nms=asNms.invoke(null,m.read(0));
                        if(nms!=null && Boolean.TRUE.equals(hasTag.invoke(nms))){e.setCancelled(true);p.sendMessage(ChatColor.GREEN+"[HorizonClear] 请不要使用携带非法 NBT 的编辑物品。");}
                    } catch (Throwable ignored) {}
                }
            });
            plugin.getLogger().info("[HorizonClear] 已启用 AntiInvEditor（ProtocolLib，Crucible NMS 适配）");
        } catch(Throwable t){plugin.getLogger().warning("[HorizonClear] AntiInvEditor 不可用，仅该模块失效: "+t);}
    }
}
