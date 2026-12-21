/*
 * Decompiled with CFR 0.152.
 */
package dev.dsmnh.horizon.clear;

import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ConnectionSide;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.events.PacketListener;
import com.comphenix.protocol.reflect.FieldAccessException;
import com.comphenix.protocol.reflect.StructureModifier;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import dev.dsmnh.horizon.clear.cleaner.MobClearConfig;
import dev.dsmnh.horizon.clear.cleaner.MobCleaner;
import dev.dsmnh.horizon.clear.cleaner.AutoNames;
import dev.dsmnh.horizon.clear.cleaner.MobNames;
import dev.dsmnh.horizon.clear.common.MonitorInfoBean;
import dev.dsmnh.horizon.clear.common.MonitorServiceImpl;
import dev.dsmnh.horizon.clear.listener.AntiCheatMod;
import dev.dsmnh.horizon.clear.listener.AntiChestBug;
import dev.dsmnh.horizon.clear.listener.AntiCrashChat;
import dev.dsmnh.horizon.clear.listener.AntiCrashSign;
import dev.dsmnh.horizon.clear.listener.AntiExplode;
import dev.dsmnh.horizon.clear.listener.AntiInfiniteRail;
import dev.dsmnh.horizon.clear.listener.AntiInvEditorGuard;
import dev.dsmnh.horizon.clear.listener.AntiMinecraft;
import dev.dsmnh.horizon.clear.listener.AntiMotdPing;
import dev.dsmnh.horizon.clear.listener.AntiNetherHopperCheat;
import dev.dsmnh.horizon.clear.listener.CheckRedstone;
import dev.dsmnh.horizon.clear.listener.MobFarmLimiter;
import dev.dsmnh.horizon.clear.listener.NaturalSpawnBlocker;
import dev.dsmnh.horizon.clear.listener.NoSpawnChunk;
import dev.dsmnh.horizon.clear.listener.SpawnBlockConfig;
import dev.dsmnh.horizon.clear.listener.SpawnRate;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public class HorizonClear
extends JavaPlugin
implements Listener {
    private ProtocolManager protocolManager;
    private static final String version = Bukkit.getServer().getClass().getPackage().getName().split("\\.")[3];
    private static int intversion = 0;
    private static Class<?> aNMSItemstack;
    private static Class<?> aCraftItemstack;
    public static List<String> NoClearItemWorld;
    public static Boolean ClearItem;
    public static int CleanItemTime;
    public static List<Integer> NoClearItemIDList;
    public static Boolean ClearItemFrame;
    public static Boolean Boat;
    public static Boolean ExpBall;
    public static Boolean FallingBlock;
    public static Boolean Painting;
    public static Boolean Minecart;
    public static Boolean Arrow;
    public static Boolean Snowball;
    public static Boolean ClearEntity;
    public static int ClearMobTime;
    public static Boolean ClearLimit;
    public static int ClearLimitNum;
    public static Boolean ClearAnimals;
    public static Boolean ClearMonster;
    public static Boolean ClearSquid;
    public static Boolean ClearVillager;
    public static Boolean CheckRedStone;
    public static int RedstoneLimit;
    public static int RedstoneTime;
    public static List<Integer> RedstoneClearType;
    public static Boolean RedStoneDrop;
    public static Boolean RedStoneMessage;
    /** ProjectRed 线缆高频检测开关。 */
    public static Boolean ProjectRedEnable;
    /** 单坐标在检测周期内容忍的线缆信号变化次数。 */
    public static int ProjectRedLimit;
    /** 单区块在检测周期内容忍的线缆信号变化次数，0 表示只按单坐标判定。 */
    public static int ProjectRedChunkLimit;
    /** 红石被没收后是否生成一次爆炸。 */
    public static Boolean RedStoneExplosion;
    /** 没收爆炸的威力，TNT 为 4.0。 */
    public static double RedStoneExplosionPower;
    /** 没收爆炸是否引燃周围方块。 */
    public static Boolean RedStoneExplosionFire;
    /** 没收爆炸是否破坏方块。 */
    public static Boolean RedStoneExplosionBreakBlocks;
    /** 单个检测周期内最多生成的爆炸次数，0 表示不限制。 */
    public static int RedStoneExplosionMaxPerRun;
    /** ProjectRed 逻辑门高频检测开关，默认关闭。 */
    public static Boolean GateEnable;
    /** 单坐标在检测周期内容忍的逻辑门信号变化次数。 */
    public static int GateLimit;
    /** 单区块在检测周期内容忍的逻辑门信号变化次数，0 表示只按单坐标判定。 */
    public static int GateChunkLimit;
    public static Boolean IsNoSpawnChunk;
    public static Boolean IsProtectFarm;
    public static Boolean IsAntiBot;
    public static Boolean IsAntiExplode;
    public static int MaxIPLoginNum;
    public static int IPLoginTime;
    public static List<String> IPWhiteList;
    public static Boolean IsAntiFarmMob;
    public static int FarmLimit;
    public static int FarmCleanTime;
    public static Boolean IsMobLimit;
    public static int AnimalNum;
    public static int MonsterNum;
    public static int SpawnerMobChunkNum;
    public static Boolean AntiDoorCheat;
    public static Boolean AntiBonemealCheat;
    public static List<Integer> BonemealBlackList;
    public static Boolean AntiNetherHopperCheat;
    public static Boolean AntiCheatMod;
    public static List<String> AntiCheatModCode;
    public static Boolean AntiMinecraft;
    public static Boolean AntiCountBug;
    public static Boolean SpawnRate;
    public static int ChunkRate;
    public static int SpawnerRate;
    public static int IronRate;
    public static int CommonRate;
    public static int PortalRate;
    public static Boolean AntiDropFromSpawner;
    public static Boolean AntiDropExpFromSpawner;
    public static Boolean ChatCommandRate;
    public static int ChatDelay;
    public static int CommandDelay;
    public static List<String> CommandWhiteList;
    public static Boolean AntiChestBug;
    public static Boolean FixPluginBug;
    public static Boolean AntiMotdPing;
    public static Boolean AntiPMM;
    public static Boolean AntiInvEditor;
    public static Boolean AntiBigShop;
    public static Boolean AntiRail;
    public static Boolean AntiCrashSign;
    public static Boolean AntCrashChat;
    public static String m_chatrate;
    public static String m_commandrate;
    public static String m_redstone;
    /** ProjectRed 线缆被没收时的公告文案。 */
    public static String m_redstone_pr;
    /** ProjectRed 逻辑门被没收时的公告文案。 */
    public static String m_redstone_gate;
    public static String m_antibot;
    public static String m_clean_item;
    public static String m_clean_item_pre;
    public static String m_clean_mob;
    public static String m_antichest;
    public static String m_spam;
    public static String m_anti_bigshop;
    public static String m_anti_crashsign;
    private MobCleaner mobCleaner;
    private NaturalSpawnBlocker naturalSpawnBlocker;
    private dev.dsmnh.horizon.clear.item.ItemRuntime itemRuntime;

    static {
        m_redstone = "";
        m_redstone_pr = "";
        m_redstone_gate = "";
        m_antibot = "";
        m_clean_item = "";
        m_clean_item_pre = "";
        m_clean_mob = "";
        m_antichest = "";
        m_spam = "";
        m_anti_bigshop = "";
        m_anti_crashsign = "";
    }

    public void onEnable() {
        this.LoadConfig();
        MobNames.load(this);
        AutoNames.load(this);
        this.mobCleaner = new MobCleaner(this);
        this.mobCleaner.reload();
        this.naturalSpawnBlocker = new NaturalSpawnBlocker(this);
        this.itemRuntime = new dev.dsmnh.horizon.clear.item.ItemRuntime(this);
        intversion = Integer.parseInt(Bukkit.getServer().getBukkitVersion().split("-")[0].replace(".", ""));
        if (Boolean.TRUE.equals(IsAntiExplode)) new AntiExplode(this);
        if (Boolean.TRUE.equals(CheckRedStone) || Boolean.TRUE.equals(ProjectRedEnable) || Boolean.TRUE.equals(GateEnable)) new CheckRedstone(this);
        if (Boolean.TRUE.equals(IsAntiFarmMob)) new MobFarmLimiter(this);
        if (Boolean.TRUE.equals(IsNoSpawnChunk)) new NoSpawnChunk(this);
        if (Boolean.TRUE.equals(AntiNetherHopperCheat)) new AntiNetherHopperCheat(this);
        if (Boolean.TRUE.equals(AntiCheatMod)) new AntiCheatMod(this);
        if (Boolean.TRUE.equals(AntiMinecraft)) new AntiMinecraft(this);
        if (Boolean.TRUE.equals(SpawnRate)) new SpawnRate(this);
        if (Boolean.TRUE.equals(AntiChestBug)) new AntiChestBug(this);
        if (Boolean.TRUE.equals(AntiMotdPing)) new AntiMotdPing(this);
        if (Boolean.TRUE.equals(AntiCrashSign)) new AntiCrashSign(this);
        if (Boolean.TRUE.equals(AntCrashChat)) new AntiCrashChat(this);
        if (Boolean.TRUE.equals(AntiRail)) new AntiInfiniteRail(this);
        if (Boolean.TRUE.equals(AntiInvEditor)) { try { new AntiInvEditorGuard(this); } catch (Throwable t) { this.getLogger().warning("[HorizonClear] AntiInvEditor 已禁用: " + t); } }
        this.getLogger().info("[HorizonClear] 核心已加载；环境 " + version + " / " + intversion);
    }

    public MobCleaner getMobCleaner() { return this.mobCleaner; }

    @Override
    public void onDisable() {
        if (this.itemRuntime != null) this.itemRuntime.shutdown();
        Bukkit.getScheduler().cancelTasks(this);
        this.getLogger().info("[HorizonClear] 已停用");
    }

    public void LoadConfig() {
        if (!this.getDataFolder().exists()) this.getDataFolder().mkdirs();
        PluginResources.ensure(this, "config.yml");
        FileConfiguration config = this.getConfig();
        ClearItem = config.getBoolean("ClearItem.Enable");
        NoClearItemWorld = config.getStringList("ClearItem.NoClearItemWorld");
        CleanItemTime = config.getInt("ClearItem.Delay");
        NoClearItemIDList = config.getIntegerList("ClearItem.NoClearItemIDList");
        ClearItemFrame = config.getBoolean("ClearItem.ItemFrame");
        Boat = config.getBoolean("ClearItem.Boat");
        ExpBall = config.getBoolean("ClearItem.ExpBall");
        FallingBlock = config.getBoolean("ClearItem.FallingBlock");
        Painting = config.getBoolean("ClearItem.Painting");
        Minecart = config.getBoolean("ClearItem.Minecart");
        Arrow = config.getBoolean("ClearItem.Arrow");
        Snowball = config.getBoolean("ClearItem.Snowball");
        ClearEntity = config.getBoolean("ClearEntity.Enable");
        ClearMobTime = config.getInt("ClearEntity.Delay");
        // 原版此处误将 OnlyClearWhenLimit 写入 ClearEntity，导致清理任务被开关值覆盖，
        // 且 ClearLimit 始终为 null。修正为写入独立的阈值开关字段。
        ClearLimit = config.getBoolean("ClearEntity.OnlyClearWhenLimit");
        ClearLimitNum = config.getInt("ClearEntity.Limit");
        ClearAnimals = config.getBoolean("ClearEntity.Animals");
        ClearMonster = config.getBoolean("ClearEntity.Monster");
        ClearSquid = config.getBoolean("ClearEntity.Squid");
        ClearVillager = config.getBoolean("ClearEntity.Villager");
        CheckRedStone = config.getBoolean("RedStone.Enable");
        RedstoneLimit = config.getInt("RedStone.Limit");
        RedstoneTime = config.getInt("RedStone.Time");
        RedstoneClearType = config.getIntegerList("RedStone.Clear");
        RedStoneDrop = config.getBoolean("RedStone.Drop");
        RedStoneMessage = config.getBoolean("RedStone.IsMessage");
        ProjectRedEnable = config.getBoolean("RedStone.ProjectRed.Enable", false);
        ProjectRedLimit = config.getInt("RedStone.ProjectRed.Limit", 240);
        ProjectRedChunkLimit = config.getInt("RedStone.ProjectRed.ChunkLimit", 0);
        RedStoneExplosion = config.getBoolean("RedStone.Explosion.Enable", false);
        RedStoneExplosionPower = config.getDouble("RedStone.Explosion.Power", 4.0);
        RedStoneExplosionFire = config.getBoolean("RedStone.Explosion.Fire", false);
        RedStoneExplosionBreakBlocks = config.getBoolean("RedStone.Explosion.BreakBlocks", true);
        RedStoneExplosionMaxPerRun = config.getInt("RedStone.Explosion.MaxPerRun", 3);
        GateEnable = config.getBoolean("RedStone.Gate.Enable", false);
        GateLimit = config.getInt("RedStone.Gate.Limit", 600);
        GateChunkLimit = config.getInt("RedStone.Gate.ChunkLimit", 1800);
        IsNoSpawnChunk = config.getBoolean("Chunk.NoSpawnChunk");
        IsProtectFarm = config.getBoolean("ProtectFarm.Enable");
        IsAntiExplode = config.getBoolean("AntiExplode.Enable");
        IsAntiBot = config.getBoolean("AntiBot.Enable");
        MaxIPLoginNum = config.getInt("AntiBot.Limit");
        IPLoginTime = config.getInt("AntiBot.Time");
        IPWhiteList = config.getStringList("AntiBot.WhiteList");
        IsAntiFarmMob = config.getBoolean("AntiFarmMob.Enable");
        FarmCleanTime = config.getInt("AntiFarmMob.Time");
        FarmLimit = config.getInt("AntiFarmMob.Limit");
        IsMobLimit = config.getBoolean("MobLimit.Enable");
        AnimalNum = config.getInt("MobLimit.Animal");
        MonsterNum = config.getInt("MobLimit.Monster");
        SpawnerMobChunkNum = config.getInt("MobLimit.SpawnerMobChunkNum");
        ChatCommandRate = config.getBoolean("ChatCommandRate.Enable");
        ChatDelay = config.getInt("ChatCommandRate.ChatDelay");
        CommandDelay = config.getInt("ChatCommandRate.CommandDelay");
        CommandWhiteList = config.getStringList("ChatCommandRate.CommandWhiteList");
        AntiDoorCheat = config.getBoolean("AntiDoorCheat.Enable");
        AntiBonemealCheat = config.getBoolean("AntiBonemealCheat.Enable");
        BonemealBlackList = config.getIntegerList("AntiBonemealCheat.BlackList");
        AntiNetherHopperCheat = config.getBoolean("AntiNetherHopperCheat.Enable");
        AntiCheatMod = config.getBoolean("AntiCheatMod.Enable");
        AntiCheatModCode = config.getStringList("AntiCheatMod.Code");
        AntiMinecraft = config.getBoolean("AntiMinecraft.Enable");
        AntiCountBug = config.getBoolean("AntiCountBug.Enable");
        SpawnRate = config.getBoolean("SpawnRate.Enable");
        ChunkRate = config.getInt("SpawnRate.ChunkRate");
        SpawnerRate = config.getInt("SpawnRate.SpawnerRate");
        IronRate = config.getInt("SpawnRate.IronRate");
        CommonRate = config.getInt("SpawnRate.CommonRate");
        PortalRate = config.getInt("SpawnRate.PortalRate");
        AntiDropFromSpawner = config.getBoolean("SpawnRate.AntiDropFromSpawner");
        AntiDropExpFromSpawner = config.getBoolean("SpawnRate.AntiDropExpFromSpawner");
        AntiChestBug = config.getBoolean("AntiChestBug.Enable");
        FixPluginBug = config.getBoolean("FixPluginBug.Enable");
        AntiMotdPing = config.getBoolean("AntiMotdPing.Enable");
        AntiPMM = config.getBoolean("AntiPMM.Enable");
        AntiBigShop = config.getBoolean("FixQuickShop.Enable");
        AntiCrashSign = config.getBoolean("AntiCrashSign.Enable");
        AntCrashChat = config.getBoolean("AntCrashChat.Enable");
        AntiRail = config.getBoolean("AntiRail.Enable");
        AntiInvEditor = config.getBoolean("AntiInvEditor.Enable");
        m_redstone = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("RedStone.Message"));
        m_redstone_pr = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("RedStone.ProjectRed.Message", config.getString("RedStone.Message")));
        m_redstone_gate = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("RedStone.Gate.Message", config.getString("RedStone.Message")));
        m_antibot = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("AntiBot.Message"));
        m_clean_item = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("ClearItem.Message"));
        m_clean_item_pre = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("ClearItem.PreMessage"));
        m_clean_mob = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("ClearEntity.Message"));
        m_commandrate = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("ChatCommandRate.CommandMessage"));
        m_chatrate = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("ChatCommandRate.ChatMessage"));
        m_antichest = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("AntiChestBug.Message"));
        m_spam = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("ChatCommandRate.Message"));
        m_anti_bigshop = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("FixQuickShop.Message"));
        m_anti_crashsign = ChatColor.translateAlternateColorCodes((char)'&', (String)config.getString("AntiCrashSign.Message"));
        MobClearConfig.load(this);
        SpawnBlockConfig.load(this);
        if (this.naturalSpawnBlocker != null) {
            this.naturalSpawnBlocker.clearCache();
        }
    }

    @EventHandler
    public void onBlockFromTo(BlockFromToEvent e) {
        if (e.getToBlock().getType().equals((Object)Material.SKULL)) {
            e.setCancelled(true);
        }
    }

    /**
     * 排查用：把服务端「认为的在线玩家」和 {@code bukkit.broadcast.user} 的订阅者都列出来。
     *
     * 1.7.10 的 {@code broadcastMessage(String)} 并不是遍历 getOnlinePlayers()，而是遍历
     * 权限订阅表（{@code CraftServer.broadcast} → {@code getPermissionSubscriptions}），
     * 所以两者的结果可能不一致：广播能送到控制台、插件桥接等非玩家发送者，返回值也就不等于玩家数。
     * 简报「发不出去」时先跑这个命令，就能分清是没人、还是玩家不在广播订阅表里。
     */
    private void dumpBroadcast(CommandSender sender) {
        List<Player> players = new ArrayList<Player>(Bukkit.getOnlinePlayers());
        sender.sendMessage("§b[HorizonClear] §7getOnlinePlayers: §f" + players.size());
        for (Player player : players) {
            sender.sendMessage("§7  - §f" + player.getName() + " §7@ " + player.getWorld().getName()
                    + "（isOnline=" + player.isOnline() + "）");
        }
        try {
            Set<Permissible> subs = Bukkit.getPluginManager()
                    .getPermissionSubscriptions("bukkit.broadcast.user");
            sender.sendMessage("§b[HorizonClear] §7bukkit.broadcast.user 订阅者: §f" + subs.size());
            for (Permissible permissible : subs) {
                sender.sendMessage("§7  - §f" + permissible.getClass().getName() + " §7: " + permissible);
            }
        } catch (Throwable t) {
            sender.sendMessage("§c[HorizonClear] 读取广播订阅表失败: " + t);
        }
    }

    public boolean onCommand(CommandSender sender, Command cmnd, String label, String[] args) {
        if (!(sender instanceof Player) || sender.isOp() || sender.hasPermission("horizonclear.admin")) {
            if (args.length >= 2 && "mobs".equalsIgnoreCase(args[0])) {
                if (this.mobCleaner == null) { sender.sendMessage(ChatColor.RED + "[HorizonClear] 生物清理模块未初始化"); return true; }
                String mode = args[1];
                if ("all".equalsIgnoreCase(mode)) this.mobCleaner.trigger(MobCleaner.Mode.ALL, null, sender);
                else if ("now".equalsIgnoreCase(mode)) this.mobCleaner.trigger(MobCleaner.Mode.NOW, null, sender);
                else if ("key".equalsIgnoreCase(mode) && args.length >= 3) this.mobCleaner.trigger(MobCleaner.Mode.KEY, args[2], sender);
                else { sender.sendMessage(ChatColor.AQUA + "[HorizonClear] /hclear mobs <now|all|key> [实体ID]"); return true; }
                return true;
            }
            if (this.itemRuntime != null && this.itemRuntime.handle(sender, args)) return true;
            if (args.length >= 1 && "reload".equalsIgnoreCase(args[0])) {
                this.LoadConfig(); this.mobCleaner.reload(); if (this.itemRuntime != null) this.itemRuntime.reload();
                sender.sendMessage(ChatColor.AQUA + "[HorizonClear] 核心配置已重载；旧模块配置以下次启动为准");
                return true;
            }
            sender.sendMessage(ChatColor.AQUA + "[HorizonClear] 命令：/hclear status | mobs <now|all|key> | items <preview|now> | bin <public|private> | dense <status|tp|purge> | gc | reload");
        } else {
            sender.sendMessage(ChatColor.RED + "[HorizonClear] 权限不足");
        }
        return true;
    }

    private boolean handleClear(CommandSender sender, String[] args) {
        if (this.mobCleaner == null) {
            sender.sendMessage(ChatColor.RED + "[HorizonClear] 生物清理模块未初始化");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(ChatColor.AQUA + "[HorizonClear] " + ChatColor.WHITE + "/neverlag clear <all|now|实体ID>");
            sender.sendMessage(ChatColor.GRAY + "  all    清理敌对、友好、中立全部生物");
            sender.sendMessage(ChatColor.GRAY + "  now    按 mobclear.yml 的类别立即清理一次并播报");
            sender.sendMessage(ChatColor.GRAY + "  实体ID 只清理该种生物，如 zombie、Thaumcraft.Wisp、僵尸");
            return true;
        }
        String arg = args[1];
        if ("all".equalsIgnoreCase(arg)) {
            this.mobCleaner.trigger(MobCleaner.Mode.ALL, null, sender);
        } else if ("now".equalsIgnoreCase(arg)) {
            this.mobCleaner.trigger(MobCleaner.Mode.NOW, null, sender);
        } else {
            this.mobCleaner.trigger(MobCleaner.Mode.KEY, arg, sender);
        }
        return true;
    }

    public List<String> onTabComplete(CommandSender sender, Command cmnd, String alias, String[] args) {
        if (sender instanceof Player && !sender.isOp()) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            return filterPrefix(Arrays.asList("clear", "reload", "gc", "show", "find"), args[0]);
        }
        if (args.length == 2 && ("clear".equalsIgnoreCase(args[0]) || "clean".equalsIgnoreCase(args[0]))) {
            List<String> options = new ArrayList<String>();
            options.add("all");
            options.add("now");
            String prefix = args[1].toLowerCase();
            for (String key : MobNames.keys()) {
                if (key.toLowerCase().startsWith(prefix)) {
                    options.add(key);
                    if (options.size() >= 60) {
                        break;
                    }
                }
            }
            return options;
        }
        return Collections.emptyList();
    }

    private static List<String> filterPrefix(List<String> options, String prefix) {
        List<String> out = new ArrayList<String>();
        String lower = prefix == null ? "" : prefix.toLowerCase();
        for (String option : options) {
            if (option.toLowerCase().startsWith(lower)) {
                out.add(option);
            }
        }
        return out;
    }

    public static Method getMethod(Class<?> cl, String method) {
        Method[] methodArray = cl.getMethods();
        int n = methodArray.length;
        int n2 = 0;
        while (n2 < n) {
            Method m = methodArray[n2];
            if (m.getName().equals(method)) {
                return m;
            }
            ++n2;
        }
        return null;
    }
}

