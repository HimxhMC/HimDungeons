package com.him.dungeons.gui.editor;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.util.ConfigUtil;
import com.him.dungeons.util.LanguageManager;
import com.him.dungeons.util.MessageUtil;
import com.him.dungeons.util.RoomUse;
import com.him.dungeons.util.YamlDoorUtil;
import com.him.dungeons.util.SelectionManager;
import com.him.dungeons.api.hook.DungeonHookRegistry;
import com.him.dungeons.api.hook.DungeonHookRegistry.HookType;
import com.him.dungeons.generator.CorridorBuilder;
import com.him.dungeons.generator.RoomConfig;
import com.him.dungeons.generator.RoomConfigReader;
import com.him.dungeons.gui.script.ScriptBookUtil;
import com.him.dungeons.gui.script.ScriptEditorListener;
import com.him.dungeons.platform.PlatformService;
import com.him.dungeons.platform.PlatformStore;
import com.him.dungeons.himdsl.ScriptLevelStore;
import com.him.dungeons.himdsl.runtime.SecurityLevel;

import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class EditorGuiManager implements Listener {

    // ==================== 页面 ID ====================
    private static final String P_MAIN = "main";
    private static final String P_ROOT = "root";
    private static final String P_DUNGEON_LIST = "dungeonList";
    private static final String P_DUNGEON_EDITOR = "dungeonEditor";
    private static final String P_CONFIG_CAT = "configCat";
    private static final String P_CONFIG_SECTION = "configSection";
    private static final String P_GAMERULES = "gamerules";
    private static final String P_ROOM_LIST = "roomList";
    private static final String P_ROOM_CONFIG = "roomConfig";
    private static final String P_DOOR_LIST = "doorList";
    private static final String P_SINGLE_DOOR = "singleDoor";
    private static final String P_CHEST_LIST = "chestList";
    private static final String P_SINGLE_CHEST = "singleChest";
    private static final String P_SPAWN = "spawn";
    private static final String P_CHECKPOINT = "checkpoint";
    private static final String P_CODE_FILES = "codeFiles";
    private static final String P_LIST_EDITOR = "listEditor";
    private static final String P_MAP_EDITOR = "mapEditor";
    private static final String P_HOOK_OVERVIEW = "hookOverview";
    private static final String P_HOOK_DETAIL   = "hookDetail";
    private static final String P_DECO_LIST = "decoList";
    private static final String P_ROOM_DECO = "roomDeco";
    private static final String P_DECO_DETAIL = "decoDetail";
    private static final String P_DECO_TAGS = "decoTags";
    private static final String P_DOOR_CONNECT = "doorConnect";
    private static final String P_CONNECT_DETAIL = "connectDetail";
    private static final String P_CONNECT_ENTRIES = "connectEntries";
    private static final String P_OBJECTIVE = "objective";
    private static final String P_MYTHIC = "mythic";
    private static final String P_PLATFORM = "platform";
    private static final String P_PLATFORM_PICK = "platformPick";
    private static final String P_PLATFORM_ZIPS = "platformZips";
    private static final String P_PLATFORM_REVIEW = "platformReview";
    private static final String P_PLATFORM_NBT = "platformNbt";
    private static final String P_PLATFORM_SCRIPTS = "platformScripts";
    private static final String P_PACKGEN = "packGen";

    private final HimDungeons plugin;
    private final Map<UUID, EditorSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, PendingInput> pendingInputs = new ConcurrentHashMap<>();
    private final Map<UUID, ChestAddSession> chestAddSessions = new ConcurrentHashMap<>();
    private final Map<UUID, PackDraft> packDrafts = new ConcurrentHashMap<>();

    private static class PackDraft {
        final String dungeon;
        String name;
        String file;
        String version;
        String description;

        PackDraft(String dungeon) {
            this.dungeon = dungeon;
            this.name = dungeon;
            this.file = dungeon + ".zip";
            this.version = "1.0.0";
            this.description = "";
        }
    }

    private static class ChestAddSession {
        final String dungeonName;
        final int x, y, z;
        String baseName;
        final List<Map<String, Object>> chests = new ArrayList<>();
        ChestAddSession(String dungeonName, int x, int y, int z) {
            this.dungeonName = dungeonName;
            this.x = x; this.y = y; this.z = z;
        }
    }

    public EditorGuiManager(HimDungeons plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private void handleResetToDefault(Player p, String dungeon) {
        beginInput(p,
                LanguageManager.get(p, "editor.msg.reset-confirm", "dungeon", dungeon),
                in -> {
                    if (!"confirm".equalsIgnoreCase(in)) {
                        MessageUtil.sendMessage(p, "editor.common.cancelled");
                        openDungeonEditor(p, dungeon);
                        return;
                    }
                    FileConfiguration def = plugin.buildDefaultInstanceConfig(dungeon);
                    boolean ok = ConfigUtil.saveDungeonConfig(dungeon, def);
                    session(p).working.remove(dungeon);
                    MessageUtil.sendMessage(p,
                            ok ? "editor.msg.reset-ok" : "editor.msg.reset-fail");
                    openDungeonEditor(p, dungeon);
                },
                () -> openDungeonEditor(p, dungeon));
    }

    // ==================== 聊天输入 ====================
    private static class PendingInput {
        final Consumer<String> apply;
        final Runnable cancel;
        PendingInput(Consumer<String> apply, Runnable cancel) {
            this.apply = apply;
            this.cancel = cancel;
        }
    }

    private void beginInput(Player p, String prompt, Consumer<String> apply, Runnable cancel) {
        p.closeInventory();
        p.sendMessage(LanguageManager.getPrefix() + prompt);
        p.sendMessage(LanguageManager.getPrefix()
                + LanguageManager.get(p, "editor.common.cancel-hint"));
        pendingInputs.put(p.getUniqueId(), new PendingInput(apply, cancel));
    }
    public EditorSession getSession(UUID uuid) {
        return sessions.get(uuid);
    }
    @EventHandler
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        UUID uuid = p.getUniqueId();
        String msg = e.getMessage().trim();

        // ============ 方块状态取点：聊天 cancel 取消 ============
        BlockStatePick pick = blockStatePicks.get(uuid);
        if (pick != null) {
            e.setCancelled(true);
            if (msg.equalsIgnoreCase("cancel") || msg.equalsIgnoreCase("取消")) {
                blockStatePicks.remove(uuid);
                MessageUtil.sendMessage(p, "editor.common.cancelled");
                Bukkit.getScheduler().runTask(plugin, () -> openDungeonEditor(p, pick.dungeon));
            }
            return;
        }

        // ============ 箱子多步输入 ============
        ChestAddSession cs = chestAddSessions.get(uuid);
        if (cs != null) {
            e.setCancelled(true);
            if (msg.equalsIgnoreCase("cancel")) {
                chestAddSessions.remove(uuid);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    MessageUtil.sendMessage(p, "editor.common.cancelled");
                    openDungeonEditor(p, cs.dungeonName);
                });
                return;
            }
            if (cs.baseName == null) {
                cs.baseName = msg;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    MessageUtil.sendMessage(p, "editor.msg.chest-path-set", "path", cs.baseName);
                    p.sendMessage(LanguageManager.getPrefix()
                            + LanguageManager.get(p, "editor.msg.chest-prob-hint"));
                });
                return;
            }
            if (msg.equalsIgnoreCase("done")) {
List<Map<?, ?>> existing = readChestMaps(cs.dungeonName, cs.baseName);
List<Map<?, ?>> chestList = new ArrayList<>(existing);
chestList.addAll(cs.chests);
writeChestMaps(cs.dungeonName, cs.baseName, chestList);
chestAddSessions.remove(uuid);
Bukkit.getScheduler().runTask(plugin, () -> {
    MessageUtil.sendMessage(p, "editor.msg.chest-saved",
            "path", roomFileSingle(cs.dungeonName, cs.baseName).getPath(),
            "count", cs.chests.size());
    openDungeonEditor(p, cs.dungeonName);
});
                return;
            }
            int prob;
            try { prob = Integer.parseInt(msg); } catch (Exception ex) {
                Bukkit.getScheduler().runTask(plugin,
                        () -> MessageUtil.sendError(p, "editor.msg.chest-invalid-prob"));
                return;
            }
            if (prob < 0 || prob > 100) {
                Bukkit.getScheduler().runTask(plugin,
                        () -> MessageUtil.sendError(p, "editor.msg.chest-prob-range"));
                return;
            }
            ItemStack hand = p.getInventory().getItemInMainHand();
            if (hand.getType() == Material.AIR) {
                Bukkit.getScheduler().runTask(plugin,
                        () -> MessageUtil.sendError(p, "editor.msg.chest-need-hand"));
                return;
            }
            if (prob == 0) {
                Bukkit.getScheduler().runTask(plugin,
                        () -> MessageUtil.sendMessage(p, "editor.msg.chest-prob-zero"));
                return;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("pos", Arrays.asList(cs.x, cs.y, cs.z));
            entry.put("loot", prob + " " + hand.getType().name() + " " + hand.getAmount());
            cs.chests.add(entry);
            Bukkit.getScheduler().runTask(plugin, () -> {
                MessageUtil.sendMessage(p, "editor.msg.chest-added", "count", cs.chests.size());
                MessageUtil.sendMessage(p, "editor.msg.chest-continue");
            });
            return;
        }

        // ============ 常规单步输入 ============
        PendingInput pi = pendingInputs.remove(uuid);
        if (pi == null) return;
        e.setCancelled(true);
        if (msg.equalsIgnoreCase("cancel")) {
            Bukkit.getScheduler().runTask(plugin, pi.cancel);
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> pi.apply.accept(msg));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        sessions.remove(e.getPlayer().getUniqueId());
        pendingInputs.remove(e.getPlayer().getUniqueId());
        chestAddSessions.remove(e.getPlayer().getUniqueId());
        packDrafts.remove(e.getPlayer().getUniqueId());
        blockStatePicks.remove(e.getPlayer().getUniqueId());
        plugin.getDebugVisualizer().clear(e.getPlayer());
    }

    // ==================== 会话 ====================
    private EditorSession session(Player p) {
        return sessions.computeIfAbsent(p.getUniqueId(), EditorSession::new);
    }

    private FileConfiguration workingConfig(EditorSession s, String dungeon) {
        String key = dungeon == null ? "root" : dungeon;
        return s.working.computeIfAbsent(key, k -> {
            FileConfiguration c = dungeon == null
                    ? ConfigUtil.getGlobalConfig()
                    : ConfigUtil.getDungeonConfig(dungeon);
            return c != null ? c : new YamlConfiguration();
        });
    }

    private void saveWorking(Player p, EditorSession s, String dungeon) {
        String key = dungeon == null ? "root" : dungeon;
        FileConfiguration c = s.working.get(key);
        if (c == null) return;
        boolean ok = dungeon == null
                ? ConfigUtil.saveGlobalConfig(c)
                : ConfigUtil.saveDungeonConfig(dungeon, c);
        MessageUtil.sendMessage(p, ok ? "editor.common.save-ok" : "editor.common.save-fail");
    }

    // ==================== 物品构建 ====================
    private ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack it = new ItemStack(mat);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null && !lore.isEmpty()) meta.setLore(lore);
            it.setItemMeta(meta);
        }
        return it;
    }

    private ItemStack cfgItem(Player player, Material mat, String nameKey,
                              String path, FileConfiguration cfg) {
        Object v = cfg.get(path);
        List<String> lore = new ArrayList<>();
        lore.add(LanguageManager.get(player, "editor.common.current",
                "value", v == null ? "null" : v));
        lore.add(LanguageManager.get(player, "editor.common.path", "path", path));
        lore.add(LanguageManager.get(player, "editor.common.click-edit"));
        return item(mat, LanguageManager.get(player, nameKey), lore);
    }

    // ==================== P1 主页面 ====================
    public void openMain(Player p) {
        String title = LanguageManager.get(p, "editor.title.main");
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_MAIN, null, null, 0), 27, title);
        inv.setItem(10, item(Material.REPEATER,
                LanguageManager.get(p, "editor.main.hook"),
                List.of(
                        LanguageManager.get(p, "editor.main.hook-lore1"),
                        LanguageManager.get(p, "editor.main.hook-lore2",
                                "count", plugin.getHookRegistry().countAll()))));
        inv.setItem(9, item(Material.BOOK,
                LanguageManager.get(p, "editor.main.root"),
                List.of(LanguageManager.get(p, "editor.main.root-lore"))));
        inv.setItem(11, item(Material.CHEST,
                LanguageManager.get(p, "editor.main.dungeon"),
                List.of(LanguageManager.get(p, "editor.main.dungeon-lore"))));
        inv.setItem(12, item(Material.GLOBE_BANNER_PATTERN,
                LanguageManager.get(p, "editor.main.platform"),
                List.of(LanguageManager.get(p, "editor.main.platform-lore"))));
        inv.setItem(13, item(Material.REDSTONE,
                LanguageManager.get(p, "editor.main.reload"),
                List.of(LanguageManager.get(p, "editor.main.reload-lore"))));
        inv.setItem(15, item(Material.COMPASS,
                LanguageManager.get(p, "editor.main.join"), null));
        p.openInventory(inv);
    }

    // ==================== P2 根配置 ====================
    public void openRoot(Player p) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, null);
        String title = LanguageManager.get(p, "editor.title.root");
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_ROOT, null, null, 0), 36, title);

        inv.setItem(0, cfgItem(p, Material.BOOK, "editor.root.lang", "lang", c));
        inv.setItem(1, cfgItem(p, Material.NAME_TAG, "editor.root.msg-prefix", "msgPrefix", c));
        inv.setItem(2, cfgItem(p, Material.REPEATER, "editor.root.scan", "scanAndRegisterNewRooms", c));
        inv.setItem(9, cfgItem(p, Material.CLOCK, "editor.root.cooldown", "generateCooldown", c));
        Object fmt = c.get("schematic.saveFormat", "sponge_v3");
        inv.setItem(10, item(Material.PAPER,
                LanguageManager.get(p, "editor.root.save-format"),
                List.of(
                        LanguageManager.get(p, "editor.root.save-format-lore1", "format", fmt),
                        LanguageManager.get(p, "editor.root.save-format-lore2"))));
inv.setItem(11, item(Material.END_PORTAL_FRAME,
        LanguageManager.get(p, "editor.root.world-pool.name"),
        List.of(LanguageManager.get(p, "editor.root.world-pool.value",
                "value", c.getInt("worldPool.size", 2)))));

boolean fastPaste = c.getBoolean("fastPaste.enabled", false);
inv.setItem(12, item(
        fastPaste ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE,
        LanguageManager.get(p, "editor.root.fast-paste.name"),
        List.of(
                LanguageManager.get(p, "editor.root.fast-paste.enabled",
                        "value", (fastPaste ? "§a" : "§c") + fastPaste),
                LanguageManager.get(p, "editor.root.fast-paste.path",
                        "path", "fastPaste.enabled"),
                LanguageManager.get(p, "editor.root.fast-paste.click-toggle"))));

String detected = c.getString("fastPaste.detectedPackage", "");
inv.setItem(13, item(Material.COMPASS,
        LanguageManager.get(p, "editor.root.detected-package.name"),
        List.of(
                LanguageManager.get(p, "editor.root.detected-package.value",
                        "value", detected.isEmpty()
                                ? LanguageManager.get(p, "editor.root.detected-package.not-detected")
                                : detected),
                LanguageManager.get(p, "editor.root.detected-package.path",
                        "path", "fastPaste.detectedPackage"),
                LanguageManager.get(p, "editor.root.detected-package.readonly"))));

        inv.setItem(18, item(Material.LIME_DYE,
                LanguageManager.get(p, "objective.save"), null));
        inv.setItem(25, item(Material.COMPASS,
                LanguageManager.get(p, "editor.main.join"), null));
        inv.setItem(26, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-main"), null));
        p.openInventory(inv);
    }

    // ==================== P3 实例选择 ====================
    public void openDungeonList(Player p, int page) {
        List<String> names = listDungeonNames();
        String title = LanguageManager.get(p, "editor.title.dungeon-list");
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_DUNGEON_LIST, null, null, page),
                54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < names.size(); i++) {
            String name = names.get(start + i);
            inv.setItem(9 + i, item(Material.CHEST,
                    LanguageManager.get(p, "editor.dungeon-list.entry", "name", name),
                    List.of(LanguageManager.get(p, "editor.dungeon-list.entry-lore"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(52, item(Material.COMPASS,
                LanguageManager.get(p, "editor.main.join"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-main"), null));
        p.openInventory(inv);
    }

    private List<String> listDungeonNames() {
        List<String> out = new ArrayList<>();
        File[] dirs = plugin.getDataFolder().listFiles(File::isDirectory);
        if (dirs == null) return out;
        for (File d : dirs) if (HimDungeons.isDungeonDir(d)) out.add(d.getName());
        out.sort(String::compareTo);
        return out;
    }

    // ==================== P4 实例修改选择 ====================
    public void openDungeonEditor(Player p, String dungeon) {
        EditorSession s = session(p);
        // ★ 自动锁定锚点
        SelectionManager.Selection sel = SelectionManager.getSelection(p.getUniqueId());
        if (sel != null) {
            s.anchorX = sel.minX;
            s.anchorY = sel.minY;
            s.anchorZ = sel.minZ;
        }
        String title = LanguageManager.get(p, "editor.title.dungeon-editor");
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_DUNGEON_EDITOR, dungeon, null, 0),
                54, title);
        inv.setItem(9,  item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-room"), null));
        inv.setItem(10, item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-door"), null));
        inv.setItem(11, item(Material.LIME_DYE, "§a添加动态装饰", null));
        inv.setItem(12, item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-chest"), null));
        inv.setItem(13, item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-spawn"), null));
        inv.setItem(14, item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-checkpoint"), null));
        
        // ---- 移除类 ----
        inv.setItem(18, item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-room"), null));
        inv.setItem(19, item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-door"), null));
        inv.setItem(20, item(Material.RED_DYE, "§c移除动态装饰", null));
        inv.setItem(21, item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-chest"), null));
        inv.setItem(22, item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-spawn"), null));
        inv.setItem(23, item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-checkpoint"), null));
        inv.setItem(27, item(Material.BOOK, LanguageManager.get(p, "editor.dungeon-editor.config"), null));
        inv.setItem(28, item(Material.REPEATER,
                LanguageManager.get(p, "editor.dungeon-editor.refresh"),
                List.of(LanguageManager.get(p, "editor.dungeon-editor.refresh-lore"))));
        inv.setItem(29, item(Material.PAPER, LanguageManager.get(p, "editor.dungeon-editor.room-config"), null));
        inv.setItem(30, item(Material.BARRIER, LanguageManager.get(p, "editor.dungeon-editor.reset"), null));
        inv.setItem(31, item(Material.COMPARATOR, LanguageManager.get(p, "editor.dungeon-editor.scan"), null));
        inv.setItem(32, item(Material.WRITABLE_BOOK, LanguageManager.get(p, "editor.dungeon-editor.codefiles"), null));
        inv.setItem(33, item(Material.BOOK, LanguageManager.get(p, "editor.dungeon-editor.script-editor"),
                List.of(LanguageManager.get(p, "editor.dungeon-editor.script-editor-lore"))));
        inv.setItem(34, item(Material.TARGET, LanguageManager.get(p, "objective.btn"),
                List.of(LanguageManager.get(p, "objective.btn-lore"))));
        inv.setItem(35, item(Material.OAK_SIGN,
                LanguageManager.get(p, "objective.join-lore"),
                List.of(LanguageManager.get(p, "objective.join-lore-lore"))));
        inv.setItem(36, item(Material.LIME_STAINED_GLASS,
                LanguageManager.get(p, "editor2.dungeon-editor.height"),
                List.of(LanguageManager.get(p, "editor2.dungeon-editor.height-lore"))));
        inv.setItem(37, item(Material.SKELETON_SKULL,
                LanguageManager.get(p, "editor3.dungeon-editor.mythic"),
                List.of(LanguageManager.get(p, "editor3.dungeon-editor.mythic-lore"))));
        boolean sfOn = com.him.dungeons.util.ConfigUtil.isSlimefunEnabled(workingConfig(session(p), dungeon));
        inv.setItem(38, item(sfOn ? Material.SLIME_BALL : Material.GRAY_DYE,
                LanguageManager.get(p, "editor4.dungeon-editor.slimefun"),
                List.of(LanguageManager.get(p, sfOn ? "editor4.slimefun.on" : "editor4.slimefun.off"))));
        inv.setItem(39, item(Material.NAME_TAG,
                LanguageManager.get(p, "editor.dungeon-editor.packgen"),
                List.of(LanguageManager.get(p, "editor.dungeon-editor.packgen-lore"))));
        
        inv.setItem(49, item(Material.REDSTONE_TORCH, LanguageManager.get(p, "editor.dungeon-editor.test"), null));
        boolean hasTest = hasTestWorld(dungeon);
        inv.setItem(50, item(hasTest ? Material.TNT : Material.GRAY_DYE,
                LanguageManager.get(p, hasTest
                        ? "editor.dungeon-editor.delete-test"
                        : "editor.dungeon-editor.delete-test-none"), null));
        inv.setItem(51, item(Material.EMERALD, LanguageManager.get(p, "editor.dungeon-editor.join"), null));
        inv.setItem(52, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-list"), null));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-main"), null));
        p.openInventory(inv);
    }

    // ==================== P 目标设置 / Objective ====================
    private ItemStack toggleItem(boolean on, Material onMat, Material offMat,
                                 String name, List<String> lore) {
        return item(on ? onMat : offMat, name, lore);
    }

    public void openObjective(Player p, String dungeon) {
        EditorSession s = session(p);
        FileConfiguration cfg = workingConfig(s, dungeon);
        String title = LanguageManager.get(p, "objective.title");
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_OBJECTIVE, dungeon, null, 0), 54, title);

        boolean requireBoss = com.him.dungeons.util.ObjectiveConfig.isRequireBoss(cfg);
        boolean requireAfter = com.him.dungeons.util.ObjectiveConfig.isRequireAfterBoss(cfg);
        boolean requireRoom = com.him.dungeons.util.ObjectiveConfig.isRequireRoom(cfg);
        boolean requireType = com.him.dungeons.util.ObjectiveConfig.isRequireRoomType(cfg);
        boolean or = com.him.dungeons.util.ObjectiveConfig.logic(cfg)
                == com.him.dungeons.util.ObjectiveConfig.Logic.OR;
        boolean orderSequential = com.him.dungeons.util.ObjectiveConfig.order(cfg)
                == com.him.dungeons.util.ObjectiveConfig.Order.SEQUENTIAL;
        boolean showNext = com.him.dungeons.util.ObjectiveConfig.isShowNext(cfg);

        inv.setItem(10, toggleItem(requireBoss, Material.NETHER_STAR, Material.GRAY_DYE,
                LanguageManager.get(p, "objective.require-boss"),
                List.of(LanguageManager.get(p, requireBoss
                        ? "objective.on" : "objective.off"),
                        LanguageManager.get(p, "objective.require-boss-lore"))));
        inv.setItem(11, toggleItem(requireAfter, Material.NETHER_STAR, Material.GRAY_DYE,
                LanguageManager.get(p, "objective.require-after"),
                List.of(LanguageManager.get(p, requireAfter
                        ? "objective.on" : "objective.off"))));
        inv.setItem(12, item(Material.COMPARATOR,
                LanguageManager.get(p, "objective.logic"),
                List.of(LanguageManager.get(p, or
                        ? "objective.logic-or" : "objective.logic-and"))));
        inv.setItem(13, toggleItem(requireRoom, Material.LEVER, Material.GRAY_DYE,
                LanguageManager.get(p, "objective.require-room"),
                List.of(LanguageManager.get(p, requireRoom
                        ? "objective.on" : "objective.off"))));
        inv.setItem(14, item(Material.NAME_TAG,
                LanguageManager.get(p, "objective.rooms"),
                List.of(LanguageManager.get(p, "objective.value",
                                "value", String.join(", ",
                                        com.him.dungeons.util.ObjectiveConfig.rooms(cfg))),
                        LanguageManager.get(p, "objective.click-input"))));
        inv.setItem(15, toggleItem(requireType, Material.LEVER, Material.GRAY_DYE,
                LanguageManager.get(p, "objective.require-type"),
                List.of(LanguageManager.get(p, requireType
                        ? "objective.on" : "objective.off"))));
        inv.setItem(16, item(Material.NAME_TAG,
                LanguageManager.get(p, "objective.room-types"),
                List.of(LanguageManager.get(p, "objective.value",
                                "value", String.join(", ",
                                        com.him.dungeons.util.ObjectiveConfig.roomTypes(cfg))),
                        LanguageManager.get(p, "objective.click-input"))));

        inv.setItem(19, item(Material.IRON_PICKAXE,
                LanguageManager.get(p, "objective.add-break"), null));
        inv.setItem(20, item(Material.DIRT,
                LanguageManager.get(p, "objective.add-place"), null));
        inv.setItem(21, item(Material.ITEM_FRAME,
                LanguageManager.get(p, "objective.add-interact"), null));
        inv.setItem(22, item(Material.ZOMBIE_HEAD,
                LanguageManager.get(p, "objective.add-entity"), null));
        inv.setItem(23, item(Material.RED_BED,
                LanguageManager.get(p, "objective.add-return"), null));
        inv.setItem(24, item(Material.CHEST,
                LanguageManager.get(p, "objective.add-inventory"), null));
        inv.setItem(25, item(Material.COMMAND_BLOCK,
                LanguageManager.get(p, "objective.add-blockstate"), null));
        inv.setItem(17, item(Material.HOPPER,
                LanguageManager.get(p, "objective.order"),
                List.of(LanguageManager.get(p, orderSequential
                        ? "objective.order-seq" : "objective.order-any"))));
        inv.setItem(18, toggleItem(showNext, Material.NETHER_STAR, Material.GRAY_DYE,
                LanguageManager.get(p, "objective.show-next"),
                List.of(LanguageManager.get(p, showNext
                        ? "objective.on" : "objective.off"))));

        List<com.him.dungeons.util.ObjectiveConfig.Condition> conds =
                com.him.dungeons.util.ObjectiveConfig.conditions(cfg);
        List<String> lore = new ArrayList<>();
        lore.add(LanguageManager.get(p, "objective.count",
                "count", conds.size()));
        for (int i = 0; i < conds.size(); i++) {
            lore.add(LanguageManager.get(p, "objective.cond",
                    "index", i + 1,
                    "type", conds.get(i).type.name(),
                    "detail", describe(conds.get(i))));
        }
        lore.add(LanguageManager.get(p, "objective.click-remove"));
        inv.setItem(28, item(Material.BARRIER,
                LanguageManager.get(p, "objective.remove"), lore));

        inv.setItem(45, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-edit"), null));
        inv.setItem(53, item(Material.LIME_DYE,
                LanguageManager.get(p, "objective.save"), null));
        p.openInventory(inv);
    }

    private void clickObjective(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        String d = h.dungeonName;
        EditorSession s = session(p);
        FileConfiguration cfg = workingConfig(s, d);
        switch (slot) {
            case 10 -> {
                com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg)
                        .set("requireBoss", !com.him.dungeons.util.ObjectiveConfig.isRequireBoss(cfg));
                saveWorking(p, s, d);
                openObjective(p, d);
            }
            case 11 -> {
                com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg)
                        .set("requireAfterBoss", !com.him.dungeons.util.ObjectiveConfig.isRequireAfterBoss(cfg));
                saveWorking(p, s, d);
                openObjective(p, d);
            }
            case 12 -> {
                boolean or = com.him.dungeons.util.ObjectiveConfig.logic(cfg)
                        == com.him.dungeons.util.ObjectiveConfig.Logic.OR;
                com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg)
                        .set("logic", or ? "AND" : "OR");
                saveWorking(p, s, d);
                openObjective(p, d);
            }
            case 13 -> {
                com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg)
                        .set("requireRoom", !com.him.dungeons.util.ObjectiveConfig.isRequireRoom(cfg));
                saveWorking(p, s, d);
                openObjective(p, d);
            }
            case 14 -> beginInput(p,
                    LanguageManager.get(p, "objective.input-rooms"),
                    in -> {
                        List<String> list = splitList(in);
                        com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg).set("rooms", list);
                        saveWorking(p, s, d);
                        openObjective(p, d);
                    },
                    () -> openObjective(p, d));
            case 15 -> {
                com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg)
                        .set("requireRoomType", !com.him.dungeons.util.ObjectiveConfig.isRequireRoomType(cfg));
                saveWorking(p, s, d);
                openObjective(p, d);
            }
            case 16 -> beginInput(p,
                    LanguageManager.get(p, "objective.input-types"),
                    in -> {
                        List<String> list = splitList(in);
                        com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg).set("roomTypes", list);
                        saveWorking(p, s, d);
                        openObjective(p, d);
                    },
                    () -> openObjective(p, d));
            case 19 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.BREAK, cfg, s);
            case 20 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.PLACE, cfg, s);
            case 21 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.INTERACT, cfg, s);
            case 22 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.ENTITY, cfg, s);
            case 23 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.RETURN_SPAWN, cfg, s);
            case 24 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.INVENTORY, cfg, s);
            case 25 -> beginBlockStateInput(p, d, cfg, s);
            case 17 -> {
                boolean seq = com.him.dungeons.util.ObjectiveConfig.order(cfg)
                        == com.him.dungeons.util.ObjectiveConfig.Order.SEQUENTIAL;
                com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg)
                        .set("order", seq ? "ANY" : "SEQUENTIAL");
                saveWorking(p, s, d);
                openObjective(p, d);
            }
            case 18 -> {
                com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg)
                        .set("showNext", !com.him.dungeons.util.ObjectiveConfig.isShowNext(cfg));
                saveWorking(p, s, d);
                openObjective(p, d);
            }
            case 28 -> beginInput(p,
                    LanguageManager.get(p, "objective.input-remove"),
                    in -> {
                        int idx;
                        try { idx = Integer.parseInt(in.trim()) - 1; }
                        catch (Exception ex) { idx = -1; }
                        List<com.him.dungeons.util.ObjectiveConfig.Condition> list =
                                new ArrayList<>(com.him.dungeons.util.ObjectiveConfig.conditions(cfg));
                        if (idx < 0 || idx >= list.size()) {
                            MessageUtil.sendError(p, "objective.remove-fail");
                        } else {
                            list.remove(idx);
                            com.him.dungeons.util.ObjectiveConfig.setConditions(cfg, list);
                            saveWorking(p, s, d);
                            MessageUtil.sendMessage(p, "objective.removed", "index", idx + 1);
                        }
                        openObjective(p, d);
                    },
                    () -> openObjective(p, d));
            case 45 -> openDungeonEditor(p, d);
            case 53 -> {
                saveWorking(p, s, d);
                openDungeonEditor(p, d);
            }
            default -> { }
        }
    }

    /** 方块状态条件：两次准星左键（源状态 → 目标状态），完整 BlockData */
    private void beginBlockStateInput(Player p, String dungeon, FileConfiguration cfg, EditorSession s) {
        blockStatePicks.put(p.getUniqueId(), new BlockStatePick(dungeon));
        p.closeInventory();
        MessageUtil.sendMessage(p, "objective.look-from");
        MessageUtil.sendMessage(p, LanguageManager.get(p, "editor.common.cancel-hint"));
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onBlockStatePick(org.bukkit.event.player.PlayerInteractEvent e) {
        if (e.getAction() != org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        BlockStatePick pick = blockStatePicks.get(p.getUniqueId());
        if (pick == null) return;
        org.bukkit.block.Block b = e.getClickedBlock();
        if (b == null) return;
        e.setCancelled(true);

        String state = b.getBlockData().getAsString();
        if (pick.from == null) {
            pick.from = state;
            MessageUtil.sendMessage(p, "objective.look-to", "from", b.getType().name());
            return;
        }

        blockStatePicks.remove(p.getUniqueId());
        EditorSession s = session(p);
        FileConfiguration cfg = workingConfig(s, pick.dungeon);
        final String fromState = pick.from;
        final String toState = state;
        final org.bukkit.Material mat = b.getType();
        beginInput(p,
                LanguageManager.get(p, "objective.input-count"),
                in -> {
                    int mn = 1, mx = 1;
                    String[] parts = in.trim().split("[\\s,，]+");
                    try {
                        if (parts.length >= 2) {
                            mn = Math.max(1, Integer.parseInt(parts[0]));
                            mx = Math.max(mn, Integer.parseInt(parts[1]));
                        } else if (parts.length == 1) {
                            mn = mx = Math.max(1, Integer.parseInt(parts[0]));
                        }
                    } catch (Exception ignored) {
                    }
                    List<com.him.dungeons.util.ObjectiveConfig.Condition> list =
                            new ArrayList<>(com.him.dungeons.util.ObjectiveConfig.conditions(cfg));
                    list.add(new com.him.dungeons.util.ObjectiveConfig.Condition(
                            com.him.dungeons.util.ObjectiveConfig.Type.BLOCK_STATE,
                            mat, null, null, null, mat, fromState, toState, mn, mn, mx));
                    com.him.dungeons.util.ObjectiveConfig.setConditions(cfg, list);
                    saveWorking(p, s, pick.dungeon);
                    MessageUtil.sendMessage(p, "objective.added",
                            "index", list.size(), "type", "BLOCK_STATE");
                    openDungeonEditor(p, pick.dungeon);
                },
                () -> openDungeonEditor(p, pick.dungeon));
    }

    private static class BlockStatePick {
        final String dungeon;
        String from;
        BlockStatePick(String dungeon) { this.dungeon = dungeon; }
    }

    private final Map<UUID, BlockStatePick> blockStatePicks = new ConcurrentHashMap<>();

    private String describe(com.him.dungeons.util.ObjectiveConfig.Condition c) {
        switch (c.type) {
            case BREAK:
            case PLACE:
                return c.material == null ? "" : c.material.name();
            case INTERACT:
                org.bukkit.inventory.ItemStack it = com.him.dungeons.util.ObjectiveConfig.itemOf(c);
                return it == null ? "" : it.getType().name();
            case ENTITY:
                return c.entityType == null ? "" : c.entityType;
            case BLOCK_STATE:
                return (c.material == null ? "" : c.material.name()) + " -> "
                        + (c.toMaterial == null ? "" : c.toMaterial.name());
            case RETURN_SPAWN:
                return LanguageManager.get("objective.spawn-radius");
            default:
                return "";
        }
    }

    private List<String> splitList(String in) {
        List<String> out = new ArrayList<>();
        if (in == null) return out;
        for (String s : in.split("[,，;；]")) {
            String t = s.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private void addCondition(Player p, String dungeon, com.him.dungeons.util.ObjectiveConfig.Type type,
                              FileConfiguration cfg, EditorSession s) {
        com.him.dungeons.util.ObjectiveConfig.Condition c;
        if (type == com.him.dungeons.util.ObjectiveConfig.Type.RETURN_SPAWN) {
            // 回到出生点：不需要手持物品
            c = new com.him.dungeons.util.ObjectiveConfig.Condition(type, null, null, null, null);
        } else if (type == com.him.dungeons.util.ObjectiveConfig.Type.ENTITY) {
            org.bukkit.entity.Entity target = p.getTargetEntity(20);
            if (target == null) {
                MessageUtil.sendError(p, "objective.no-entity");
                openObjective(p, dungeon);
                return;
            }
            c = new com.him.dungeons.util.ObjectiveConfig.Condition(
                    type, null, null, target.getType().name(), target.getCustomName());
        } else {
            org.bukkit.inventory.ItemStack hand = p.getInventory().getItemInMainHand();
            if (hand == null || hand.getType().isAir()) {
                MessageUtil.sendError(p, "objective.no-hand");
                openObjective(p, dungeon);
                return;
            }
            if (type == com.him.dungeons.util.ObjectiveConfig.Type.INTERACT) {
                // 完整序列化，保留 Slimefun 等插件写入的全部 meta
                c = new com.him.dungeons.util.ObjectiveConfig.Condition(
                        type, hand.getType(), hand.serialize(), null, null);
            } else {
                c = new com.him.dungeons.util.ObjectiveConfig.Condition(
                        type, hand.getType(), null, null, null);
            }
        }
        List<com.him.dungeons.util.ObjectiveConfig.Condition> list =
                new ArrayList<>(com.him.dungeons.util.ObjectiveConfig.conditions(cfg));
        list.add(c);
        com.him.dungeons.util.ObjectiveConfig.setConditions(cfg, list);
        saveWorking(p, s, dungeon);
        MessageUtil.sendMessage(p, "objective.added",
                "index", list.size(), "type", type.name());
        openObjective(p, dungeon);
    }

    private boolean hasTestWorld(String dungeon) {
        String prefix = "dungeon_" + dungeon + "_test_";
        for (World w : Bukkit.getWorlds()) if (w.getName().startsWith(prefix)) return true;
        File[] dirs = Bukkit.getWorldContainer().listFiles(File::isDirectory);
        if (dirs != null) for (File d : dirs) if (d.getName().startsWith(prefix)) return true;
        return false;
    }

    // ==================== P5 配置分类 ====================
    public void openConfigCat(Player p, String dungeon) {
        String title = LanguageManager.get(p, "editor.title.config-cat");
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_CONFIG_CAT, dungeon, null, 0),
                27, title);
        inv.setItem(10, item(Material.BOOK, LanguageManager.get(p, "editor.config-cat.root"), null));
        inv.setItem(11, item(Material.COMPARATOR, LanguageManager.get(p, "editor.config-cat.gen"), null));
        inv.setItem(12, item(Material.GRASS_BLOCK, LanguageManager.get(p, "editor.config-cat.world"), null));
        inv.setItem(13, item(Material.PLAYER_HEAD, LanguageManager.get(p, "editor.config-cat.player"), null));
        inv.setItem(14, item(Material.SKELETON_SKULL, LanguageManager.get(p, "editor.config-cat.boss"), null));
        inv.setItem(15, item(Material.GOLD_INGOT, LanguageManager.get(p, "editor.config-cat.economy"), null));
        inv.setItem(16, item(Material.SLIME_BALL, LanguageManager.get(p, "editor.config-cat.soft"), null));
        inv.setItem(26, item(Material.ARROW, LanguageManager.get(p, "editor.config-cat.back"), null));
        p.openInventory(inv);
    }

    // ==================== P5a–P5g 配置子页面 ====================
    /** Field 的 name 从硬编码中文改为语言 key（f.name 即 key） */
    record Field(Material mat, String name, String path) {}

    private Map<String, List<Field>> sectionFields() {
        Map<String, List<Field>> m = new LinkedHashMap<>();
        m.put("root", List.of(
                new Field(Material.LEVER, "editor.field.enable", "dungeonInstance.enable"),
                new Field(Material.NAME_TAG, "editor.field.display-name", "dungeonInstance.displayName"),
                new Field(Material.PAPER, "editor.field.file-name", "dungeonInstance.fileName"),
                new Field(Material.BOOK, "editor.field.msg-prefix", "dungeonInstance.msgPrefix"),
                new Field(Material.END_PORTAL_FRAME, "editor.field.lobby", "dungeonInstance.lobby")
        ));
        m.put("gen", List.of(
                new Field(Material.IRON_INGOT, "editor.field.min-room", "dungeonInstance.minRoomAmount"),
                new Field(Material.GOLD_INGOT, "editor.field.max-room", "dungeonInstance.maxRoomAmount"),
                new Field(Material.DIAMOND, "editor.field.dfs-max", "dungeonInstance.dfsMaxDeep"),
                new Field(Material.REPEATER, "editor.field.branch-lookahead", "dungeonInstance.branchLookahead"),
                new Field(Material.BARRIER, "editor.field.dead-end-fix", "dungeonInstance.deadEndFix"),
                new Field(Material.BRICKS, "editor.field.corridor-enabled", "dungeonInstance.corridor.enabled"),
                new Field(Material.MOSSY_STONE_BRICKS, "editor.field.corridor-theme", "dungeonInstance.corridor.theme"),
                new Field(Material.LANTERN, "editor.field.corridor-max-distance", "dungeonInstance.corridor.maxDistance"),
                new Field(Material.SCAFFOLDING, "editor.field.corridor-height", "dungeonInstance.corridor.height"),
                new Field(Material.GLOWSTONE, "editor.field.corridor-light-interval", "dungeonInstance.corridor.lightInterval"),
                new Field(Material.STONE_BRICKS, "editor.field.corridor-floor", "dungeonInstance.corridor.floor"),
                new Field(Material.CHISELED_STONE_BRICKS, "editor.field.corridor-wall", "dungeonInstance.corridor.wall"),
                new Field(Material.STONE_SLAB, "editor.field.corridor-ceiling", "dungeonInstance.corridor.ceiling"),
                new Field(Material.TORCH, "editor.field.corridor-light", "dungeonInstance.corridor.light"),
                new Field(Material.MAP, "editor.field.corridor-schematic", "dungeonInstance.corridor.schematic"),
                new Field(Material.COMPARATOR, "editor.field.use-bfs", "dungeonInstance.useBfsCheck"),
                new Field(Material.OAK_FENCE, "editor.field.use-aabb", "dungeonInstance.useAabb"),
                new Field(Material.GLASS, "editor.field.disconnected-distance", "dungeonInstance.disconnectedRoomDistance"),
                new Field(Material.REPEATER, "editor.field.allow-room-reuse", "dungeonInstance.allowRoomReuse"),
                new Field(Material.REPEATER, "editor.field.allow-door-reuse", "dungeonInstance.allowDoorReuse"),
                new Field(Material.REPEATER, "editor.field.allow-fallback-reuse", "dungeonInstance.allowFallbackDoorReuse"),
                new Field(Material.LEAD, "editor.field.start-to-boss", "dungeonInstance.startToBossRoomAmmount"),
                new Field(Material.BARRIER, "editor.field.block-generate", "dungeonInstance.blockRoomGenerateBlocks"),
                // 新增
                new Field(Material.PLAYER_HEAD, "editor.field.scale-by-party", "dungeonInstance.scaleByPartySize"),
                new Field(Material.ZOMBIE_HEAD, "editor.field.mob-spawn-rate", "dungeonInstance.mobSpawnRate"),
                new Field(Material.CREEPER_HEAD, "editor.field.max-mobs-per-room", "dungeonInstance.maxMobsPerRoom")
        ));
        m.put("world", List.of(
                new Field(Material.CHEST, "editor.field.keep-inventory", "dungeonInstance.keepInventory"),
                new Field(Material.ENDER_CHEST, "editor.field.deep-clone", "dungeonInstance.deepCloneInventory"),
                new Field(Material.CLOCK, "editor.field.time", "dungeonInstance.time"),
                new Field(Material.CLOCK, "editor.field.dungeon-time", "dungeonInstance.dungeonTime"),
                new Field(Material.SUNFLOWER, "editor.field.advance-time", "dungeonInstance.advanceTime"),
                new Field(Material.WATER_BUCKET, "editor.field.weather", "dungeonInstance.weather"),
                new Field(Material.IRON_SWORD, "editor.field.difficulty", "dungeonInstance.difficulty"),
                new Field(Material.ZOMBIE_HEAD, "editor.field.allow-mobs", "dungeonInstance.allowMobs"),
                new Field(Material.TNT, "editor.field.tnt", "dungeonInstance.tntExplosion"),
                new Field(Material.CREEPER_HEAD, "editor.field.entity", "dungeonInstance.entityExplosion"),
                new Field(Material.RESPAWN_ANCHOR, "editor.field.block", "dungeonInstance.blockExplosion"),
                // 新增（P0 重生与死亡）
                new Field(Material.RED_BED, "editor.field.respawn-mode", "dungeonInstance.respawnMode"),
                new Field(Material.SKELETON_SKULL, "editor.field.death-cooldown", "dungeonInstance.deathCooldown"),
                new Field(Material.CLOCK, "editor.field.player-cooldown", "dungeonInstance.playerCooldown"),
                new Field(Material.IRON_SWORD, "editor.field.friendly-fire", "dungeonInstance.friendlyFire"),
                new Field(Material.HOPPER, "editor.field.auto-pickup", "dungeonInstance.autoPickup"),
                new Field(Material.GOLDEN_APPLE, "editor.field.teleport-invulnerable", "dungeonInstance.teleportInvulnerable"),
                // 新增（P1 体验）
                new Field(Material.BELL, "editor.field.countdown-warn", "dungeonInstance.countdownWarn"),
                new Field(Material.COMPARATOR, "editor.field.timeout-action", "dungeonInstance.timeoutAction"),
                new Field(Material.NAME_TAG, "editor.field.enter-title", "dungeonInstance.enterTitle"),
                new Field(Material.NAME_TAG, "editor.field.leave-title", "dungeonInstance.leaveTitle"),
                new Field(Material.MAP, "editor.field.room-progress", "dungeonInstance.roomProgress"),
                new Field(Material.COMPASS, "editor.field.boss-direction", "dungeonInstance.bossDirection"),
                new Field(Material.NOTE_BLOCK, "editor.field.sound-volume", "dungeonInstance.soundVolume"),
                new Field(Material.ENDER_EYE, "editor.field.allow-spectator", "dungeonInstance.allowSpectatorAfterDeath"),
                // 新增（P3 roomFog）
                new Field(Material.GLASS, "editor.field.room-fog", "dungeonInstance.roomFog"),
                // 原版 GameRule 全量配置（子页面）
                new Field(Material.COMMAND_BLOCK, "editor.field.gamerules", "dungeonInstance.gameRules")
        ));
        m.put("player", List.of(
                new Field(Material.BOOKSHELF, "editor.field.cmd-list-type", "dungeonInstance.commandsAllowListType"),
                new Field(Material.COMMAND_BLOCK, "editor.field.cmd-list", "dungeonInstance.commandsAllow"),
                new Field(Material.BRICK, "editor.field.build-list-type", "dungeonInstance.buildSettingsListType"),
                new Field(Material.STONE, "editor.field.build-list", "dungeonInstance.buildSettings"),
                new Field(Material.TNT, "editor.field.break-list-type", "dungeonInstance.breakSettingsListType"),
                new Field(Material.DIAMOND_PICKAXE, "editor.field.break-list", "dungeonInstance.breakSettings"),
                new Field(Material.OAK_BUTTON, "editor.field.interact-list-type", "dungeonInstance.interactionSettingsListType"),
                new Field(Material.LEVER, "editor.field.interact-list", "dungeonInstance.interactionSettings"),
                // 新增
                new Field(Material.RED_BANNER, "editor.field.boss-bar", "dungeonInstance.bossBar"),
                new Field(Material.GLOWSTONE_DUST, "editor.field.party-glow", "dungeonInstance.partyGlow"),
                // 导航：ActionBar 距离与指南针
                new Field(Material.COMPASS, "editor.field.actionbar-boss-distance", "dungeonInstance.actionBarBossDistance"),
                new Field(Material.RECOVERY_COMPASS, "editor.field.actionbar-objective-distance", "dungeonInstance.actionBarObjectiveDistance"),
                new Field(Material.COMPASS, "editor.field.compass-boss", "dungeonInstance.compassToBoss"),
                new Field(Material.RECOVERY_COMPASS, "editor.field.compass-objective", "dungeonInstance.compassToObjective")
        ));
        m.put("boss", List.of(
                new Field(Material.SKELETON_SKULL, "editor.field.boss-type", "dungeonInstance.bossType"),
                new Field(Material.WITHER_SKELETON_SKULL, "editor.field.boss-nbt", "dungeonInstance.bossNbt"),
                // 新增
                new Field(Material.IRON_CHESTPLATE, "editor.field.boss-health-multiplier", "dungeonInstance.bossHealthMultiplierPerPlayer"),
                new Field(Material.WITHER_SKELETON_SKULL, "editor.field.boss-phase-enabled", "dungeonInstance.bossPhase.enabled"),
                new Field(Material.WRITABLE_BOOK, "editor.field.boss-phase-phases", "dungeonInstance.bossPhase.phases")
        ));
        m.put("economy", List.of(
                new Field(Material.GOLD_INGOT, "editor.field.vault-reward", "dungeonInstance.rewards.vault"),
                new Field(Material.EMERALD, "editor.field.pp-reward", "dungeonInstance.rewards.playerPoints"),
                new Field(Material.COMMAND_BLOCK_MINECART, "editor.field.cmd-reward", "dungeonInstance.rewards.consoleCommands"),
                new Field(Material.GOLD_NUGGET, "editor.field.vault-cost", "dungeonInstance.enterCost.vault"),
                new Field(Material.DIAMOND, "editor.field.pp-cost", "dungeonInstance.enterCost.playerPoints"),
                new Field(Material.COMMAND_BLOCK, "editor.field.cmd-cost", "dungeonInstance.enterCost.consoleCommands"),
                // 新增（P1 奖励）
                new Field(Material.GOLD_BLOCK, "editor.field.first-clear-vault", "dungeonInstance.rewards.firstClearBonus.vault"),
                new Field(Material.EMERALD_BLOCK, "editor.field.first-clear-pp", "dungeonInstance.rewards.firstClearBonus.playerPoints"),
                new Field(Material.COMMAND_BLOCK, "editor.field.first-clear-cmd", "dungeonInstance.rewards.firstClearBonus.consoleCommands"),
                new Field(Material.HOPPER, "editor.field.share-mode", "dungeonInstance.rewards.shareMode"),
                new Field(Material.DIAMOND, "editor.field.permission-multiplier", "dungeonInstance.rewards.permissionMultiplier"),
                new Field(Material.BARRIER, "editor.field.failure-vault", "dungeonInstance.failurePenalty.vault"),
                new Field(Material.BARRIER, "editor.field.failure-pp", "dungeonInstance.failurePenalty.playerPoints"),
                new Field(Material.BARRIER, "editor.field.failure-cmd", "dungeonInstance.failurePenalty.consoleCommands"),
                new Field(Material.CLOCK, "editor.field.track-fastest", "dungeonInstance.stats.trackFastestTime"),
                // 新增（P3 排行榜）
                new Field(Material.PAPER, "editor.field.leaderboard", "dungeonInstance.leaderboard"),
                // 新增（P3 战利品表）
                new Field(Material.CHEST, "editor.field.loot-table-enabled", "dungeonInstance.lootTable.enabled"),
                new Field(Material.CHEST_MINECART, "editor.field.loot-table-tables", "dungeonInstance.lootTable.tables")
        ));
        m.put("soft", List.of(
                new Field(Material.RED_BED, "editor.field.allow-parties", "dungeonInstance.allowParties"),
                new Field(Material.SLIME_BALL, "editor.field.allow-slimefun", "dungeonInstance.allowSlimefun")
        ));
        return m;
    }
    public void openConfigSection(Player p, String dungeon, String section, int page) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, dungeon);
        List<Field> fields = sectionFields().getOrDefault(section, List.of());
        String title = LanguageManager.get(p, "editor.title.config-section", "section", section);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_CONFIG_SECTION, dungeon, section, page),
                54, title);
        int slot = 9;
        for (Field f : fields) {
            if (slot >= 45) break;
            Object v = c.get(f.path);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.common.current",
                    "value", formatFieldValue(p, f.path, v)));
            lore.add(LanguageManager.get(p, "editor.common.path", "path", f.path));
            lore.add(LanguageManager.get(p, isBooleanField(f.path)
                    ? "editor.common.toggle"
                    : isCycleField(f.path)
                            ? "editor.common.click-cycle"
                            : "editor.common.click-edit"));
            inv.setItem(slot++, item(f.mat, LanguageManager.get(p, f.name), lore));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.config-cat.back"), null));
        inv.setItem(4, item(Material.PAPER, section, null));
        inv.setItem(8, item(Material.LIME_DYE,
                LanguageManager.get(p, "objective.save"), null));
        p.openInventory(inv);
    }

    private static boolean isExplosionField(String path) {
        return path.endsWith("tntExplosion")
                || path.endsWith("entityExplosion")
                || path.endsWith("blockExplosion");
    }

    /** 已知的布尔型配置项（配置缺省/旧存档未写入时也能用左键切换） */
    private static final Set<String> BOOLEAN_FIELDS = Set.of(
            "dungeonInstance.enable",
            "dungeonInstance.useBfsCheck",
            "dungeonInstance.deadEndFix",
            "dungeonInstance.corridor.enabled",
            "dungeonInstance.useAabb",
            "dungeonInstance.allowRoomReuse",
            "dungeonInstance.allowDoorReuse",
            "dungeonInstance.allowFallbackDoorReuse",
            "dungeonInstance.scaleByPartySize",
            "dungeonInstance.keepInventory",
            "dungeonInstance.deepCloneInventory",
            "dungeonInstance.advanceTime",
            "dungeonInstance.friendlyFire",
            "dungeonInstance.autoPickup",
            "dungeonInstance.roomProgress",
            "dungeonInstance.bossDirection",
            "dungeonInstance.allowSpectatorAfterDeath",
            "dungeonInstance.roomFog",
            "dungeonInstance.bossBar",
            "dungeonInstance.partyGlow",
            "dungeonInstance.actionBarBossDistance",
            "dungeonInstance.actionBarObjectiveDistance",
            "dungeonInstance.compassToBoss",
            "dungeonInstance.compassToObjective",
            "dungeonInstance.bossPhase.enabled",
            "dungeonInstance.stats.trackFastestTime",
            "dungeonInstance.leaderboard",
            "dungeonInstance.lootTable.enabled",
            "dungeonInstance.allowParties",
            "dungeonInstance.allowSlimefun"
    );

    private static boolean isBooleanField(String path) {
        return BOOLEAN_FIELDS.contains(path);
    }

    /** 布尔项在配置缺省时的默认值（与 ConfigUtil 的读取默认保持一致） */
    private static boolean booleanDefault(String path) {
        return switch (path) {
            case "dungeonInstance.enable",
                 "dungeonInstance.useAabb",
                 "dungeonInstance.autoPickup",
                 "dungeonInstance.roomProgress",
                 "dungeonInstance.bossBar",
                 "dungeonInstance.partyGlow",
                 "dungeonInstance.allowSpectatorAfterDeath",
                 "dungeonInstance.scaleByPartySize",
                 "dungeonInstance.stats.trackFastestTime" -> true;
            default -> false;
        };
    }
    private static boolean isCycleField(String path) {
        return isExplosionField(path)
                || path.endsWith("corridor.theme")
                || path.endsWith("respawnMode")
                || path.endsWith("timeoutAction")
                || path.endsWith("shareMode")
                || path.endsWith("ListType");
    }

    private static boolean isComplexField(String path) {
        return path.endsWith("bossPhase.phases") || path.endsWith("lootTable.tables");
    }

    private static String cycleRespawnMode(String cur) {
        String s = cur == null ? "checkpoint" : cur.toLowerCase(Locale.ROOT);
        return switch (s) {
            case "lobby" -> "checkpoint";
            case "checkpoint" -> "spectator";
            case "spectator" -> "lobby";
            default -> "checkpoint";
        };
    }

    private static String cycleTimeoutAction(String cur) {
        return "extend".equalsIgnoreCase(cur) ? "forceEnd" : "extend";
    }

    private static String cycleShareMode(String cur) {
        return "split".equalsIgnoreCase(cur) ? "each" : "split";
    }
    /** 原始值 → 用户可读展示（爆炸模式走 key，其余直接值） */
    private static String formatFieldValue(Player p, String path, Object v) {
        if (isBooleanField(path)) {
            boolean b = v instanceof Boolean bb ? bb : booleanDefault(path);
            return LanguageManager.get(p, b ? "editor.common.value-on" : "editor.common.value-off");
        }
        if (path.endsWith("dungeonInstance.gameRules")) {
            int count = v instanceof ConfigurationSection sec ? sec.getKeys(false).size() : 0;
            return LanguageManager.get(p, "editor.gamerules.count", "count", count);
        }
        if (isExplosionField(path)) {
            String s = v == null ? "deny" : v.toString().toLowerCase(Locale.ROOT);
            String key = switch (s) {
                case "allow" -> "editor.explosion.allow";
                case "damage_only", "damage", "damage-only" -> "editor.explosion.damage";
                default -> "editor.explosion.deny";
            };
            return LanguageManager.get(p, key);
        }
        if (path.endsWith("respawnMode")) {
            String s = v == null ? "checkpoint" : v.toString().toLowerCase(Locale.ROOT);
            String key = switch (s) {
                case "lobby" -> "editor.respawn-mode.lobby";
                case "spectator" -> "editor.respawn-mode.spectator";
                default -> "editor.respawn-mode.checkpoint";
            };
            return LanguageManager.get(p, key);
        }
        if (path.endsWith("timeoutAction")) {
            String s = v == null ? "forceEnd" : v.toString();
            String key = "extend".equalsIgnoreCase(s)
                    ? "editor.timeout-action.extend"
                    : "editor.timeout-action.force-end";
            return LanguageManager.get(p, key);
        }
        if (path.endsWith("shareMode")) {
            String s = v == null ? "each" : v.toString();
            String key = "split".equalsIgnoreCase(s)
                    ? "editor.share-mode.split"
                    : "editor.share-mode.each";
            return LanguageManager.get(p, key);
        }
        if (path.endsWith("corridor.theme")) {
            return "§f" + (v == null ? "stone" : v.toString().toLowerCase(Locale.ROOT));
        }
        if (path.endsWith("ListType")) {
    String s = v == null ? "white" : v.toString();
    return LanguageManager.get(p, "black".equalsIgnoreCase(s)
            ? "editor.list-type.blacklist"
            : "editor.list-type.whitelist");
}
        return "§f" + (v == null ? "null" : v);
    }

    /** 循环切换：allow → damage_only → deny → allow */
    private static String cycleExplosion(String cur) {
        String s = cur == null ? "deny" : cur.toLowerCase(Locale.ROOT);
        return switch (s) {
            case "allow" -> "damage_only";
            case "damage_only", "damage", "damage-only" -> "deny";
            default -> "allow";
        };
    }

    // ==================== P6 房间列表 ====================
    public void openRoomList(Player p, String dungeon, int page) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, dungeon);
        List<String> keys = structureChooseKeys(c);
        String title = LanguageManager.get(p, "editor.title.room-list");
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_ROOM_LIST, dungeon, null, page),
                54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < keys.size(); i++) {
            String key = keys.get(start + i);
            int weight = c.getInt("dungeonInstance.structureChoose." + key, 50);
            inv.setItem(9 + i, item(Material.PAPER,
                    LanguageManager.get(p, "editor.room-list.entry", "name", key),
                    List.of(LanguageManager.get(p, "editor.room-list.entry-lore", "weight", weight))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(52, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-edit"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-main"), null));
        p.openInventory(inv);
    }

    private List<String> structureChooseKeys(FileConfiguration c) {
        ConfigurationSection sec = c.getConfigurationSection("dungeonInstance.structureChoose");
        if (sec == null) return new ArrayList<>();
        List<String> list = new ArrayList<>(sec.getKeys(false));
        list.sort(String::compareTo);
        return list;
    }

    // ==================== P6a 单房间 ====================
public void openRoomConfig(Player p, String dungeon, String baseName) {
        EditorSession s = session(p);
        SelectionManager.Selection sel = SelectionManager.getSelection(p.getUniqueId());
        if (sel != null) {
            s.anchorX = sel.minX;
            s.anchorY = sel.minY;
            s.anchorZ = sel.minZ;
            // 确保此时显示的是白框
            plugin.getDebugVisualizer().showSelection(p, sel, Material.WHITE_STAINED_GLASS);
        }

        FileConfiguration c = workingConfig(s, dungeon);
        String title = LanguageManager.get(p, "editor.title.room-config", "room", baseName);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_ROOM_CONFIG, dungeon, baseName, 0), 27, title);

    int weight = c.getInt("dungeonInstance.structureChoose." + baseName, 50);
    RoomConfig roomCfg = RoomConfigReader.read(dungeon, baseName);
    RoomUse use = roomCfg.use;

    // 0：权重（旧）
    inv.setItem(0, item(Material.PAPER,
            LanguageManager.get(p, "editor.room-config.weight"),
            List.of(
                    LanguageManager.get(p, "editor.room-config.weight-value", "weight", weight),
                    LanguageManager.get(p, "editor.room-config.weight-click"))));

    // 1：type
    inv.setItem(1, item(Material.NAME_TAG,
            LanguageManager.get(p, "editor.room-config.type", "value", roomCfg.type),
            List.of(LanguageManager.get(p, "editor.room-config.type-lore"))));

    // 2-6：use 五项
    inv.setItem(2, useItem(p, "inStart",    use.inStart,    Material.RED_BED));
    inv.setItem(3, useItem(p, "inMainPath", use.inMainPath, Material.IRON_INGOT));
    inv.setItem(4, useItem(p, "inBranch",   use.inBranch,   Material.GOLD_INGOT));
    inv.setItem(5, useItem(p, "inBoss",     use.inBoss,     Material.SKELETON_SKULL));
        inv.setItem(6, useItem(p, "inFallback", use.inFallback, Material.BARRIER));

        // 7-8：最小 / 最大生成次数
        inv.setItem(7, item(Material.MAP,
                LanguageManager.get(p, "editor.room-config.min-count"),
                List.of(LanguageManager.get(p, "editor.room-config.count-value",
                                "value", roomCfg.minCount == null ? "-" : roomCfg.minCount),
                        LanguageManager.get(p, "editor.room-config.count-click"))));
        inv.setItem(8, item(Material.MAP,
                LanguageManager.get(p, "editor.room-config.max-count"),
                List.of(LanguageManager.get(p, "editor.room-config.count-value",
                                "value", roomCfg.maxCount == null ? "-" : roomCfg.maxCount),
                        LanguageManager.get(p, "editor.room-config.count-click"))));

    // 门 / 箱 / 出生点 / 存档点
inv.setItem(9, item(Material.OAK_DOOR,
        LanguageManager.get(p, "editor.room-config.door-file"),
        List.of(displayFile(dungeon, baseName, "_door.yml"),LanguageManager.get(p, "editor.room-config.merged-file-hint"))));
inv.setItem(10, item(Material.CHEST,
        LanguageManager.get(p, "editor.room-config.chest-file"),
        List.of(displayFile(dungeon, baseName, "_chest.yml"))));
    inv.setItem(11, item(Material.COMPASS,
            LanguageManager.get(p, "editor.room-config.spawn-file"), null));
    inv.setItem(12, item(Material.BEACON,
            LanguageManager.get(p, "editor.room-config.checkpoint-file"), null));
        inv.setItem(13, item(Material.SHULKER_SHELL,
                LanguageManager.get(p, "editor.room-config.add-deco"),
                List.of(LanguageManager.get(p, "editor.room-config.add-deco-lore1"),
                        LanguageManager.get(p, "editor.room-config.add-deco-lore2"))));
    inv.setItem(14, item(Material.ITEM_FRAME,
            LanguageManager.get(p, "editor.room-config.deco-rules"),
            List.of(LanguageManager.get(p, "editor.room-config.deco-rules-lore"))));
    inv.setItem(15, item(Material.IRON_BARS,
            LanguageManager.get(p, "editor.room-config.connect-rules"),
            List.of(LanguageManager.get(p, "editor.room-config.connect-rules-lore"))));
    inv.setItem(26, item(Material.ARROW,
            LanguageManager.get(p, "editor.common.back-list"), null));
    plugin.getDebugVisualizer().showRoomElements(p, dungeon, baseName);
    p.openInventory(inv);
}
/** 统一目标文件：<base>.yml 存在 → 用它；否则退回旧 _door.yml */
private File yamlFile(String dungeon, String baseName, String legacySuffix) {
    File rooms = new File(plugin.getDataFolder(), dungeon + "/rooms");
    String rel = baseName.replace('/', File.separatorChar);
    File single = new File(rooms, rel + ".yml");
    if (single.exists()) return single;
    File legacy = new File(rooms, rel + legacySuffix);
    return legacy.exists() ? legacy : single;   // 都不存在就返回 single（新建）
}
private ItemStack useItem(Player p, String field, boolean on, Material mat) {
    String nameKey = "editor.room-config.use-" + field;
    String valKey = on ? "editor.room-config.use-on" : "editor.room-config.use-off";
    return item(mat,
            LanguageManager.get(p, nameKey),
            List.of(LanguageManager.get(p, valKey),
                    LanguageManager.get(p, "editor.common.click-cycle")));
}

    private String doorFileName(String base) { return base + "_door.yml"; }
    private String chestFileName(String base) { return base + "_chest.yml"; }
    private File roomFile(String dungeon, String baseName, String suffix) {
        File rooms = new File(plugin.getDataFolder(), dungeon + "/rooms");
        return new File(rooms, baseName.replace('/', File.separatorChar) + suffix);
    }

    // ==================== P6a-i 门列表 ====================
    public void openDoorList(Player p, String dungeon, String baseName, int page) {
        List<Map<?, ?>> doors = readDoorMaps(dungeon, baseName);
        String title = LanguageManager.get(p, "editor.title.door-list", "room", baseName);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_DOOR_LIST, dungeon, baseName, page),
                54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < doors.size(); i++) {
            Map<?, ?> m = doors.get(start + i);
            inv.setItem(9 + i, item(Material.OAK_DOOR,
                    LanguageManager.get(p, "editor.door-list.entry", "index", start + i),
                    List.of(
                            LanguageManager.get(p, "editor.door-list.entry-lore", "data", m),
                            LanguageManager.get(p, "editor.door-list.entry-lore2"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.door-list.page-info",
                        "page", page + 1, "total", doors.size()), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.door-list.add"),
                List.of(LanguageManager.get(p, "editor.door-list.add-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-list"), null));
        p.openInventory(inv);
    }

    // ==================== P6a-i-1 单门 ====================
public void openSingleDoor(Player p, String dungeon, String baseName, int index) {
    List<YamlDoorUtil.DoorAnchor> doors =
            RoomConfigReader.read(dungeon, baseName).doors;
    if (index < 0 || index >= doors.size()) { openDoorList(p, dungeon, baseName, 0); return; }
    YamlDoorUtil.DoorAnchor door = doors.get(index);

    String title = LanguageManager.get(p, "editor.title.single-door",
            "room", baseName + "#" + index);
    Inventory inv = Bukkit.createInventory(new EditorHolder(P_SINGLE_DOOR, dungeon,
            baseName + "#" + index, 0), 27, title);

    inv.setItem(10, item(Material.RED_STAINED_GLASS_PANE,
            LanguageManager.get(p, "editor.coord.x", "value", door.x), null));
    inv.setItem(11, item(Material.GREEN_STAINED_GLASS_PANE,
            LanguageManager.get(p, "editor.coord.y", "value", door.y), null));
    inv.setItem(12, item(Material.BLUE_STAINED_GLASS_PANE,
            LanguageManager.get(p, "editor.coord.z", "value", door.z), null));
    inv.setItem(13, item(Material.COMPASS,
            LanguageManager.get(p, "editor.single-door.facing", "value", door.facing),
            List.of(LanguageManager.get(p, "editor.single-door.facing-lore"))));
    inv.setItem(14, item(Material.NAME_TAG,
            LanguageManager.get(p, "editor.single-door.type", "value", door.type),
            List.of(LanguageManager.get(p, "editor.single-door.type-lore"))));
    inv.setItem(15, item(Material.PAPER,
            LanguageManager.get(p, "editor.single-door.weight", "value", door.weight), null));

    // ★ id 只读
    inv.setItem(16, item(Material.ITEM_FRAME,
            LanguageManager.get(p, "editor.single-door.id", "value", door.id),
            List.of(LanguageManager.get(p, "editor.single-door.id-lore"))));

    // ★ connect 摘要
    if (door.connect != null && !door.connect.isEmpty()) {
        List<String> lore = new ArrayList<>();
        lore.add(LanguageManager.get(p, "editor.single-door.connect-allow",
                "count", door.connect.allow.size()));
        lore.add(LanguageManager.get(p, "editor.single-door.connect-deny",
                "count", door.connect.deny.size()));
        lore.add(LanguageManager.get(p, "editor.single-door.connect-hint"));
        inv.setItem(17, item(Material.CHAIN,
                LanguageManager.get(p, "editor.single-door.connect"), lore));
    } else {
        inv.setItem(17, item(Material.GRAY_DYE,
                LanguageManager.get(p, "editor.single-door.connect-none"),
                List.of(LanguageManager.get(p, "editor.single-door.connect-hint"))));
    }

    inv.setItem(21, item(Material.BARRIER,
            LanguageManager.get(p, "editor.single-door.delete"), null));
    inv.setItem(22, item(Material.LIME_DYE,
            LanguageManager.get(p, "objective.save"), null));
    inv.setItem(26, item(Material.ARROW,
            LanguageManager.get(p, "editor.common.back-list"), null));
    p.openInventory(inv);
}

    // ==================== P6a-ii 箱子列表 ====================
    public void openChestList(Player p, String dungeon, String baseName, int page) {
        List<Map<?, ?>> chests = readChestMaps(dungeon, baseName);
        String title = LanguageManager.get(p, "editor.title.chest-list", "room", baseName);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_CHEST_LIST, dungeon, baseName, page),
                54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < chests.size(); i++) {
            Map<?, ?> m = chests.get(start + i);
            inv.setItem(9 + i, item(Material.CHEST,
                    LanguageManager.get(p, "editor.chest-list.entry", "index", start + i),
                    List.of(
                            LanguageManager.get(p, "editor.chest-list.entry-lore", "data", m),
                            LanguageManager.get(p, "editor.chest-list.entry-lore2"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.chest-list.page-info",
                        "page", page + 1, "total", chests.size()), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.chest-list.add"),
                List.of(LanguageManager.get(p, "editor.chest-list.add-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-list"), null));
        p.openInventory(inv);
    }

    // ==================== P6a-ii-1 单箱子 ====================
    public void openSingleChest(Player p, String dungeon, String baseName, int index) {
        List<Map<?, ?>> chests = readChestMaps(dungeon, baseName);
        if (index < 0 || index >= chests.size()) { openChestList(p, dungeon, baseName, 0); return; }
        Map<?, ?> m = chests.get(index);
        Object pos = m.get("pos");
        Object loot = m.get("loot");
        String title = LanguageManager.get(p, "editor.title.single-chest",
                "room", baseName + "#" + index);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_SINGLE_CHEST, dungeon,
                baseName + "#" + index, 0), 27, title);
        inv.setItem(10, item(Material.PAPER,
                LanguageManager.get(p, "editor.single-chest.pos"),
                List.of("§7" + pos)));
        inv.setItem(11, item(Material.NAME_TAG,
                LanguageManager.get(p, "editor.single-chest.loot"),
                List.of("§7" + loot)));
        inv.setItem(13, item(Material.CHEST,
                LanguageManager.get(p, "editor.single-chest.replace"),
                List.of(LanguageManager.get(p, "editor.single-chest.replace-lore"))));
        inv.setItem(21, item(Material.BARRIER,
                LanguageManager.get(p, "editor.single-chest.delete"), null));
        inv.setItem(22, item(Material.LIME_DYE,
                LanguageManager.get(p, "objective.save"), null));
        inv.setItem(26, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-list"), null));
        p.openInventory(inv);
    }
private org.bukkit.util.Vector readSpawnOrCheckpoint(File f, boolean checkpoint) {
    if (f == null || !f.exists()) return null;
    YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
    String key = checkpoint ? "checkpoint" : "spawn";
    ConfigurationSection sec = y.getConfigurationSection(key);
    if (sec != null && sec.contains("x")) {
        return new org.bukkit.util.Vector(
                sec.getDouble("x"), sec.getDouble("y"), sec.getDouble("z"));
    }
    // 回退旧格式（根节点直写 / 老 spawn 段）
    return YamlDoorUtil.parseSpawnPoint(f);
}
    // ==================== P6a-iii / iv 出生点 / 存档点 ====================
    public void openSpawnOrCheckpoint(Player p, String dungeon, String baseName, boolean checkpoint) {
        org.bukkit.util.Vector v = readSpawnVec(dungeon, baseName, checkpoint);
        String pid = checkpoint ? P_CHECKPOINT : P_SPAWN;
        String titleKey = checkpoint ? "editor.title.checkpoint" : "editor.title.spawn";
        String title = LanguageManager.get(p, titleKey, "room", baseName);
        Inventory inv = Bukkit.createInventory(new EditorHolder(pid, dungeon, baseName, 0), 27, title);
        inv.setItem(10, item(Material.RED_STAINED_GLASS_PANE,
                LanguageManager.get(p, "editor.coord.x",
                        "value", v == null ? "?" : v.getX()), null));
        inv.setItem(11, item(Material.GREEN_STAINED_GLASS_PANE,
                LanguageManager.get(p, "editor.coord.y",
                        "value", v == null ? "?" : v.getY()), null));
        inv.setItem(12, item(Material.BLUE_STAINED_GLASS_PANE,
                LanguageManager.get(p, "editor.coord.z",
                        "value", v == null ? "?" : v.getZ()), null));
        String overwriteKey = checkpoint
                ? "editor.checkpoint.overwrite"
                : "editor.spawn.overwrite";
        inv.setItem(13, item(Material.EMERALD,
                LanguageManager.get(p, overwriteKey), null));
        inv.setItem(22, item(Material.LIME_DYE,
                LanguageManager.get(p, "objective.save"), null));
        inv.setItem(26, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-list"), null));
        p.openInventory(inv);
    }

    // ==================== P7 脚本文件 ====================
    public void openCodeFiles(Player p, String dungeon, String relDir, int page) {
        File base = new File(plugin.getDataFolder(), dungeon + "/code");
        File cur = relDir == null || relDir.isEmpty() ? base : new File(base, relDir);
        if (!cur.exists()) cur.mkdirs();
        File[] files = cur.listFiles();
        if (files == null) files = new File[0];
        Arrays.sort(files, Comparator
                .comparing(File::isDirectory).reversed()
                .thenComparing(File::getName));
        String rel = relDir == null ? "" : relDir;
        String title = rel.isEmpty()
                ? LanguageManager.get(p, "editor.title.code-files")
                : LanguageManager.get(p, "editor.title.code-files-sub", "dir", rel);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_CODE_FILES, dungeon, rel, page),
                54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < files.length; i++) {
            File f = files[start + i];
            List<String> lore = new ArrayList<>();
            if (f.isDirectory()) {
                lore.add(LanguageManager.get(p, "editor.code-files.dir"));
            } else {
                lore.add(LanguageManager.get(p, "editor.code-files.file-size",
                        "bytes", f.length()));
                SecurityLevel lv = ScriptLevelStore.get().levelFor(f);
                lore.add(LanguageManager.get(p, "editor.code-files.level",
                        "level", lv == null ? "-" : lv.name().toLowerCase()));
                lore.add(LanguageManager.get(p, "editor.code-files.click-edit"));
                lore.add(LanguageManager.get(p, "editor.code-files.right-level"));
            }
            inv.setItem(9 + i, item(f.isDirectory() ? Material.CHEST : Material.PAPER,
                    (f.isDirectory() ? "§a" : "§e") + f.getName(), lore));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(52, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-edit"), null));
        if (ScriptEditorListener.canEdit(p)) {
            inv.setItem(45, item(Material.WRITABLE_BOOK,
                    LanguageManager.get(p, "editor.code-files.create"),
                    List.of(LanguageManager.get(p, "editor.code-files.create-lore"))));
            inv.setItem(46, item(Material.BARRIER,
                    LanguageManager.get(p, "editor.code-files.delete"),
                    List.of(LanguageManager.get(p, "editor.code-files.delete-lore"))));
            inv.setItem(47, item(Material.REPEATER,
                    LanguageManager.get(p, "editor.code-files.refresh"), null));
        }
        p.openInventory(inv);
    }

    // ==================== 事件分发 ====================
    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (!(e.getInventory().getHolder() instanceof EditorHolder h)) return;
        e.setCancelled(true);
        ItemStack cur = e.getCurrentItem();
        if (cur == null || cur.getType() == Material.AIR) return;
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= e.getInventory().getSize()) return;

        switch (h.pageId) {
            case P_MAIN -> clickMain(p, slot);
            case P_ROOT -> clickRoot(p, slot, e);
            case P_DUNGEON_LIST -> clickDungeonList(p, h, slot);
            case P_DUNGEON_EDITOR -> clickDungeonEditor(p, h, slot);
            case P_CONFIG_CAT -> clickConfigCat(p, h, slot);
            case P_CONFIG_SECTION -> clickConfigSection(p, h, slot, e);
            case P_GAMERULES -> clickGameRules(p, h, slot, e);
            case P_ROOM_LIST -> clickRoomList(p, h, slot);
            case P_ROOM_CONFIG -> clickRoomConfig(p, h, slot);
            case P_DOOR_LIST -> clickDoorList(p, h, slot);
            case P_SINGLE_DOOR -> clickSingleDoor(p, h, slot, e);
            case P_CHEST_LIST -> clickChestList(p, h, slot);
            case P_SINGLE_CHEST -> clickSingleChest(p, h, slot);
            case P_SPAWN, P_CHECKPOINT -> clickSpawnOrCheckpoint(p, h, slot);
            case P_CODE_FILES -> clickCodeFiles(p, h, slot, e);
            case P_DECO_LIST -> clickDecoList(p, h, slot);
            case P_ROOM_DECO -> clickRoomDecoList(p, h, slot);
            case P_DECO_DETAIL -> clickDecoDetail(p, h, slot);
            case P_DECO_TAGS -> clickDecoTags(p, h, slot);
            case P_DOOR_CONNECT -> clickDoorConnectList(p, h, slot);
            case P_CONNECT_DETAIL -> clickConnectDetail(p, h, slot);
            case P_CONNECT_ENTRIES -> clickConnectEntries(p, h, slot);
            case P_OBJECTIVE -> clickObjective(p, h, slot, e);
            case P_MYTHIC -> clickMythic(p, h, slot, e);
            case P_LIST_EDITOR -> clickListEditor(p, h, slot);
            case P_MAP_EDITOR -> clickMapEditor(p, h, slot, e);
            case P_HOOK_OVERVIEW -> clickHookOverview(p, h, slot, e);
            case P_HOOK_DETAIL   -> clickHookDetail(p, h, slot, e);
            case P_PLATFORM -> clickPlatform(p, h, slot);
            case P_PLATFORM_PICK -> clickPlatformPick(p, h, slot, e);
            case P_PLATFORM_ZIPS -> clickPlatformZips(p, h, slot, e);
            case P_PLATFORM_REVIEW -> clickPlatformReview(p, h, slot, e);
            case P_PLATFORM_NBT -> clickPlatformNbt(p, h, slot, e);
            case P_PLATFORM_SCRIPTS -> clickPlatformScripts(p, h, slot, e);
            case P_PACKGEN -> clickPackGen(p, h, slot);
        }
    }

    // ==================== 钩子管理 ====================
    public void openHookOverview(Player p) {
        DungeonHookRegistry reg = plugin.getHookRegistry();
        int total = reg.countAll();
        String title = LanguageManager.get(p, "editor.title.hook-overview");
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_HOOK_OVERVIEW, null, null, 0),
                54, title);

        HookType[] types = HookType.values();
        for (int i = 0; i < types.length && i < 45; i++) {
            HookType t = types[i];
            int n = reg.count(t);
            Material mat = groupMaterial(t.group);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.hook-overview.group", "group", t.group));
            lore.add(LanguageManager.get(p, n > 0
                    ? "editor.hook-overview.count"
                    : "editor.hook-overview.count-empty", "count", n));
            lore.add(LanguageManager.get(p, "editor.hook-overview.id", "id", t.id));
            lore.add("");
            lore.add(LanguageManager.get(p, "editor.hook-overview.click-lore"));
            if (n > 0) lore.add(LanguageManager.get(p, "editor.hook-overview.clear-type-lore"));
            inv.setItem(i, item(mat, "§e" + t.displayName(), lore));
        }

        inv.setItem(45, item(Material.TNT,
                LanguageManager.get(p, "editor.hook-overview.clear-all"),
                List.of(
                        LanguageManager.get(p, "editor.hook-overview.clear-all-lore1",
                                "total", total),
                        LanguageManager.get(p, "editor.hook-overview.clear-all-lore2"),
                        LanguageManager.get(p, "editor.hook-overview.clear-all-lore3"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-main"), null));
        p.openInventory(inv);
    }

    public void openHookDetail(Player p, HookType type, int page) {
        DungeonHookRegistry reg = plugin.getHookRegistry();
        List<?> hooks = reg.getHooks(type);

        int perPage = 36;
        int maxPage = Math.max(0, (hooks.size() - 1) / perPage);
        if (page < 0) page = 0;
        if (page > maxPage) page = maxPage;

        String title = LanguageManager.get(p, "editor.title.hook-detail",
                "name", type.displayName());
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_HOOK_DETAIL, null, type.name(), page),
                54, title);

        int start = page * perPage;
        for (int i = 0; i < perPage && start + i < hooks.size(); i++) {
            Object hook = hooks.get(start + i);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.hook-detail.index",
                    "index", start + i));
            lore.add(LanguageManager.get(p, "editor.hook-detail.class",
                    "class", hook.getClass().getName()));
            lore.add("");
            lore.add(LanguageManager.get(p, "editor.hook-detail.delete-lore"));
            inv.setItem(9 + i, item(Material.PAPER, "§e" + hookSource(hook), lore));
        }

        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev-short"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.hook-detail.page-info",
                        "page", page + 1,
                        "total", maxPage + 1,
                        "count", hooks.size()), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next-short"), null));
        inv.setItem(45, item(Material.TNT,
                LanguageManager.get(p, "editor.hook-detail.clear-type"),
                List.of(
                        LanguageManager.get(p, "editor.hook-detail.clear-type-lore1",
                                "count", hooks.size()),
                        LanguageManager.get(p, "editor.hook-detail.clear-type-lore2"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private static Material groupMaterial(String group) {
        return switch (group) {
            case "L1" -> Material.LIGHT_BLUE_DYE;
            case "L2" -> Material.LIME_DYE;
            case "L3" -> Material.YELLOW_DYE;
            case "L4" -> Material.RED_DYE;
            case "L5" -> Material.PURPLE_DYE;
            default   -> Material.GRAY_DYE;
        };
    }

    private static String hookSource(Object hook) {
        String n = hook.getClass().getName();
        int i = n.indexOf("$$Lambda");
        if (i > 0) n = n.substring(0, i);
        int dot = n.lastIndexOf('.');
        return dot >= 0 ? n.substring(dot + 1) : n;
    }

    private void clickHookOverview(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        if (slot == 53) { openMain(p); return; }
        if (slot == 45) {
            if (e.isShiftClick()) {
                int n = plugin.getHookRegistry().clearAllTypes();
                MessageUtil.sendMessage(p, "editor.msg.hook-cleared-all", "count", n);
                openHookOverview(p);
            } else {
                MessageUtil.sendError(p, "editor.msg.hook-confirm-all");
            }
            return;
        }
        if (slot >= 0 && slot < HookType.values().length) {
            openHookDetail(p, HookType.values()[slot], 0);
        }
    }

    private void clickHookDetail(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        HookType type;
        try { type = HookType.valueOf(h.contextKey); }
        catch (Exception ex) { openHookOverview(p); return; }

        if (slot == 53) { openHookOverview(p); return; }
        if (slot == 0)  { openHookDetail(p, type, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8)  { openHookDetail(p, type, h.pageIndex + 1); return; }
        if (slot == 45) {
            if (e.isShiftClick()) {
                int n = plugin.getHookRegistry().clearType(type);
                MessageUtil.sendMessage(p, "editor.msg.hook-cleared-type",
                        "type", type.displayName(), "count", n);
                openHookDetail(p, type, 0);
            } else {
                MessageUtil.sendError(p, "editor.msg.hook-confirm-type");
            }
            return;
        }
        if (slot >= 9 && slot < 45) {
            int idx = h.pageIndex * 36 + (slot - 9);
            if (plugin.getHookRegistry().removeHook(type, idx)) {
                MessageUtil.sendMessage(p, "editor.msg.hook-deleted",
                        "type", type.displayName());
            }
            openHookDetail(p, type, h.pageIndex);
        }
    }

    // ==================== 各页面点击处理 ====================
    private void clickMain(Player p, int slot) {
        if (slot == 9) openRoot(p);
        else if (slot == 10) openHookOverview(p);
        else if (slot == 11) openDungeonList(p, 0);
        else if (slot == 12) openPlatform(p);
        else if (slot == 13) {
            p.closeInventory();
            plugin.reloadConfig();
            LanguageManager.reload();
            MessageUtil.sendMessage(p, "editor.msg.plugin-reloaded");
            openMain(p);
        } else if (slot == 15) {
            p.closeInventory();
            plugin.getStartGUI().openStartMenu(p);
        }
    }

    private void clickRoot(Player p, int slot, InventoryClickEvent e) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, null);
        if (slot == 11) {
            int cur = c.getInt("worldPool.size", 2);
            int next = e.isRightClick() ? Math.max(0, cur - 1) : Math.min(10, cur + 1);
            c.set("worldPool.size", next);
            // 立即写盘，无需额外点保存
            ConfigUtil.setWorldPoolSize(next);
ConfigUtil.setWorldPoolSize(next);
MessageUtil.sendMessage(p, "editor.msg.world-pool-updated", "size", next);
            openRoot(p);
            return;
        }
        if (slot == 12) {
            boolean cur = c.getBoolean("fastPaste.enabled", false);
            c.set("fastPaste.enabled", !cur);
            ConfigUtil.saveGlobalConfig(c);   // fastPaste 是全局配置，直接落盘
            openRoot(p);
            return;
        }
        if (slot == 18) { saveWorking(p, s, null); openRoot(p); return; }
        if (slot == 25) { p.closeInventory(); plugin.getStartGUI().openStartMenu(p); return; }
        if (slot == 26) { openMain(p); return; }
        if (slot == 10) {
            Object cur = c.get("schematic.saveFormat", "sponge_v3");
            String next = "sponge_v3".equals(cur) ? "sponge_v2" : "sponge_v3";
            c.set("schematic.saveFormat", next);
            openRoot(p);
            return;
        }
        String path = switch (slot) {
            case 0 -> "lang";
            case 1 -> "msgPrefix";
            case 2 -> "scanAndRegisterNewRooms";
            case 9 -> "generateCooldown";
            default -> null;
        };
        if (path == null) return;
        if ("scanAndRegisterNewRooms".equals(path)) {
            c.set(path, !c.getBoolean(path, true));
            openRoot(p);
            return;
        }
        if ("generateCooldown".equals(path)) {
            beginInput(p,
                    LanguageManager.get(p, "editor.msg.enter-value-int", "field", path),
                    input -> {
                        try { c.set(path, Integer.parseInt(input)); }
                        catch (Exception ex) { MessageUtil.sendError(p, "editor.common.invalid-int"); }
                        openRoot(p);
                    },
                    () -> openRoot(p));
            return;
        }
        beginInput(p,
                LanguageManager.get(p, "editor.msg.enter-value", "field", path),
                input -> { c.set(path, input); openRoot(p); },
                () -> openRoot(p));
    }

    private void clickDungeonList(Player p, EditorHolder h, int slot) {
        if (slot == 0) { openDungeonList(p, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openDungeonList(p, h.pageIndex + 1); return; }
        if (slot == 52) { p.closeInventory(); plugin.getStartGUI().openStartMenu(p); return; }
        if (slot == 53) { openMain(p); return; }
        if (slot >= 9 && slot < 45) {
            ItemStack it = p.getOpenInventory().getTopInventory().getItem(slot);
            if (it != null && it.hasItemMeta() && it.getItemMeta() != null) {
                String name = ChatColor.stripColor(it.getItemMeta().getDisplayName());
                openDungeonEditor(p, name);
            }
        }
    }

    private void clickDungeonEditor(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName;
        switch (slot) {
            case 9  -> beginAddRoom(p, d);
            case 10 -> beginAddDoor(p, d);
            case 11 -> beginAddDecoration(p, d, null);
            case 12 -> beginAddChest(p, d);
            case 13 -> beginAddSpawn(p, d);
            case 14 -> beginAddCheckpoint(p, d);
            
            case 18 -> beginRemoveRoom(p, d);
            case 19 -> beginRemoveDoor(p, d);
            case 20 -> openDecoList(p, d, 0);
            case 21 -> beginRemoveChest(p, d);
            case 22 -> beginRemoveSpawn(p, d);
            case 23 -> beginRemoveCheckpoint(p, d);
            case 27 -> openConfigCat(p, d);
            case 28 -> {
                session(p).working.remove(d);
                MessageUtil.sendMessage(p, "editor.msg.reloaded-config");
                openDungeonEditor(p, d);
            }
            case 29 -> openRoomList(p, d, 0);
            case 30 -> handleResetToDefault(p, d);
            case 31 -> { plugin.scanAndRegisterRooms(d); openDungeonEditor(p, d); }
            case 32 -> openCodeFiles(p, d, "", 0);
            case 33 -> beginScriptPathInput(p, d);
            case 34 -> openObjective(p, d);
            case 35 -> beginInput(p,
                    LanguageManager.get(p, "objective.join-lore-input"),
                    in -> {
                        List<String> list = new ArrayList<>();
                        for (String s : in.split("\\|")) {
                            String t = s.trim();
                            if (!t.isEmpty()) list.add(t);
                        }
                        workingConfig(session(p), d).set("dungeonInstance.joinLore", list);
                        saveWorking(p, session(p), d);
                        MessageUtil.sendMessage(p, "objective.join-lore-saved",
                                "count", list.size());
                        openDungeonEditor(p, d);
                    },
                    () -> openDungeonEditor(p, d));
            case 36 -> beginHeightInput(p, d);
            case 37 -> openMythic(p, d);
            case 38 -> {
                boolean cur = com.him.dungeons.util.ConfigUtil.isSlimefunEnabled(workingConfig(session(p), d));
                workingConfig(session(p), d).set("dungeonInstance.slimefunEnabled", !cur);
                saveWorking(p, session(p), d);
                MessageUtil.sendMessage(p, "editor4.slimefun.toggled", "value", !cur);
                openDungeonEditor(p, d);
            }
            case 39 -> openPackGen(p, d);
            case 49 -> { p.closeInventory(); plugin.generateTestWorld(d, p); }
            case 50 -> {
                p.closeInventory();
                plugin.deleteTestWorld(d);
                MessageUtil.sendMessage(p, "editor.msg.test-world-deleted");
                Bukkit.getScheduler().runTaskLater(plugin, () -> openDungeonEditor(p, d), 5L);
            }
            case 51 -> { p.closeInventory(); plugin.startDungeon(p, d, "single"); }
            case 52 -> openDungeonList(p, 0);
            case 53 -> openMain(p);
            default -> { }
        }
    }

    private void clickConfigCat(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName;
        String section = switch (slot) {
            case 10 -> "root";
            case 11 -> "gen";
            case 12 -> "world";
            case 13 -> "player";
            case 14 -> "boss";
            case 15 -> "economy";
            case 16 -> "soft";
            default -> null;
        };
        if (section != null) { openConfigSection(p, d, section, 0); return; }
        if (slot == 26) openDungeonEditor(p, d);
    }

    // ==================== 通用 List 编辑器 ====================
    public void openListEditor(Player p, String dungeon, String configPath, int page) {
        openListEditor(p, dungeon, configPath, page, null);
    }

    public void openListEditor(Player p, String dungeon, String configPath, int page, String sourceSection) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, dungeon);
        List<String> list = new ArrayList<>(c.getStringList(configPath));
        String title = LanguageManager.get(p, "editor.title.list", "path", configPath);
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_LIST_EDITOR, dungeon, configPath, page, sourceSection),
                54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < list.size(); i++) {
            inv.setItem(9 + i, item(Material.PAPER,
                    LanguageManager.get(p, "editor.list-editor.entry", "index", start + i),
                    List.of(
                            LanguageManager.get(p, "editor.list-editor.entry-lore",
                                    "value", list.get(start + i)),
                            LanguageManager.get(p, "editor.common.click-delete"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.common.add"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    // ==================== 通用 Map 编辑器 ====================
    public void openMapEditor(Player p, String dungeon, String configPath, int page) {
        openMapEditor(p, dungeon, configPath, page, null);
    }

    public void openMapEditor(Player p, String dungeon, String configPath, int page, String sourceSection) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, dungeon);
        ConfigurationSection sec = c.getConfigurationSection(configPath);
        if (sec == null) sec = c.createSection(configPath);
        List<String> keys = new ArrayList<>(sec.getKeys(false));
        keys.sort(String::compareTo);
        String title = LanguageManager.get(p, "editor.title.map", "path", configPath);
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_MAP_EDITOR, dungeon, configPath, page, sourceSection),
                54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < keys.size(); i++) {
            String k = keys.get(start + i);
            Object v = sec.get(k);
            inv.setItem(9 + i, item(Material.PAPER,
                    LanguageManager.get(p, "editor.map-editor.entry", "key", k),
                    List.of(
                            LanguageManager.get(p, "editor.map-editor.entry-lore", "value", v),
                            LanguageManager.get(p, "editor.common.click-edit-delete"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.common.add"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickConfigSection(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, h.dungeonName);
        if (slot == 0) { openConfigCat(p, h.dungeonName); return; }
        if (slot == 8) {
            saveWorking(p, s, h.dungeonName);
            openConfigSection(p, h.dungeonName, h.contextKey, 0);
            return;
        }
        List<Field> fields = sectionFields().getOrDefault(h.contextKey, List.of());
        int idx = slot - 9;
        if (idx < 0 || idx >= fields.size()) return;
        Field f = fields.get(idx);
        Object v = c.get(f.path);
        String fieldName = LanguageManager.get(p, f.name);

        // ---- 0. 枚举型（三选一，循环切换）----
        if (isExplosionField(f.path)) {
            c.set(f.path, cycleExplosion(v == null ? null : v.toString()));
            openConfigSection(p, h.dungeonName, h.contextKey, 0);
            return;
        }
        if (f.path.endsWith("corridor.theme")) {
            c.set(f.path, CorridorBuilder.cycleTheme(v == null ? "stone" : v.toString()));
            openConfigSection(p, h.dungeonName, h.contextKey, 0);
            return;
        }

        // ---- 1. 白/黑名单模式：点击切换 white <-> black ----
        if (f.path.endsWith("ListType")) {
            String cur = v == null ? "white" : v.toString();
            String next = "white".equalsIgnoreCase(cur) ? "black" : "white";
            c.set(f.path, next);
            openConfigSection(p, h.dungeonName, h.contextKey, 0);
            return;
        }

        // ---- 2. 布尔（先按已知布尔键判断，配置缺省时也能左键切换）----
        if (isBooleanField(f.path) || v instanceof Boolean) {
            boolean cur = v instanceof Boolean b ? b : booleanDefault(f.path);
            c.set(f.path, !cur);
            openConfigSection(p, h.dungeonName, h.contextKey, 0);
            return;
        }

        // ---- GameRule 子页面 ----
        if (f.path.endsWith(".gameRules")) {
            openGameRules(p, h.dungeonName, 0);
            return;
        }

        // ---- 3. 配置节（Map）----
        ConfigurationSection sec = c.getConfigurationSection(f.path);
        if (sec != null || v instanceof ConfigurationSection
                || f.path.endsWith("vault") || f.path.endsWith("playerPoints")) {
            openMapEditor(p, h.dungeonName, f.path, 0, h.contextKey);
            return;
        }

        // ---- 4. 数字 ----
        if (v instanceof Integer || v instanceof Long) {
            beginInput(p,
                    LanguageManager.get(p, "editor.msg.enter-value-int", "field", fieldName),
                    in -> {
                        try { c.set(f.path, Long.parseLong(in)); }
                        catch (Exception ex) { MessageUtil.sendError(p, "editor.common.invalid-int"); }
                        openConfigSection(p, h.dungeonName, h.contextKey, 0);
                    },
                    () -> openConfigSection(p, h.dungeonName, h.contextKey, 0));
            return;
        }

        // ---- 5. 列表 ----
        if (v instanceof List || f.path.endsWith("Allow")
                || f.path.endsWith("Settings") || f.path.endsWith("Mobs")
                || f.path.endsWith("bossType") || f.path.endsWith("bossNbt")
                || f.path.endsWith("GenerateBlocks")
                || f.path.endsWith("consoleCommands")) {
            openListEditor(p, h.dungeonName, f.path, 0, h.contextKey);
            return;
        }

        // ---- 6. 字符串 / 兜底 ----
        beginInput(p,
                LanguageManager.get(p, "editor.msg.enter-value", "field", fieldName),
                in -> {
                    String val = in;
                    if (f.path.startsWith("dungeonInstance.corridor.") && in.trim().equals("-")) {
                        val = "";
                    }
                    c.set(f.path, val);
                    openConfigSection(p, h.dungeonName, h.contextKey, 0);
                },
                () -> openConfigSection(p, h.dungeonName, h.contextKey, 0));
    }

    // ==================== GameRule 设置 ====================

    private static final String GAMERULES_ROOT = "dungeonInstance.gameRules";

    /**
     * 服务端当前知道的全部 GameRule 名称：优先取 {@link World#getGameRules()}，
     * 高版本服务端新增、甚至 Bukkit API 枚举未收录的规则也会出现；无世界时回退枚举。
     */
    private List<String> allGameRuleNames() {
        World ref = gameruleRefWorld();
        Set<String> names = new TreeSet<>();
        if (ref != null) {
            try {
                String[] raw = ref.getGameRules();
                if (raw != null) {
                    for (String n : raw) {
                        if (n != null && !n.isBlank()) names.add(n);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (names.isEmpty()) {
            for (GameRule<?> r : GameRule.values()) names.add(r.getName());
        }
        return new ArrayList<>(names);
    }

    private World gameruleRefWorld() {
        return Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
    }

    /** 未配置时的基准值：优先服务端默认值，未知规则回退参考世界当前值。 */
    private String gameruleBaseValue(World ref, String name) {
        if (ref == null) return null;
        try {
            GameRule<?> typed = GameRule.getByName(name);
            if (typed != null) {
                Object d = ref.getGameRuleDefault(typed);
                return d == null ? null : String.valueOf(d);
            }
            return ref.getGameRuleValue(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isBooleanGameRule(String name, Object effective) {
        GameRule<?> typed = GameRule.getByName(name);
        if (typed != null) return typed.getType() == Boolean.class;
        String s = effective == null ? null : String.valueOf(effective);
        return "true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s);
    }

    private static boolean isTrue(Object v) {
        return v instanceof Boolean b ? b : "true".equalsIgnoreCase(String.valueOf(v));
    }

    private void openGameRules(Player p, String dungeon, int page) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, dungeon);
        ConfigurationSection sec = c.getConfigurationSection(GAMERULES_ROOT);
        List<String> rules = allGameRuleNames();
        int maxPage = Math.max(0, (rules.size() - 1) / 36);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.gamerules");
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_GAMERULES, dungeon, null, cur), 54, title);
        World ref = gameruleRefWorld();
        int start = cur * 36;
        for (int i = 0; i < 36 && start + i < rules.size(); i++) {
            String name = rules.get(start + i);
            Object stored = sec == null ? null : sec.get(name);
            boolean configured = stored != null;
            Object def = gameruleBaseValue(ref, name);
            Object effective = configured ? stored : def;
            boolean bool = isBooleanGameRule(name, effective);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.gamerules.value",
                    "value", String.valueOf(effective)));
            lore.add(LanguageManager.get(p, "editor.gamerules.source",
                    "source", LanguageManager.get(p, configured
                            ? "editor.gamerules.source-custom"
                            : "editor.gamerules.source-default")));
            lore.add(LanguageManager.get(p, "editor.gamerules.default",
                    "value", String.valueOf(def)));
            lore.add(LanguageManager.get(p, bool
                    ? "editor.gamerules.click-toggle"
                    : "editor.gamerules.click-input"));
            if (configured) {
                lore.add(LanguageManager.get(p, "editor.gamerules.right-reset"));
            }
            Material mat;
            if (bool) {
                mat = isTrue(effective) ? Material.LIME_DYE : Material.GRAY_DYE;
            } else {
                mat = Material.COMPARATOR;
            }
            inv.setItem(9 + i, item(mat, "&f" + name, lore));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.BARRIER,
                LanguageManager.get(p, "editor.gamerules.reset-all"),
                List.of(LanguageManager.get(p, "editor.gamerules.reset-all-lore"))));
        inv.setItem(49, item(Material.LIME_DYE,
                LanguageManager.get(p, "objective.save"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickGameRules(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        int page = h.pageIndex;
        if (slot == 0) { openGameRules(p, h.dungeonName, page - 1); return; }
        if (slot == 8) { openGameRules(p, h.dungeonName, page + 1); return; }
        if (slot == 49) {
            EditorSession s = session(p);
            saveWorking(p, s, h.dungeonName);
            openGameRules(p, h.dungeonName, page);
            return;
        }
        if (slot == 53) { openConfigSection(p, h.dungeonName, "world", 0); return; }
        if (slot == 45) {
            EditorSession s = session(p);
            FileConfiguration c = workingConfig(s, h.dungeonName);
            c.set(GAMERULES_ROOT, null);
            MessageUtil.sendMessage(p, "editor.gamerules.reset-all-done");
            openGameRules(p, h.dungeonName, 0);
            return;
        }
        if (slot < 9 || slot >= 45) return;
        List<String> rules = allGameRuleNames();
        int idx = page * 36 + (slot - 9);
        if (idx < 0 || idx >= rules.size()) return;

        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, h.dungeonName);
        String name = rules.get(idx);
        String path = GAMERULES_ROOT + "." + name;

        if (e.isRightClick() || e.isShiftClick()) {
            c.set(path, null);
            MessageUtil.sendMessage(p, "editor.gamerules.reset-one", "rule", name);
            openGameRules(p, h.dungeonName, page);
            return;
        }

        World ref = gameruleRefWorld();
        Object stored = c.get(path);
        Object base = gameruleBaseValue(ref, name);
        Object effective = stored != null ? stored : base;

        if (isBooleanGameRule(name, effective)) {
            boolean next = !isTrue(effective);
            boolean typedBool = GameRule.getByName(name) != null;
            c.set(path, typedBool ? Boolean.valueOf(next) : String.valueOf(next));
            openGameRules(p, h.dungeonName, page);
            return;
        }

        String current = stored == null ? "" : String.valueOf(stored);
        beginInput(p,
                LanguageManager.get(p, "editor.gamerules.enter-int",
                        "rule", name, "value", current),
                in -> {
                    try {
                        c.set(path, Integer.parseInt(in.trim()));
                        openGameRules(p, h.dungeonName, page);
                    } catch (NumberFormatException ex) {
                        MessageUtil.sendError(p, "editor.common.invalid-int");
                        openGameRules(p, h.dungeonName, page);
                    }
                },
                () -> openGameRules(p, h.dungeonName, page));
    }

    private void clickRoomList(Player p, EditorHolder h, int slot) {
        if (slot == 0) { openRoomList(p, h.dungeonName, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openRoomList(p, h.dungeonName, h.pageIndex + 1); return; }
        if (slot == 52) { openDungeonEditor(p, h.dungeonName); return; }
        if (slot == 53) { openMain(p); return; }
        if (slot >= 9 && slot < 45) {
            ItemStack it = p.getOpenInventory().getTopInventory().getItem(slot);
            if (it != null && it.getItemMeta() != null) {
                String key = ChatColor.stripColor(it.getItemMeta().getDisplayName());
                openRoomConfig(p, h.dungeonName, key);
            }
        }
    }

    /** 房间 min/max 生成次数（写入房间 yml） */
    private void editRoomCount(Player p, String dungeon, String base, boolean min) {
        File f = roomFileSingle(dungeon, base);
        if (f == null) {
            MessageUtil.sendError(p, "editor.msg.file-read-fail", "error", base);
            openRoomConfig(p, dungeon, base);
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        String key = min ? "minCount" : "maxCount";
        String msgKey = min ? "editor2.msg.enter-min-count" : "editor2.msg.enter-max-count";
        int current = y.contains(key) ? y.getInt(key) : 0;
        beginInput(p,
                LanguageManager.get(p, msgKey, "value", current),
                in -> {
                    try {
                        if ("-".equals(in.trim())) {
                            y.set(key, null);
                            y.save(f);
                            RoomConfigReader.invalidate(dungeon);
                            MessageUtil.sendMessage(p, "editor2.msg.count-set",
                                    "key", key, "value", "-");
                            openRoomConfig(p, dungeon, base);
                            return;
                        }
                        int v = Integer.parseInt(in.trim());
                        if (v < 0) throw new NumberFormatException();
                        y.set(key, v);
                        y.save(f);
                        RoomConfigReader.invalidate(dungeon);
                        MessageUtil.sendMessage(p, "editor2.msg.count-set",
                                "key", key, "value", v);
                    } catch (Exception ex) {
                        MessageUtil.sendError(p, "editor2.msg.invalid-number");
                    }
                    openRoomConfig(p, dungeon, base);
                },
                () -> openRoomConfig(p, dungeon, base));
    }

    // ==================== MythicMobs 适配 ====================
    public void openMythic(Player p, String dungeon) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, dungeon);
        migrateLegacyMythic(dungeon, c);
        String title = LanguageManager.get(p, "editor3.title.mythic");
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_MYTHIC, dungeon, null, 0), 54, title);

        boolean enabled = com.him.dungeons.util.ConfigUtil.isMythicMobsEnabled(c);
        inv.setItem(10, item(enabled ? Material.NETHER_STAR : Material.GRAY_DYE,
                LanguageManager.get(p, "editor3.mythic.enabled"),
                List.of(LanguageManager.get(p, enabled ? "editor3.mythic.on" : "editor3.mythic.off"))));
        inv.setItem(11, item(Material.SKELETON_SKULL,
                LanguageManager.get(p, "editor3.mythic.boss-mob"),
                List.of(LanguageManager.get(p, "editor3.mythic.value",
                                "value", com.him.dungeons.util.ConfigUtil.getMythicBossMob(c)),
                        LanguageManager.get(p, "editor3.mythic.click-input"))));
        inv.setItem(12, item(Material.EXPERIENCE_BOTTLE,
                LanguageManager.get(p, "editor3.mythic.boss-level"),
                List.of(LanguageManager.get(p, "editor3.mythic.value",
                                "value", com.him.dungeons.util.ConfigUtil.getMythicBossLevel(c)),
                        LanguageManager.get(p, "editor3.mythic.click-input"))));
        boolean onEnter = com.him.dungeons.util.ConfigUtil.isMythicSpawnOnEnter(c);
        inv.setItem(13, item(onEnter ? Material.LEVER : Material.GRAY_DYE,
                LanguageManager.get(p, "editor3.mythic.spawn-on-enter"),
                List.of(LanguageManager.get(p, onEnter ? "editor3.mythic.on" : "editor3.mythic.off"))));

        List<String> lore = new ArrayList<>();
        List<Map<?, ?>> rules = com.him.dungeons.util.ConfigUtil.getMythicRoomSpawns(c);
        for (Map<?, ?> r : rules) {
            lore.add(LanguageManager.get(p, "editor3.mythic.rule",
                    "room", r.get("room"), "mob", r.get("mob"),
                    "level", r.get("level"), "chance", r.get("chance"), "max", r.get("max")));
        }
        lore.add(LanguageManager.get(p, "editor3.mythic.rule-click"));
        inv.setItem(19, item(Material.ZOMBIE_HEAD,
                LanguageManager.get(p, "editor3.mythic.add-rule"), lore));
        inv.setItem(28, item(Material.BARRIER,
                LanguageManager.get(p, "editor3.mythic.clear-rules"), null));
        inv.setItem(20, item(Material.COMPASS,
                LanguageManager.get(p, "editor5.mythic.set-spawn"),
                List.of(LanguageManager.get(p, "editor5.mythic.set-spawn-lore"))));

        inv.setItem(45, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-edit"), null));
        inv.setItem(53, item(Material.LIME_DYE,
                LanguageManager.get(p, "objective.save"), null));
        p.openInventory(inv);
    }

    /** 把旧的 useMythicMobs / useMythicMobForBoss / mythicMobBossName 迁移到统一的 mythicMobs 段 */
    private void migrateLegacyMythic(String dungeon, FileConfiguration c) {
        ConfigurationSection inst = c.getConfigurationSection("dungeonInstance");
        if (inst == null) return;
        boolean changed = false;
        ConfigurationSection mm = inst.getConfigurationSection("mythicMobs");
        if (mm == null) {
            c.set("dungeonInstance.mythicMobs.enabled",
                    inst.getBoolean("useMythicMobs", false) || inst.getBoolean("useMythicMobForBoss", false));
            mm = inst.getConfigurationSection("mythicMobs");
            changed = true;
        }
        if (!mm.contains("enabled")) {
            c.set("dungeonInstance.mythicMobs.enabled",
                    inst.getBoolean("useMythicMobs", false) || inst.getBoolean("useMythicMobForBoss", false));
            changed = true;
        }
        if (!mm.contains("bossMob")) {
            String legacy = inst.getString("mythicMobBossName", "");
            if (legacy != null && !legacy.isEmpty()) {
                c.set("dungeonInstance.mythicMobs.bossMob", legacy);
                changed = true;
            }
        }
        if (!mm.contains("bossLevel")) { c.set("dungeonInstance.mythicMobs.bossLevel", 1); changed = true; }
        if (!mm.contains("spawnOnEnter")) { c.set("dungeonInstance.mythicMobs.spawnOnEnter", true); changed = true; }
        if (!mm.contains("roomSpawns")) { c.set("dungeonInstance.mythicMobs.roomSpawns", new ArrayList<>()); changed = true; }
        if (changed) {
            com.him.dungeons.util.ConfigUtil.saveDungeonConfig(dungeon, c);
        }
    }

    private void clickMythic(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        String d = h.dungeonName;
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, d);
        switch (slot) {
            case 10 -> {
                boolean cur = com.him.dungeons.util.ConfigUtil.isMythicMobsEnabled(c);
                c.set("dungeonInstance.mythicMobs.enabled", !cur);
                saveWorking(p, s, d);
                openMythic(p, d);
            }
            case 11 -> beginInput(p,
                    LanguageManager.get(p, "editor3.mythic.input-boss"),
                    in -> {
                        c.set("dungeonInstance.mythicMobs.bossMob", in.trim());
                        saveWorking(p, s, d);
                        openMythic(p, d);
                    },
                    () -> openMythic(p, d));
            case 12 -> beginInput(p,
                    LanguageManager.get(p, "editor3.mythic.input-level"),
                    in -> {
                        try {
                            c.set("dungeonInstance.mythicMobs.bossLevel",
                                    Math.max(1, Integer.parseInt(in.trim())));
                            saveWorking(p, s, d);
                        } catch (Exception ex) {
                            MessageUtil.sendError(p, "editor.msg.invalid-number");
                        }
                        openMythic(p, d);
                    },
                    () -> openMythic(p, d));
            case 13 -> {
                boolean cur = com.him.dungeons.util.ConfigUtil.isMythicSpawnOnEnter(c);
                c.set("dungeonInstance.mythicMobs.spawnOnEnter", !cur);
                saveWorking(p, s, d);
                openMythic(p, d);
            }
            case 19 -> beginInput(p,
                    LanguageManager.get(p, "editor3.mythic.input-rule"),
                    in -> {
                        String[] p2 = in.trim().split("[\\s,，]+");
                        if (p2.length >= 2) {
                            Map<String, Object> rule = new LinkedHashMap<>();
                            rule.put("room", p2[0]);
                            rule.put("mob", p2[1]);
                            rule.put("level", p2.length > 2 ? p2[2] : "1");
                            rule.put("chance", p2.length > 3 ? p2[3] : "1.0");
                            rule.put("max", p2.length > 4 ? p2[4] : "1");
                            List<Map<?, ?>> rules = new ArrayList<>(
                                    com.him.dungeons.util.ConfigUtil.getMythicRoomSpawns(c));
                            rules.add(rule);
                            c.set("dungeonInstance.mythicMobs.roomSpawns", rules);
                            saveWorking(p, s, d);
                            MessageUtil.sendMessage(p, "editor3.mythic.rule-added",
                                    "mob", p2[1]);
                        } else {
                            MessageUtil.sendError(p, "editor3.mythic.bad-rule");
                        }
                        openMythic(p, d);
                    },
                    () -> openMythic(p, d));
            case 28 -> {
                c.set("dungeonInstance.mythicMobs.roomSpawns", new ArrayList<>());
                saveWorking(p, s, d);
                openMythic(p, d);
            }
            case 20 -> setMythicSpawnPoint(p, d);
            case 45 -> openDungeonEditor(p, d);
            case 53 -> { saveWorking(p, s, d); openDungeonEditor(p, d); }
            default -> { }
        }
    }

    /** 用玩家当前站位（需在房间内）设置该房间的刷怪点 */
    private void setMythicSpawnPoint(Player p, String dungeon) {
        com.him.dungeons.util.RoomInstance room = com.him.dungeons.api.DungeonAPI.currentRoom(p);
        if (room == null) {
            MessageUtil.sendError(p, "editor5.mythic.no-room");
            openMythic(p, dungeon);
            return;
        }
        int x = p.getLocation().getBlockX() - room.anchor.getBlockX();
        int y = p.getLocation().getBlockY() - room.anchor.getBlockY();
        int z = p.getLocation().getBlockZ() - room.anchor.getBlockZ();
        File f = new File(plugin.getDataFolder(), dungeon + "/rooms/" + room.baseName + ".yml");
        if (!f.exists()) {
            MessageUtil.sendError(p, "editor5.mythic.no-room-file", "file", room.baseName);
            openMythic(p, dungeon);
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(f);
        yml.set("spawn", List.of(x, y, z));
        try {
            yml.save(f);
            RoomConfigReader.invalidate(dungeon);
            MessageUtil.sendMessage(p, "editor5.mythic.spawn-set",
                    "room", room.baseName, "x", x, "y", y, "z", z);
        } catch (Exception ex) {
            MessageUtil.sendError(p, "editor.msg.file-read-fail", "error", ex.getMessage());
        }
        openMythic(p, dungeon);
    }

    /** 实例生成高度限制（minHeight / maxHeight） */
    private void beginHeightInput(Player p, String dungeon) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, dungeon);
        beginInput(p,
                LanguageManager.get(p, "editor2.msg.enter-height",
                        "min", c.contains("dungeonInstance.minHeight") ? c.getInt("dungeonInstance.minHeight")
                                : c.contains("dungeonInstance.maxHeight") ? c.getInt("dungeonInstance.maxHeight") : 0),
                in -> {
                    String trimmed = in.trim();
                    if (trimmed.isEmpty() || "-".equals(trimmed)) {
                        c.set("dungeonInstance.minHeight", null);
                        c.set("dungeonInstance.maxHeight", null);
                        saveWorking(p, s, dungeon);
                        openDungeonEditor(p, dungeon);
                        return;
                    }
                    String[] parts = trimmed.split("[\\s,，]+");
                    try {
                        if (parts.length >= 2) {
                            int mn = Integer.parseInt(parts[0]);
                            int mx = Integer.parseInt(parts[1]);
                            if (mn > mx) throw new NumberFormatException();
                            c.set("dungeonInstance.minHeight", mn);
                            c.set("dungeonInstance.maxHeight", mx);
                        } else if (parts.length == 1) {
                            int v = Integer.parseInt(parts[0]);
                            c.set("dungeonInstance.minHeight", v);
                            c.set("dungeonInstance.maxHeight", v);
                        } else {
                            throw new NumberFormatException();
                        }
                        saveWorking(p, s, dungeon);
                        MessageUtil.sendMessage(p, "editor2.msg.height-set",
                                "min", c.getInt("dungeonInstance.minHeight"),
                                "max", c.getInt("dungeonInstance.maxHeight"));
                    } catch (Exception ex) {
                        MessageUtil.sendError(p, "editor2.msg.invalid-number");
                    }
                    openDungeonEditor(p, dungeon);
                },
                () -> openDungeonEditor(p, dungeon));
    }

    private void clickRoomConfig(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName, base = h.contextKey;
        switch (slot) {
            case 7 -> editRoomCount(p, d, base, true);
            case 8 -> editRoomCount(p, d, base, false);
            case 0 -> {
                EditorSession s = session(p);
                FileConfiguration c = workingConfig(s, d);
                beginInput(p,
                        LanguageManager.get(p, "editor.msg.enter-weight"),
                        in -> {
                            try {
                                c.set("dungeonInstance.structureChoose." + base, Integer.parseInt(in));
                                saveWorking(p, s, d);
                            } catch (Exception ex) { }
                            openRoomConfig(p, d, base);
                        },
                        () -> openRoomConfig(p, d, base));
            }
            case 1 -> {
                // 编辑 type：直接输入字符串
                beginInput(p,
                    LanguageManager.get(p, "editor.msg.enter-room-type"),
                    in -> { writeRoomType(d, base, in.trim()); openRoomConfig(p, d, base); },
                    () -> openRoomConfig(p, d, base));
                }
            case 2 -> toggleUse(p, d, base, "inStart");
            case 3 -> toggleUse(p, d, base, "inMainPath");
            case 4 -> toggleUse(p, d, base, "inBranch");
            case 5 -> toggleUse(p, d, base, "inBoss");
            case 6 -> toggleUse(p, d, base, "inFallback");
            case 9  -> openDoorList(p, d, base, 0);
            case 10 -> openChestList(p, d, base, 0);
            case 11 -> openSpawnOrCheckpoint(p, d, base, false);
            case 12 -> openSpawnOrCheckpoint(p, d, base, true);
            case 13 -> beginAddDecoration(p, d, base);
            case 14 -> openRoomDecoList(p, d, base, 0);
            case 15 -> openDoorConnectList(p, d, base, 0);
            case 26 -> openRoomList(p, d, 0);
        }
    }
    private void beginAddDecoration(Player p, String dungeon, String baseName) {
        EditorSession s = session(p);
        
        // 1. 如果没有指定房间名，先让玩家输入房间名
        if (baseName == null || baseName.isEmpty()) {
            beginInput(p, 
                "§e请输入要添加装饰的房间路径（例如 combat/myCombat）：", 
                in -> {
                    String bName = in.trim();
                    if (bName.isEmpty()) { openDungeonEditor(p, dungeon); return; }
                    beginAddDecoration(p, dungeon, bName);
                }, 
                () -> openDungeonEditor(p, dungeon)
            );
            return;
        }

        // 2. 检查锚点是否锁定
        if (s.anchorX == Integer.MIN_VALUE) {
            MessageUtil.sendError(p, "§c锚点未锁定！请先用木镐框选整个主房间，再添加装饰！");
            openDungeonEditor(p, dungeon);
            return;
        }

        // 3. 输入装饰参数
        beginInput(p, 
            "§e请输入装饰配置（格式：ID 概率 是否替换，例如：pillar 50 true）", 
            input -> {
                String[] parts = input.trim().split("\\s+");
                if (parts.length < 2) {
                    MessageUtil.sendError(p, "§c格式错误！操作取消。");
                    openRoomConfig(p, dungeon, baseName);
                    return;
                }
                
                String decoId = parts[0];
                double prob;
                try { prob = Double.parseDouble(parts[1]); }
                catch (Exception e) { MessageUtil.sendError(p, "§c概率必须是数字！"); openRoomConfig(p, dungeon, baseName); return; }
                
                boolean replace = parts.length >= 3 && Boolean.parseBoolean(parts[2]);

                // 4. 进入框选模式
                p.closeInventory();
                s.editingDecoration = true;
                
                // ★ 备份大选区
                s.savedSelection = SelectionManager.getSelection(p.getUniqueId());
                
                // ★ 仅清空选区，不清理白框实体
                SelectionManager.clear(p.getUniqueId());
                
                p.sendMessage(LanguageManager.getPrefix() + "§a已进入装饰框选模式！");
                p.sendMessage(LanguageManager.getPrefix() + "§e请使用木镐框选你要作为该装饰的小结构。");
                p.sendMessage(LanguageManager.getPrefix() + "§7框选完成后，输入 §fconfirm §7保存，或输入 §fcancel §7取消。");
                p.sendMessage(LanguageManager.getPrefix() + "§7(基准锚点已锁定: " + s.anchorX + "," + s.anchorY + "," + s.anchorZ + ")");

                // 5. 等待确认
                pendingInputs.put(p.getUniqueId(), new PendingInput(
                    confirmMsg -> {
                        s.editingDecoration = false;
                        if (!confirmMsg.equalsIgnoreCase("confirm")) {
                            MessageUtil.sendMessage(p, "§7已取消添加装饰。");
                            restoreSelection(p, s);
                            openRoomConfig(p, dungeon, baseName);
                            return;
                        }
                        
                        SelectionManager.Selection decoSel = SelectionManager.getSelection(p.getUniqueId());
                        if (decoSel == null) {
                            MessageUtil.sendError(p, "§c选区为空！操作取消。");
                            restoreSelection(p, s);
                            openRoomConfig(p, dungeon, baseName);
                            return;
                        }

                        // 计算相对坐标
                        int relX = decoSel.minX - s.anchorX;
                        int relY = decoSel.minY - s.anchorY;
                        int relZ = decoSel.minZ - s.anchorZ;

                        Map<String, Object> newDeco = new LinkedHashMap<>();
                        newDeco.put("id", decoId);
                        newDeco.put("structure", decoId);
                        newDeco.put("probability", prob);
                        newDeco.put("pos", Arrays.asList(relX, relY, relZ));
                        newDeco.put("replace", replace);

                        // 保存为 .schem 文件
                        File decoFolder = new File(plugin.getDataFolder(), dungeon + "/decorations");
                        decoFolder.mkdirs();
                        File targetSchem = new File(decoFolder, decoId + ".schem");
                        
                        int saveFormat = ConfigUtil.getSchematicSaveFormat();
                        com.him.dungeons.schematic.AsyncSchematicSaver.saveAsync(decoSel, targetSchem, saveFormat, success -> {
                            
                            if (!success) {
                                MessageUtil.sendError(p, "§c结构保存失败！请检查控制台。");
                                restoreSelection(p, s);
                                openRoomConfig(p, dungeon, baseName);
                                return;
                            }

                            // 写入房间的 YAML
                            File configFile = roomFileSingle(dungeon, baseName);
                            YamlConfiguration yaml = configFile.exists() ? YamlConfiguration.loadConfiguration(configFile) : new YamlConfiguration();
                            
                            List<Map<?, ?>> rawDecos = yaml.getMapList("decorations");
                            List<Map<String, Object>> newDecos = new ArrayList<>();
                            for (Map<?, ?> m : rawDecos) {
                                Map<String, Object> copy = new LinkedHashMap<>();
                                for (Map.Entry<?, ?> entry : m.entrySet()) {
                                    copy.put(String.valueOf(entry.getKey()), entry.getValue());
                                }
                                newDecos.add(copy);
                            }
                            
                            newDecos.add(newDeco);
                            yaml.set("decorations", newDecos);
                            
                            try {
                                yaml.save(configFile);
                                RoomConfigReader.invalidate(dungeon);
                                MessageUtil.sendMessage(p, "§a装饰添加成功！");
                                MessageUtil.sendMessage(p, "§7相对坐标: [" + relX + ", " + relY + ", " + relZ + "]");
                            } catch (Exception e) {
                                MessageUtil.sendError(p, "§cYAML保存失败: " + e.getMessage());
                            }
                            
                            restoreSelection(p, s);
                            openRoomConfig(p, dungeon, baseName);
                        });
                    },
                    () -> {
                        s.editingDecoration = false;
                        restoreSelection(p, s);
                        openRoomConfig(p, dungeon, baseName);
                    }
                ));
            }, 
            () -> {
                restoreSelection(p, s);
                openRoomConfig(p, dungeon, baseName);
            }
        );
    }

    /** 恢复大选区及白框 */
    private void restoreSelection(Player p, EditorSession s) {
        if (s.savedSelection != null) {
            SelectionManager.setPos1(p.getUniqueId(), s.savedSelection.pos1);
            SelectionManager.setPos2(p.getUniqueId(), s.savedSelection.pos2);
            plugin.getDebugVisualizer().showSelection(p, s.savedSelection, Material.WHITE_STAINED_GLASS);
            s.savedSelection = null;
        } else {
            // 如果没有备份，至少要把黄框清掉
            plugin.getDebugVisualizer().clearDeco(p); 
        }
    }
/** 单文件写 type；若文件不存在则创建（不破坏旧 _door 等文件） */
private void writeRoomType(String dungeon, String baseName, String type) {
    File f = roomFileSingle(dungeon, baseName);
    YamlConfiguration y = f.exists()
            ? YamlConfiguration.loadConfiguration(f)
            : new YamlConfiguration();
    y.set("type", type);
    try {
        f.getParentFile().mkdirs();
        y.save(f);
        RoomConfigReader.invalidate(dungeon);
    } catch (Exception ignored) {}
}

/** 切换 use 开关 */
private void toggleUse(Player p, String dungeon, String baseName, String field) {
    File f = roomFileSingle(dungeon, baseName);
    YamlConfiguration y = f.exists()
            ? YamlConfiguration.loadConfiguration(f)
            : new YamlConfiguration();
    boolean cur = y.getBoolean("use." + field, true);
    y.set("use." + field, !cur);
    try {
        f.getParentFile().mkdirs();
        y.save(f);
        RoomConfigReader.invalidate(dungeon);
    } catch (Exception ignored) {}
    openRoomConfig(p, dungeon, baseName);
}

private File roomFileSingle(String dungeon, String baseName) {
    File rooms = new File(plugin.getDataFolder(), dungeon + "/rooms");
    return new File(rooms, baseName.replace('/', File.separatorChar) + ".yml");
}
    private void clickDoorList(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName, base = h.contextKey;
        if (slot == 0) { openDoorList(p, d, base, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openDoorList(p, d, base, h.pageIndex + 1); return; }
        if (slot == 45) {
            org.bukkit.block.Block target = p.getTargetBlockExact(5);
            if (target == null) { MessageUtil.sendError(p, "editor.msg.target-block"); return; }
            int[] origin = originOf(p);
            if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("x", target.getX() - origin[0]);
            entry.put("y", target.getY() - origin[1]);
            entry.put("z", target.getZ() - origin[2]);
            entry.put("facing", playerFacing(p));
            entry.put("type", "default");
            entry.put("weight", 10);
List<Map<?, ?>> doorList = new ArrayList<>(readDoorMaps(d, base));
doorList.add(entry);
writeDoorMaps(d, base, doorList);
            RoomConfigReader.invalidate(d);
            openDoorList(p, d, base, h.pageIndex);
            return;
        }
        if (slot == 53) { openRoomConfig(p, d, base); return; }
        if (slot >= 9 && slot < 45) openSingleDoor(p, d, base, h.pageIndex * 36 + (slot - 9));
    }

    private void clickSingleDoor(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        String[] parts = h.contextKey.split("#");
        String d = h.dungeonName, base = parts[0];
        int idx = Integer.parseInt(parts[1]);
        List<Map<?, ?>> doors = readDoorMaps(d, base);
        if (idx < 0 || idx >= doors.size()) { openDoorList(p, d, base, 0); return; }
        @SuppressWarnings("unchecked")
        Map<String, Object> m = new LinkedHashMap<>((Map<String, Object>) doors.get(idx));

        switch (slot) {
            case 10, 11, 12 -> {
                String key = slot == 10 ? "x" : slot == 11 ? "y" : "z";
                beginInput(p,
                        LanguageManager.get(p, "editor.msg.enter-value-int", "field", key),
                        in -> {
                            try { m.put(key, Integer.parseInt(in)); saveDoorAt(d, base, idx, m); }
                            catch (Exception ex) { }
                            openSingleDoor(p, d, base, idx);
                        },
                        () -> openSingleDoor(p, d, base, idx));
            }
            case 13 -> {
                String[] order = {"x+", "z+", "x-", "z-", "y+", "y-"};
                String cur = String.valueOf(m.getOrDefault("facing", "x+"));
                int i = 0;
                for (int j = 0; j < order.length; j++) if (order[j].equals(cur)) { i = (j + 1) % order.length; break; }
                m.put("facing", order[i]);
                saveDoorAt(d, base, idx, m);
                openSingleDoor(p, d, base, idx);
            }
            case 14 -> {
                String[] order = {"default", "stairs", "fallback", "door", "arch"};
                String cur = String.valueOf(m.getOrDefault("type", "default"));
                int i = 0;
                for (int j = 0; j < order.length; j++) if (order[j].equals(cur)) { i = (j + 1) % order.length; break; }
                m.put("type", order[i]);
                saveDoorAt(d, base, idx, m);
                openSingleDoor(p, d, base, idx);
            }
            case 15 -> beginInput(p,
                    LanguageManager.get(p, "editor.msg.enter-weight"),
                    in -> {
                        try { m.put("weight", Integer.parseInt(in)); saveDoorAt(d, base, idx, m); }
                        catch (Exception ex) { }
                        openSingleDoor(p, d, base, idx);
                    },
                    () -> openSingleDoor(p, d, base, idx));
            case 17 -> openDoorConnectDetail(p, d, base, idx);
            case 21 -> {
List<Map<?, ?>> list = new ArrayList<>(readDoorMaps(d, base));
list.remove(idx);
writeDoorMaps(d, base, list);
            }
            case 26 -> openDoorList(p, d, base, 0);
        }
    }
private void saveDoorAt(String d, String base, int idx, Map<String, Object> m) {
    List<Map<?, ?>> list = new ArrayList<>(readDoorMaps(d, base));
    if (idx < 0 || idx >= list.size()) return;
    list.set(idx, m);
    writeDoorMaps(d, base, list);
}

    private void clickChestList(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName, base = h.contextKey;
        if (slot == 0) { openChestList(p, d, base, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openChestList(p, d, base, h.pageIndex + 1); return; }
        if (slot == 45) {
            org.bukkit.block.Block target = p.getTargetBlockExact(5);
            if (target == null) { MessageUtil.sendError(p, "editor.msg.target-block"); return; }
            int[] origin = originOf(p);
            if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("pos", Arrays.asList(
                    target.getX() - origin[0],
                    target.getY() - origin[1],
                    target.getZ() - origin[2]));
            entry.put("loot", "50 DIAMOND 1");
List<Map<?, ?>> chestList = new ArrayList<>(readChestMaps(d, base));
chestList.add(entry);
writeChestMaps(d, base, chestList);
            openChestList(p, d, base, h.pageIndex);
            return;
        }
        if (slot == 53) { openRoomConfig(p, d, base); return; }
        if (slot >= 9 && slot < 45) openSingleChest(p, d, base, h.pageIndex * 36 + (slot - 9));
    }

    private void clickSingleChest(Player p, EditorHolder h, int slot) {
        String[] parts = h.contextKey.split("#");
        String d = h.dungeonName, base = parts[0];
        int idx = Integer.parseInt(parts[1]);
List<Map<?, ?>> chests = new ArrayList<>(readChestMaps(d, base));
        if (idx < 0 || idx >= chests.size()) { openChestList(p, d, base, 0); return; }
        @SuppressWarnings("unchecked")
        Map<String, Object> m = new LinkedHashMap<>((Map<String, Object>) chests.get(idx));
        switch (slot) {
            case 13 -> {
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (hand.getType() == Material.AIR) {
                    MessageUtil.sendError(p, "editor.msg.chest-need-hand");
                    return;
                }
                m.put("loot", "50 " + hand.getType().name() + " " + hand.getAmount());
                chests.set(idx, m);
chests.set(idx, m);
writeChestMaps(d, base, chests);
                openSingleChest(p, d, base, idx);
            }
            case 21 -> {
List<Map<?, ?>> list = new ArrayList<>(chests);
list.remove(idx);
writeChestMaps(d, base, list);
                openChestList(p, d, base, 0);
            }
            case 26 -> openChestList(p, d, base, 0);
        }
        RoomConfigReader.invalidate(d);   
    }

private void clickSpawnOrCheckpoint(Player p, EditorHolder h, int slot) {
    boolean cp = P_CHECKPOINT.equals(h.pageId);
    String d = h.dungeonName, base = h.contextKey;

    if (slot == 13) {
        int[] origin = originOf(p);
        if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
        Location loc = p.getLocation();
        writeSpawnVec(d, base,
                loc.getBlockX() - origin[0],
                loc.getBlockY() - origin[1],
                loc.getBlockZ() - origin[2],
                cp);
        MessageUtil.sendMessage(p, "editor.msg.coord-updated");
        openSpawnOrCheckpoint(p, d, base, cp);
        return;
    }
    if (slot == 26) { openRoomConfig(p, d, base); return; }
}

    private void clickCodeFiles(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        String d = h.dungeonName;
        String rel = h.contextKey == null ? "" : h.contextKey;
        if (slot == 0) { openCodeFiles(p, d, rel, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openCodeFiles(p, d, rel, h.pageIndex + 1); return; }
        if (slot == 52) {
            if (rel.isEmpty()) openDungeonEditor(p, d);
            else openCodeFiles(p, d, rel.contains("/") ? rel.substring(0, rel.lastIndexOf('/')) : "", 0);
            return;
        }
        if (slot == 53) { openDungeonEditor(p, d); return; }
        if (slot == 47) { openCodeFiles(p, d, rel, h.pageIndex); return; }
        if (slot == 45) { beginCreateScript(p, d, rel); return; }
        if (slot == 46) { beginDeleteScript(p, d, rel); return; }
        if (slot >= 9 && slot < 45) {
            ItemStack it = p.getOpenInventory().getTopInventory().getItem(slot);
            if (it == null || it.getItemMeta() == null) return;
            String name = ChatColor.stripColor(it.getItemMeta().getDisplayName());
            String newRel = rel.isEmpty() ? name : rel + "/" + name;
            File base = new File(plugin.getDataFolder(), d + "/code");
            File f = new File(base, newRel);
            if (f.isDirectory()) {
                openCodeFiles(p, d, newRel, 0);
                return;
            }
            // 右键：切换权限层级
            if (e != null && e.isRightClick()) {
                SecurityLevel next = ScriptLevelStore.get().cycle(f);
                MessageUtil.sendMessage(p, "editor.code-files.level-set",
                        "file", newRel, "level", next.name().toLowerCase());
                openCodeFiles(p, d, rel, h.pageIndex);
                return;
            }
            // 左键：打开书本编辑
            ScriptEditorListener editor = plugin.getScriptEditor();
            if (editor == null || !himdslAvailable()) {
                MessageUtil.sendError(p, "script.unavailable");
                return;
            }
            editor.openEditor(p, base, newRel, d);
        }
    }

    private boolean himdslAvailable() {
        return com.him.dungeons.himdsl.HimDslBridge.isAvailable();
    }

    /** 新建脚本：输入文件名 → 建空文件 → 打开书本 */
    private void beginCreateScript(Player p, String dungeon, String rel) {
        if (!ScriptEditorListener.canEdit(p)) {
            MessageUtil.sendError(p, "script.no-permission");
            return;
        }
        File base = new File(plugin.getDataFolder(), dungeon + "/code");
        beginInput(p,
                LanguageManager.get(p, "editor.msg.enter-script-name", "dir", base.getPath()),
                in -> {
                    String name = ScriptEditorListener.normalizePath(in);
                    if (name == null) {
                        MessageUtil.sendError(p, "script.bad-path");
                        openCodeFiles(p, dungeon, rel, 0);
                        return;
                    }
                    if (!name.toLowerCase().endsWith(".himdsl")) name = name + ".himdsl";
                    File target = new File(base, name);
                    if (target.exists()) {
                        MessageUtil.sendError(p, "editor.code-files.exists", "file", name);
                        openCodeFiles(p, dungeon, rel, 0);
                        return;
                    }
                    File parent = target.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        MessageUtil.sendError(p, "editor.msg.file-read-fail", "error", parent.getPath());
                        return;
                    }
                    try {
                        java.nio.file.Files.write(target.toPath(),
                                ("// " + name + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    } catch (Exception ex) {
                        MessageUtil.sendError(p, "editor.msg.file-read-fail", "error", ex.getMessage());
                        return;
                    }
                    MessageUtil.sendMessage(p, "editor.code-files.created", "file", name);
                    if (plugin.getScriptEditor() != null) {
                        plugin.getScriptEditor().openEditor(p, base, name, dungeon);
                    }
                },
                () -> openCodeFiles(p, dungeon, rel, 0));
    }

    /** 删除脚本：输入路径 → 输入 confirm 确认 */
    private void beginDeleteScript(Player p, String dungeon, String rel) {
        if (!ScriptEditorListener.canEdit(p)) {
            MessageUtil.sendError(p, "script.no-permission");
            return;
        }
        File base = new File(plugin.getDataFolder(), dungeon + "/code");
        beginInput(p,
                LanguageManager.get(p, "editor.msg.enter-script-delete", "dir", base.getPath()),
                in -> {
                    String name = ScriptEditorListener.normalizePath(in);
                    File target = name == null ? null : new File(base, name);
                    if (target == null || !target.exists()) {
                        MessageUtil.sendError(p, "script.not-found", "file", in);
                        openCodeFiles(p, dungeon, rel, 0);
                        return;
                    }
                    if (target.isDirectory()) {
                        MessageUtil.sendError(p, "editor.code-files.delete-dir");
                        openCodeFiles(p, dungeon, rel, 0);
                        return;
                    }
                    beginInput(p,
                            LanguageManager.get(p, "editor.msg.confirm-delete", "file", name),
                            confirm -> {
                                if (!confirm.equalsIgnoreCase("confirm")) {
                                    MessageUtil.sendMessage(p, "editor.common.cancelled");
                                } else if (target.delete()) {
                                    MessageUtil.sendMessage(p, "editor.code-files.deleted", "file", name);
                                } else {
                                    MessageUtil.sendError(p, "editor.code-files.delete-fail", "file", name);
                                }
                                openCodeFiles(p, dungeon, rel, 0);
                            },
                            () -> openCodeFiles(p, dungeon, rel, 0));
                },
                () -> openCodeFiles(p, dungeon, rel, 0));
    }

    /** 实例目录 → 输入脚本路径 → 书本编辑 */
    private void beginScriptPathInput(Player p, String dungeon) {
        ScriptEditorListener editor = plugin.getScriptEditor();
        if (editor == null || !himdslAvailable()) {
            MessageUtil.sendError(p, "script.unavailable");
            return;
        }
        File base = new File(plugin.getDataFolder(), dungeon + "/code");
        if (!base.exists() && !base.mkdirs()) {
            MessageUtil.sendError(p, "editor.msg.file-read-fail", "error", base.getPath());
            return;
        }
        beginInput(p,
                LanguageManager.get(p, "editor.msg.enter-script-path", "dir", base.getPath()),
                in -> {
                    String rel = ScriptEditorListener.normalizePath(in);
                    if (rel == null) {
                        MessageUtil.sendError(p, "script.bad-path");
                        openDungeonEditor(p, dungeon);
                        return;
                    }
                    editor.openEditor(p, base, rel, dungeon);
                },
                () -> openDungeonEditor(p, dungeon));
    }

    private void clickListEditor(Player p, EditorHolder h, int slot) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, h.dungeonName);
        List<String> list = new ArrayList<>(c.getStringList(h.contextKey));
        String back = h.returnSection != null ? h.returnSection : "player";

        if (slot == 0) {
            openListEditor(p, h.dungeonName, h.contextKey,
                    Math.max(0, h.pageIndex - 1), h.returnSection);
            return;
        }
        if (slot == 8) {
            openListEditor(p, h.dungeonName, h.contextKey,
                    h.pageIndex + 1, h.returnSection);
            return;
        }
        if (slot == 45) {
            beginInput(p,
                    LanguageManager.get(p, "editor.msg.enter-value", "field", h.contextKey),
                    in -> {
                        list.add(in);
                        c.set(h.contextKey, list);
                        openListEditor(p, h.dungeonName, h.contextKey,
                                h.pageIndex, h.returnSection);
                    },
                    () -> openListEditor(p, h.dungeonName, h.contextKey,
                            h.pageIndex, h.returnSection));
            return;
        }
        if (slot == 53) { openConfigSection(p, h.dungeonName, back, 0); return; }
        if (slot >= 9 && slot < 45) {
            int idx = h.pageIndex * 36 + (slot - 9);
            if (idx < list.size()) {
                list.remove(idx);
                c.set(h.contextKey, list);
                openListEditor(p, h.dungeonName, h.contextKey,
                        h.pageIndex, h.returnSection);
            }
        }
    }

    private void clickMapEditor(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, h.dungeonName);
        ConfigurationSection sec = c.getConfigurationSection(h.contextKey);
        if (sec == null) return;
        String back = h.returnSection != null ? h.returnSection : "economy";

        if (slot == 0) {
            openMapEditor(p, h.dungeonName, h.contextKey,
                    Math.max(0, h.pageIndex - 1), h.returnSection);
            return;
        }
        if (slot == 8) {
            openMapEditor(p, h.dungeonName, h.contextKey,
                    h.pageIndex + 1, h.returnSection);
            return;
        }
        if (slot == 45) {
            beginInput(p,
                    LanguageManager.get(p, "editor.msg.enter-key-value"),
                    in -> {
                        String[] kv = in.split("=", 2);
                        if (kv.length == 2) {
                            try { sec.set(kv[0], Double.parseDouble(kv[1])); }
                            catch (Exception ex) { sec.set(kv[0], kv[1]); }
                        }
                        openMapEditor(p, h.dungeonName, h.contextKey,
                                h.pageIndex, h.returnSection);
                    },
                    () -> openMapEditor(p, h.dungeonName, h.contextKey,
                            h.pageIndex, h.returnSection));
            return;
        }
        if (slot == 53) { openConfigSection(p, h.dungeonName, back, 0); return; }
        if (slot >= 9 && slot < 45) {
            ItemStack it = p.getOpenInventory().getTopInventory().getItem(slot);
            if (it == null || it.getItemMeta() == null) return;
            String key = ChatColor.stripColor(it.getItemMeta().getDisplayName());
            if (e.isRightClick()) {
                sec.set(key, null);
                openMapEditor(p, h.dungeonName, h.contextKey, h.pageIndex, h.returnSection);
            } else {
                beginInput(p,
                        LanguageManager.get(p, "editor.msg.enter-new-value", "key", key),
                        in -> {
                            try { sec.set(key, Double.parseDouble(in)); }
                            catch (Exception ex) { sec.set(key, in); }
                            openMapEditor(p, h.dungeonName, h.contextKey,
                                    h.pageIndex, h.returnSection);
                        },
                        () -> openMapEditor(p, h.dungeonName, h.contextKey,
                                h.pageIndex, h.returnSection));
            }
        }
    }

    // ==================== YAML 工具 ====================
    private List<Map<?, ?>> readYamlList(File f, String root) {
        if (!f.exists()) return new ArrayList<>();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        List<?> list = y.getList(root);
        if (list == null) list = y.getList("");
        List<Map<?, ?>> out = new ArrayList<>();
        if (list != null) for (Object o : list) if (o instanceof Map) out.add((Map<?, ?>) o);
        return out;
    }

    private void writeYamlList(File f, String root, List<?> list) {
        YamlConfiguration y = f.exists()
                ? YamlConfiguration.loadConfiguration(f)
                : new YamlConfiguration();
        y.set(root, list);
        try {
            f.getParentFile().mkdirs();
            y.save(f);
        } catch (Exception ignored) { }
    }

    private void appendYamlList(File f, String root, Map<String, Object> entry) {
        List<Map<?, ?>> list = new ArrayList<>(readYamlList(f, root));
        list.add(entry);
        writeYamlList(f, root, list);
    }

    private int[] originOf(Player p) {
        SelectionManager.Selection sel = SelectionManager.getSelection(p.getUniqueId());
        if (sel == null) return null;
        return new int[]{sel.minX, sel.minY, sel.minZ};
    }

    private String playerFacing(Player p) {
        float yaw = p.getLocation().getYaw();
        yaw = ((yaw % 360) + 360) % 360;
        if (yaw >= 315 || yaw < 45) return "z+";
        if (yaw < 135) return "x-";
        if (yaw < 225) return "z-";
        return "x+";
    }

    // ==================== 添加 / 移除 ====================
    private void beginAddRoom(Player p, String dungeon) {
        SelectionManager.Selection sel = SelectionManager.getSelection(p.getUniqueId());
        if (sel == null) { MessageUtil.sendError(p, "editor.msg.need-selection"); return; }
        beginInput(p,
                LanguageManager.get(p, "editor.msg.enter-room-base"),
                in -> {
                    String baseName = in.trim();
                    if (baseName.isEmpty()) { openDungeonEditor(p, dungeon); return; }
                    File roomsDir = new File(plugin.getDataFolder(), dungeon + "/rooms");
                    String path = baseName.replace('/', File.separatorChar);
                    File schematicFile = new File(roomsDir, path + ".schem");
                    schematicFile.getParentFile().mkdirs();
                    int saveFormat = ConfigUtil.getSchematicSaveFormat();
                    com.him.dungeons.schematic.AsyncSchematicSaver.saveAsync(
                            sel, schematicFile, saveFormat,dungeon,baseName, success -> {
                                if (success) {
                                    MessageUtil.sendMessage(p, "editor.msg.schematic-saved",
                                            "path", schematicFile.getPath());
                                    ConfigUtil.refreshStructureWeights(dungeon);
                                } else {
                                    MessageUtil.sendError(p, "editor.msg.schematic-save-fail");
                                }
                                openDungeonEditor(p, dungeon);
                            });
                },
                () -> openDungeonEditor(p, dungeon));
    }

private void beginAddDoor(Player p, String dungeon) {
    org.bukkit.block.Block target = p.getTargetBlockExact(5);
    if (target == null) { MessageUtil.sendError(p, "editor.msg.target-block"); return; }
    int[] origin = originOf(p);
    if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
    int relX = target.getX() - origin[0];
    int relY = target.getY() - origin[1];
    int relZ = target.getZ() - origin[2];
    beginInput(p,
            LanguageManager.get(p, "editor.msg.enter-door"),
            in -> {
                String[] parts = in.trim().split("\\s+");
                if (parts.length < 2) {
                    MessageUtil.sendError(p, "editor.msg.format-error");
                    openDungeonEditor(p, dungeon);
                    return;
                }
                String baseName = parts[0];
                String facing = parts[1];
                String type = parts.length >= 3 ? parts[2] : "default";
                int weight = 10;
                if (parts.length >= 4) {
                    try { weight = Integer.parseInt(parts[3]); } catch (Exception ignored) { }
                }
                if (!com.him.dungeons.util.TransformUtil.isValidFacing(facing)) {
                    MessageUtil.sendError(p, "editor.msg.invalid-facing");
                    openDungeonEditor(p, dungeon);
                    return;
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("x", relX);
                entry.put("y", relY);
                entry.put("z", relZ);
                entry.put("facing", facing);
                entry.put("type", type);
                entry.put("weight", weight);
                List<Map<?, ?>> list = new ArrayList<>(readDoorMaps(dungeon, baseName));
int nextId = 0;
for (Map<?, ?> m : list) {
    Object raw = m.get("id");
    if (raw instanceof Number n) nextId = Math.max(nextId, n.intValue() + 1);
}
entry.put("id", nextId);
                list.add(entry);
                writeDoorMaps(dungeon, baseName, list);
                MessageUtil.sendMessage(p, "editor.msg.door-added",
                        "path", roomFileSingle(dungeon, baseName).getPath(),
                        "type", type,
                        "weight", weight);
                openDungeonEditor(p, dungeon);
            },
            () -> openDungeonEditor(p, dungeon));
}

    private void beginAddChest(Player p, String dungeon) {
        org.bukkit.block.Block target = p.getTargetBlockExact(5);
        if (target == null) { MessageUtil.sendError(p, "editor.msg.target-block"); return; }
        int[] origin = originOf(p);
        if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
        ChestAddSession cs = new ChestAddSession(dungeon,
                target.getX() - origin[0],
                target.getY() - origin[1],
                target.getZ() - origin[2]);
        chestAddSessions.put(p.getUniqueId(), cs);
        p.closeInventory();
        MessageUtil.sendMessage(p, "editor.msg.chest-path");
        p.sendMessage(LanguageManager.getPrefix()
                + LanguageManager.get(p, "editor.msg.chest-hint"));
    }

private void beginAddSpawn(Player p, String dungeon) {
    int[] origin = originOf(p);
    if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
    Location loc = p.getLocation();
    int relX = loc.getBlockX() - origin[0];
    int relY = loc.getBlockY() - origin[1];
    int relZ = loc.getBlockZ() - origin[2];
    beginInput(p,
            LanguageManager.get(p, "editor.msg.enter-start-path"),
            in -> {
                String baseName = in.trim();
                File f = roomFileSingle(dungeon, baseName);
                f.getParentFile().mkdirs();
                YamlConfiguration yaml = f.exists()
                        ? YamlConfiguration.loadConfiguration(f)
                        : new YamlConfiguration();
                yaml.set("spawn.x", relX);
                yaml.set("spawn.y", relY);
                yaml.set("spawn.z", relZ);
                try {
                    yaml.save(f);
                    RoomConfigReader.invalidate(dungeon);
                    MessageUtil.sendMessage(p, "editor.msg.spawn-saved",
                            "path", f.getPath());
                } catch (Exception ex) {
                    MessageUtil.sendError(p, "editor.msg.save-fail-generic",
                            "error", ex.getMessage());
                }
                openDungeonEditor(p, dungeon);
            },
            () -> openDungeonEditor(p, dungeon));
}

private void beginAddCheckpoint(Player p, String dungeon) {
    int[] origin = originOf(p);
    if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
    Location loc = p.getLocation();
    int relX = loc.getBlockX() - origin[0];
    int relY = loc.getBlockY() - origin[1];
    int relZ = loc.getBlockZ() - origin[2];
    beginInput(p,
            LanguageManager.get(p, "editor.msg.enter-room-path"),
            in -> {
                String baseName = in.trim();
                File f = roomFileSingle(dungeon, baseName);
                f.getParentFile().mkdirs();
                YamlConfiguration yaml = f.exists()
                        ? YamlConfiguration.loadConfiguration(f)
                        : new YamlConfiguration();
                yaml.set("checkpoint.x", relX);
                yaml.set("checkpoint.y", relY);
                yaml.set("checkpoint.z", relZ);
                try {
                    yaml.save(f);
                    RoomConfigReader.invalidate(dungeon);
                    MessageUtil.sendMessage(p, "editor.msg.checkpoint-saved",
                            "path", f.getPath());
                } catch (Exception ex) {
                    MessageUtil.sendError(p, "editor.msg.save-fail-generic",
                            "error", ex.getMessage());
                }
                openDungeonEditor(p, dungeon);
            },
            () -> openDungeonEditor(p, dungeon));
}

    private void beginRemoveRoom(Player p, String dungeon) {
        beginInput(p,
                LanguageManager.get(p, "editor.msg.enter-delete-room"),
                in -> {
                    String baseName = in.trim();
                    File roomsDir = new File(plugin.getDataFolder(), dungeon + "/rooms");
                    String path = baseName.replace('/', File.separatorChar);
                    File roomFile = new File(roomsDir, path + ".schem");
                    if (!roomFile.exists()) {
                        MessageUtil.sendError(p, "editor.msg.no-room");
                        openDungeonEditor(p, dungeon);
                        return;
                    }
                    roomFile.delete();
                    new File(roomsDir, path + ".yml").delete(); 
                    new File(roomsDir, path + "_door.yml").delete();
                    new File(roomsDir, path + "_chest.yml").delete();
                    new File(roomsDir, path + "_spawn.yml").delete();
                    new File(roomsDir, path + "_checkpoint.yml").delete();
                    MessageUtil.sendMessage(p, "editor.msg.room-deleted", "room", baseName);
                    ConfigUtil.refreshStructureWeights(dungeon);
                    openDungeonEditor(p, dungeon);
                },
                () -> openDungeonEditor(p, dungeon));
        RoomConfigReader.invalidate(dungeon);   
    }

private void beginRemoveDoor(Player p, String dungeon) {
    beginInput(p,
            LanguageManager.get(p, "editor.msg.enter-room-path"),
            in -> {
                String baseName = in.trim();
                File single = roomFileSingle(dungeon, baseName);
                File legacy = roomFile(dungeon, baseName, "_door.yml");
                boolean any = false;
                if (single.exists()) {
                    YamlConfiguration y = YamlConfiguration.loadConfiguration(single);
                    if (y.contains("doors")) {
                        y.set("doors", null);
                        try { y.save(single); any = true; } catch (Exception ignored) {}
                    }
                }
                if (legacy.exists()) { legacy.delete(); any = true; }
                if (!any) MessageUtil.sendError(p, "editor.msg.no-door-file");
                else {
                    MessageUtil.sendMessage(p, "editor.msg.door-deleted");
                    RoomConfigReader.invalidate(dungeon);
                }
                openDungeonEditor(p, dungeon);
            },
            () -> openDungeonEditor(p, dungeon));
}

private void saveQuiet(YamlConfiguration y, File f) {
    try { f.getParentFile().mkdirs(); y.save(f); } catch (Exception ignored) {}
}
private void beginRemoveChest(Player p, String dungeon) {
    beginInput(p,
            LanguageManager.get(p, "editor.msg.enter-room-path"),
            in -> {
                String baseName = in.trim();
                File single = roomFileSingle(dungeon, baseName);
                File legacy = roomFile(dungeon, baseName, "_chest.yml");
                boolean any = false;
                if (single.exists()) {
                    YamlConfiguration y = YamlConfiguration.loadConfiguration(single);
                    if (y.contains("chests")) {
                        y.set("chests", null);
                        try { y.save(single); any = true; } catch (Exception ignored) {}
                    }
                }
                if (legacy.exists()) { legacy.delete(); any = true; }
                if (!any) MessageUtil.sendError(p, "editor.msg.no-chest-file");
                else {
                    MessageUtil.sendMessage(p, "editor.msg.chest-deleted");
                    RoomConfigReader.invalidate(dungeon);
                }
                openDungeonEditor(p, dungeon);
            },
            () -> openDungeonEditor(p, dungeon));
}
private void beginRemoveSpawn(Player p, String dungeon) {
    beginInput(p,
            LanguageManager.get(p, "editor.msg.enter-room-path"),
            in -> {
                String baseName = in.trim();
                File single = roomFileSingle(dungeon, baseName);
                File legacy = roomFile(dungeon, baseName, "_spawn.yml");
                boolean any = false;
                if (single.exists()) {
                    YamlConfiguration y = YamlConfiguration.loadConfiguration(single);
                    if (y.contains("spawn")) {
                        y.set("spawn", null);
                        try { y.save(single); any = true; } catch (Exception ignored) {}
                    }
                }
                if (legacy.exists()) { legacy.delete(); any = true; }
                if (!any) MessageUtil.sendError(p, "editor.msg.no-spawn-file");
                else {
                    MessageUtil.sendMessage(p, "editor.msg.spawn-deleted");
                    RoomConfigReader.invalidate(dungeon);
                }
                openDungeonEditor(p, dungeon);
            },
            () -> openDungeonEditor(p, dungeon));
}
private void beginRemoveCheckpoint(Player p, String dungeon) {
    beginInput(p,
            LanguageManager.get(p, "editor.msg.enter-room-path"),
            in -> {
                String baseName = in.trim();
                File single = roomFileSingle(dungeon, baseName);
                File legacy = roomFile(dungeon, baseName, "_checkpoint.yml");
                boolean any = false;
                if (single.exists()) {
                    YamlConfiguration y = YamlConfiguration.loadConfiguration(single);
                    if (y.contains("checkpoint")) {
                        y.set("checkpoint", null);
                        try { y.save(single); any = true; } catch (Exception ignored) {}
                    }
                }
                if (legacy.exists()) { legacy.delete(); any = true; }
                if (!any) MessageUtil.sendError(p, "editor.msg.no-checkpoint-file");
                else {
                    MessageUtil.sendMessage(p, "editor.msg.checkpoint-deleted");
                    RoomConfigReader.invalidate(dungeon);
                }
                openDungeonEditor(p, dungeon);
            },
            () -> openDungeonEditor(p, dungeon));
}

/** 门：优先 <base>.yml 的 doors 段，缺失时回退 _door.yml */
private List<Map<?, ?>> readDoorMaps(String dungeon, String baseName) {
    File rooms = new File(plugin.getDataFolder(), dungeon + "/rooms");
    String rel = baseName.replace('/', File.separatorChar);
    File single = new File(rooms, rel + ".yml");

    if (single.exists()) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(single);
        if (y.contains("doors")) {
            List<?> list = y.getList("doors");
            return toMapList(list);
        }
    }
    File legacy = new File(rooms, rel + "_door.yml");
    if (legacy.exists()) {
        YamlConfiguration ly = YamlConfiguration.loadConfiguration(legacy);
        List<?> list = ly.getList("doors");
        if (list == null) list = ly.getList("");
        return toMapList(list);
    }
    return new ArrayList<>();
}

/** 门：永远写 <base>.yml */
private void writeDoorMaps(String dungeon, String baseName, List<?> list) {
    File f = roomFileSingle(dungeon, baseName);
    YamlConfiguration y = f.exists()
            ? YamlConfiguration.loadConfiguration(f)
            : new YamlConfiguration();
    y.set("doors", list);
    try { f.getParentFile().mkdirs(); y.save(f); } catch (Exception ignored) {}
    RoomConfigReader.invalidate(dungeon);
}

/** 箱子：优先 <base>.yml 的 chests 段，缺失时回退 _chest.yml */
private List<Map<?, ?>> readChestMaps(String dungeon, String baseName) {
    File rooms = new File(plugin.getDataFolder(), dungeon + "/rooms");
    String rel = baseName.replace('/', File.separatorChar);
    File single = new File(rooms, rel + ".yml");

    if (single.exists()) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(single);
        if (y.contains("chests")) {
            List<?> list = y.getList("chests");
            return toMapList(list);
        }
    }
    File legacy = new File(rooms, rel + "_chest.yml");
    if (legacy.exists()) {
        YamlConfiguration ly = YamlConfiguration.loadConfiguration(legacy);
        List<?> list = ly.getList("chests");
        if (list == null) list = ly.getList("");
        return toMapList(list);
    }
    return new ArrayList<>();
}

/** 箱子：永远写 <base>.yml */
private void writeChestMaps(String dungeon, String baseName, List<?> list) {
    File f = roomFileSingle(dungeon, baseName);
    YamlConfiguration y = f.exists()
            ? YamlConfiguration.loadConfiguration(f)
            : new YamlConfiguration();
    y.set("chests", list);
    try { f.getParentFile().mkdirs(); y.save(f); } catch (Exception ignored) {}
    RoomConfigReader.invalidate(dungeon);
}

/** 出生点/存档点：读 <base>.yml 对应段，缺失回退旧文件 */
private org.bukkit.util.Vector readSpawnVec(String dungeon, String baseName, boolean checkpoint) {
    File rooms = new File(plugin.getDataFolder(), dungeon + "/rooms");
    String rel = baseName.replace('/', File.separatorChar);
    File single = new File(rooms, rel + ".yml");
    String key = checkpoint ? "checkpoint" : "spawn";

    if (single.exists()) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(single);
        ConfigurationSection sec = y.getConfigurationSection(key);
        if (sec != null && sec.contains("x")) {
            return new org.bukkit.util.Vector(
                    sec.getDouble("x"), sec.getDouble("y"), sec.getDouble("z"));
        }
    }
    String suffix = checkpoint ? "_checkpoint.yml" : "_spawn.yml";
    File legacy = new File(rooms, rel + suffix);
    if (legacy.exists()) {
        return YamlDoorUtil.parseSpawnPoint(legacy);
    }
    return null;
}
    // ==================== 装饰列表 ====================
    
    public void openDecoList(Player p, String dungeon, int page) {
        File decoFolder = new File(plugin.getDataFolder(), dungeon + "/decorations");
        File[] files = decoFolder.listFiles((d, n) -> n.endsWith(".schem") || n.endsWith(".schematic"));
        
        List<String> decoIds = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                decoIds.add(f.getName().substring(0, f.getName().lastIndexOf('.')));
            }
        }
        decoIds.sort(String::compareTo);

        String title = "§f§l装饰文件列表 - " + dungeon;
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_DECO_LIST, dungeon, null, page), 54, title);

        int start = page * 36;
        for (int i = 0; i < 36 && start + i < decoIds.size(); i++) {
            String id = decoIds.get(start + i);
            inv.setItem(9 + i, item(Material.SHULKER_SHELL,
                    "§e" + id,
                    List.of("§7文件: " + id + ".schem",
                            "§c左键删除此装饰，并清理所有房间引用")));
        }

        inv.setItem(0, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER, LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-edit"), null));

        p.openInventory(inv);
    }

    private void clickDecoList(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName;
        if (slot == 0) { openDecoList(p, d, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openDecoList(p, d, h.pageIndex + 1); return; }
        if (slot == 53) { openDungeonEditor(p, d); return; }

        if (slot >= 9 && slot < 45) {
            ItemStack it = p.getOpenInventory().getTopInventory().getItem(slot);
            if (it != null && it.getItemMeta() != null) {
                String decoId = ChatColor.stripColor(it.getItemMeta().getDisplayName());
                
                // 1. 删除 schem 文件
                File decoFolder = new File(plugin.getDataFolder(), d + "/decorations");
                new File(decoFolder, decoId + ".schem").delete();
                new File(decoFolder, decoId + ".schematic").delete();

                // 2. 级联清理所有房间的 YAML
                int cleanedRooms = deleteDecorationGlobally(d, decoId);

                RoomConfigReader.invalidate(d);
                MessageUtil.sendMessage(p, "§a已删除装饰 §e" + decoId + " §a，并清理了 §e" + cleanedRooms + " §a个房间的引用。");
                openDecoList(p, d, h.pageIndex);
            }
        }
    }

    /**
     * 级联清理：遍历该地牢所有房间的 <base>.yml，如果 decorations 里包含该 id，则剔除。
     */
    private int deleteDecorationGlobally(String dungeon, String decoId) {
        File roomsDir = new File(plugin.getDataFolder(), dungeon + "/rooms");
        if (!roomsDir.exists()) return 0;
        return deleteDecoRecursive(roomsDir, decoId);
    }

    private int deleteDecoRecursive(File dir, String decoId) {
        int count = 0;
        File[] files = dir.listFiles();
        if (files == null) return 0;

        for (File f : files) {
            if (f.isDirectory()) {
                count += deleteDecoRecursive(f, decoId);
                continue;
            }
            if (!f.getName().endsWith(".yml")) continue;

            try {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(f);
                List<Map<?, ?>> rawDecos = yaml.getMapList("decorations");
                if (rawDecos.isEmpty()) continue;

                List<Map<String, Object>> newDecos = new ArrayList<>();
                boolean changed = false;
                for (Map<?, ?> m : rawDecos) {
                    String id = String.valueOf(m.get("id"));
                    String struct = String.valueOf(m.get("structure"));
                    // 如果 id 或 structure 匹配，则剔除
                    if (decoId.equals(id) || decoId.equals(struct)) {
                        changed = true;
                    } else {
                        Map<String, Object> copy = new LinkedHashMap<>();
                        for (Map.Entry<?, ?> entry : m.entrySet()) {
                            copy.put(String.valueOf(entry.getKey()), entry.getValue());
                        }
                        newDecos.add(copy);
                    }
                }

                if (changed) {
                    yaml.set("decorations", newDecos);
                    yaml.save(f);
                    count++;
                }
            } catch (Exception ignored) {}
        }
        return count;
    }

/** 出生点/存档点：写 <base>.yml 对应段（checkpoint 写 checkpoint 段，spawn 写 spawn 段） */
private void writeSpawnVec(String dungeon, String baseName,
                           int relX, int relY, int relZ, boolean checkpoint) {
    File f = roomFileSingle(dungeon, baseName);
    YamlConfiguration y = f.exists()
            ? YamlConfiguration.loadConfiguration(f)
            : new YamlConfiguration();
    String key = checkpoint ? "checkpoint" : "spawn";
    y.set(key + ".x", relX);
    y.set(key + ".y", relY);
    y.set(key + ".z", relZ);
    try { f.getParentFile().mkdirs(); y.save(f); } catch (Exception ignored) {}
    RoomConfigReader.invalidate(dungeon);
}

private List<Map<?, ?>> toMapList(List<?> list) {
    List<Map<?, ?>> out = new ArrayList<>();
    if (list != null) for (Object o : list) if (o instanceof Map) out.add((Map<?, ?>) o);
    return out;
}

/** 显示实际数据文件（迁移后是 <base>.yml，未迁移是 legacy） */
private String displayFile(String dungeon, String baseName, String legacySuffix) {
    File f = yamlFile(dungeon, baseName, legacySuffix);
    return f.exists() ? f.getName() : baseName + ".yml";
}

    // ==================== 房间级：装饰规则 / 门连接约束 ====================

private List<Map<String, Object>> readDecorationMaps(String dungeon, String baseName) {
    List<Map<String, Object>> out = new ArrayList<>();
    File f = roomFileSingle(dungeon, baseName);
    if (!f.exists()) return out;

    YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
    // getMapList 返回 List<Map<?, ?>>
    List<Map<?, ?>> rawList = y.getMapList("decorations");
    
    if (rawList == null) return out;

    for (Map<?, ?> m : rawList) {
        // 创建一个新的 LinkedHashMap，明确指定泛型 <String, Object>
        Map<String, Object> typedMap = new LinkedHashMap<>();
        
        // 手动遍历并放入，解决泛型捕获问题
        for (Map.Entry<?, ?> entry : m.entrySet()) {
            // YAML 的 Key 通常都是 String，安全转换
            String key = entry.getKey() != null ? entry.getKey().toString() : null;
            typedMap.put(key, entry.getValue());
        }
        out.add(typedMap);
    }
    return out;
}


    private void writeDecorationMaps(String dungeon, String baseName,
                                     List<Map<String, Object>> list) {
        File f = roomFileSingle(dungeon, baseName);
        YamlConfiguration y = f.exists()
                ? YamlConfiguration.loadConfiguration(f)
                : new YamlConfiguration();
        y.set("decorations", list);
        saveQuiet(y, f);
        RoomConfigReader.invalidate(dungeon);
    }

    private static String joinOrDash(List<String> list) {
        return list == null || list.isEmpty() ? "-" : String.join(", ", list);
    }

    private static List<String> stringList(Object raw) {
        List<String> out = new ArrayList<>();
        if (raw instanceof List<?> l) {
            for (Object o : l) if (o != null) out.add(String.valueOf(o));
        }
        return out;
    }

    private static int countList(Object raw) {
        return raw instanceof List<?> l ? l.size() : 0;
    }

    private static int decorationPositionCount(Map<String, Object> m) {
        Object raw = m.get("pos");
        if (!(raw instanceof List<?> l) || l.isEmpty()) return 0;
        return l.get(0) instanceof List ? l.size() : 1;
    }

    /** 可选次数展示：null / "-" 显示为 "-" */
    private static String formatOptionalCount(Object raw) {
        if (raw == null) return "-";
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? "-" : s;
    }

    /** 解析可选次数：空或 "-" 返回 null，非法返回 null 由调用方结合原文判断 */
    private static Integer parseOptionalCount(String in) {
        if (in == null) return null;
        String s = in.trim();
        if (s.isEmpty() || "-".equals(s)) return null;
        try {
            int v = Integer.parseInt(s);
            return v < 0 ? 0 : v;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void updateDecoration(String dungeon, String baseName, int idx,
                                  Consumer<Map<String, Object>> mut) {
        List<Map<String, Object>> list = readDecorationMaps(dungeon, baseName);
        if (idx < 0 || idx >= list.size()) return;
        mut.accept(list.get(idx));
        writeDecorationMaps(dungeon, baseName, list);
    }

    public void openRoomDecoList(Player p, String dungeon, String baseName, int page) {
        List<Map<String, Object>> list = readDecorationMaps(dungeon, baseName);
        String title = LanguageManager.get(p, "editor.title.room-deco-list", "room", baseName);
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_ROOM_DECO, dungeon, baseName, page), 54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < list.size(); i++) {
            Map<String, Object> m = list.get(start + i);
            String id = String.valueOf(m.getOrDefault("id", "?"));
            String structure = String.valueOf(m.getOrDefault("structure", "?"));
            double prob = m.get("probability") instanceof Number n ? n.doubleValue() : 100.0;
            boolean replace = Boolean.TRUE.equals(m.get("replace"));
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.room-deco.entry-structure",
                    "structure", structure));
            lore.add(LanguageManager.get(p, "editor.room-deco.entry-probability",
                    "probability", String.format(Locale.ROOT, "%.1f", prob)));
            lore.add(LanguageManager.get(p, "editor.room-deco.entry-replace", "value",
                    LanguageManager.get(p, replace ? "editor.common.yes" : "editor.common.no")));
            lore.add(LanguageManager.get(p, "editor.room-deco.entry-requires",
                    "list", joinOrDash(stringList(m.get("requires")))));
            lore.add(LanguageManager.get(p, "editor.room-deco.entry-conflicts",
                    "list", joinOrDash(stringList(m.get("conflicts")))));
            lore.add(LanguageManager.get(p, "editor.room-deco.entry-min-count",
                    "value", formatOptionalCount(m.get("minCount"))));
            lore.add(LanguageManager.get(p, "editor.room-deco.entry-max-count",
                    "value", formatOptionalCount(m.get("maxCount"))));
            lore.add(LanguageManager.get(p, "editor.common.click-edit"));
            inv.setItem(9 + i, item(Material.ITEM_FRAME,
                    LanguageManager.get(p, "editor.room-deco.entry", "id", id), lore));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.room-deco.add"),
                List.of(LanguageManager.get(p, "editor.room-deco.add-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickRoomDecoList(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName, base = h.contextKey;
        if (slot == 0) { openRoomDecoList(p, d, base, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openRoomDecoList(p, d, base, h.pageIndex + 1); return; }
        if (slot == 45) { beginAddDecoration(p, d, base); return; }
        if (slot == 53) { openRoomConfig(p, d, base); return; }
        if (slot >= 9 && slot < 45) {
            int idx = h.pageIndex * 36 + (slot - 9);
            if (idx < readDecorationMaps(d, base).size()) openDecoDetail(p, d, base, idx);
        }
    }

    public void openDecoDetail(Player p, String dungeon, String baseName, int idx) {
        List<Map<String, Object>> list = readDecorationMaps(dungeon, baseName);
        if (idx < 0 || idx >= list.size()) { openRoomDecoList(p, dungeon, baseName, 0); return; }
        Map<String, Object> m = list.get(idx);
        String id = String.valueOf(m.getOrDefault("id", "?"));
        String structure = String.valueOf(m.getOrDefault("structure", "?"));
        double prob = m.get("probability") instanceof Number n ? n.doubleValue() : 100.0;
        boolean replace = Boolean.TRUE.equals(m.get("replace"));
        List<String> requires = stringList(m.get("requires"));
        List<String> conflicts = stringList(m.get("conflicts"));
        String title = LanguageManager.get(p, "editor.title.deco-detail", "id", id);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_DECO_DETAIL, dungeon,
                baseName + "#" + idx, 0), 27, title);

        inv.setItem(10, item(Material.NAME_TAG,
                LanguageManager.get(p, "editor.deco-detail.structure"),
                List.of(LanguageManager.get(p, "editor.deco-detail.structure-value",
                                "value", structure),
                        LanguageManager.get(p, "editor.common.click-edit"))));
        inv.setItem(11, item(Material.REDSTONE,
                LanguageManager.get(p, "editor.deco-detail.probability"),
                List.of(LanguageManager.get(p, "editor.deco-detail.probability-value",
                                "value", String.format(Locale.ROOT, "%.1f", prob)),
                        LanguageManager.get(p, "editor.common.click-edit"))));
        inv.setItem(12, item(replace ? Material.LIME_DYE : Material.GRAY_DYE,
                LanguageManager.get(p, "editor.deco-detail.replace"),
                List.of(LanguageManager.get(p, "editor.deco-detail.replace-value", "value",
                                LanguageManager.get(p, replace
                                        ? "editor.common.yes" : "editor.common.no")),
                        LanguageManager.get(p, "editor.common.click-cycle"))));
        inv.setItem(13, item(Material.CHAIN,
                LanguageManager.get(p, "editor.deco-detail.requires", "count", requires.size()),
                List.of(LanguageManager.get(p, "editor.deco-detail.requires-value",
                                "list", joinOrDash(requires)),
                        LanguageManager.get(p, "editor.deco-detail.requires-hint"))));
        inv.setItem(14, item(Material.BARRIER,
                LanguageManager.get(p, "editor.deco-detail.conflicts", "count", conflicts.size()),
                List.of(LanguageManager.get(p, "editor.deco-detail.conflicts-value",
                                "list", joinOrDash(conflicts)),
                        LanguageManager.get(p, "editor.deco-detail.conflicts-hint"))));
        inv.setItem(15, item(Material.MAP,
                LanguageManager.get(p, "editor.deco-detail.positions"),
                List.of(LanguageManager.get(p, "editor.deco-detail.positions-value",
                        "count", decorationPositionCount(m)))));
        inv.setItem(16, item(Material.IRON_INGOT,
                LanguageManager.get(p, "editor.deco-detail.min-count"),
                List.of(LanguageManager.get(p, "editor.deco-detail.min-count-value",
                                "value", formatOptionalCount(m.get("minCount"))),
                        LanguageManager.get(p, "editor.common.click-edit"))));
        inv.setItem(17, item(Material.GOLD_INGOT,
                LanguageManager.get(p, "editor.deco-detail.max-count"),
                List.of(LanguageManager.get(p, "editor.deco-detail.max-count-value",
                                "value", formatOptionalCount(m.get("maxCount"))),
                        LanguageManager.get(p, "editor.common.click-edit"))));
        inv.setItem(21, item(Material.RED_DYE,
                LanguageManager.get(p, "editor.deco-detail.delete"),
                List.of(LanguageManager.get(p, "editor.deco-detail.delete-lore"))));
        inv.setItem(26, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickDecoDetail(Player p, EditorHolder h, int slot) {
        String[] parts = h.contextKey.split("#");
        String d = h.dungeonName, base = parts[0];
        int idx = Integer.parseInt(parts[1]);
        List<Map<String, Object>> list = readDecorationMaps(d, base);
        if (idx < 0 || idx >= list.size()) { openRoomDecoList(p, d, base, 0); return; }
        Map<String, Object> m = list.get(idx);

        switch (slot) {
            case 10 -> beginInput(p, LanguageManager.get(p, "editor.msg.enter-deco-structure"),
                    in -> {
                        if (!in.trim().isEmpty()) {
                            updateDecoration(d, base, idx, x -> x.put("structure", in.trim()));
                        }
                        openDecoDetail(p, d, base, idx);
                    }, () -> openDecoDetail(p, d, base, idx));
            case 11 -> beginInput(p, LanguageManager.get(p, "editor.msg.enter-deco-probability"),
                    in -> {
                        try {
                            double v = Double.parseDouble(in.trim());
                            updateDecoration(d, base, idx,
                                    x -> x.put("probability", Math.max(0, Math.min(100, v))));
                        } catch (Exception ignored) { }
                        openDecoDetail(p, d, base, idx);
                    }, () -> openDecoDetail(p, d, base, idx));
            case 12 -> {
                boolean nv = !Boolean.TRUE.equals(m.get("replace"));
                updateDecoration(d, base, idx, x -> x.put("replace", nv));
                openDecoDetail(p, d, base, idx);
            }
            case 13 -> openDecoTags(p, d, base, idx, "requires", 0);
            case 14 -> openDecoTags(p, d, base, idx, "conflicts", 0);
            case 16 -> beginInput(p, LanguageManager.get(p, "editor2.msg.enter-min-count",
                            "value", formatOptionalCount(m.get("minCount"))),
                    in -> {
                        Integer v = parseOptionalCount(in);
                        if (v != null || in.trim().isEmpty() || "-".equals(in.trim())) {
                            updateDecoration(d, base, idx, x -> {
                                if (v == null) x.remove("minCount"); else x.put("minCount", v);
                            });
                        }
                        openDecoDetail(p, d, base, idx);
                    }, () -> openDecoDetail(p, d, base, idx));
            case 17 -> beginInput(p, LanguageManager.get(p, "editor2.msg.enter-max-count",
                            "value", formatOptionalCount(m.get("maxCount"))),
                    in -> {
                        Integer v = parseOptionalCount(in);
                        if (v != null || in.trim().isEmpty() || "-".equals(in.trim())) {
                            updateDecoration(d, base, idx, x -> {
                                if (v == null) x.remove("maxCount"); else x.put("maxCount", v);
                            });
                        }
                        openDecoDetail(p, d, base, idx);
                    }, () -> openDecoDetail(p, d, base, idx));
            case 21 -> beginInput(p, LanguageManager.get(p, "editor.msg.confirm-deco-delete"),
                    in -> {
                        if ("confirm".equalsIgnoreCase(in.trim())) {
                            List<Map<String, Object>> cur = readDecorationMaps(d, base);
                            if (idx >= 0 && idx < cur.size()) {
                                cur.remove(idx);
                                writeDecorationMaps(d, base, cur);
                                MessageUtil.sendMessage(p, "editor.msg.deco-deleted");
                            }
                            openRoomDecoList(p, d, base, 0);
                        } else {
                            openDecoDetail(p, d, base, idx);
                        }
                    }, () -> openDecoDetail(p, d, base, idx));
            case 26 -> openRoomDecoList(p, d, base, h.pageIndex);
        }
    }

    private void openDecoTags(Player p, String dungeon, String baseName, int idx,
                              String field, int page) {
        List<Map<String, Object>> list = readDecorationMaps(dungeon, baseName);
        if (idx < 0 || idx >= list.size()) { openRoomDecoList(p, dungeon, baseName, 0); return; }
        Map<String, Object> m = list.get(idx);
        String id = String.valueOf(m.getOrDefault("id", "?"));
        List<String> tags = stringList(m.get(field));
        String fieldName = LanguageManager.get(p, field.equals("requires")
                ? "editor.deco-tags.requires" : "editor.deco-tags.conflicts");
        String title = LanguageManager.get(p, "editor.title.deco-tags",
                "id", id, "field", fieldName);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_DECO_TAGS, dungeon,
                baseName + "#" + idx + "#" + field, page), 54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < tags.size(); i++) {
            inv.setItem(9 + i, item(Material.PAPER,
                    LanguageManager.get(p, "editor.deco-tags.entry",
                            "value", tags.get(start + i)),
                    List.of(LanguageManager.get(p, "editor.deco-tags.entry-lore"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.deco-tags.add"),
                List.of(LanguageManager.get(p, field.equals("requires")
                        ? "editor.deco-tags.add-requires-lore"
                        : "editor.deco-tags.add-conflicts-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickDecoTags(Player p, EditorHolder h, int slot) {
        String[] parts = h.contextKey.split("#");
        String d = h.dungeonName, base = parts[0], field = parts[2];
        int idx = Integer.parseInt(parts[1]);
        int page = h.pageIndex;
        List<String> tags = stringList(readDecorationMaps(d, base).get(idx).get(field));

        if (slot == 0) { openDecoTags(p, d, base, idx, field, Math.max(0, page - 1)); return; }
        if (slot == 8) { openDecoTags(p, d, base, idx, field, page + 1); return; }
        if (slot == 53) { openDecoDetail(p, d, base, idx); return; }
        if (slot == 45) {
            beginInput(p, LanguageManager.get(p, field.equals("requires")
                            ? "editor.msg.enter-require" : "editor.msg.enter-conflict"),
                    in -> {
                        String tag = in.trim();
                        if (!tag.isEmpty() && !"-".equals(tag)) {
                            updateDecoration(d, base, idx, x -> {
                                List<String> cur = stringList(x.get(field));
                                if (!cur.contains(tag)) cur.add(tag);
                                x.put(field, cur);
                            });
                        }
                        openDecoTags(p, d, base, idx, field, page);
                    }, () -> openDecoTags(p, d, base, idx, field, page));
            return;
        }
        if (slot >= 9 && slot < 45) {
            final int ri = page * 36 + (slot - 9);
            if (ri < tags.size()) {
                updateDecoration(d, base, idx, x -> {
                    List<String> cur = stringList(x.get(field));
                    if (ri < cur.size()) cur.remove(ri);
                    x.put(field, cur);
                });
                openDecoTags(p, d, base, idx, field, page);
            }
        }
    }

    public void openDoorConnectList(Player p, String dungeon, String baseName, int page) {
        List<Map<?, ?>> doors = readDoorMaps(dungeon, baseName);
        String title = LanguageManager.get(p, "editor.title.door-connect-list", "room", baseName);
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_DOOR_CONNECT, dungeon, baseName, page), 54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < doors.size(); i++) {
            Map<?, ?> m = doors.get(start + i);
            java.util.function.Function<Object, String> toStringSafe = obj -> obj == null ? null : obj.toString();
    
            Object typeObj = m.get("type");
            String type = typeObj != null ? typeObj.toString() : "default";
    
            Object facingObj = m.get("facing");
            String facing = facingObj != null ? facingObj.toString() : "?";
            int allow = 0, deny = 0;
            if (m.get("connect") instanceof Map<?, ?> cm) {
                allow = countList(cm.get("allow"));
                deny = countList(cm.get("deny"));
            }
    inv.setItem(9 + i, item(Material.OAK_DOOR,
            LanguageManager.get(p, "editor.door-connect.entry",
                    "index", start + i,
                    "type", type), // 使用处理后的字符串
            List.of(LanguageManager.get(p, "editor.door-connect.entry-facing",
                            "facing", facing),
                    LanguageManager.get(p, "editor.door-connect.entry-allow",
                            "count", allow),
                    LanguageManager.get(p, "editor.door-connect.entry-deny",
                            "count", deny),
                    LanguageManager.get(p, "editor.common.click-edit"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickDoorConnectList(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName, base = h.contextKey;
        if (slot == 0) { openDoorConnectList(p, d, base, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openDoorConnectList(p, d, base, h.pageIndex + 1); return; }
        if (slot == 53) { openRoomConfig(p, d, base); return; }
        if (slot >= 9 && slot < 45) {
            int idx = h.pageIndex * 36 + (slot - 9);
            if (idx < readDoorMaps(d, base).size()) openDoorConnectDetail(p, d, base, idx);
        }
    }

    public void openDoorConnectDetail(Player p, String dungeon, String baseName, int idx) {
        List<Map<?, ?>> doors = readDoorMaps(dungeon, baseName);
        if (idx < 0 || idx >= doors.size()) { openDoorConnectList(p, dungeon, baseName, 0); return; }
        Map<?, ?> m = doors.get(idx);
        int allow = 0, deny = 0;
        if (m.get("connect") instanceof Map<?, ?> cm) {
            allow = countList(cm.get("allow"));
            deny = countList(cm.get("deny"));
        }
        String title = LanguageManager.get(p, "editor.title.connect-detail", "index", idx);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_CONNECT_DETAIL, dungeon,
                baseName + "#" + idx, 0), 27, title);
        inv.setItem(10, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.connect-detail.allow", "count", allow),
                List.of(LanguageManager.get(p, "editor.connect-detail.allow-lore"))));
        inv.setItem(11, item(Material.RED_DYE,
                LanguageManager.get(p, "editor.connect-detail.deny", "count", deny),
                List.of(LanguageManager.get(p, "editor.connect-detail.deny-lore"))));
        inv.setItem(12, item(Material.BARRIER,
                LanguageManager.get(p, "editor.connect-detail.clear"),
                List.of(LanguageManager.get(p, "editor.connect-detail.clear-lore"))));
        inv.setItem(13, item(Material.PAPER,
                LanguageManager.get(p, "editor.connect-detail.semantics"),
                List.of(LanguageManager.get(p, "editor.connect-detail.semantics-1"),
                        LanguageManager.get(p, "editor.connect-detail.semantics-2"),
                        LanguageManager.get(p, "editor.connect-detail.semantics-3"))));
        inv.setItem(26, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickConnectDetail(Player p, EditorHolder h, int slot) {
        String[] parts = h.contextKey.split("#");
        String d = h.dungeonName, base = parts[0];
        int idx = Integer.parseInt(parts[1]);
        switch (slot) {
            case 10 -> openConnectEntries(p, d, base, idx, "allow", 0);
            case 11 -> openConnectEntries(p, d, base, idx, "deny", 0);
            case 12 -> beginInput(p, LanguageManager.get(p, "editor.msg.confirm-connect-clear"),
                    in -> {
                        if ("confirm".equalsIgnoreCase(in.trim())) {
                            mutateDoorConnect(d, base, idx, Map::clear);
                            MessageUtil.sendMessage(p, "editor.msg.connect-cleared");
                        }
                        openDoorConnectDetail(p, d, base, idx);
                    }, () -> openDoorConnectDetail(p, d, base, idx));
            case 26 -> openDoorConnectList(p, d, base, 0);
        }
    }

    private void openConnectEntries(Player p, String dungeon, String baseName, int idx,
                                    String field, int page) {
        List<Map<?, ?>> doors = readDoorMaps(dungeon, baseName);
        if (idx < 0 || idx >= doors.size()) { openDoorConnectList(p, dungeon, baseName, 0); return; }
        List<Map<?, ?>> entries = new ArrayList<>();
        if (doors.get(idx).get("connect") instanceof Map<?, ?> cm
                && cm.get(field) instanceof List<?> l) {
            for (Object o : l) if (o instanceof Map<?, ?> em) entries.add(em);
        }
        String fieldName = LanguageManager.get(p, field.equals("allow")
                ? "editor.connect-detail.allow-name" : "editor.connect-detail.deny-name");
        String title = LanguageManager.get(p, "editor.title.connect-entries",
                "index", idx, "field", fieldName);
        Inventory inv = Bukkit.createInventory(new EditorHolder(P_CONNECT_ENTRIES, dungeon,
                baseName + "#" + idx + "#" + field, page), 54, title);
        int start = page * 36;
        for (int i = 0; i < 36 && start + i < entries.size(); i++) {
            Map<?, ?> em = entries.get(start + i);
            String bn = em.get("baseName") == null ? "-" : String.valueOf(em.get("baseName"));
            String ty = em.get("type") == null ? "-" : String.valueOf(em.get("type"));
            String ids = em.get("doorid") == null ? "-" : String.valueOf(em.get("doorid"));
            inv.setItem(9 + i, item(Material.PAPER,
                    LanguageManager.get(p, "editor.connect-entries.entry",
                            "base", bn, "type", ty, "doorid", ids),
                    List.of(LanguageManager.get(p, "editor.connect-entries.entry-lore"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.connect-entries.add"),
                List.of(LanguageManager.get(p, "editor.connect-entries.add-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickConnectEntries(Player p, EditorHolder h, int slot) {
        String[] parts = h.contextKey.split("#");
        String d = h.dungeonName, base = parts[0], field = parts[2];
        int idx = Integer.parseInt(parts[1]);
        int page = h.pageIndex;
        List<Map<?, ?>> doors = readDoorMaps(d, base);
        if (idx < 0 || idx >= doors.size()) { openDoorConnectList(p, d, base, 0); return; }
        List<Map<?, ?>> entries = new ArrayList<>();
        if (doors.get(idx).get("connect") instanceof Map<?, ?> cm
                && cm.get(field) instanceof List<?> l) {
            for (Object o : l) if (o instanceof Map<?, ?> em) entries.add(em);
        }

        if (slot == 0) { openConnectEntries(p, d, base, idx, field, Math.max(0, page - 1)); return; }
        if (slot == 8) { openConnectEntries(p, d, base, idx, field, page + 1); return; }
        if (slot == 53) { openDoorConnectDetail(p, d, base, idx); return; }
        if (slot == 45) {
            beginInput(p, LanguageManager.get(p, "editor.msg.enter-connect-entry"),
                    in -> {
                        Map<String, Object> entry = parseConnectEntry(in);
                        if (entry != null) {
                            mutateDoorConnect(d, base, idx, c -> {
                                List<Map<String, Object>> list = connectList(c.get(field));
                                list.add(entry);
                                c.put(field, list);
                            });
                            MessageUtil.sendMessage(p, "editor.msg.connect-added");
                        } else {
                            MessageUtil.sendError(p, "editor.msg.connect-invalid");
                        }
                        openConnectEntries(p, d, base, idx, field, page);
                    }, () -> openConnectEntries(p, d, base, idx, field, page));
            return;
        }
        if (slot >= 9 && slot < 45) {
            final int ri = page * 36 + (slot - 9);
            if (ri < entries.size()) {
                mutateDoorConnect(d, base, idx, c -> {
                    List<Map<String, Object>> list = connectList(c.get(field));
                    if (ri < list.size()) list.remove(ri);
                    if (list.isEmpty()) c.remove(field); else c.put(field, list);
                });
                openConnectEntries(p, d, base, idx, field, page);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> connectList(Object raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw instanceof List<?> l) {
            for (Object o : l) if (o instanceof Map<?, ?> m) {
                out.add(new LinkedHashMap<>((Map<String, Object>) m));
            }
        }
        return out;
    }

    private static Map<String, Object> parseConnectEntry(String input) {
        String[] parts = input.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return null;
        Map<String, Object> entry = new LinkedHashMap<>();
        if (!"-".equals(parts[0])) entry.put("baseName", parts[0]);
        if (parts.length > 1 && !"-".equals(parts[1])) entry.put("type", parts[1]);
        if (parts.length > 2 && !"-".equals(parts[2])) {
            try {
                String[] ids = parts[2].split(",");
                if (ids.length == 1) {
                    entry.put("doorid", Integer.parseInt(ids[0].trim()));
                } else {
                    List<Integer> list = new ArrayList<>();
                    for (String s : ids) list.add(Integer.parseInt(s.trim()));
                    entry.put("doorid", list);
                }
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return entry.isEmpty() ? null : entry;
    }

    @SuppressWarnings("unchecked")
    private void mutateDoorConnect(String dungeon, String baseName, int idx,
                                   Consumer<Map<String, Object>> mut) {
        List<Map<?, ?>> doors = readDoorMaps(dungeon, baseName);
        if (idx < 0 || idx >= doors.size()) return;
        Map<String, Object> m = new LinkedHashMap<>((Map<String, Object>) doors.get(idx));
        Map<String, Object> connect = new LinkedHashMap<>();
        if (m.get("connect") instanceof Map<?, ?> cm) {
            for (Map.Entry<?, ?> en : cm.entrySet()) {
                connect.put(String.valueOf(en.getKey()), en.getValue());
            }
        }
        mut.accept(connect);
        if (connect.isEmpty()) m.remove("connect"); else m.put("connect", connect);
        saveDoorAt(dungeon, baseName, idx, m);
    }

    // ==================== 开放平台 ====================

    // ==================== 生成开放平台 pack.yml ====================

    private PackDraft packDraft(Player p, String dungeon) {
        PackDraft d = packDrafts.get(p.getUniqueId());
        if (d == null || !d.dungeon.equals(dungeon)) {
            d = new PackDraft(dungeon);
            packDrafts.put(p.getUniqueId(), d);
        }
        return d;
    }

    public void openPackGen(Player p, String dungeon) {
        PackDraft draft = packDraft(p, dungeon);
        String title = LanguageManager.get(p, "editor.title.packgen", "dungeon", dungeon);
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_PACKGEN, dungeon, null, 0), 54, title);
        inv.setItem(10, item(Material.PAPER,
                LanguageManager.get(p, "editor.packgen.dungeon"),
                List.of(
                        LanguageManager.get(p, "editor.packgen.dungeon-lore", "dungeon", dungeon),
                        LanguageManager.get(p, "editor.packgen.path-lore",
                                "path", new File(plugin.getDataFolder(), dungeon).getPath()))));
        inv.setItem(12, item(Material.NAME_TAG,
                LanguageManager.get(p, "editor.packgen.name"),
                List.of(
                        LanguageManager.get(p, "editor.packgen.value", "value", draft.name),
                        LanguageManager.get(p, "editor.packgen.click"))));
        inv.setItem(13, item(Material.PAPER,
                LanguageManager.get(p, "editor.packgen.file"),
                List.of(
                        LanguageManager.get(p, "editor.packgen.value", "value", draft.file),
                        LanguageManager.get(p, "editor.packgen.click"))));
        inv.setItem(14, item(Material.EXPERIENCE_BOTTLE,
                LanguageManager.get(p, "editor.packgen.version"),
                List.of(
                        LanguageManager.get(p, "editor.packgen.value", "value", draft.version),
                        LanguageManager.get(p, "editor.packgen.click"))));
        inv.setItem(15, item(Material.BOOK,
                LanguageManager.get(p, "editor.packgen.description"),
                List.of(
                        LanguageManager.get(p, "editor.packgen.value",
                                "value", draft.description.isEmpty() ? "-" : draft.description),
                        LanguageManager.get(p, "editor.packgen.click"))));
        inv.setItem(22, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.packgen.generate"),
                List.of(
                        LanguageManager.get(p, "editor.packgen.generate-lore1"),
                        LanguageManager.get(p, "editor.packgen.generate-lore2"))));
        inv.setItem(26, item(Material.KNOWLEDGE_BOOK,
                LanguageManager.get(p, "editor.packgen.howto"),
                List.of(
                        LanguageManager.get(p, "editor.packgen.howto1"),
                        LanguageManager.get(p, "editor.packgen.howto2"),
                        LanguageManager.get(p, "editor.packgen.howto3"),
                        LanguageManager.get(p, "editor.packgen.howto4"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickPackGen(Player p, EditorHolder h, int slot) {
        String dungeon = h.dungeonName;
        PackDraft draft = packDraft(p, dungeon);
        switch (slot) {
            case 12 -> beginInput(p, LanguageManager.get(p, "editor.packgen.input-name"),
                    in -> {
                        draft.name = in.trim();
                        MessageUtil.sendMessage(p, "editor.packgen.field-set",
                                "field", LanguageManager.get(p, "editor.packgen.name"),
                                "value", draft.name);
                        openPackGen(p, dungeon);
                    },
                    () -> openPackGen(p, dungeon));
            case 13 -> beginInput(p, LanguageManager.get(p, "editor.packgen.input-file"),
                    in -> {
                        draft.file = in.trim();
                        MessageUtil.sendMessage(p, "editor.packgen.field-set",
                                "field", LanguageManager.get(p, "editor.packgen.file"),
                                "value", draft.file);
                        openPackGen(p, dungeon);
                    },
                    () -> openPackGen(p, dungeon));
            case 14 -> beginInput(p, LanguageManager.get(p, "editor.packgen.input-version"),
                    in -> {
                        draft.version = in.trim();
                        MessageUtil.sendMessage(p, "editor.packgen.field-set",
                                "field", LanguageManager.get(p, "editor.packgen.version"),
                                "value", draft.version);
                        openPackGen(p, dungeon);
                    },
                    () -> openPackGen(p, dungeon));
            case 15 -> beginInput(p, LanguageManager.get(p, "editor.packgen.input-description"),
                    in -> {
                        draft.description = "-".equals(in.trim()) ? "" : in.trim();
                        MessageUtil.sendMessage(p, "editor.packgen.field-set",
                                "field", LanguageManager.get(p, "editor.packgen.description"),
                                "value", draft.description.isEmpty() ? "-" : draft.description);
                        openPackGen(p, dungeon);
                    },
                    () -> openPackGen(p, dungeon));
            case 22 -> generatePack(p, dungeon, draft);
            case 53 -> openDungeonEditor(p, dungeon);
            default -> { }
        }
    }

    private void generatePack(Player p, String dungeon, PackDraft draft) {
        String name = draft.name;
        String file = draft.file;
        String version = draft.version;
        String desc = draft.description;
        p.closeInventory();
        MessageUtil.sendMessage(p, "editor.packgen.generating", "dungeon", dungeon);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            PlatformService.PackBuildResult res = null;
            String error = null;
            try {
                res = plugin.getPlatformService().generatePack(dungeon, name, file, version, desc);
            } catch (Throwable t) {
                error = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            }
            final PlatformService.PackBuildResult r = res;
            final String err = error;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (r == null) {
                    MessageUtil.sendMessage(p, "editor.packgen.fail", "error", err == null ? "?" : err);
                } else {
                    MessageUtil.sendMessage(p, "editor.packgen.success",
                            "file", r.zipFile.getPath(), "pack", r.packFile.getPath());
                    MessageUtil.sendMessage(p, "editor.packgen.success-sha", "sha", r.sha256);
                }
                if (p.isOnline()) openPackGen(p, dungeon);
            });
        });
    }

    public void openPlatform(Player p) {
        PlatformStore store = plugin.getPlatformService().store();
        String title = LanguageManager.get(p, "editor.title.platform");
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_PLATFORM, null, null, 0), 54, title);
        inv.setItem(4, item(Material.BOOK,
                LanguageManager.get(p, "editor.platform.intro-name"),
                List.of(
                        LanguageManager.get(p, "editor.platform.intro1"),
                        LanguageManager.get(p, "editor.platform.intro2"),
                        LanguageManager.get(p, "editor.platform.intro3"),
                        LanguageManager.get(p, "editor.platform.intro4"))));
        inv.setItem(20, item(Material.ENDER_CHEST,
                LanguageManager.get(p, "editor.platform.download"),
                List.of(
                        LanguageManager.get(p, "editor.platform.download-lore1"),
                        LanguageManager.get(p, "editor.platform.download-lore2"))));
        int zips = store.listZipNames().size();
        int pending = store.pendingScanKeys().size();
        int unverified = 0;
        for (String d : store.allDungeonNamesWithStatus()) {
            if (!store.isDungeonVerified(d)) unverified++;
        }
        inv.setItem(22, item(Material.CHEST,
                LanguageManager.get(p, "editor.platform.packs"),
                List.of(LanguageManager.get(p, "editor.platform.packs-lore",
                        "zips", zips, "pending", pending, "unverified", unverified))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-main"), null));
        p.openInventory(inv);
    }

    private void clickPlatform(Player p, EditorHolder h, int slot) {
        if (slot == 20) {
            beginInput(p,
                    LanguageManager.get(p, "editor.platform.input-prompt"),
                    input -> plugin.getPlatformService().handleInput(p, input),
                    () -> openPlatform(p));
            return;
        }
        if (slot == 22) { openPlatformZips(p, 0); return; }
        if (slot == 53) { openMain(p); return; }
    }

    // ---------- 多包选择 ----------

    public void openPlatformPick(Player p) {
        openPlatformPick(p, 0);
    }

    public void openPlatformPick(Player p, int page) {
        PlatformService svc = plugin.getPlatformService();
        PlatformService.PickState st = svc.getPickState(p);
        if (st == null) { openPlatform(p); return; }
        List<PlatformService.PackEntry> entries = st.entries;
        int maxPage = Math.max(0, (entries.size() - 1) / 36);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.platform-pick");
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_PLATFORM_PICK, null, st.repo, cur), 54, title);
        int start = cur * 36;
        for (int i = 0; i < 36 && start + i < entries.size(); i++) {
            PlatformService.PackEntry e = entries.get(start + i);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.platform.pick.entry-lore1",
                    "desc", e.description.isEmpty() ? "-" : e.description));
            lore.add(LanguageManager.get(p, "editor.platform.pick.entry-lore2",
                    "file", e.assetName(),
                    "version", e.version.isEmpty() ? "-" : e.version));
            lore.add(LanguageManager.get(p, "editor.platform.pick.entry-lore3",
                    "sha", e.sha256 == null || e.sha256.isEmpty() ? "-" : e.sha256));
            lore.add(LanguageManager.get(p, "editor.platform.pick.entry-click"));
            inv.setItem(9 + i, item(Material.CHEST, "§e" + e.displayName(), lore));
        }
        if (entries.isEmpty()) {
            inv.setItem(22, item(Material.PAPER,
                    LanguageManager.get(p, "editor.platform.pick.none"), null));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickPlatformPick(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        if (slot == 0) { openPlatformPick(p, h.pageIndex - 1); return; }
        if (slot == 8) { openPlatformPick(p, h.pageIndex + 1); return; }
        if (slot == 53) { plugin.getPlatformService().clearPickState(p); openPlatform(p); return; }
        if (slot < 9 || slot >= 45) return;
        plugin.getPlatformService().downloadFromPick(p, h.pageIndex * 36 + (slot - 9));
    }

    // ---------- 已下载 zip / 待核查 ----------

    public void openPlatformZips(Player p, int page) {
        PlatformStore store = plugin.getPlatformService().store();
        List<String> zips = store.listZipNames();
        int maxPage = Math.max(0, (zips.size() - 1) / 36);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.platform-zips");
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_PLATFORM_ZIPS, null, null, cur), 54, title);
        int start = cur * 36;
        for (int i = 0; i < 36 && start + i < zips.size(); i++) {
            String zipName = zips.get(start + i);
            String key = PlatformService.keyForZip(zipName);
            ConfigurationSection scan = store.pendingScan(key);
            ConfigurationSection meta = store.pendingDownload(key);
            boolean installed = meta != null && meta.getBoolean("installed", false);
            File zip = store.zipFile(zipName);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.platform.zip.lore1",
                    "size", zip.length()));
            String statusKey = scan != null ? "editor.platform.zip.status-pending"
                    : installed ? "editor.platform.zip.status-installed"
                    : "editor.platform.zip.status-downloaded";
            lore.add(LanguageManager.get(p, "editor.platform.zip.lore2",
                    "status", LanguageManager.get(p, statusKey)));
            if (meta != null) {
                lore.add(LanguageManager.get(p, "editor.platform.zip.lore3",
                        "name", meta.getString("packName", "-"),
                        "version", meta.getString("version", "-")));
                lore.add(LanguageManager.get(p, "editor.platform.zip.lore4",
                        "desc", meta.getString("description", "-")));
            }
            lore.add(LanguageManager.get(p, "editor.platform.zip.click"));
            lore.add(LanguageManager.get(p, "editor.platform.zip.right-delete"));
            Material mat = scan != null ? Material.YELLOW_DYE
                    : installed ? Material.LIME_DYE : Material.CHEST;
            inv.setItem(9 + i, item(mat, "§e" + zipName, lore));
        }
        if (zips.isEmpty()) {
            inv.setItem(22, item(Material.PAPER,
                    LanguageManager.get(p, "editor.platform.zip.empty"), null));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickPlatformZips(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        if (slot == 0) { openPlatformZips(p, h.pageIndex - 1); return; }
        if (slot == 8) { openPlatformZips(p, h.pageIndex + 1); return; }
        if (slot == 53) { openPlatform(p); return; }
        if (slot < 9 || slot >= 45) return;
        PlatformStore store = plugin.getPlatformService().store();
        List<String> zips = store.listZipNames();
        int idx = h.pageIndex * 36 + (slot - 9);
        if (idx < 0 || idx >= zips.size()) return;
        String zipName = zips.get(idx);
        String key = PlatformService.keyForZip(zipName);
        if (e.isRightClick()) {
            p.closeInventory();
            plugin.getPlatformService().deleteZipDirect(p, zipName);
            openPlatformZips(p, h.pageIndex);
            return;
        }
        if (store.pendingScan(key) != null) {
            openPlatformReview(p, key);
            return;
        }
        ConfigurationSection meta = store.pendingDownload(key);
        if (meta != null && meta.getBoolean("installed", false)) {
            openPlatformReview(p, key);
            return;
        }
        p.closeInventory();
        plugin.getPlatformService().rescanZip(p, zipName);
    }

    // ---------- 核查总览 ----------

    public void openPlatformReview(Player p, String zipKey) {
        PlatformStore store = plugin.getPlatformService().store();
        ConfigurationSection scan = store.pendingScan(zipKey);
        ConfigurationSection meta = store.pendingDownload(zipKey);
        String zipName = scan != null ? scan.getString("zipName", zipKey)
                : meta != null ? meta.getString("zipName", zipKey)
                : zipKey.replace('~', '.');
        String dungeon = scan != null ? scan.getString("dungeonName", "?")
                : meta != null ? meta.getString("installedDungeon", "?") : "?";
        String title = LanguageManager.get(p, "editor.title.platform-review",
                "dungeon", dungeon);
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_PLATFORM_REVIEW, null, zipKey, 0), 54, title);

        String packName = meta == null ? dungeon : meta.getString("packName", dungeon);
        String version = meta == null ? "-" : meta.getString("version", "-");
        String desc = meta == null ? "-" : meta.getString("description", "-");
        String sha = meta == null ? "-" : meta.getString("actualSha256", "-");
        inv.setItem(4, item(Material.BOOK,
                LanguageManager.get(p, "editor.platform.review.info",
                        "name", packName, "version", version),
                List.of(
                        LanguageManager.get(p, "editor.platform.review.info-lore1",
                                "dungeon", dungeon),
                        LanguageManager.get(p, "editor.platform.review.info-lore2",
                                "file", zipName),
                        LanguageManager.get(p, "editor.platform.review.info-lore3",
                                "sha", sha),
                        LanguageManager.get(p, "editor.platform.review.info-lore4",
                                "desc", desc == null || desc.isEmpty() ? "-" : desc))));

        if (scan == null) {
            boolean installed = meta != null && meta.getBoolean("installed", false);
            if (installed) {
                inv.setItem(15, item(Material.LIME_DYE,
                        LanguageManager.get(p, "editor.platform.review.delete-zip"),
                        List.of(LanguageManager.get(p,
                                "editor.platform.review.delete-zip-lore"))));
            } else {
                inv.setItem(15, item(Material.PAPER,
                        LanguageManager.get(p, "editor.platform.review.no-pending"), null));
            }
            inv.setItem(53, item(Material.ARROW,
                    LanguageManager.get(p, "editor.common.back-parent"), null));
            p.openInventory(inv);
            return;
        }

        boolean integrity = scan.getBoolean("integrityOk", false);
        inv.setItem(10, item(integrity ? Material.LIME_DYE : Material.GRAY_DYE,
                LanguageManager.get(p, "editor.platform.review.integrity"),
                List.of(LanguageManager.get(p, integrity
                        ? "editor.platform.review.integrity-ok"
                        : "editor.platform.review.integrity-fail"))));
        boolean hashOk = scan.getBoolean("hashOk", false);
        inv.setItem(11, item(hashOk ? Material.LIME_DYE : Material.GRAY_DYE,
                LanguageManager.get(p, "editor.platform.review.hash"),
                List.of(LanguageManager.get(p, hashOk
                        ? "editor.platform.review.hash-ok"
                        : "editor.platform.review.hash-fail"))));

        List<String> extras = scan.getStringList("unexpectedExt");
        boolean acked = scan.getBoolean("extrasAcknowledged", false);
        List<String> extraLore = new ArrayList<>();
        if (extras.isEmpty()) {
            extraLore.add(LanguageManager.get(p,
                    "editor.platform.review.extras-none"));
            inv.setItem(12, item(Material.LIME_DYE,
                    LanguageManager.get(p, "editor.platform.review.extras"), extraLore));
        } else {
            extraLore.add(LanguageManager.get(p,
                    "editor.platform.review.extras-count", "count", extras.size()));
            int shown = 0;
            for (String ex : extras) {
                if (shown++ >= 12) {
                    extraLore.add("§7...");
                    break;
                }
                extraLore.add("§c- " + ex);
            }
            extraLore.add(LanguageManager.get(p, acked
                    ? "editor.platform.review.extras-acked"
                    : "editor.platform.review.extras-click-ack"));
            inv.setItem(12, item(acked ? Material.LIME_DYE : Material.ORANGE_DYE,
                    LanguageManager.get(p, "editor.platform.review.extras"), extraLore));
        }

        int nbtCount = scan.getInt("nbtCount", 0);
        boolean nbtViewed = scan.getBoolean("nbtViewed", false);
        List<String> nbtLore = new ArrayList<>();
        if (nbtCount > 0) {
            nbtLore.add(LanguageManager.get(p, "editor.platform.review.nbt-count",
                    "count", nbtCount));
            nbtLore.add(LanguageManager.get(p, nbtViewed
                    ? "editor.platform.review.nbt-viewed"
                    : "editor.platform.review.nbt-unviewed"));
            nbtLore.add(LanguageManager.get(p, "editor.platform.review.nbt-click"));
        } else {
            nbtLore.add(LanguageManager.get(p, "editor.platform.review.nbt-empty"));
        }
        inv.setItem(13, item(nbtCount > 0 && !nbtViewed
                        ? Material.ORANGE_DYE : Material.LIME_DYE,
                LanguageManager.get(p, "editor.platform.review.nbt"), nbtLore));

        List<Map<String, Object>> scripts = plugin.getPlatformService().getScripts(scan);
        int reviewed = 0;
        for (Map<String, Object> s : scripts) {
            if (Boolean.TRUE.equals(s.get("reviewed"))) reviewed++;
        }
        List<String> scriptLore = new ArrayList<>();
        if (scripts.isEmpty()) {
            scriptLore.add(LanguageManager.get(p, "editor.platform.review.scripts-empty"));
        } else {
            scriptLore.add(LanguageManager.get(p,
                    "editor.platform.review.scripts-count",
                    "done", reviewed, "total", scripts.size()));
            scriptLore.add(LanguageManager.get(p,
                    "editor.platform.review.scripts-click"));
        }
        inv.setItem(14, item(scripts.isEmpty() || reviewed == scripts.size()
                        ? Material.LIME_DYE : Material.ORANGE_DYE,
                LanguageManager.get(p, "editor.platform.review.scripts"), scriptLore));

        List<String> missing = plugin.getPlatformService().missingChecks(scan);
        List<String> completeLore = new ArrayList<>();
        if (missing.isEmpty()) {
            completeLore.add(LanguageManager.get(p,
                    "editor.platform.review.complete-lore"));
            inv.setItem(15, item(Material.LIME_DYE,
                    LanguageManager.get(p, "editor.platform.review.complete"), completeLore));
        } else {
            completeLore.add(LanguageManager.get(p,
                    "editor.platform.review.complete-missing"));
            for (String m : missing) {
                if (m.startsWith("platform.review.missing-scripts:")) {
                    String n = m.substring("platform.review.missing-scripts:".length());
                    completeLore.add("§c- " + LanguageManager.get(p,
                            "editor.platform.review.missing-scripts", "count", n));
                } else {
                    completeLore.add("§c- " + LanguageManager.get(p, m));
                }
            }
            inv.setItem(15, item(Material.GRAY_DYE,
                    LanguageManager.get(p, "editor.platform.review.complete"), completeLore));
        }
        inv.setItem(16, item(Material.BARRIER,
                LanguageManager.get(p, "editor.platform.review.abort"),
                List.of(LanguageManager.get(p, "editor.platform.review.abort-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickPlatformReview(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        String zipKey = h.contextKey;
        PlatformStore store = plugin.getPlatformService().store();
        ConfigurationSection scan = store.pendingScan(zipKey);
        if (slot == 53) { openPlatformZips(p, 0); return; }
        if (scan == null) {
            if (slot == 15) {
                ConfigurationSection meta = store.pendingDownload(zipKey);
                if (meta != null && meta.getBoolean("installed", false)) {
                    p.closeInventory();
                    plugin.getPlatformService().finishDeleteZip(p, zipKey);
                    openPlatformZips(p, 0);
                }
            }
            return;
        }
        switch (slot) {
            case 12 -> {
                if (!scan.getStringList("unexpectedExt").isEmpty()) {
                    store.updatePendingScan(zipKey,
                            s -> s.set("extrasAcknowledged", !s.getBoolean("extrasAcknowledged", false)));
                    openPlatformReview(p, zipKey);
                }
            }
            case 13 -> {
                if (scan.getInt("nbtCount", 0) > 0) openPlatformNbt(p, zipKey, 0);
            }
            case 14 -> openPlatformScripts(p, zipKey, 0);
            case 15 -> {
                List<String> missing = plugin.getPlatformService().missingChecks(scan);
                if (missing.isEmpty()) {
                    p.closeInventory();
                    plugin.getPlatformService().completeInstall(p, zipKey);
                } else {
                    MessageUtil.sendError(p, "platform.msg.not-complete");
                    openPlatformReview(p, zipKey);
                }
            }
            case 16 -> {
                p.closeInventory();
                plugin.getPlatformService().abortScan(p, zipKey);
                openPlatformZips(p, 0);
            }
            default -> {}
        }
    }

    // ---------- 可读 NBT 列表 ----------

    public void openPlatformNbt(Player p, String zipKey, int page) {
        PlatformService svc = plugin.getPlatformService();
        ConfigurationSection scan = svc.store().pendingScan(zipKey);
        if (scan == null) { openPlatformZips(p, 0); return; }
        List<PlatformService.NbtEntry> entries = svc.getNbtEntries(zipKey);
        if (!entries.isEmpty()) {
            svc.store().updatePendingScan(zipKey, s -> s.set("nbtViewed", true));
        }
        int maxPage = Math.max(0, (entries.size() - 1) / 36);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.platform-nbt",
                "count", entries.size());
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_PLATFORM_NBT, null, zipKey, cur), 54, title);
        int start = cur * 36;
        for (int i = 0; i < 36 && start + i < entries.size(); i++) {
            PlatformService.NbtEntry ne = entries.get(start + i);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.platform.nbt.entry-lore"));
            lore.addAll(snbtLore(ne.snbt));
            inv.setItem(9 + i, item(Material.PAPER,
                    LanguageManager.get(p, "editor.platform.nbt.entry-name",
                            "file", ne.file, "x", ne.x, "y", ne.y, "z", ne.z), lore));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickPlatformNbt(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        if (slot == 0) { openPlatformNbt(p, h.contextKey, h.pageIndex - 1); return; }
        if (slot == 8) { openPlatformNbt(p, h.contextKey, h.pageIndex + 1); return; }
        if (slot == 53) { openPlatformReview(p, h.contextKey); }
    }

    private static List<String> snbtLore(String snbt) {
        List<String> out = new ArrayList<>();
        String text = snbt == null ? "" : snbt;
        String[] lines = text.split("\\r?\\n", -1);
        int width = 48;
        for (int li = 0; li < lines.length && out.size() < 40; li++) {
            String line = lines[li];
            if (line.isEmpty()) {
                out.add("");
                continue;
            }
            for (int i = 0; i < line.length() && out.size() < 40; i += width) {
                out.add("§7" + line.substring(i, Math.min(line.length(), i + width)));
            }
        }
        return out;
    }

    // ---------- 脚本人工核查（书本阅读） ----------

    public void openPlatformScripts(Player p, String zipKey, int page) {
        PlatformService svc = plugin.getPlatformService();
        ConfigurationSection scan = svc.store().pendingScan(zipKey);
        if (scan == null) { openPlatformZips(p, 0); return; }
        List<Map<String, Object>> scripts = svc.getScripts(scan);
        int maxPage = Math.max(0, (scripts.size() - 1) / 36);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.platform-scripts",
                "count", scripts.size());
        Inventory inv = Bukkit.createInventory(
                new EditorHolder(P_PLATFORM_SCRIPTS, null, zipKey, cur), 54, title);
        int start = cur * 36;
        for (int i = 0; i < 36 && start + i < scripts.size(); i++) {
            Map<String, Object> s = scripts.get(start + i);
            String path = String.valueOf(s.getOrDefault("path", "?"));
            boolean shown = Boolean.TRUE.equals(s.get("shown"));
            boolean reviewed = Boolean.TRUE.equals(s.get("reviewed"));
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.platform.scripts.shown",
                    "value", LanguageManager.get(p, shown
                            ? "editor.platform.scripts.value-yes"
                            : "editor.platform.scripts.value-no")));
            lore.add(LanguageManager.get(p, "editor.platform.scripts.reviewed",
                    "value", LanguageManager.get(p, reviewed
                            ? "editor.platform.scripts.value-yes"
                            : "editor.platform.scripts.value-no")));
            lore.add(LanguageManager.get(p, "editor.platform.scripts.left-read"));
            lore.add(LanguageManager.get(p, "editor.platform.scripts.right-mark"));
            inv.setItem(9 + i, item(reviewed ? Material.LIME_DYE : Material.PAPER,
                    "§e" + path, lore));
        }
        if (scripts.isEmpty()) {
            inv.setItem(22, item(Material.PAPER,
                    LanguageManager.get(p, "editor.platform.scripts.empty"), null));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        p.openInventory(inv);
    }

    private void clickPlatformScripts(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        if (slot == 0) { openPlatformScripts(p, h.contextKey, h.pageIndex - 1); return; }
        if (slot == 8) { openPlatformScripts(p, h.contextKey, h.pageIndex + 1); return; }
        if (slot == 53) { openPlatformReview(p, h.contextKey); return; }
        if (slot < 9 || slot >= 45) return;
        PlatformService svc = plugin.getPlatformService();
        ConfigurationSection scan = svc.store().pendingScan(h.contextKey);
        if (scan == null) return;
        List<Map<String, Object>> scripts = svc.getScripts(scan);
        int idx = h.pageIndex * 36 + (slot - 9);
        if (idx < 0 || idx >= scripts.size()) return;
        Map<String, Object> s = scripts.get(idx);
        String path = String.valueOf(s.getOrDefault("path", ""));
        boolean shown = Boolean.TRUE.equals(s.get("shown"));
        if (e.isRightClick()) {
            if (!shown) {
                MessageUtil.sendError(p, "platform.msg.script-read-first");
                return;
            }
            s.put("reviewed", true);
            svc.setScripts(h.contextKey, scripts);
            MessageUtil.sendMessage(p, "platform.msg.script-reviewed", "file", path);
            openPlatformScripts(p, h.contextKey, h.pageIndex);
            return;
        }
        String content = svc.readStagingScript(h.contextKey, scan, path);
        s.put("shown", true);
        svc.setScripts(h.contextKey, scripts);
        p.closeInventory();
        ScriptBookUtil.open(p, "// " + path + "\n" + content);
        MessageUtil.sendMessage(p, "platform.msg.script-book-opened",
                "file", path);
    }
}