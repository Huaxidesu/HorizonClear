package dev.dsmnh.horizon.clear.item;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/** Persistent public bin and transient per-player staging bin. All calls on the server thread. */
public final class SalvageStore implements Listener {
    public enum Kind { PUBLIC, PRIVATE }
    public static final int PAGE_SIZE = 45;
    private final JavaPlugin plugin;
    private final File file;
    private final List<ItemStack> pub = new ArrayList<ItemStack>();
    private final Map<UUID, List<ItemStack>> priv = new HashMap<UUID, List<ItemStack>>();
    private int maxStacks;

    public SalvageStore(JavaPlugin plugin, int maxStacks) {
        this.plugin = plugin;
        this.maxStacks = Math.max(PAGE_SIZE, maxStacks);
        this.file = new File(plugin.getDataFolder(), "binstore.yml");
        load();
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public int publicStacks() { return pub.size(); }
    public int capacity() { return maxStacks; }
    public boolean isFull() { return pub.size() >= maxStacks; }

    private List<ItemStack> privateList(Player p) {
        List<ItemStack> l = priv.get(p.getUniqueId());
        if (l == null) { l = new ArrayList<ItemStack>(); priv.put(p.getUniqueId(), l); }
        return l;
    }

    /** Adds a whole stack when there is room. Returns true only when the whole stack was accepted. */
    public boolean addPublic(ItemStack stack, boolean saveNow) {
        if (stack == null || stack.getType() == Material.AIR || stack.getAmount() <= 0) return false;
        if (pub.size() >= maxStacks) return false;
        pub.add(stack.clone());
        if (saveNow) save();
        return true;
    }

    public boolean addPrivate(Player p, ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR || stack.getAmount() <= 0) return false;
        List<ItemStack> l = privateList(p);
        if (l.size() >= PAGE_SIZE) return false;
        l.add(stack.clone());
        return true;
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        List<ItemStack> copy = new ArrayList<ItemStack>();
        for (ItemStack s : pub) copy.add(s.clone());
        y.set("public", copy);
        try { y.save(file); }
        catch (IOException e) { plugin.getLogger().warning("[HorizonClear] 保存垃圾箱失败: " + e.getMessage()); }
    }

    private void load() {
        if (!file.isFile()) return;
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
            List<?> raw = y.getList("public");
            if (raw != null) for (Object o : raw) {
                if (o instanceof ItemStack) pub.add(((ItemStack)o).clone());
                else plugin.getLogger().warning("[HorizonClear] 忽略垃圾箱中无法识别的条目: " + o);
            }
            if (pub.size() > maxStacks) {
                File overflow = new File(file.getParentFile(), "binstore.overflow." + System.currentTimeMillis() + ".yml");
                try { Files.copy(file.toPath(), overflow.toPath(), StandardCopyOption.REPLACE_EXISTING); } catch (IOException copyError) { plugin.getLogger().severe("[HorizonClear] 无法备份超容量垃圾箱，保留原文件不截断: " + copyError.getMessage()); return; }
                plugin.getLogger().warning("[HorizonClear] 公共箱条目超过当前容量，完整原始数据已备份为 " + overflow.getName() + "，运行时仅加载容量内条目");
                while (pub.size() > maxStacks) pub.remove(pub.size() - 1);
            }
        } catch (Throwable t) {
            File bad = new File(file.getParentFile(), "binstore.corrupt." + System.currentTimeMillis() + ".yml");
            try { Files.move(file.toPath(), bad.toPath(), StandardCopyOption.REPLACE_EXISTING); } catch (IOException ignore) {}
            plugin.getLogger().severe("[HorizonClear] 垃圾箱数据损坏，已隔离到 " + bad.getName() + "，本次不加载旧物品");
        }
    }

    public void open(Player p, Kind kind, int page) {
        List<ItemStack> data = kind == Kind.PUBLIC ? pub : privateList(p);
        int pages = Math.max(1, (data.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page < 0) page = 0;
        if (page >= pages) page = pages - 1;
        BinHolder holder = new BinHolder(kind, page, pages, maxStacks);
        String title = kind == Kind.PUBLIC ? "公共垃圾箱" : "私人垃圾箱";
        Inventory inv = Bukkit.createInventory(holder, 54, title + " - 第" + (page + 1) + "/" + pages + "页");
        holder.inv = inv;
        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < data.size(); i++) inv.setItem(i, data.get(start + i).clone());
        if (page > 0) inv.setItem(45, button(Material.PAPER, "§9上一页"));
        if (page + 1 < pages) inv.setItem(53, button(Material.PAPER, "§9下一页"));
        inv.setItem(49, button(kind == Kind.PUBLIC ? Material.CHEST : Material.ENDER_CHEST, kind == Kind.PUBLIC ? "§e公共回收箱" : "§e暂存物品后关闭界面转入公共箱"));
        p.openInventory(inv);
    }

    /** Re-render after an in-GUI mutation without settling the transient private items. */
    private void reopen(Player p, BinHolder old, Kind kind, int page) { old.reopening=true; open(p, kind, page); }

    private static ItemStack button(Material m, String name) {
        ItemStack s = new ItemStack(m);
        ItemMeta meta = s.getItemMeta();
        meta.setDisplayName(name);
        s.setItemMeta(meta);
        return s;
    }

    private static final class BinHolder implements InventoryHolder {
        final Kind kind; final int page; final int pages; final int maxStacks; Inventory inv; boolean reopening;
        BinHolder(Kind k, int page, int pages, int max) { this.kind=k; this.page=page; this.pages=pages; this.maxStacks=max; }
        public Inventory getInventory() { return inv; }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof BinHolder)) return;
        BinHolder h = (BinHolder)e.getInventory().getHolder();
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player)) return;
        Player p = (Player)e.getWhoClicked();
        List<ItemStack> data = h.kind == Kind.PUBLIC ? pub : privateList(p);
        int raw = e.getRawSlot();
        if (e.getClickedInventory() == e.getInventory()) {
            if (raw == 45 && h.page > 0) { reopen(p, h, h.kind, h.page - 1); return; }
            if (raw == 53 && h.page + 1 < h.pages) { reopen(p, h, h.kind, h.page + 1); return; }
            if (raw < 0 || raw >= PAGE_SIZE) return;
            int idx = h.page * PAGE_SIZE + raw;
            if (idx >= data.size()) return;
            if (e.getCursor() != null && e.getCursor().getType() != Material.AIR) return;
            ItemStack stored = data.remove(idx);
            e.setCursor(stored.clone());
            if (h.kind == Kind.PUBLIC) save();
            reopen(p, h, h.kind, h.page);
            return;
        }
        if (h.kind != Kind.PRIVATE) return;
        ItemStack cur = e.getCursor();
        if (cur != null && cur.getType() != Material.AIR) {
            if (addPrivate(p, cur)) {
                e.setCursor(null);
                reopen(p, h, Kind.PRIVATE, h.page);
            }
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof BinHolder)) return;
        if (!(e.getPlayer() instanceof Player)) return;
        BinHolder h = (BinHolder)e.getInventory().getHolder();
        if (h.kind != Kind.PRIVATE || h.reopening) return;
        Player p = (Player)e.getPlayer();
        List<ItemStack> l = priv.remove(p.getUniqueId());
        if (l == null) return;
        int[] counts = settle(l);
        save();
        if (counts[0] + counts[1] > 0) p.sendMessage("§b[HorizonClear] §f私人暂存已结算：回收 §a" + counts[0] + " §f件，公共箱满销毁 §c" + counts[1] + " §f件");
    }

    private int[] settle(List<ItemStack> items) {
        int salvaged = 0, destroyed = 0;
        for (ItemStack stack : items) {
            if (stack == null || stack.getType() == Material.AIR) continue;
            if (addPublic(stack, false)) salvaged += stack.getAmount(); else destroyed += stack.getAmount();
        }
        return new int[]{salvaged, destroyed};
    }

    /** Completes all outstanding private sessions during an orderly plugin shutdown. */
    public int[] settleAll() {
        int salvaged = 0, destroyed = 0, sessions = 0;
        for (UUID id : new ArrayList<UUID>(priv.keySet())) {
            List<ItemStack> list = priv.remove(id); if (list == null) continue;
            int[] counts = settle(list); salvaged += counts[0]; destroyed += counts[1]; sessions++;
        }
        if (sessions > 0) { save(); plugin.getLogger().info("[bins] shutdown sessions=" + sessions + " salvaged=" + salvaged + " destroyed=" + destroyed); }
        return new int[]{salvaged, destroyed};
    }
}
