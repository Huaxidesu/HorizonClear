package dev.dsmnh.horizon.clear.item;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import org.bukkit.ChatColor;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Optional integration with the GTNH BogoSorter mod. Sorting packets modify raw container
 * slots without Bukkit click events, so the bin container is excluded from sorter groups while
 * all other vanilla chests retain the mod's normal generic sorting group.
 */
public final class BogoSortGuard {
    private final JavaPlugin plugin;
    private final Set<Object> protectedInventories = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>()));
    private final Set<String> protectedTitles = Collections.synchronizedSet(new HashSet<String>());
    private volatile boolean reportedDetectionFailure;
    private boolean installed;

    public BogoSortGuard(JavaPlugin plugin) {
        this.plugin=plugin;
        try {
            Class<?> api=Class.forName("com.cleanroommc.bogosorter.BogoSortAPI");
            Object instance=api.getField("INSTANCE").get(null);
            Class<?> containerClass=Class.forName("net.minecraft.inventory.ContainerChest");
            BiConsumer<Object,Object> rule=new BiConsumer<Object,Object>(){public void accept(Object container,Object builder){
                if(isProtected(container))return;
                try{builder.getClass().getMethod("addGenericSlotGroup").invoke(builder);}
                catch(Throwable t){plugin.getLogger().warning("[bins] BogoSorter普通箱子分组失败，回退默认行为: "+t);}
            }};
            Method add=api.getMethod("addCompat",Class.class,BiConsumer.class);
            add.invoke(instance,containerClass,rule);
            installed=true;
            plugin.getLogger().info("[bins] 已启用 BogoSorter 兼容保护：仅排除肥猫的大胃袋，普通箱子整理不变");
        } catch(ClassNotFoundException e) {
            plugin.getLogger().info("[bins] 未检测到 BogoSorter，跳过分选保护（不影响拿取）");
        } catch(Throwable t) {
            plugin.getLogger().warning("[bins] BogoSorter 兼容保护初始化失败: "+t);
        }
    }

    public boolean installed(){return installed;}

    /** Registers the underlying NMS inventory used by the Bukkit container before it is opened. */
    public void protect(Inventory inv) {
        if(!installed||inv==null)return;
        try {
            Object inner=null;
            for(Method m:inv.getClass().getMethods()){
                if(m.getParameterTypes().length!=0)continue;
                String n=m.getName();
                if(("getInventory".equals(n)||m.getReturnType().getName().endsWith(".IInventory"))&&m.getReturnType().getName().endsWith(".IInventory")){m.setAccessible(true);inner=m.invoke(inv);if(inner!=null)break;}
            }
            if(inner!=null)protectedInventories.add(inner);
            String t=inv.getTitle();
            if(t!=null)protectedTitles.add(ChatColor.stripColor(t).trim().toLowerCase(Locale.ROOT));
            if(inner==null)plugin.getLogger().warning("[bins] 未能取得自定义箱子底层库存，BogoSorter 将尝试标题识别");
        } catch(Throwable t){plugin.getLogger().warning("[bins] 标记大胃袋库存失败: "+t);}
    }

    private Object lowerInventory(Object container) {
        if(container==null)return null;
        try{Method m=container.getClass().getMethod("getLowerChestInventory");m.setAccessible(true);return m.invoke(container);}catch(Throwable ignored){}
        for(Class<?> c=container.getClass();c!=null&&c!=Object.class;c=c.getSuperclass()){
            for(Field f:c.getDeclaredFields()){
                if(Modifier.isStatic(f.getModifiers()))continue;
                if(f.getType().getName().endsWith(".IInventory")){try{f.setAccessible(true);Object v=f.get(container);if(v!=null)return v;}catch(Throwable ignored){}}
            }
        }
        return null;
    }

    private boolean isProtected(Object container) {
        Object lower=lowerInventory(container);
        if(lower==null)return false;
        if(protectedInventories.contains(lower))return true;
        try{
            Method name=lower.getClass().getMethod("getInventoryName");name.setAccessible(true);Object v=name.invoke(lower);
            if(v!=null&&protectedTitles.contains(ChatColor.stripColor(String.valueOf(v)).trim().toLowerCase(Locale.ROOT)))return true;
        }catch(Throwable ignored){}
        return false;
    }
}
