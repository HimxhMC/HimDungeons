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
import com.him.dungeons.gui.dialog.ConfigFormField;
import com.him.dungeons.gui.script.ScriptBookUtil;
import com.him.dungeons.gui.script.ScriptEditorListener;
import com.him.dungeons.platform.PlatformService;
import com.him.dungeons.platform.PlatformStore;
import com.him.dungeons.shop.ShopConfig;
import com.him.dungeons.shop.ShopEntry;
import com.him.dungeons.recipe.DungeonRecipe;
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
    private static final String P_SCRIPT_LIST = "scriptList";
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
    private static final String P_PLATFORM_SEARCH = "platformSearch";
    private static final String P_PLATFORM_PICK = "platformPick";
    private static final String P_PLATFORM_ZIPS = "platformZips";
    private static final String P_PLATFORM_REVIEW = "platformReview";
    private static final String P_PLATFORM_NBT = "platformNbt";
    private static final String P_PLATFORM_SCRIPTS = "platformScripts";
    private static final String P_PACKGEN = "packGen";
    private static final String P_ROOM_PICKER = "roomPicker";
    private static final String P_SHOP_LIST = "shopList";
    private static final String P_SHOP_EDIT = "shopEdit";
    private static final String P_SHOP_ITEMS = "shopItems";
    private static final String P_SHOP_ENTRY = "shopEntry";
    private static final String P_SHOP_COSTS = "shopCosts";
    private static final String P_RECIPE_LIST = "recipeList";
    private static final String P_RECIPE_TYPE = "recipeType";
    private static final String P_RECIPE_EDIT = "recipeEdit";

    private final HimDungeons plugin;
    private final com.him.dungeons.gui.dialog.EditorDialogBridge dialogBridge;
    private final Map<UUID, EditorSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, PendingInput> pendingInputs = new ConcurrentHashMap<>();
    private final Map<UUID, ChestAddSession> chestAddSessions = new ConcurrentHashMap<>();
    private final Map<UUID, HandPickSession> handPicks = new ConcurrentHashMap<>();
    private final Map<UUID, PackDraft> packDrafts = new ConcurrentHashMap<>();
    private final Map<UUID, String> scriptSearch = new ConcurrentHashMap<>();
    private final Map<UUID, String> gameruleSearch = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> dungeonEditorPages = new ConcurrentHashMap<>();
    private final Map<UUID, String> dungeonEditorDungeons = new ConcurrentHashMap<>();
    private final Map<UUID, RoomPicker> roomPickers = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> pageDepths = new ConcurrentHashMap<>();
    private final Map<UUID, EditorHolder> lastHolders = new ConcurrentHashMap<>();

    private static class RoomPicker {
        final String dungeon;
        final Consumer<String> onPick;
        final Runnable onCancel;
        RoomPicker(String dungeon, Consumer<String> onPick, Runnable onCancel) {
            this.dungeon = dungeon;
            this.onPick = onPick;
            this.onCancel = onCancel;
        }
    }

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

    private static class HandPickSession {
        final Consumer<Player> onDone;
        final Runnable onCancel;
        HandPickSession(Consumer<Player> onDone, Runnable onCancel) {
            this.onDone = onDone;
            this.onCancel = onCancel;
        }
    }

    public EditorGuiManager(HimDungeons plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        this.dialogBridge = createDialogBridge();
    }

    /**
     * Paper 1.21.7+ 才提供 Dialog API；相关类隔离在 gui.dialog 包中，
     * 仅在服务端支持时反射加载，避免旧服务端因类校验失败。
     */
    private com.him.dungeons.gui.dialog.EditorDialogBridge createDialogBridge() {
        try {
            Class.forName("io.papermc.paper.dialog.Dialog", false,
                    EditorGuiManager.class.getClassLoader());
            Class<?> impl = Class.forName("com.him.dungeons.gui.dialog.PaperDialogBridge");
            return (com.him.dungeons.gui.dialog.EditorDialogBridge) impl
                    .getConstructor(HimDungeons.class).newInstance(plugin);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public com.him.dungeons.gui.dialog.EditorDialogBridge getDialogBridge() {
        return dialogBridge;
    }

    private Inventory createGui(EditorHolder holder, int size, String title) {
        holder.title = title;
        return Bukkit.createInventory(holder, size, title);
    }

    /** 当前玩家是否走 Dialog 编辑器 */
    private boolean isDialogMode(Player p) {
        return dialogBridge != null && dialogBridge.isActive(p);
    }

    /** 每页条目数：Dialog 条目压缩为单行后取 6 条/页让底部按钮尽量不滚动，箱子界面保持 36 条/页 */
    private int listPageSize(Player p) {
        return isDialogMode(p) ? 6 : 36;
    }

    /** 统一页面展示入口：Paper 1.21.7+ 且客户端 1.21.6+ 时走 Dialog，否则传统箱子界面 */
    private void showGui(Player p, Inventory inv) {
        if (inv != null && inv.getHolder() instanceof EditorHolder next) {
            UUID id = p.getUniqueId();
            EditorHolder prev = lastHolders.put(id, next);
            int nextDepth = pageDepth(next.pageId);
            Integer prevDepth = pageDepths.put(id, nextDepth);
            if (prev != null && prevDepth != null && nextDepth < prevDepth) {
                saveWorkingQuiet(session(p), prev.dungeonName);
            }
        }
        if (dialogBridge != null && dialogBridge.isActive(p)) {
            dialogBridge.show(p, inv);
        } else {
            if (dialogBridge != null) dialogBridge.clear(p);
            p.openInventory(inv);
        }
    }

    /** 页面层级深度：返回更浅的层级即视为“回退上一级”，触发静默自动保存 */
    private static int pageDepth(String pageId) {
        if (pageId == null) return 0;
        return switch (pageId) {
            case P_MAIN -> 0;
            case P_ROOT, P_HOOK_OVERVIEW, P_DUNGEON_LIST, P_PLATFORM -> 1;
            case P_HOOK_DETAIL, P_DUNGEON_EDITOR, P_PLATFORM_SEARCH, P_PLATFORM_PICK, P_PLATFORM_ZIPS,
                    P_PLATFORM_REVIEW, P_PLATFORM_SCRIPTS, P_SCRIPT_LIST, P_PACKGEN -> 2;
            case P_CONFIG_CAT, P_ROOM_LIST, P_OBJECTIVE, P_MYTHIC, P_CODE_FILES,
                    P_SHOP_LIST, P_RECIPE_LIST -> 3;
            case P_CONFIG_SECTION, P_ROOM_CONFIG, P_GAMERULES, P_LIST_EDITOR, P_MAP_EDITOR,
                    P_SHOP_EDIT, P_RECIPE_TYPE -> 4;
            case P_PLATFORM_NBT, P_DECO_LIST, P_DOOR_CONNECT, P_DOOR_LIST, P_CHEST_LIST,
                    P_SPAWN, P_CHECKPOINT, P_SHOP_ITEMS, P_RECIPE_EDIT -> 5;
            case P_DECO_DETAIL, P_CONNECT_DETAIL, P_SINGLE_DOOR, P_SINGLE_CHEST, P_DECO_TAGS,
                    P_SHOP_ENTRY -> 6;
            case P_CONNECT_ENTRIES, P_SHOP_COSTS -> 7;
            default -> 4;
        };
    }

    private ItemStack topItem(Player p, int slot) {
        if (dialogBridge != null) {
            if (dialogBridge.isActive(p)) return dialogBridge.topItem(p, slot);
        }
        return p.getOpenInventory().getTopInventory().getItem(slot);
    }

    public void handleResetToDefault(Player p, String dungeon) {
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
        if (dialogBridge != null && dialogBridge.isActive(p)) {
            dialogBridge.openTextInput(p,
                    LanguageManager.get(p, "editor.dialog.input-title"),
                    prompt, "", false, 1024,
                    LanguageManager.get(p, "editor.dialog.confirm"),
                    LanguageManager.get(p, "editor.dialog.cancel"),
                    apply, cancel);
            return;
        }
        p.closeInventory();
        p.sendMessage(LanguageManager.getPrefix() + prompt);
        p.sendMessage(LanguageManager.getPrefix()
                + LanguageManager.get(p, "editor.common.cancel-hint"));
        pendingInputs.put(p.getUniqueId(), new PendingInput(apply, cancel));
    }

    /** 完全关闭编辑界面（Dialog 模式同时清理虚拟容器状态），让玩家可以操作背包 */
    private void closeEditor(Player p) {
        if (dialogBridge != null) dialogBridge.close(p);
        else p.closeInventory();
    }

    private static ItemStack mainHand(Player p) {
        ItemStack it = p.getInventory().getItemInMainHand();
        return (it == null || it.getType().isAir()) ? null : it.clone();
    }

    /**
     * 需要读取主手/快捷栏物品的操作：先完全退出界面，玩家调整好物品后输入 done 回到原操作页面。
     */
    private void beginHandPick(Player p, String prompt, Consumer<Player> onDone, Runnable onCancel) {
        pendingInputs.remove(p.getUniqueId());
        handPicks.put(p.getUniqueId(), new HandPickSession(onDone, onCancel));
        closeEditor(p);
        MessageUtil.sendMessage(p, "editor.hand.title");
        p.sendMessage(LanguageManager.getPrefix() + prompt);
        p.sendMessage(LanguageManager.getPrefix()
                + LanguageManager.get(p, "editor.hand.hint"));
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

        // ============ 主手/快捷栏物品读取：输入 done 返回 ============
        HandPickSession hp = handPicks.get(uuid);
        if (hp != null) {
            e.setCancelled(true);
            if (msg.equalsIgnoreCase("cancel")) {
                handPicks.remove(uuid);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    MessageUtil.sendMessage(p, "editor.common.cancelled");
                    hp.onCancel.run();
                });
                return;
            }
            if (!msg.equalsIgnoreCase("done")) {
                Bukkit.getScheduler().runTask(plugin, () ->
                        MessageUtil.sendMessage(p, "editor.hand.need-done"));
                return;
            }
            handPicks.remove(uuid);
            Bukkit.getScheduler().runTask(plugin, () -> hp.onDone.accept(p));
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
        if (dialogBridge != null) dialogBridge.clear(e.getPlayer());
        pendingInputs.remove(e.getPlayer().getUniqueId());
        handPicks.remove(e.getPlayer().getUniqueId());
        chestAddSessions.remove(e.getPlayer().getUniqueId());
        packDrafts.remove(e.getPlayer().getUniqueId());
        scriptSearch.remove(e.getPlayer().getUniqueId());
        gameruleSearch.remove(e.getPlayer().getUniqueId());
        dungeonEditorPages.remove(e.getPlayer().getUniqueId());
        dungeonEditorDungeons.remove(e.getPlayer().getUniqueId());
        roomPickers.remove(e.getPlayer().getUniqueId());
        pageDepths.remove(e.getPlayer().getUniqueId());
        lastHolders.remove(e.getPlayer().getUniqueId());
        if (plugin.getPlatformService() != null) {
            plugin.getPlatformService().clearSearchResults(e.getPlayer());
        }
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

    /** 静默保存内存中的配置；没有任何改动缓存时不写盘 */
    private boolean saveWorkingQuiet(EditorSession s, String dungeon) {
        if (s == null) return false;
        String key = dungeon == null ? "root" : dungeon;
        FileConfiguration c = s.working.get(key);
        if (c == null) return false;
        return dungeon == null
                ? ConfigUtil.saveGlobalConfig(c)
                : ConfigUtil.saveDungeonConfig(dungeon, c);
    }

    /** Dialog 退出/关闭时静默保存当前页面对应的配置 */
    public void autoSaveCurrent(Player p) {
        if (p == null) return;
        EditorHolder h = lastHolders.get(p.getUniqueId());
        String d = h == null ? null : h.dungeonName;
        saveWorkingQuiet(session(p), d);
    }

    /** Dialog 脚本列表页搜索关键字：由 PaperDialogBridge 在点击搜索按钮时写入 */
    public void setScriptSearchQuery(Player p, String query) {
        if (p == null) return;
        if (query == null || query.trim().isEmpty()) {
            scriptSearch.remove(p.getUniqueId());
        } else {
            scriptSearch.put(p.getUniqueId(), query.trim());
        }
    }

    /** Dialog GameRule 页搜索关键字：由 PaperDialogBridge 在 Dialog 交互时写入 */
    public void setGameruleSearchQuery(Player p, String query) {
        if (p == null) return;
        if (query == null || query.trim().isEmpty()) {
            gameruleSearch.remove(p.getUniqueId());
        } else {
            gameruleSearch.put(p.getUniqueId(), query.trim());
        }
    }

    // ==================== 物品构建 ====================
    private ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack it = new ItemStack(mat);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            if (name != null) {
                meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
            }
            if (lore != null && !lore.isEmpty()) {
                List<String> translated = new ArrayList<>(lore.size());
                for (String line : lore) {
                    translated.add(line == null ? ""
                            : ChatColor.translateAlternateColorCodes('&', line));
                }
                meta.setLore(translated);
            }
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
        Inventory inv = createGui(new EditorHolder(P_MAIN, null, null, 0), 27, title);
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
        inv.setItem(14, item(Material.WRITABLE_BOOK,
                LanguageManager.get(p, "editor.main.script"),
                List.of(LanguageManager.get(p, "editor.main.script-lore"))));
        inv.setItem(15, item(Material.COMPASS,
                LanguageManager.get(p, "editor.main.join"), null));
        showGui(p, inv);
    }

    // ==================== P2 根配置 ====================
    public void openRoot(Player p) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, null);
        String title = LanguageManager.get(p, "editor.title.root");
        Inventory inv = createGui(new EditorHolder(P_ROOT, null, null, 0), 36, title);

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
        showGui(p, inv);
    }

    // ==================== P3 实例选择 ====================
    public void openDungeonList(Player p, int page) {
        List<String> names = listDungeonNames();
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (names.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.dungeon-list");
        Inventory inv = createGui(new EditorHolder(P_DUNGEON_LIST, null, null, page),
                54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < names.size(); i++) {
            String name = names.get(start + i);
            inv.setItem(9 + i, item(Material.CHEST,
                    LanguageManager.get(p, "editor.dungeon-list.entry", "name", name),
                    List.of(LanguageManager.get(p, "editor.dungeon-list.entry-lore"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(52, item(Material.COMPASS,
                LanguageManager.get(p, "editor.main.join"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-main"), null));
        showGui(p, inv);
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
        UUID id = p.getUniqueId();
        int page = 0;
        if (dungeon != null && dungeon.equals(dungeonEditorDungeons.get(id))) {
            page = dungeonEditorPages.getOrDefault(id, 0);
        }
        openDungeonEditor(p, dungeon, page);
    }

    public void openDungeonEditor(Player p, String dungeon, int page) {
        page = Math.max(0, Math.min(3, page));
        UUID id = p.getUniqueId();
        dungeonEditorPages.put(id, page);
        dungeonEditorDungeons.put(id, dungeon);
        EditorSession s = session(p);
        // ★ 自动锁定锚点
        SelectionManager.Selection sel = SelectionManager.getSelection(id);
        if (sel != null) {
            s.anchorX = sel.minX;
            s.anchorY = sel.minY;
            s.anchorZ = sel.minZ;
        }
        String title = LanguageManager.get(p, "editor.title.dungeon-editor");
        Inventory inv = createGui(new EditorHolder(P_DUNGEON_EDITOR, dungeon, null, page),
                54, title);
        String[] tabs = {"tab-add", "tab-remove", "tab-config", "tab-other"};
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == page;
            List<String> lore = active
                    ? List.of(LanguageManager.get(p, "editor.dungeon-editor.tab-current"))
                    : List.of(LanguageManager.get(p, "editor.dungeon-editor.tab-click"));
            inv.setItem(45 + i, item(active ? Material.LIME_DYE : Material.PAPER,
                    LanguageManager.get(p, "editor.dungeon-editor." + tabs[i]), lore));
        }
        switch (page) {
            case 0 -> {
                inv.setItem(9,  item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-room"), null));
                inv.setItem(10, item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-door"), null));
                inv.setItem(11, item(Material.LIME_DYE, "§a添加动态装饰", null));
                inv.setItem(12, item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-chest"), null));
                inv.setItem(13, item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-spawn"), null));
                inv.setItem(14, item(Material.LIME_DYE, LanguageManager.get(p, "editor.dungeon-editor.add-checkpoint"), null));
                inv.setItem(15, item(Material.EMERALD,
                        LanguageManager.get(p, "editor.shop.btn-add"),
                        List.of(LanguageManager.get(p, "editor.shop.btn-add-lore"))));
                inv.setItem(16, item(Material.CRAFTING_TABLE,
                        LanguageManager.get(p, "editor.recipe.btn-add"),
                        List.of(LanguageManager.get(p, "editor.recipe.btn-add-lore"))));
            }
            case 1 -> {
                inv.setItem(9,  item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-room"), null));
                inv.setItem(10, item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-door"), null));
                inv.setItem(11, item(Material.RED_DYE, "§c移除动态装饰", null));
                inv.setItem(12, item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-chest"), null));
                inv.setItem(13, item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-spawn"), null));
                inv.setItem(14, item(Material.RED_DYE, LanguageManager.get(p, "editor.dungeon-editor.remove-checkpoint"), null));
                inv.setItem(15, item(Material.BARRIER,
                        LanguageManager.get(p, "editor.shop.btn-remove"),
                        List.of(LanguageManager.get(p, "editor.shop.btn-remove-lore"))));
                inv.setItem(16, item(Material.TNT,
                        LanguageManager.get(p, "editor.recipe.btn-remove"),
                        List.of(LanguageManager.get(p, "editor.recipe.btn-remove-lore"))));
            }
            case 2 -> {
                inv.setItem(9, item(Material.BOOK, LanguageManager.get(p, "editor.dungeon-editor.config"), null));
                inv.setItem(10, item(Material.REPEATER,
                        LanguageManager.get(p, "editor.dungeon-editor.refresh"),
                        List.of(LanguageManager.get(p, "editor.dungeon-editor.refresh-lore"))));
                inv.setItem(11, item(Material.PAPER, LanguageManager.get(p, "editor.dungeon-editor.room-config"), null));
                inv.setItem(12, item(Material.BARRIER, LanguageManager.get(p, "editor.dungeon-editor.reset"), null));
                inv.setItem(13, item(Material.COMPARATOR, LanguageManager.get(p, "editor.dungeon-editor.scan"), null));
                inv.setItem(14, item(Material.WRITABLE_BOOK, LanguageManager.get(p, "editor.dungeon-editor.codefiles"), null));
                inv.setItem(15, item(Material.BOOK, LanguageManager.get(p, "editor.dungeon-editor.script-editor"),
                        List.of(LanguageManager.get(p, "editor.dungeon-editor.script-editor-lore"))));
                inv.setItem(16, item(Material.TARGET, LanguageManager.get(p, "objective.btn"),
                        List.of(LanguageManager.get(p, "objective.btn-lore"))));
                inv.setItem(17, item(Material.OAK_SIGN,
                        LanguageManager.get(p, "objective.join-lore"),
                        List.of(LanguageManager.get(p, "objective.join-lore-lore"))));
                inv.setItem(18, item(Material.LIME_STAINED_GLASS,
                        LanguageManager.get(p, "editor2.dungeon-editor.height"),
                        List.of(LanguageManager.get(p, "editor2.dungeon-editor.height-lore"))));
                inv.setItem(19, item(Material.SKELETON_SKULL,
                        LanguageManager.get(p, "editor3.dungeon-editor.mythic"),
                        List.of(LanguageManager.get(p, "editor3.dungeon-editor.mythic-lore"))));
                boolean sfOn = com.him.dungeons.util.ConfigUtil.isSlimefunEnabled(workingConfig(session(p), dungeon));
                inv.setItem(20, item(sfOn ? Material.SLIME_BALL : Material.GRAY_DYE,
                        LanguageManager.get(p, "editor4.dungeon-editor.slimefun"),
                        List.of(LanguageManager.get(p, sfOn ? "editor4.slimefun.on" : "editor4.slimefun.off"))));
            }
            default -> {
                inv.setItem(9, item(Material.NAME_TAG,
                        LanguageManager.get(p, "editor.dungeon-editor.packgen"),
                        List.of(LanguageManager.get(p, "editor.dungeon-editor.packgen-lore"))));
                inv.setItem(10, item(Material.REDSTONE_TORCH, LanguageManager.get(p, "editor.dungeon-editor.test"), null));
                boolean hasTest = hasTestWorld(dungeon);
                inv.setItem(11, item(hasTest ? Material.TNT : Material.GRAY_DYE,
                        LanguageManager.get(p, hasTest
                                ? "editor.dungeon-editor.delete-test"
                                : "editor.dungeon-editor.delete-test-none"), null));
                inv.setItem(12, item(Material.EMERALD, LanguageManager.get(p, "editor.dungeon-editor.join"), null));
            }
        }
        inv.setItem(52, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-list"), null));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-main"), null));
        showGui(p, inv);
    }

    // ==================== P 目标设置 / Objective ====================
    private ItemStack toggleItem(boolean on, Material onMat, Material offMat,
                                 String name, List<String> lore) {
        return item(on ? onMat : offMat, name, lore);
    }

    public void openObjective(Player p, String dungeon) {
        EditorSession s = session(p);
        FileConfiguration cfg = workingConfig(s, dungeon);
        com.him.dungeons.util.ObjectiveConfig.materialize(cfg);
        String title = LanguageManager.get(p, "objective.title");
        Inventory inv = createGui(new EditorHolder(P_OBJECTIVE, dungeon, null, 0), 54, title);

        boolean requireRoom = com.him.dungeons.util.ObjectiveConfig.isRequireRoom(cfg);
        boolean requireType = com.him.dungeons.util.ObjectiveConfig.isRequireRoomType(cfg);
        boolean or = com.him.dungeons.util.ObjectiveConfig.logic(cfg)
                == com.him.dungeons.util.ObjectiveConfig.Logic.OR;
        boolean parallel = com.him.dungeons.util.ObjectiveConfig.isParallel(cfg);
        boolean showNext = com.him.dungeons.util.ObjectiveConfig.isShowNext(cfg);

        inv.setItem(10, toggleItem(parallel, Material.REPEATER, Material.GRAY_DYE,
                LanguageManager.get(p, "objective.parallel"),
                List.of(LanguageManager.get(p, parallel
                        ? "objective.parallel-on" : "objective.parallel-off"))));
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
        inv.setItem(26, item(Material.ZOMBIE_HEAD,
                LanguageManager.get(p, "objective.add-boss-player"), null));
        inv.setItem(27, item(Material.DRAGON_HEAD,
                LanguageManager.get(p, "objective.add-boss-bossroom"), null));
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
        showGui(p, inv);
    }

    private void clickObjective(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        String d = h.dungeonName;
        EditorSession s = session(p);
        FileConfiguration cfg = workingConfig(s, d);
        switch (slot) {
            case 10 -> {
                com.him.dungeons.util.ObjectiveConfig.setParallel(cfg,
                        !com.him.dungeons.util.ObjectiveConfig.isParallel(cfg));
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
            case 18 -> {
                com.him.dungeons.util.ObjectiveConfig.ensureSection(cfg)
                        .set("showNext", !com.him.dungeons.util.ObjectiveConfig.isShowNext(cfg));
                saveWorking(p, s, d);
                openObjective(p, d);
            }
            case 19 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.BREAK, cfg, s);
            case 20 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.PLACE, cfg, s);
            case 21 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.INTERACT, cfg, s);
            case 22 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.ENTITY, cfg, s);
            case 23 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.RETURN_SPAWN, cfg, s);
            case 24 -> addCondition(p, d, com.him.dungeons.util.ObjectiveConfig.Type.INVENTORY, cfg, s);
            case 25 -> beginBlockStateInput(p, d, cfg, s);
            case 26 -> addBossCondition(p, d, cfg, s, "player");
            case 27 -> addBossCondition(p, d, cfg, s, "boss");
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

    private void addBossCondition(Player p, String dungeon, FileConfiguration cfg,
                                  EditorSession s, String spawnRoom) {
        List<com.him.dungeons.util.ObjectiveConfig.Condition> list =
                new ArrayList<>(com.him.dungeons.util.ObjectiveConfig.conditions(cfg));
        list.add(com.him.dungeons.util.ObjectiveConfig.bossCondition(spawnRoom));
        com.him.dungeons.util.ObjectiveConfig.setConditions(cfg, list);
        saveWorking(p, s, dungeon);
        MessageUtil.sendMessage(p, "objective.added",
                "index", list.size(), "type", "BOSS");
        openObjective(p, dungeon);
    }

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
            case BOSS:
                return LanguageManager.get("player".equalsIgnoreCase(c.spawnRoom)
                        ? "objective.desc-boss-player" : "objective.desc-boss-bossroom");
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
            beginHandPick(p,
                    LanguageManager.get(p, "objective.hand-prompt"),
                    pl -> {
                        ItemStack hand = mainHand(pl);
                        if (hand == null) {
                            MessageUtil.sendError(pl, "objective.no-hand");
                            openObjective(pl, dungeon);
                            return;
                        }
                        com.him.dungeons.util.ObjectiveConfig.Condition cond;
                        if (type == com.him.dungeons.util.ObjectiveConfig.Type.INTERACT) {
                            // 完整序列化，保留 Slimefun 等插件写入的全部 meta
                            cond = new com.him.dungeons.util.ObjectiveConfig.Condition(
                                    type, hand.getType(), hand.serialize(), null, null);
                        } else {
                            cond = new com.him.dungeons.util.ObjectiveConfig.Condition(
                                    type, hand.getType(), null, null, null);
                        }
                        List<com.him.dungeons.util.ObjectiveConfig.Condition> list =
                                new ArrayList<>(com.him.dungeons.util.ObjectiveConfig.conditions(cfg));
                        list.add(cond);
                        com.him.dungeons.util.ObjectiveConfig.setConditions(cfg, list);
                        saveWorking(pl, s, dungeon);
                        MessageUtil.sendMessage(pl, "objective.added",
                                "index", list.size(), "type", type.name());
                        openObjective(pl, dungeon);
                    },
                    () -> openObjective(p, dungeon));
            return;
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
        Inventory inv = createGui(new EditorHolder(P_CONFIG_CAT, dungeon, null, 0),
                27, title);
        inv.setItem(10, item(Material.BOOK, LanguageManager.get(p, "editor.config-cat.root"), null));
        inv.setItem(11, item(Material.COMPARATOR, LanguageManager.get(p, "editor.config-cat.gen"), null));
        inv.setItem(12, item(Material.GRASS_BLOCK, LanguageManager.get(p, "editor.config-cat.world"), null));
        inv.setItem(13, item(Material.PLAYER_HEAD, LanguageManager.get(p, "editor.config-cat.player"), null));
        inv.setItem(14, item(Material.SKELETON_SKULL, LanguageManager.get(p, "editor.config-cat.boss"), null));
        inv.setItem(15, item(Material.GOLD_INGOT, LanguageManager.get(p, "editor.config-cat.economy"), null));
        inv.setItem(16, item(Material.SLIME_BALL, LanguageManager.get(p, "editor.config-cat.soft"), null));
        inv.setItem(26, item(Material.ARROW, LanguageManager.get(p, "editor.config-cat.back"), null));
        showGui(p, inv);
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
                new Field(Material.ENDER_CHEST, "editor.field.deep-clone", "dungeonInstance.deepCloneInventory"),
                new Field(Material.CLOCK, "editor.field.time", "dungeonInstance.time"),
                new Field(Material.CLOCK, "editor.field.dungeon-time", "dungeonInstance.dungeonTime"),
                new Field(Material.WATER_BUCKET, "editor.field.weather", "dungeonInstance.weather"),
                new Field(Material.IRON_SWORD, "editor.field.difficulty", "dungeonInstance.difficulty"),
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
        if (dialogBridge != null && dialogBridge.isActive(p)) {
            openConfigFormDialog(p, dungeon, section, s, c, fields, title);
            return;
        }
        Inventory inv = createGui(new EditorHolder(P_CONFIG_SECTION, dungeon, section, page),
                54, title);
        int slot = 9;
        for (Field f : fields) {
            if (slot >= 45) break;
            Object v = c.get(f.path);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.common.current",
                    "value", formatFieldValue(p, f.path, v)));
            lore.add(LanguageManager.get(p, "editor.common.path", "path", f.path));
            lore.add(LanguageManager.get(p, "dungeonInstance.lobby".equals(f.path)
                    ? "editor.field.lobby-lore"
                    : isBooleanField(f.path)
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
        showGui(p, inv);
    }

    /** Dialog 模式：把配置分类页渲染成内联表单（标量直接改，复杂项按钮打开子编辑器） */
    private void openConfigFormDialog(Player p, String dungeon, String section,
                                      EditorSession s, FileConfiguration c,
                                      List<Field> fields, String title) {
        List<ConfigFormField> forms = new ArrayList<>();
        for (int i = 0; i < fields.size(); i++) {
            Field f = fields.get(i);
            Object v = c.get(f.path);
            String label = LanguageManager.get(p, f.name);
            String key = "f" + i;
            int slot = 9 + i;
            if ("dungeonInstance.lobby".equals(f.path)) {
                String tip = LanguageManager.get(p, "editor.common.current",
                        "value", formatFieldValue(p, f.path, v)) + "\n"
                        + LanguageManager.get(p, "editor.field.lobby-lore");
                forms.add(ConfigFormField.action(key, f.path, label, tip, () -> {
                    setLobbyHere(p, dungeon, c, s);
                    openConfigSection(p, dungeon, section, 0);
                }));
            } else if (isConfigActionField(c, f.path, v)) {
                String tip = LanguageManager.get(p, "editor.common.current",
                        "value", formatFieldValue(p, f.path, v)) + "\n"
                        + LanguageManager.get(p, "editor.common.path", "path", f.path);
                forms.add(ConfigFormField.action(key, f.path, label, tip,
                        () -> clickConfigSection(p,
                                new EditorHolder(P_CONFIG_SECTION, dungeon, section, 0), slot, null)));
            } else if (isExplosionField(f.path)) {
                forms.add(ConfigFormField.option(key, f.path, label, normalizeExplosion(v),
                        List.of("allow", "damage_only", "deny"),
                        List.of(LanguageManager.get(p, "editor.explosion.allow"),
                                LanguageManager.get(p, "editor.explosion.damage"),
                                LanguageManager.get(p, "editor.explosion.deny"))));
            } else if (f.path.endsWith("corridor.theme")) {
                String cur = v == null ? "stone" : v.toString().toLowerCase(Locale.ROOT);
                if (!CorridorBuilder.THEMES.contains(cur)) cur = "stone";
                List<String> labels = new ArrayList<>();
                for (String theme : CorridorBuilder.THEMES) labels.add("§f" + theme);
                forms.add(ConfigFormField.option(key, f.path, label, cur,
                        CorridorBuilder.THEMES, labels));
            } else if (f.path.endsWith("respawnMode")) {
                String cur = v == null ? "checkpoint" : v.toString().toLowerCase(Locale.ROOT);
                if (!"lobby".equals(cur) && !"spectator".equals(cur)) cur = "checkpoint";
                forms.add(ConfigFormField.option(key, f.path, label, cur,
                        List.of("lobby", "checkpoint", "spectator"),
                        List.of(LanguageManager.get(p, "editor.respawn-mode.lobby"),
                                LanguageManager.get(p, "editor.respawn-mode.checkpoint"),
                                LanguageManager.get(p, "editor.respawn-mode.spectator"))));
            } else if (f.path.endsWith("timeoutAction")) {
                String cur = "extend".equalsIgnoreCase(String.valueOf(v)) ? "extend" : "forceEnd";
                forms.add(ConfigFormField.option(key, f.path, label, cur,
                        List.of("extend", "forceEnd"),
                        List.of(LanguageManager.get(p, "editor.timeout-action.extend"),
                                LanguageManager.get(p, "editor.timeout-action.force-end"))));
            } else if (f.path.endsWith("shareMode")) {
                String cur = "split".equalsIgnoreCase(String.valueOf(v)) ? "split" : "each";
                forms.add(ConfigFormField.option(key, f.path, label, cur,
                        List.of("split", "each"),
                        List.of(LanguageManager.get(p, "editor.share-mode.split"),
                                LanguageManager.get(p, "editor.share-mode.each"))));
            } else if (f.path.endsWith("ListType")) {
                String cur = v != null && "black".equalsIgnoreCase(v.toString()) ? "black" : "white";
                forms.add(ConfigFormField.option(key, f.path, label, cur,
                        List.of("white", "black"),
                        List.of(LanguageManager.get(p, "editor.list-type.whitelist"),
                                LanguageManager.get(p, "editor.list-type.blacklist"))));
            } else if (isBooleanField(f.path) || v instanceof Boolean) {
                boolean b = v instanceof Boolean bb ? bb : booleanDefault(f.path);
                forms.add(ConfigFormField.bool(key, f.path, label, b));
            } else if (v instanceof Integer || v instanceof Long) {
                forms.add(ConfigFormField.number(key, f.path, label, ((Number) v).longValue()));
            } else {
                forms.add(ConfigFormField.text(key, f.path, label,
                        v == null ? "" : String.valueOf(v)));
            }
        }
        dialogBridge.openConfigForm(p, title, forms,
                LanguageManager.get(p, "editor.dialog.form-back"),
                values -> applyConfigFormValues(p, c, forms, values),
                () -> {
                    saveWorkingQuiet(s, dungeon);
                    openConfigCat(p, dungeon);
                });
    }

    private static boolean isConfigActionField(FileConfiguration c, String path, Object v) {
        if (path.endsWith(".gameRules")) return true;
        ConfigurationSection sec = c.getConfigurationSection(path);
        if (sec != null || v instanceof ConfigurationSection
                || path.endsWith("vault") || path.endsWith("playerPoints")) {
            return true;
        }
        return v instanceof List || path.endsWith("Allow")
                || path.endsWith("Settings") || path.endsWith("Mobs")
                || path.endsWith("bossType") || path.endsWith("bossNbt")
                || path.endsWith("GenerateBlocks") || path.endsWith("consoleCommands")
                || isComplexField(path);
    }

    private static String normalizeExplosion(Object v) {
        String s = v == null ? "deny" : v.toString().toLowerCase(Locale.ROOT);
        if ("allow".equals(s)) return "allow";
        if (s.startsWith("damage")) return "damage_only";
        return "deny";
    }

    /** 把实例大厅传送点设为玩家当前位置（格式与 /dg setlobby 一致） */
    private void setLobbyHere(Player p, String dungeon, FileConfiguration c, EditorSession s) {
        Location loc = p.getLocation();
        String value = loc.getWorld().getName() + "," + loc.getX() + "," + loc.getY()
                + "," + loc.getZ() + "," + loc.getYaw() + "," + loc.getPitch();
        c.set("dungeonInstance.lobby", value);
        saveWorkingQuiet(s, dungeon);
        MessageUtil.sendMessage(p, "command.setlobby.success",
                "dungeon", dungeon,
                "world", loc.getWorld().getName(),
                "x", String.format("%.1f", loc.getX()),
                "y", String.format("%.1f", loc.getY()),
                "z", String.format("%.1f", loc.getZ()));
    }

    private void applyConfigFormValues(Player p, FileConfiguration c,
                                       List<ConfigFormField> forms,
                                       Map<String, String> values) {
        if (values == null) return;
        for (ConfigFormField f : forms) {
            if (f.kind == ConfigFormField.Kind.ACTION) continue;
            if (!values.containsKey(f.path)) continue;
            String raw = values.get(f.path);
            if (raw == null) continue;
            switch (f.kind) {
                case BOOL -> c.set(f.path, Boolean.parseBoolean(raw.trim()));
                case INT -> {
                    try {
                        c.set(f.path, Long.parseLong(raw.trim()));
                    } catch (NumberFormatException ex) {
                        MessageUtil.sendError(p, "editor.common.invalid-int");
                    }
                }
                case ENUM -> c.set(f.path, raw);
                case TEXT -> {
                    String val = raw;
                    if (f.path.startsWith("dungeonInstance.corridor.")
                            && raw.trim().equals("-")) {
                        val = "";
                    }
                    c.set(f.path, val);
                }
                default -> { }
            }
        }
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
            "dungeonInstance.deepCloneInventory",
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (keys.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.room-list");
        Inventory inv = createGui(new EditorHolder(P_ROOM_LIST, dungeon, null, page),
                54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < keys.size(); i++) {
            String key = keys.get(start + i);
            int weight = c.getInt("dungeonInstance.structureChoose." + key, 50);
            inv.setItem(9 + i, item(Material.PAPER,
                    LanguageManager.get(p, "editor.room-list.entry", "name", key),
                    List.of(LanguageManager.get(p, "editor.room-list.entry-lore", "weight", weight))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(52, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-edit"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-main"), null));
        showGui(p, inv);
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
        Inventory inv = createGui(new EditorHolder(P_ROOM_CONFIG, dungeon, baseName, 0), 27, title);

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
    showGui(p, inv);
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (doors.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.door-list", "room", baseName);
        Inventory inv = createGui(new EditorHolder(P_DOOR_LIST, dungeon, baseName, page),
                54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < doors.size(); i++) {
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
        showGui(p, inv);
    }

    // ==================== P6a-i-1 单门 ====================
public void openSingleDoor(Player p, String dungeon, String baseName, int index) {
    List<YamlDoorUtil.DoorAnchor> doors =
            RoomConfigReader.read(dungeon, baseName).doors;
    if (index < 0 || index >= doors.size()) { openDoorList(p, dungeon, baseName, 0); return; }
    YamlDoorUtil.DoorAnchor door = doors.get(index);

    String title = LanguageManager.get(p, "editor.title.single-door",
            "room", baseName + "#" + index);
    Inventory inv = createGui(new EditorHolder(P_SINGLE_DOOR, dungeon,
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
    showGui(p, inv);
}

    // ==================== P6a-ii 箱子列表 ====================
    public void openChestList(Player p, String dungeon, String baseName, int page) {
        List<Map<?, ?>> chests = readChestMaps(dungeon, baseName);
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (chests.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.chest-list", "room", baseName);
        Inventory inv = createGui(new EditorHolder(P_CHEST_LIST, dungeon, baseName, page),
                54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < chests.size(); i++) {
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
        showGui(p, inv);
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
        Inventory inv = createGui(new EditorHolder(P_SINGLE_CHEST, dungeon,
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
        showGui(p, inv);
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
        Inventory inv = createGui(new EditorHolder(pid, dungeon, baseName, 0), 27, title);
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
        showGui(p, inv);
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (files.length - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String rel = relDir == null ? "" : relDir;
        String title = rel.isEmpty()
                ? LanguageManager.get(p, "editor.title.code-files")
                : LanguageManager.get(p, "editor.title.code-files-sub", "dir", rel);
        Inventory inv = createGui(new EditorHolder(P_CODE_FILES, dungeon, rel, page),
                54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < files.length; i++) {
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
                if (!isDialogMode(p)) {
                    lore.add(LanguageManager.get(p, "editor.code-files.click-edit"));
                    lore.add(LanguageManager.get(p, "editor.code-files.right-level"));
                }
            }
            inv.setItem(9 + i, item(f.isDirectory() ? Material.CHEST : Material.PAPER,
                    (f.isDirectory() ? "§a" : "§e") + f.getName(), lore));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1,
                        "total", maxPage + 1), null));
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
        showGui(p, inv);
    }

    // ==================== 脚本编辑器（列表 + 搜索） ====================
    private File scriptBaseDir(String dungeon) {
        if (dungeon == null) {
            if (!himdslAvailable()) return null;
            return com.him.dungeons.himdsl.HimDslBridge.scriptRoot();
        }
        return new File(plugin.getDataFolder(), dungeon + "/code");
    }

    private void collectScripts(File dir, String prefix, List<String> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        Arrays.sort(files, Comparator.comparing(File::isDirectory).reversed()
                .thenComparing(File::getName));
        for (File f : files) {
            if (f.isDirectory()) {
                collectScripts(f, prefix + f.getName() + "/", out);
            } else if (f.isFile()) {
                if (prefix.isEmpty() && "config.yml".equalsIgnoreCase(f.getName())) continue;
                if (f.getName().startsWith(".")) continue;
                out.add(prefix + f.getName());
            }
        }
    }

    private List<String> filteredScripts(Player p, String dungeon) {
        File base = scriptBaseDir(dungeon);
        List<String> out = new ArrayList<>();
        if (base == null || !base.exists()) return out;
        List<String> all = new ArrayList<>();
        collectScripts(base, "", all);
        String query = scriptSearch.getOrDefault(p.getUniqueId(), "")
                .trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return all;
        for (String rel : all) {
            if (rel.toLowerCase(Locale.ROOT).contains(query)) out.add(rel);
        }
        return out;
    }

    public void openScriptList(Player p, String dungeon, int page) {
        if (!ScriptEditorListener.canEdit(p)) {
            MessageUtil.sendError(p, "script.no-permission");
            return;
        }
        File base = scriptBaseDir(dungeon);
        if (base == null) {
            MessageUtil.sendError(p, "script.unavailable");
            return;
        }
        if (!base.exists()) base.mkdirs();
        String query = scriptSearch.getOrDefault(p.getUniqueId(), "");
        List<String> files = filteredScripts(p, dungeon);
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (files.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = dungeon == null
                ? LanguageManager.get(p, "editor.title.script-list")
                : LanguageManager.get(p, "editor.title.script-list-dungeon", "dungeon", dungeon);
        Inventory inv = createGui(new EditorHolder(P_SCRIPT_LIST, dungeon, query, page),
                54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < files.size(); i++) {
            String rel = files.get(start + i);
            File f = new File(base, rel);
            inv.setItem(9 + i, item(Material.WRITTEN_BOOK, "&e" + rel,
                    List.of(
                            LanguageManager.get(p, "editor.script-list.entry-lore",
                                    "bytes", f.length()),
                            LanguageManager.get(p, "editor.script-list.entry-click"))));
        }
        List<String> infoLore = new ArrayList<>();
        infoLore.add(LanguageManager.get(p, "editor.script-list.info-lore",
                "count", files.size()));
        if (!query.isEmpty()) {
            infoLore.add(LanguageManager.get(p, "editor.script-list.info-query",
                    "query", query));
        }
        inv.setItem(4, item(Material.BOOK,
                LanguageManager.get(p, "editor.script-list.info"), infoLore));
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.SPYGLASS,
                LanguageManager.get(p, "editor.script-list.search"),
                List.of(LanguageManager.get(p, "editor.script-list.search-lore"))));
        if (!query.isEmpty()) {
            inv.setItem(46, item(Material.BARRIER,
                    LanguageManager.get(p, "editor.script-list.clear"), null));
        }
        inv.setItem(47, item(Material.REPEATER,
                LanguageManager.get(p, "editor.script-list.refresh"), null));
        inv.setItem(48, item(Material.WRITABLE_BOOK,
                LanguageManager.get(p, "editor.script-list.new"),
                List.of(LanguageManager.get(p, "editor.script-list.new-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, dungeon == null
                        ? "editor.common.back-main" : "editor.common.back-edit"), null));
        showGui(p, inv);
    }

    private void clickScriptList(Player p, EditorHolder h, int slot) {
        String dungeon = h.dungeonName;
        int page = h.pageIndex;
        if (slot == 0) { openScriptList(p, dungeon, Math.max(0, page - 1)); return; }
        if (slot == 8) { openScriptList(p, dungeon, page + 1); return; }
        if (slot == 53) {
            if (dungeon == null) openMain(p);
            else openDungeonEditor(p, dungeon);
            return;
        }
        if (slot == 45) {
            if (dialogBridge != null && dialogBridge.isActive(p)) {
                openScriptList(p, dungeon, 0);
            } else {
                beginInput(p, LanguageManager.get(p, "editor.script-list.search-prompt"),
                        input -> {
                            String q = input.trim();
                            if ("-".equals(q)) {
                                scriptSearch.remove(p.getUniqueId());
                                MessageUtil.sendMessage(p, "editor.script-list.query-cleared");
                            } else {
                                scriptSearch.put(p.getUniqueId(), q);
                                MessageUtil.sendMessage(p, "editor.script-list.query-set",
                                        "query", q);
                            }
                            openScriptList(p, dungeon, 0);
                        },
                        () -> openScriptList(p, dungeon, page));
            }
            return;
        }
        if (slot == 46) {
            scriptSearch.remove(p.getUniqueId());
            MessageUtil.sendMessage(p, "editor.script-list.query-cleared");
            openScriptList(p, dungeon, 0);
            return;
        }
        if (slot == 47) { openScriptList(p, dungeon, page); return; }
        if (slot == 48) { beginCreateScriptIn(p, dungeon, scriptBaseDir(dungeon)); return; }
        if (slot >= 9 && slot < 45) {
            List<String> files = filteredScripts(p, dungeon);
            int idx = page * listPageSize(p) + (slot - 9);
            if (idx < 0 || idx >= files.size()) return;
            String rel = files.get(idx);
            File base = scriptBaseDir(dungeon);
            if (base == null) {
                MessageUtil.sendError(p, "script.unavailable");
                return;
            }
            File f = new File(base, rel);
            if (!f.isFile()) {
                MessageUtil.sendError(p, "editor.script-list.not-found", "file", rel);
                openScriptList(p, dungeon, page);
                return;
            }
            ScriptEditorListener editor = plugin.getScriptEditor();
            if (editor == null || !himdslAvailable()) {
                MessageUtil.sendError(p, "script.unavailable");
                return;
            }
            editor.openEditor(p, base, rel, dungeon,
                    () -> openScriptList(p, dungeon, page));
        }
    }

    private void beginCreateScriptIn(Player p, String dungeon, File base) {
        if (!ScriptEditorListener.canEdit(p)) {
            MessageUtil.sendError(p, "script.no-permission");
            return;
        }
        if (base == null) {
            MessageUtil.sendError(p, "script.unavailable");
            return;
        }
        if (!base.exists()) base.mkdirs();
        beginInput(p, LanguageManager.get(p, "editor.script-list.new-prompt"),
                in -> {
                    String name = ScriptEditorListener.normalizePath(in);
                    if (name == null) {
                        MessageUtil.sendError(p, "script.bad-path");
                        openScriptList(p, dungeon, 0);
                        return;
                    }
                    if (!name.toLowerCase().endsWith(".himdsl")) name = name + ".himdsl";
                    File target = new File(base, name);
                    if (target.exists()) {
                        MessageUtil.sendError(p, "editor.code-files.exists", "file", name);
                        openScriptList(p, dungeon, 0);
                        return;
                    }
                    File parent = target.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        MessageUtil.sendError(p, "editor.msg.file-read-fail",
                                "error", parent.getPath());
                        openScriptList(p, dungeon, 0);
                        return;
                    }
                    try {
                        java.nio.file.Files.write(target.toPath(),
                                ("// " + name + "\n").getBytes(
                                        java.nio.charset.StandardCharsets.UTF_8));
                    } catch (Exception ex) {
                        MessageUtil.sendError(p, "editor.msg.file-read-fail",
                                "error", ex.getMessage());
                        openScriptList(p, dungeon, 0);
                        return;
                    }
                    MessageUtil.sendMessage(p, "editor.code-files.created", "file", name);
                    if (plugin.getScriptEditor() != null) {
                        plugin.getScriptEditor().openEditor(p, base, name, dungeon,
                                () -> openScriptList(p, dungeon, 0));
                    }
                },
                () -> openScriptList(p, dungeon, 0));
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
            case P_SCRIPT_LIST -> clickScriptList(p, h, slot);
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
            case P_PLATFORM_SEARCH -> clickPlatformSearch(p, h, slot);
            case P_PLATFORM_PICK -> clickPlatformPick(p, h, slot, e);
            case P_PLATFORM_ZIPS -> clickPlatformZips(p, h, slot, e);
            case P_PLATFORM_REVIEW -> clickPlatformReview(p, h, slot, e);
            case P_PLATFORM_NBT -> clickPlatformNbt(p, h, slot, e);
            case P_PLATFORM_SCRIPTS -> clickPlatformScripts(p, h, slot, e);
            case P_PACKGEN -> clickPackGen(p, h, slot);
            case P_ROOM_PICKER -> clickRoomPicker(p, h, slot);
            case P_SHOP_LIST -> clickShopList(p, h, slot, e);
            case P_SHOP_EDIT -> clickShopEdit(p, h, slot);
            case P_SHOP_ITEMS -> clickShopItems(p, h, slot, e);
            case P_SHOP_ENTRY -> clickShopEntry(p, h, slot);
            case P_SHOP_COSTS -> clickShopCosts(p, h, slot);
            case P_RECIPE_LIST -> clickRecipeList(p, h, slot, e);
            case P_RECIPE_TYPE -> clickRecipeType(p, h, slot);
            case P_RECIPE_EDIT -> clickRecipeEdit(p, h, slot);
        }
    }

    // ==================== 钩子管理 ====================
    public void openHookOverview(Player p) {
        DungeonHookRegistry reg = plugin.getHookRegistry();
        int total = reg.countAll();
        String title = LanguageManager.get(p, "editor.title.hook-overview");
        Inventory inv = createGui(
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
            if (n > 0 && !isDialogMode(p)) {
                lore.add(LanguageManager.get(p, "editor.hook-overview.clear-type-lore"));
            }
            inv.setItem(i, item(mat, "§e" + t.displayName(), lore));
        }

        List<String> clearAllLore = new ArrayList<>();
        clearAllLore.add(LanguageManager.get(p, "editor.hook-overview.clear-all-lore1",
                "total", total));
        if (!isDialogMode(p)) {
            clearAllLore.add(LanguageManager.get(p, "editor.hook-overview.clear-all-lore2"));
        }
        clearAllLore.add(LanguageManager.get(p, "editor.hook-overview.clear-all-lore3"));
        inv.setItem(45, item(Material.TNT,
                LanguageManager.get(p, "editor.hook-overview.clear-all"), clearAllLore));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-main"), null));
        showGui(p, inv);
    }

    public void openHookDetail(Player p, HookType type, int page) {
        DungeonHookRegistry reg = plugin.getHookRegistry();
        List<?> hooks = reg.getHooks(type);

        int perPage = listPageSize(p);
        int maxPage = Math.max(0, (hooks.size() - 1) / perPage);
        if (page < 0) page = 0;
        if (page > maxPage) page = maxPage;

        String title = LanguageManager.get(p, "editor.title.hook-detail",
                "name", type.displayName());
        Inventory inv = createGui(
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
        List<String> clearTypeLore = new ArrayList<>();
        clearTypeLore.add(LanguageManager.get(p, "editor.hook-detail.clear-type-lore1",
                "count", hooks.size()));
        if (!isDialogMode(p)) {
            clearTypeLore.add(LanguageManager.get(p, "editor.hook-detail.clear-type-lore2"));
        }
        inv.setItem(45, item(Material.TNT,
                LanguageManager.get(p, "editor.hook-detail.clear-type"), clearTypeLore));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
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
                MessageUtil.sendError(p, isDialogMode(p)
                        ? "editor.msg.hook-confirm-all-dialog"
                        : "editor.msg.hook-confirm-all");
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
                MessageUtil.sendError(p, isDialogMode(p)
                        ? "editor.msg.hook-confirm-type-dialog"
                        : "editor.msg.hook-confirm-type");
            }
            return;
        }
        if (slot >= 9 && slot < 45) {
            int idx = h.pageIndex * listPageSize(p) + (slot - 9);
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
        } else if (slot == 14) {
            openScriptList(p, null, 0);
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
            ItemStack it = topItem(p, slot);
            if (it != null && it.hasItemMeta() && it.getItemMeta() != null) {
                String name = ChatColor.stripColor(it.getItemMeta().getDisplayName());
                openDungeonEditor(p, name);
            }
        }
    }

    private void clickDungeonEditor(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName;
        if (slot >= 45 && slot <= 48) {
            openDungeonEditor(p, d, slot - 45);
            return;
        }
        if (slot == 52) { openDungeonList(p, 0); return; }
        if (slot == 53) { openMain(p); return; }
        switch (h.pageIndex) {
            case 0 -> {
                switch (slot) {
                    case 9  -> beginAddRoom(p, d);
                    case 10 -> beginAddDoor(p, d);
                    case 11 -> beginAddDecoration(p, d, null);
                    case 12 -> beginAddChest(p, d);
                    case 13 -> beginAddSpawn(p, d);
                    case 14 -> beginAddCheckpoint(p, d);
                    case 15 -> openShopList(p, d, 0, 0);
                    case 16 -> openRecipeList(p, d, 0, 0);
                    default -> { }
                }
            }
            case 1 -> {
                switch (slot) {
                    case 9  -> beginRemoveRoom(p, d);
                    case 10 -> beginRemoveDoor(p, d);
                    case 11 -> openDecoList(p, d, 0);
                    case 12 -> beginRemoveChest(p, d);
                    case 13 -> beginRemoveSpawn(p, d);
                    case 14 -> beginRemoveCheckpoint(p, d);
                    case 15 -> openShopList(p, d, 0, 1);
                    case 16 -> openRecipeList(p, d, 0, 1);
                    default -> { }
                }
            }
            case 2 -> {
                switch (slot) {
                    case 9 -> openConfigCat(p, d);
                    case 10 -> {
                        session(p).working.remove(d);
                        MessageUtil.sendMessage(p, "editor.msg.reloaded-config");
                        openDungeonEditor(p, d);
                    }
                    case 11 -> openRoomList(p, d, 0);
                    case 12 -> handleResetToDefault(p, d);
                    case 13 -> { plugin.scanAndRegisterRooms(d); openDungeonEditor(p, d); }
                    case 14 -> openCodeFiles(p, d, "", 0);
                    case 15 -> openScriptList(p, d, 0);
                    case 16 -> openObjective(p, d);
                    case 17 -> beginInput(p,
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
                    case 18 -> beginHeightInput(p, d);
                    case 19 -> openMythic(p, d);
                    case 20 -> {
                        boolean cur = com.him.dungeons.util.ConfigUtil.isSlimefunEnabled(workingConfig(session(p), d));
                        workingConfig(session(p), d).set("dungeonInstance.slimefunEnabled", !cur);
                        saveWorking(p, session(p), d);
                        MessageUtil.sendMessage(p, "editor4.slimefun.toggled", "value", !cur);
                        openDungeonEditor(p, d);
                    }
                    default -> { }
                }
            }
            default -> {
                switch (slot) {
                    case 9 -> openPackGen(p, d);
                    case 10 -> { p.closeInventory(); plugin.generateTestWorld(d, p); }
                    case 11 -> {
                        p.closeInventory();
                        plugin.deleteTestWorld(d);
                        MessageUtil.sendMessage(p, "editor.msg.test-world-deleted");
                        Bukkit.getScheduler().runTaskLater(plugin, () -> openDungeonEditor(p, d), 5L);
                    }
                    case 12 -> { p.closeInventory(); plugin.startDungeon(p, d, "single"); }
                    default -> { }
                }
            }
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (list.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.list", "path", configPath);
        Inventory inv = createGui(
                new EditorHolder(P_LIST_EDITOR, dungeon, configPath, page, sourceSection),
                54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < list.size(); i++) {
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
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.common.add"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (keys.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.map", "path", configPath);
        Inventory inv = createGui(
                new EditorHolder(P_MAP_EDITOR, dungeon, configPath, page, sourceSection),
                54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < keys.size(); i++) {
            String k = keys.get(start + i);
            Object v = sec.get(k);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.map-editor.entry-lore", "value", v));
            if (!isDialogMode(p)) {
                lore.add(LanguageManager.get(p, "editor.common.click-edit-delete"));
            }
            inv.setItem(9 + i, item(Material.PAPER,
                    LanguageManager.get(p, "editor.map-editor.entry", "key", k), lore));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.common.add"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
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

        if ("dungeonInstance.lobby".equals(f.path)) {
            setLobbyHere(p, h.dungeonName, c, s);
            openConfigSection(p, h.dungeonName, h.contextKey, 0);
            return;
        }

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

    private List<String> filteredGameRuleNames(Player p) {
        List<String> all = allGameRuleNames();
        String query = gameruleSearch.getOrDefault(p.getUniqueId(), "")
                .trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return all;
        List<String> out = new ArrayList<>();
        for (String name : all) {
            if (name.toLowerCase(Locale.ROOT).contains(query)) out.add(name);
        }
        return out;
    }

    public void openGameRules(Player p, String dungeon, int page) {
        EditorSession s = session(p);
        FileConfiguration c = workingConfig(s, dungeon);
        ConfigurationSection sec = c.getConfigurationSection(GAMERULES_ROOT);
        String query = gameruleSearch.getOrDefault(p.getUniqueId(), "");
        List<String> rules = filteredGameRuleNames(p);
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (rules.size() - 1) / ps);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.gamerules");
        Inventory inv = createGui(
                new EditorHolder(P_GAMERULES, dungeon, query, cur), 54, title);
        World ref = gameruleRefWorld();
        int start = cur * ps;
        for (int i = 0; i < ps && start + i < rules.size(); i++) {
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
            if (configured && !isDialogMode(p)) {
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
        List<String> infoLore = new ArrayList<>();
        infoLore.add(LanguageManager.get(p, "editor.gamerules.info-lore",
                "count", rules.size(), "page", cur + 1, "total", maxPage + 1));
        if (!query.isEmpty()) {
            infoLore.add(LanguageManager.get(p, "editor.gamerules.info-query",
                    "query", query));
        }
        inv.setItem(4, item(Material.BOOK,
                LanguageManager.get(p, "editor.gamerules.info"), infoLore));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.BARRIER,
                LanguageManager.get(p, "editor.gamerules.reset-all"),
                List.of(LanguageManager.get(p, "editor.gamerules.reset-all-lore"))));
        inv.setItem(46, item(Material.SPYGLASS,
                LanguageManager.get(p, "editor.gamerules.search"),
                List.of(LanguageManager.get(p, "editor.gamerules.search-lore"))));
        if (!query.isEmpty()) {
            inv.setItem(47, item(Material.BARRIER,
                    LanguageManager.get(p, "editor.gamerules.clear"), null));
        }
        inv.setItem(49, item(Material.LIME_DYE,
                LanguageManager.get(p, "objective.save"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
    }

    private void clickGameRules(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        int page = h.pageIndex;
        if (slot == 0) { openGameRules(p, h.dungeonName, Math.max(0, page - 1)); return; }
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
        if (slot == 46) {
            if (isDialogMode(p)) {
                openGameRules(p, h.dungeonName, 0);
            } else {
                beginInput(p, LanguageManager.get(p, "editor.gamerules.search-prompt"),
                        input -> {
                            String q = input.trim();
                            if ("-".equals(q)) {
                                gameruleSearch.remove(p.getUniqueId());
                                MessageUtil.sendMessage(p, "editor.gamerules.query-cleared");
                            } else {
                                gameruleSearch.put(p.getUniqueId(), q);
                                MessageUtil.sendMessage(p, "editor.gamerules.query-set",
                                        "query", q);
                            }
                            openGameRules(p, h.dungeonName, 0);
                        },
                        () -> openGameRules(p, h.dungeonName, page));
            }
            return;
        }
        if (slot == 47) {
            gameruleSearch.remove(p.getUniqueId());
            MessageUtil.sendMessage(p, "editor.gamerules.query-cleared");
            openGameRules(p, h.dungeonName, 0);
            return;
        }
        if (slot < 9 || slot >= 45) return;
        List<String> rules = filteredGameRuleNames(p);
        int idx = page * listPageSize(p) + (slot - 9);
        if (idx < 0 || idx >= rules.size()) {
            openGameRules(p, h.dungeonName, 0);
            return;
        }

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
            ItemStack it = topItem(p, slot);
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
        Inventory inv = createGui(new EditorHolder(P_MYTHIC, dungeon, null, 0), 54, title);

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
        showGui(p, inv);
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
    public void beginHeightInput(Player p, String dungeon) {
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
    private void openAddDecoForm(Player p, String dungeon, String fixedBase,
                                 Map<String, String> draft) {
        EditorSession s = session(p);
        List<ConfigFormField> fields = new ArrayList<>();
        if (fixedBase == null) {
            fields.add(roomPathField(p, draft));
            fields.add(roomPickField(p, dungeon, draft,
                    () -> openAddDecoForm(p, dungeon, null, draft)));
        }
        fields.add(ConfigFormField.text("id", "id",
                LanguageManager.get(p, "editor.form.deco-id"),
                draft.getOrDefault("id", "")));
        fields.add(ConfigFormField.text("probability", "probability",
                LanguageManager.get(p, "editor.form.deco-probability"),
                draftOr(draft, "probability", "50")));
        fields.add(ConfigFormField.bool("replace", "replace",
                LanguageManager.get(p, "editor.form.deco-replace"),
                Boolean.parseBoolean(draftOr(draft, "replace", "false"))));
        beginForm(p, LanguageManager.get(p, "editor.form.add-deco-title"), fields, draft, () -> {
            String baseName = fixedBase != null ? fixedBase : draft.getOrDefault("path", "").trim();
            if (baseName.isEmpty()) {
                MessageUtil.sendError(p, "editor.form.need-room-path");
                openAddDecoForm(p, dungeon, fixedBase, draft);
                return;
            }
            if (s.anchorX == Integer.MIN_VALUE) {
                MessageUtil.sendError(p, "§c锚点未锁定！请先用木镐框选整个主房间，再添加装饰！");
                openDungeonEditor(p, dungeon, 0);
                return;
            }
            String decoId = draftOr(draft, "id", "");
            if (decoId.isEmpty()) {
                MessageUtil.sendError(p, "editor.form.need-deco-id");
                openAddDecoForm(p, dungeon, fixedBase, draft);
                return;
            }
            double prob;
            try {
                prob = Double.parseDouble(draftOr(draft, "probability", "50"));
            } catch (NumberFormatException ex) {
                MessageUtil.sendError(p, "§c概率必须是数字！");
                openAddDecoForm(p, dungeon, fixedBase, draft);
                return;
            }
            boolean replace = Boolean.parseBoolean(draftOr(draft, "replace", "false"));
            beginDecoSelection(p, dungeon, baseName, decoId, prob, replace);
        }, () -> {
            if (fixedBase != null && !fixedBase.isEmpty()) openRoomConfig(p, dungeon, fixedBase);
            else openDungeonEditor(p, dungeon, 0);
        });
    }

    public void beginAddDecoration(Player p, String dungeon, String baseName) {
        EditorSession s = session(p);
        if (isDialogMode(p)) {
            if (s.anchorX == Integer.MIN_VALUE) {
                MessageUtil.sendError(p, "§c锚点未锁定！请先用木镐框选整个主房间，再添加装饰！");
                openDungeonEditor(p, dungeon, 0);
                return;
            }
            Map<String, String> draft = new LinkedHashMap<>();
            draft.put("id", "");
            draft.put("probability", "50");
            draft.put("replace", "false");
            if (baseName != null && !baseName.isEmpty()) draft.put("path", baseName);
            openAddDecoForm(p, dungeon,
                    baseName == null || baseName.isEmpty() ? null : baseName, draft);
            return;
        }
        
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
                beginDecoSelection(p, dungeon, baseName, decoId, prob, replace);
            }, 
            () -> {
                restoreSelection(p, s);
                openRoomConfig(p, dungeon, baseName);
            }
        );
    }

    private void beginDecoSelection(Player p, String dungeon, String baseName,
                                    String decoId, double prob, boolean replace) {
        EditorSession s = session(p);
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
            int relX = target.getX() - origin[0];
            int relY = target.getY() - origin[1];
            int relZ = target.getZ() - origin[2];
            if (isDialogMode(p)) {
                Map<String, String> draft = new LinkedHashMap<>();
                draft.put("facing", guessDoorFacing(p));
                draft.put("type", "default");
                draft.put("weight", "10");
                openAddDoorForm(p, d, base, relX, relY, relZ, draft);
                return;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("x", relX);
            entry.put("y", relY);
            entry.put("z", relZ);
            entry.put("facing", guessDoorFacing(p));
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
        if (slot >= 9 && slot < 45) openSingleDoor(p, d, base, h.pageIndex * listPageSize(p) + (slot - 9));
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
            int relX = target.getX() - origin[0];
            int relY = target.getY() - origin[1];
            int relZ = target.getZ() - origin[2];
            if (isDialogMode(p)) {
                Map<String, String> draft = new LinkedHashMap<>();
                draft.put("loot", "50 DIAMOND 1");
                openAddChestForm(p, d, base, relX, relY, relZ, draft);
                return;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("pos", Arrays.asList(relX, relY, relZ));
            entry.put("loot", "50 DIAMOND 1");
            List<Map<?, ?>> chestList = new ArrayList<>(readChestMaps(d, base));
            chestList.add(entry);
            writeChestMaps(d, base, chestList);
            openChestList(p, d, base, h.pageIndex);
            return;
        }
        if (slot == 53) { openRoomConfig(p, d, base); return; }
        if (slot >= 9 && slot < 45) openSingleChest(p, d, base, h.pageIndex * listPageSize(p) + (slot - 9));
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
                int chestIndex = idx;
                beginHandPick(p, LanguageManager.get(p, "editor.chest-hand-prompt"),
                        pl -> {
                            ItemStack hand = mainHand(pl);
                            if (hand == null) {
                                MessageUtil.sendError(pl, "editor.msg.chest-need-hand");
                                openSingleChest(pl, d, base, chestIndex);
                                return;
                            }
                            List<Map<?, ?>> latest = new ArrayList<>(readChestMaps(d, base));
                            if (chestIndex < 0 || chestIndex >= latest.size()) {
                                openChestList(pl, d, base, 0);
                                return;
                            }
                            @SuppressWarnings("unchecked")
                            Map<String, Object> entry = new LinkedHashMap<>(
                                    (Map<String, Object>) latest.get(chestIndex));
                            entry.put("loot", "50 " + hand.getType().name() + " " + hand.getAmount());
                            latest.set(chestIndex, entry);
                            writeChestMaps(d, base, latest);
                            RoomConfigReader.invalidate(d);
                            openSingleChest(pl, d, base, chestIndex);
                        },
                        () -> openSingleChest(p, d, base, chestIndex));
                return;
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
            ItemStack it = topItem(p, slot);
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
            editor.openEditor(p, base, newRel, d,
                    () -> openCodeFiles(p, d, rel, h.pageIndex));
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
                        plugin.getScriptEditor().openEditor(p, base, name, dungeon,
                                () -> openCodeFiles(p, dungeon, rel, 0));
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
                    editor.openEditor(p, base, rel, dungeon,
                            () -> openDungeonEditor(p, dungeon));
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
            int idx = h.pageIndex * listPageSize(p) + (slot - 9);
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
            ItemStack it = topItem(p, slot);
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

    /** 门朝向预填推测：水平按 yaw 四象限，竖直仅在明显仰视/俯视时给 y+/y- */
    private String guessDoorFacing(Player p) {
        float pitch = p.getLocation().getPitch();
        if (pitch <= -70f) return "y+";
        if (pitch >= 70f) return "y-";
        return playerFacing(p);
    }

    // ==================== 多参数表单 / 房间选择器 ====================
    private static String draftOr(Map<String, String> draft, String key, String def) {
        String v = draft.get(key);
        return v == null || v.trim().isEmpty() ? def : v.trim();
    }

    private ConfigFormField roomPathField(Player p, Map<String, String> draft) {
        return ConfigFormField.text("path", "path",
                LanguageManager.get(p, "editor.form.room-path"),
                draft.getOrDefault("path", ""));
    }

    private ConfigFormField roomPickField(Player p, String dungeon, Map<String, String> draft,
                                          Runnable reopen) {
        return ConfigFormField.action("pick", "pick",
                LanguageManager.get(p, "editor.form.pick-room"),
                LanguageManager.get(p, "editor.form.pick-room-lore"),
                () -> openRoomPicker(p, dungeon,
                        name -> { draft.put("path", name); reopen.run(); },
                        reopen));
    }

    private List<String> roomBaseNames(Player p, String dungeon) {
        Set<String> names = new TreeSet<>(structureChooseKeys(workingConfig(session(p), dungeon)));
        File rooms = new File(plugin.getDataFolder(), dungeon + "/rooms");
        collectRoomSchematics(rooms, "", names);
        return new ArrayList<>(names);
    }

    private void collectRoomSchematics(File dir, String prefix, Set<String> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                collectRoomSchematics(f, prefix + f.getName() + "/", out);
            } else if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".schem")) {
                String n = f.getName();
                out.add(prefix + n.substring(0, n.length() - ".schem".length()));
            }
        }
    }

    private void openRoomPicker(Player p, String dungeon,
                                Consumer<String> onPick, Runnable onCancel) {
        roomPickers.put(p.getUniqueId(), new RoomPicker(dungeon, onPick, onCancel));
        openRoomPickerPage(p, dungeon, 0);
    }

    private void openRoomPickerPage(Player p, String dungeon, int page) {
        List<String> rooms = roomBaseNames(p, dungeon);
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (rooms.size() - 1) / ps);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.room-picker.title");
        Inventory inv = createGui(new EditorHolder(P_ROOM_PICKER, dungeon, null, cur),
                54, title);
        int start = cur * ps;
        for (int i = 0; i < ps && start + i < rooms.size(); i++) {
            String name = rooms.get(start + i);
            inv.setItem(9 + i, item(Material.PAPER, "§e" + name,
                    List.of(LanguageManager.get(p, "editor.room-picker.entry-lore"))));
        }
        if (rooms.isEmpty()) {
            inv.setItem(22, item(Material.BARRIER,
                    LanguageManager.get(p, "editor.room-picker.empty"), null));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.cancel"), null));
        showGui(p, inv);
    }

    private void clickRoomPicker(Player p, EditorHolder h, int slot) {
        if (slot == 0) { openRoomPickerPage(p, h.dungeonName, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openRoomPickerPage(p, h.dungeonName, h.pageIndex + 1); return; }
        RoomPicker picker = roomPickers.get(p.getUniqueId());
        if (picker == null) { openDungeonEditor(p, h.dungeonName, 0); return; }
        if (slot == 53) {
            roomPickers.remove(p.getUniqueId());
            picker.onCancel.run();
            return;
        }
        if (slot >= 9 && slot < 45) {
            List<String> rooms = roomBaseNames(p, h.dungeonName);
            int idx = h.pageIndex * listPageSize(p) + (slot - 9);
            if (idx < 0 || idx >= rooms.size()) return;
            roomPickers.remove(p.getUniqueId());
            picker.onPick.accept(rooms.get(idx));
        }
    }

    private void beginForm(Player p, String title, List<ConfigFormField> fields,
                           Map<String, String> draft, Runnable submit, Runnable onCancel) {
        dialogBridge.openConfigForm(p, title, fields,
                LanguageManager.get(p, "editor.dialog.form-back"),
                LanguageManager.get(p, "editor.dialog.cancel"),
                values -> draft.putAll(values),
                submit, onCancel);
    }

    // ==================== 添加：Dialog 多参数表单 ====================
    private void openAddRoomForm(Player p, String dungeon, Map<String, String> draft) {
        List<ConfigFormField> fields = new ArrayList<>();
        fields.add(roomPathField(p, draft));
        fields.add(roomPickField(p, dungeon, draft, () -> openAddRoomForm(p, dungeon, draft)));
        beginForm(p, LanguageManager.get(p, "editor.form.add-room-title"), fields, draft, () -> {

            String baseName = draft.getOrDefault("path", "").trim();
            if (baseName.isEmpty()) {
                MessageUtil.sendError(p, "editor.form.need-room-path");
                openAddRoomForm(p, dungeon, draft);
                return;
            }
            SelectionManager.Selection sel = SelectionManager.getSelection(p.getUniqueId());
            if (sel == null) {
                MessageUtil.sendError(p, "editor.msg.need-selection");
                openDungeonEditor(p, dungeon, 0);
                return;
            }
            File roomsDir = new File(plugin.getDataFolder(), dungeon + "/rooms");
            String path = baseName.replace('/', File.separatorChar);
            File schematicFile = new File(roomsDir, path + ".schem");
            schematicFile.getParentFile().mkdirs();
            int saveFormat = ConfigUtil.getSchematicSaveFormat();
            com.him.dungeons.schematic.AsyncSchematicSaver.saveAsync(
                    sel, schematicFile, saveFormat, dungeon, baseName, success -> {
                        if (success) {
                            MessageUtil.sendMessage(p, "editor.msg.schematic-saved",
                                    "path", schematicFile.getPath());
                            ConfigUtil.refreshStructureWeights(dungeon);
                        } else {
                            MessageUtil.sendError(p, "editor.msg.schematic-save-fail");
                        }
                        openDungeonEditor(p, dungeon, 0);
                    });
        }, () -> openDungeonEditor(p, dungeon, 0));
    }

    public void beginAddRoom(Player p, String dungeon) {
        SelectionManager.Selection sel = SelectionManager.getSelection(p.getUniqueId());
        if (sel == null) { MessageUtil.sendError(p, "editor.msg.need-selection"); return; }
        if (isDialogMode(p)) {
            Map<String, String> draft = new LinkedHashMap<>();
            draft.put("path", "");
            openAddRoomForm(p, dungeon, draft);
            return;
        }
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

    private void openAddDoorForm(Player p, String dungeon, String fixedBase,
                                 int relX, int relY, int relZ, Map<String, String> draft) {
        List<ConfigFormField> fields = new ArrayList<>();
        if (fixedBase == null) {
            fields.add(roomPathField(p, draft));
            fields.add(roomPickField(p, dungeon, draft,
                    () -> openAddDoorForm(p, dungeon, null, relX, relY, relZ, draft)));
        }
        String facingInit = draftOr(draft, "facing", guessDoorFacing(p));
        fields.add(ConfigFormField.text("facing", "facing",
                LanguageManager.get(p, "editor.form.door-facing"), facingInit));
        fields.add(ConfigFormField.text("type", "type",
                LanguageManager.get(p, "editor.form.door-type"),
                draftOr(draft, "type", "default")));
        fields.add(ConfigFormField.text("weight", "weight",
                LanguageManager.get(p, "editor.form.door-weight"),
                draftOr(draft, "weight", "10")));
        beginForm(p, LanguageManager.get(p, "editor.form.add-door-title"), fields, draft, () -> {
            String baseName = fixedBase != null ? fixedBase : draft.getOrDefault("path", "").trim();
            if (baseName.isEmpty()) {
                MessageUtil.sendError(p, "editor.form.need-room-path");
                openAddDoorForm(p, dungeon, fixedBase, relX, relY, relZ, draft);
                return;
            }
            String facingRaw = draft.getOrDefault("facing", "").trim();
            String facing = facingRaw.isEmpty() ? guessDoorFacing(p) : facingRaw;
            if (!com.him.dungeons.util.TransformUtil.isValidFacing(facing)) {
                MessageUtil.sendError(p, "editor.msg.invalid-facing");
                openAddDoorForm(p, dungeon, fixedBase, relX, relY, relZ, draft);
                return;
            }
            String type = draftOr(draft, "type", "default");
            String weightRaw = draft.getOrDefault("weight", "").trim();
            int weight = 10;
            if (!weightRaw.isEmpty()) {
                try {
                    weight = Integer.parseInt(weightRaw);
                } catch (NumberFormatException ex) {
                    MessageUtil.sendError(p, "editor.msg.format-error");
                    openAddDoorForm(p, dungeon, fixedBase, relX, relY, relZ, draft);
                    return;
                }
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
            RoomConfigReader.invalidate(dungeon);
            MessageUtil.sendMessage(p, "editor.msg.door-added",
                    "path", roomFileSingle(dungeon, baseName).getPath(),
                    "type", type,
                    "weight", weight);
            if (fixedBase != null) openDoorList(p, dungeon, fixedBase, 0);
            else openDungeonEditor(p, dungeon, 0);
        }, () -> {
            if (fixedBase != null) openDoorList(p, dungeon, fixedBase, 0);
            else openDungeonEditor(p, dungeon, 0);
        });
    }

    public void beginAddDoor(Player p, String dungeon) {
        org.bukkit.block.Block target = p.getTargetBlockExact(5);
        if (target == null) { MessageUtil.sendError(p, "editor.msg.target-block"); return; }
        int[] origin = originOf(p);
        if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
        int relX = target.getX() - origin[0];
        int relY = target.getY() - origin[1];
        int relZ = target.getZ() - origin[2];
        if (isDialogMode(p)) {
            Map<String, String> draft = new LinkedHashMap<>();
            draft.put("path", "");
            draft.put("facing", guessDoorFacing(p));
            draft.put("type", "default");
            draft.put("weight", "10");
            openAddDoorForm(p, dungeon, null, relX, relY, relZ, draft);
            return;
        }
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

    private void openAddChestForm(Player p, String dungeon, String fixedBase,
                                  int relX, int relY, int relZ, Map<String, String> draft) {
        List<ConfigFormField> fields = new ArrayList<>();
        if (fixedBase == null) {
            fields.add(roomPathField(p, draft));
            fields.add(roomPickField(p, dungeon, draft,
                    () -> openAddChestForm(p, dungeon, null, relX, relY, relZ, draft)));
        }
        fields.add(ConfigFormField.text("loot", "loot",
                LanguageManager.get(p, "editor.form.chest-loot"),
                draftOr(draft, "loot", "50 DIAMOND 1")));
        beginForm(p, LanguageManager.get(p, "editor.form.add-chest-title"), fields, draft, () -> {
            String baseName = fixedBase != null ? fixedBase : draft.getOrDefault("path", "").trim();
            if (baseName.isEmpty()) {
                MessageUtil.sendError(p, "editor.form.need-room-path");
                openAddChestForm(p, dungeon, fixedBase, relX, relY, relZ, draft);
                return;
            }
            String loot = draftOr(draft, "loot", "50 DIAMOND 1");
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("pos", Arrays.asList(relX, relY, relZ));
            entry.put("loot", loot);
            List<Map<?, ?>> chestList = new ArrayList<>(readChestMaps(dungeon, baseName));
            chestList.add(entry);
            writeChestMaps(dungeon, baseName, chestList);
            RoomConfigReader.invalidate(dungeon);
            MessageUtil.sendMessage(p, "editor.msg.chest-saved",
                    "path", roomFileSingle(dungeon, baseName).getPath(),
                    "count", chestList.size());
            if (fixedBase != null) openChestList(p, dungeon, fixedBase, 0);
            else openDungeonEditor(p, dungeon, 0);
        }, () -> {
            if (fixedBase != null) openChestList(p, dungeon, fixedBase, 0);
            else openDungeonEditor(p, dungeon, 0);
        });
    }

    public void beginAddChest(Player p, String dungeon) {
        org.bukkit.block.Block target = p.getTargetBlockExact(5);
        if (target == null) { MessageUtil.sendError(p, "editor.msg.target-block"); return; }
        int[] origin = originOf(p);
        if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
        if (isDialogMode(p)) {
            Map<String, String> draft = new LinkedHashMap<>();
            draft.put("path", "");
            draft.put("loot", "50 DIAMOND 1");
            openAddChestForm(p, dungeon, null,
                    target.getX() - origin[0],
                    target.getY() - origin[1],
                    target.getZ() - origin[2], draft);
            return;
        }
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

    private void openAddPointForm(Player p, String dungeon, boolean checkpoint,
                                  int relX, int relY, int relZ, Map<String, String> draft) {
        List<ConfigFormField> fields = new ArrayList<>();
        fields.add(roomPathField(p, draft));
        fields.add(roomPickField(p, dungeon, draft,
                () -> openAddPointForm(p, dungeon, checkpoint, relX, relY, relZ, draft)));
        beginForm(p, LanguageManager.get(p, checkpoint
                        ? "editor.form.add-checkpoint-title"
                        : "editor.form.add-spawn-title"),
                fields, draft, () -> {
                    String baseName = draft.getOrDefault("path", "").trim();
                    if (baseName.isEmpty()) {
                        MessageUtil.sendError(p, "editor.form.need-room-path");
                        openAddPointForm(p, dungeon, checkpoint, relX, relY, relZ, draft);
                        return;
                    }
                    File f = roomFileSingle(dungeon, baseName);
                    f.getParentFile().mkdirs();
                    YamlConfiguration yaml = f.exists()
                            ? YamlConfiguration.loadConfiguration(f)
                            : new YamlConfiguration();
                    String key = checkpoint ? "checkpoint" : "spawn";
                    yaml.set(key + ".x", relX);
                    yaml.set(key + ".y", relY);
                    yaml.set(key + ".z", relZ);
                    try {
                        yaml.save(f);
                        RoomConfigReader.invalidate(dungeon);
                        MessageUtil.sendMessage(p, checkpoint
                                        ? "editor.msg.checkpoint-saved"
                                        : "editor.msg.spawn-saved",
                                "path", f.getPath());
                    } catch (Exception ex) {
                        MessageUtil.sendError(p, "editor.msg.save-fail-generic",
                                "error", ex.getMessage());
                    }
                    openDungeonEditor(p, dungeon, 0);
                }, () -> openDungeonEditor(p, dungeon, 0));
    }

    public void beginAddSpawn(Player p, String dungeon) {
        int[] origin = originOf(p);
        if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
        Location loc = p.getLocation();
        int relX = loc.getBlockX() - origin[0];
        int relY = loc.getBlockY() - origin[1];
        int relZ = loc.getBlockZ() - origin[2];
        if (isDialogMode(p)) {
            Map<String, String> draft = new LinkedHashMap<>();
            draft.put("path", "");
            openAddPointForm(p, dungeon, false, relX, relY, relZ, draft);
            return;
        }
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

    public void beginAddCheckpoint(Player p, String dungeon) {
        int[] origin = originOf(p);
        if (origin == null) { MessageUtil.sendError(p, "editor.msg.need-selection-framing"); return; }
        Location loc = p.getLocation();
        int relX = loc.getBlockX() - origin[0];
        int relY = loc.getBlockY() - origin[1];
        int relZ = loc.getBlockZ() - origin[2];
        if (isDialogMode(p)) {
            Map<String, String> draft = new LinkedHashMap<>();
            draft.put("path", "");
            openAddPointForm(p, dungeon, true, relX, relY, relZ, draft);
            return;
        }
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

    public void beginRemoveRoom(Player p, String dungeon) {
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

public void beginRemoveDoor(Player p, String dungeon) {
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
public void beginRemoveChest(Player p, String dungeon) {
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
public void beginRemoveSpawn(Player p, String dungeon) {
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
public void beginRemoveCheckpoint(Player p, String dungeon) {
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (decoIds.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));

        String title = "§f§l装饰文件列表 - " + dungeon;
        Inventory inv = createGui(new EditorHolder(P_DECO_LIST, dungeon, null, page), 54, title);

        String delLore = isDialogMode(p)
                ? "§e点击下方条目删除此装饰，并清理所有房间引用"
                : "§c左键删除此装饰，并清理所有房间引用";
        int start = page * ps;
        for (int i = 0; i < ps && start + i < decoIds.size(); i++) {
            String id = decoIds.get(start + i);
            inv.setItem(9 + i, item(Material.SHULKER_SHELL,
                    "§e" + id,
                    List.of("§7文件: " + id + ".schem", delLore)));
        }

        inv.setItem(0, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER, LanguageManager.get(p, "editor.common.page-info",
                "page", page + 1, "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-edit"), null));

        showGui(p, inv);
    }

    private void clickDecoList(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName;
        if (slot == 0) { openDecoList(p, d, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openDecoList(p, d, h.pageIndex + 1); return; }
        if (slot == 53) { openDungeonEditor(p, d); return; }

        if (slot >= 9 && slot < 45) {
            ItemStack it = topItem(p, slot);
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (list.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.room-deco-list", "room", baseName);
        Inventory inv = createGui(
                new EditorHolder(P_ROOM_DECO, dungeon, baseName, page), 54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < list.size(); i++) {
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
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.room-deco.add"),
                List.of(LanguageManager.get(p, "editor.room-deco.add-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
    }

    private void clickRoomDecoList(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName, base = h.contextKey;
        if (slot == 0) { openRoomDecoList(p, d, base, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openRoomDecoList(p, d, base, h.pageIndex + 1); return; }
        if (slot == 45) { beginAddDecoration(p, d, base); return; }
        if (slot == 53) { openRoomConfig(p, d, base); return; }
        if (slot >= 9 && slot < 45) {
            int idx = h.pageIndex * listPageSize(p) + (slot - 9);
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
        Inventory inv = createGui(new EditorHolder(P_DECO_DETAIL, dungeon,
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
        showGui(p, inv);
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

    public void openDecoTags(Player p, String dungeon, String baseName, int idx,
                              String field, int page) {
        List<Map<String, Object>> list = readDecorationMaps(dungeon, baseName);
        if (idx < 0 || idx >= list.size()) { openRoomDecoList(p, dungeon, baseName, 0); return; }
        Map<String, Object> m = list.get(idx);
        String id = String.valueOf(m.getOrDefault("id", "?"));
        List<String> tags = stringList(m.get(field));
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (tags.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String fieldName = LanguageManager.get(p, field.equals("requires")
                ? "editor.deco-tags.requires" : "editor.deco-tags.conflicts");
        String title = LanguageManager.get(p, "editor.title.deco-tags",
                "id", id, "field", fieldName);
        Inventory inv = createGui(new EditorHolder(P_DECO_TAGS, dungeon,
                baseName + "#" + idx + "#" + field, page), 54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < tags.size(); i++) {
            inv.setItem(9 + i, item(Material.PAPER,
                    LanguageManager.get(p, "editor.deco-tags.entry",
                            "value", tags.get(start + i)),
                    List.of(LanguageManager.get(p, "editor.deco-tags.entry-lore"))));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.deco-tags.add"),
                List.of(LanguageManager.get(p, field.equals("requires")
                        ? "editor.deco-tags.add-requires-lore"
                        : "editor.deco-tags.add-conflicts-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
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
            final int ri = page * listPageSize(p) + (slot - 9);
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (doors.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.door-connect-list", "room", baseName);
        Inventory inv = createGui(
                new EditorHolder(P_DOOR_CONNECT, dungeon, baseName, page), 54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < doors.size(); i++) {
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
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
    }

    private void clickDoorConnectList(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName, base = h.contextKey;
        if (slot == 0) { openDoorConnectList(p, d, base, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openDoorConnectList(p, d, base, h.pageIndex + 1); return; }
        if (slot == 53) { openRoomConfig(p, d, base); return; }
        if (slot >= 9 && slot < 45) {
            int idx = h.pageIndex * listPageSize(p) + (slot - 9);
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
        Inventory inv = createGui(new EditorHolder(P_CONNECT_DETAIL, dungeon,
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
        showGui(p, inv);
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

    public void openConnectEntries(Player p, String dungeon, String baseName, int idx,
                                    String field, int page) {
        List<Map<?, ?>> doors = readDoorMaps(dungeon, baseName);
        if (idx < 0 || idx >= doors.size()) { openDoorConnectList(p, dungeon, baseName, 0); return; }
        List<Map<?, ?>> entries = new ArrayList<>();
        if (doors.get(idx).get("connect") instanceof Map<?, ?> cm
                && cm.get(field) instanceof List<?> l) {
            for (Object o : l) if (o instanceof Map<?, ?> em) entries.add(em);
        }
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (entries.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String fieldName = LanguageManager.get(p, field.equals("allow")
                ? "editor.connect-detail.allow-name" : "editor.connect-detail.deny-name");
        String title = LanguageManager.get(p, "editor.title.connect-entries",
                "index", idx, "field", fieldName);
        Inventory inv = createGui(new EditorHolder(P_CONNECT_ENTRIES, dungeon,
                baseName + "#" + idx + "#" + field, page), 54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < entries.size(); i++) {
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
                LanguageManager.get(p, "editor.common.page-info", "page", page + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE,
                LanguageManager.get(p, "editor.connect-entries.add"),
                List.of(LanguageManager.get(p, "editor.connect-entries.add-lore"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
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
            final int ri = page * listPageSize(p) + (slot - 9);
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
        Inventory inv = createGui(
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
        showGui(p, inv);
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
        Inventory inv = createGui(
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
        inv.setItem(24, item(Material.COMPASS,
                LanguageManager.get(p, "editor.platform.search"),
                List.of(
                        LanguageManager.get(p, "editor.platform.search-lore1"),
                        LanguageManager.get(p, "editor.platform.search-lore2"))));
        int threads = plugin.getPlatformService().getDownloadThreads();
        inv.setItem(30, item(Material.CLOCK,
                LanguageManager.get(p, "editor.platform.threads"),
                List.of(
                        LanguageManager.get(p, "editor.platform.threads-lore1",
                                "threads", threads),
                        LanguageManager.get(p, "editor.platform.threads-lore2"))));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-main"), null));
        showGui(p, inv);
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
        if (slot == 24) {
            p.closeInventory();
            MessageUtil.sendMessage(p, "editor.platform.community.searching");
            plugin.getPlatformService().searchCommunity(p, ok -> {
                if (!p.isOnline()) return;
                if (!ok) {
                    MessageUtil.sendError(p, "editor.platform.community.fail");
                    openPlatform(p);
                } else {
                    openPlatformSearch(p, 0);
                }
            });
            return;
        }
        if (slot == 30) {
            beginInput(p,
                    LanguageManager.get(p, "editor.platform.threads-prompt"),
                    input -> {
                        int n;
                        try { n = Integer.parseInt(input.trim()); }
                        catch (Exception ex) { n = -1; }
                        if (n < 1 || n > 32) {
                            MessageUtil.sendError(p, "editor.platform.threads-invalid");
                            openPlatform(p);
                            return;
                        }
                        FileConfiguration cfg = ConfigUtil.getGlobalConfig();
                        cfg.set("platform.download-threads", n);
                        ConfigUtil.saveGlobalConfig(cfg);
                        MessageUtil.sendMessage(p, "editor.platform.threads-set", "threads", n);
                        openPlatform(p);
                    },
                    () -> openPlatform(p));
            return;
        }
        if (slot == 53) { openMain(p); return; }
    }

    // ---------- 社区仓库搜索 ----------

    public void openPlatformSearch(Player p, int page) {
        PlatformService svc = plugin.getPlatformService();
        List<PlatformService.RepoEntry> repos = svc.getSearchResults(p);
        if (repos == null) { openPlatform(p); return; }
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (repos.size() - 1) / ps);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.platform-search");
        Inventory inv = createGui(
                new EditorHolder(P_PLATFORM_SEARCH, null, null, cur), 54, title);
        int start = cur * ps;
        for (int i = 0; i < ps && start + i < repos.size(); i++) {
            PlatformService.RepoEntry r = repos.get(start + i);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.platform.community.entry-stars",
                    "stars", r.stars));
            lore.add(LanguageManager.get(p, "editor.platform.community.entry-desc",
                    "desc", r.description.isEmpty() ? "-"
                            : (r.description.length() > 120
                            ? r.description.substring(0, 120) + "..." : r.description)));
            lore.add(LanguageManager.get(p, "editor.platform.community.entry-click"));
            inv.setItem(9 + i, item(Material.PAPER, "§e" + r.fullName, lore));
        }
        if (repos.isEmpty()) {
            inv.setItem(22, item(Material.PAPER,
                    LanguageManager.get(p, "editor.platform.community.empty"), null));
        }
        inv.setItem(0, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER,
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
    }

    private void clickPlatformSearch(Player p, EditorHolder h, int slot) {
        if (slot == 0) { openPlatformSearch(p, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openPlatformSearch(p, h.pageIndex + 1); return; }
        if (slot == 53) { openPlatform(p); return; }
        if (slot < 9 || slot >= 45) return;
        PlatformService svc = plugin.getPlatformService();
        List<PlatformService.RepoEntry> repos = svc.getSearchResults(p);
        if (repos == null) { openPlatform(p); return; }
        int idx = h.pageIndex * listPageSize(p) + (slot - 9);
        if (idx < 0 || idx >= repos.size()) return;
        PlatformService.RepoEntry r = repos.get(idx);
        p.closeInventory();
        svc.handleInput(p, r.fullName);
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (entries.size() - 1) / ps);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.platform-pick");
        Inventory inv = createGui(
                new EditorHolder(P_PLATFORM_PICK, null, st.repo, cur), 54, title);
        int start = cur * ps;
        for (int i = 0; i < ps && start + i < entries.size(); i++) {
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
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
    }

    private void clickPlatformPick(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        if (slot == 0) { openPlatformPick(p, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openPlatformPick(p, h.pageIndex + 1); return; }
        if (slot == 53) { plugin.getPlatformService().clearPickState(p); openPlatform(p); return; }
        if (slot < 9 || slot >= 45) return;
        plugin.getPlatformService().downloadFromPick(p, h.pageIndex * listPageSize(p) + (slot - 9));
    }

    // ---------- 已下载 zip / 待核查 ----------

    public void openPlatformZips(Player p, int page) {
        PlatformStore store = plugin.getPlatformService().store();
        List<String> zips = store.listZipNames();
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (zips.size() - 1) / ps);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.platform-zips");
        Inventory inv = createGui(
                new EditorHolder(P_PLATFORM_ZIPS, null, null, cur), 54, title);
        int start = cur * ps;
        for (int i = 0; i < ps && start + i < zips.size(); i++) {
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
            if (!isDialogMode(p)) {
                lore.add(LanguageManager.get(p, "editor.platform.zip.right-delete"));
            }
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
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
    }

    private void clickPlatformZips(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        if (slot == 0) { openPlatformZips(p, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openPlatformZips(p, h.pageIndex + 1); return; }
        if (slot == 53) { openPlatform(p); return; }
        if (slot < 9 || slot >= 45) return;
        PlatformStore store = plugin.getPlatformService().store();
        List<String> zips = store.listZipNames();
        int idx = h.pageIndex * listPageSize(p) + (slot - 9);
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
        Inventory inv = createGui(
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
            showGui(p, inv);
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
        showGui(p, inv);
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (entries.size() - 1) / ps);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.platform-nbt",
                "count", entries.size());
        Inventory inv = createGui(
                new EditorHolder(P_PLATFORM_NBT, null, zipKey, cur), 54, title);
        int start = cur * ps;
        for (int i = 0; i < ps && start + i < entries.size(); i++) {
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
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
    }

    private void clickPlatformNbt(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        if (slot == 0) { openPlatformNbt(p, h.contextKey, Math.max(0, h.pageIndex - 1)); return; }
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
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (scripts.size() - 1) / ps);
        int cur = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.title.platform-scripts",
                "count", scripts.size());
        Inventory inv = createGui(
                new EditorHolder(P_PLATFORM_SCRIPTS, null, zipKey, cur), 54, title);
        int start = cur * ps;
        for (int i = 0; i < ps && start + i < scripts.size(); i++) {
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
            if (!isDialogMode(p)) {
                lore.add(LanguageManager.get(p, "editor.platform.scripts.left-read"));
                lore.add(LanguageManager.get(p, "editor.platform.scripts.right-mark"));
            }
            lore.add(LanguageManager.get(p, "editor.platform.scripts.preview"));
            String content = svc.readStagingScript(zipKey, scan, path);
            content = com.him.dungeons.gui.script.ScriptBookUtil.encodeForEditor(content);
            String[] lines = content == null ? new String[0] : content.split("\\r?\\n", -1);
            int limit = Math.min(100, lines.length);
            for (int li = 0; li < limit; li++) {
                lore.add("§7" + lines[li]);
            }
            if (lines.length > 100 && !lore.isEmpty()) {
                int last = lore.size() - 1;
                lore.set(last, lore.get(last) + "§7...");
            }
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
                LanguageManager.get(p, "editor.common.page-info", "page", cur + 1,
                        "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(53, item(Material.ARROW,
                LanguageManager.get(p, "editor.common.back-parent"), null));
        showGui(p, inv);
    }

    private void clickPlatformScripts(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        if (slot == 0) { openPlatformScripts(p, h.contextKey, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openPlatformScripts(p, h.contextKey, h.pageIndex + 1); return; }
        if (slot == 53) { openPlatformReview(p, h.contextKey); return; }
        if (slot < 9 || slot >= 45) return;
        PlatformService svc = plugin.getPlatformService();
        ConfigurationSection scan = svc.store().pendingScan(h.contextKey);
        if (scan == null) return;
        List<Map<String, Object>> scripts = svc.getScripts(scan);
        int idx = h.pageIndex * listPageSize(p) + (slot - 9);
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
        String content = com.him.dungeons.gui.script.ScriptBookUtil.encodeForEditor(
                svc.readStagingScript(h.contextKey, scan, path));
        s.put("shown", true);
        svc.setScripts(h.contextKey, scripts);
        if (dialogBridge != null && dialogBridge.isActive(p)
                && content != null && content.length() <= 32_768) {
            dialogBridge.openScriptEditor(p,
                    LanguageManager.get(p, "editor.dialog.script-title"),
                    LanguageManager.get(p, "editor.dialog.script-label", "path", path),
                    content, 32_768,
                    LanguageManager.get(p, "editor.platform.scripts.mark-button"),
                    LanguageManager.get(p, "editor.dialog.script-refresh"),
                    LanguageManager.get(p, "editor.dialog.close"),
                    com.him.dungeons.gui.script.ScriptBookUtil::highlightForEditor,
                    text -> {
                        s.put("reviewed", true);
                        svc.setScripts(h.contextKey, scripts);
                        MessageUtil.sendMessage(p, "platform.msg.script-reviewed", "file", path);
                        openPlatformScripts(p, h.contextKey, h.pageIndex);
                    },
                    () -> openPlatformScripts(p, h.contextKey, h.pageIndex));
            return;
        }
        p.closeInventory();
        ScriptBookUtil.open(p, "// " + path + "\n" + content);
                MessageUtil.sendMessage(p, "platform.msg.script-book-opened",
                "file", path);
    }

    // ==================== Shop editor ====================

    private ItemStack namedItem(ItemStack base, String name, List<String> lore) {
        ItemStack it = (base == null ? new ItemStack(Material.PAPER) : base.clone());
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            if (name != null) meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
            if (lore != null && !lore.isEmpty()) {
                List<String> out = new ArrayList<>(lore.size());
                for (String line : lore) {
                    out.add(ChatColor.translateAlternateColorCodes('&', line == null ? "" : line));
                }
                meta.setLore(out);
            }
            it.setItemMeta(meta);
        }
        return it;
    }

    private static List<String> recipeIds(FileConfiguration c) {
        ConfigurationSection sec = c.getConfigurationSection("dungeonInstance.recipes");
        if (sec == null) return new ArrayList<>();
        return ShopConfig.sortedKeys(sec);
    }

    private static int recipeGridIndex(int slot) {
        return switch (slot) {
            case 10 -> 0;
            case 11 -> 1;
            case 12 -> 2;
            case 19 -> 3;
            case 20 -> 4;
            case 21 -> 5;
            case 28 -> 6;
            case 29 -> 7;
            case 30 -> 8;
            default -> -1;
        };
    }

    public void openShopList(Player p, String dungeon, int page) {
        openShopList(p, dungeon, page, 0);
    }

    public void openShopList(Player p, String dungeon, int page, int backTab) {
        session(p).shopListBackTab = backTab;
        FileConfiguration c = workingConfig(session(p), dungeon);
        List<String> ids = ShopConfig.shopIds(c);
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (ids.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.shop.title-list");
        Inventory inv = createGui(new EditorHolder(P_SHOP_LIST, dungeon, null, page), 54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < ids.size(); i++) {
            String id = ids.get(start + i);
            String base = ShopConfig.ROOT + "." + id;
            String t = c.getString(base + ".title", id);
            int count = ShopConfig.entryIds(c, id).size();
            String cur = ShopConfig.normalizeCurrency(c.getString(base + ".currency", "vault"));
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.shop.entry-lore", "id", id, "count", count));
            lore.add(LanguageManager.get(p, "editor.shop.entry-lore2", "currency", cur));
            lore.add(LanguageManager.get(p, "editor.shop.entry-lore3"));
            inv.setItem(9 + i, item(Material.EMERALD,
                    LanguageManager.get(p, "editor.shop.entry",
                            "title", ChatColor.translateAlternateColorCodes('&', t)),
                    lore));
        }
        inv.setItem(0, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER, LanguageManager.get(p, "editor.common.page-info",
                "page", page + 1, "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE, LanguageManager.get(p, "editor.shop.add"),
                List.of(LanguageManager.get(p, "editor.shop.add-lore"))));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-edit"), null));
        showGui(p, inv);
    }

    private void reopenShopList(Player p, String dungeon, int page) {
        openShopList(p, dungeon, page, session(p).shopListBackTab);
    }

    private void clickShopList(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        String d = h.dungeonName;
        FileConfiguration c = workingConfig(session(p), d);
        if (slot == 0) { reopenShopList(p, d, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { reopenShopList(p, d, h.pageIndex + 1); return; }
        if (slot == 53) { openDungeonEditor(p, d, session(p).shopListBackTab); return; }
        if (slot == 45) {
            beginInput(p, LanguageManager.get(p, "editor.shop.id-prompt"), in -> {
                String id = in == null ? "" : in.trim();
                if (!id.matches("[A-Za-z0-9_-]{1,32}")) {
                    MessageUtil.sendError(p, "editor.shop.invalid-id");
                    reopenShopList(p, d, h.pageIndex);
                    return;
                }
                if (c.getConfigurationSection(ShopConfig.ROOT + "." + id) != null) {
                    MessageUtil.sendError(p, "editor.shop.exists", "id", id);
                    reopenShopList(p, d, h.pageIndex);
                    return;
                }
                ShopConfig.createShop(c, id);
                saveWorkingQuiet(session(p), d);
                MessageUtil.sendMessage(p, "editor.shop.created", "id", id);
                openShopEdit(p, d, id);
            }, () -> reopenShopList(p, d, h.pageIndex));
            return;
        }
        if (slot >= 9 && slot < 45) {
            List<String> ids = ShopConfig.shopIds(c);
            int idx = h.pageIndex * listPageSize(p) + (slot - 9);
            if (idx < 0 || idx >= ids.size()) return;
            String id = ids.get(idx);
            if (e != null && e.isRightClick()) {
                c.set(ShopConfig.ROOT + "." + id, null);
                saveWorkingQuiet(session(p), d);
                MessageUtil.sendMessage(p, "editor.shop.deleted", "id", id);
                reopenShopList(p, d, h.pageIndex);
            } else {
                openShopEdit(p, d, id);
            }
        }
    }

    public void openShopEdit(Player p, String dungeon, String shopId) {
        FileConfiguration c = workingConfig(session(p), dungeon);
        String base = ShopConfig.ROOT + "." + shopId;
        if (c.getConfigurationSection(base) == null) { openShopList(p, dungeon, 0); return; }
        String titleRaw = ChatColor.translateAlternateColorCodes('&',
                c.getString(base + ".title", shopId));
        String title = LanguageManager.get(p, "editor.shop.title-edit", "shop", titleRaw);
        Inventory inv = createGui(new EditorHolder(P_SHOP_EDIT, dungeon, shopId, 0), 54, title);
        inv.setItem(10, item(Material.NAME_TAG, LanguageManager.get(p, "editor.shop.title"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value", titleRaw),
                        LanguageManager.get(p, "editor.shop.click-edit"))));
        String cur = ShopConfig.normalizeCurrency(c.getString(base + ".currency", "vault"));
        inv.setItem(11, item(Material.GOLD_INGOT, LanguageManager.get(p, "editor.shop.currency"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value", cur),
                        LanguageManager.get(p, "editor.shop.currency-click"))));
        boolean allowSell = c.getBoolean(base + ".allow-sell", true);
        inv.setItem(12, item(allowSell ? Material.LIME_DYE : Material.GRAY_DYE,
                LanguageManager.get(p, "editor.shop.allow-sell"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value",
                        LanguageManager.get(p, allowSell ? "editor.shop.on" : "editor.shop.off")))));
        boolean bulkDiscount = c.getBoolean(base + ".bulk-discount", true);
        inv.setItem(13, item(bulkDiscount ? Material.LIME_DYE : Material.GRAY_DYE,
                LanguageManager.get(p, "editor.shop.bulk-discount"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value",
                        LanguageManager.get(p, bulkDiscount ? "editor.shop.on" : "editor.shop.off")))));
        inv.setItem(14, item(Material.PAPER, LanguageManager.get(p, "editor.shop.bulk-threshold"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value",
                        c.getInt(base + ".bulk-threshold", 5)),
                        LanguageManager.get(p, "editor.shop.click-edit"))));
        inv.setItem(15, item(Material.PAPER, LanguageManager.get(p, "editor.shop.bulk-step"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value",
                        c.getDouble(base + ".bulk-step", 0.05)),
                        LanguageManager.get(p, "editor.shop.click-edit"))));
        inv.setItem(16, item(Material.PAPER, LanguageManager.get(p, "editor.shop.bulk-max"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value",
                        c.getDouble(base + ".bulk-max", 0.5)),
                        LanguageManager.get(p, "editor.shop.click-edit"))));
        inv.setItem(17, item(Material.EXPERIENCE_BOTTLE, LanguageManager.get(p, "editor.shop.exp-rate"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value",
                        c.getDouble(base + ".exp-rate", 0.0)),
                        LanguageManager.get(p, "editor.shop.click-edit"))));
        inv.setItem(18, item(Material.PAPER, LanguageManager.get(p, "editor.shop.bulk-count"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value",
                        c.getInt(base + ".bulk-count", 8)),
                        LanguageManager.get(p, "editor.shop.click-edit"))));
        inv.setItem(20, item(Material.CHEST, LanguageManager.get(p, "editor.shop.items"),
                List.of(LanguageManager.get(p, "editor.shop.items-lore",
                        "count", ShopConfig.entryIds(c, shopId).size()))));
        inv.setItem(22, item(Material.BARRIER, LanguageManager.get(p, "editor.shop.delete"),
                List.of(LanguageManager.get(p, "editor.shop.delete-lore"))));
        inv.setItem(52, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-list"), null));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-edit"), null));
        showGui(p, inv);
    }

    private void clickShopEdit(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName, shopId = h.contextKey;
        FileConfiguration c = workingConfig(session(p), d);
        String base = ShopConfig.ROOT + "." + shopId;
        if (c.getConfigurationSection(base) == null) { reopenShopList(p, d, 0); return; }
        if (slot == 52) { reopenShopList(p, d, 0); return; }
        if (slot == 53) { openDungeonEditor(p, d, session(p).shopListBackTab); return; }
        if (slot == 20) { openShopItems(p, d, shopId, 0); return; }
        switch (slot) {
            case 10 -> beginInput(p, LanguageManager.get(p, "editor.shop.input-title"), in -> {
                c.set(base + ".title", in == null ? "" : in.trim());
                saveWorkingQuiet(session(p), d);
                openShopEdit(p, d, shopId);
            }, () -> openShopEdit(p, d, shopId));
            case 11 -> {
                String cur = ShopConfig.normalizeCurrency(c.getString(base + ".currency", "vault"));
                int idx = 0;
                for (int i = 0; i < ShopConfig.CURRENCIES.length; i++) {
                    if (ShopConfig.CURRENCIES[i].equals(cur)) { idx = i; break; }
                }
                cur = ShopConfig.CURRENCIES[(idx + 1) % ShopConfig.CURRENCIES.length];
                c.set(base + ".currency", cur);
                saveWorkingQuiet(session(p), d);
                openShopEdit(p, d, shopId);
            }
            case 12 -> {
                c.set(base + ".allow-sell", !c.getBoolean(base + ".allow-sell", true));
                saveWorkingQuiet(session(p), d);
                openShopEdit(p, d, shopId);
            }
            case 13 -> {
                c.set(base + ".bulk-discount", !c.getBoolean(base + ".bulk-discount", true));
                saveWorkingQuiet(session(p), d);
                openShopEdit(p, d, shopId);
            }
            case 14 -> shopNumberInput(p, d, shopId, base + ".bulk-threshold",
                    "editor.shop.bulk-threshold", c.getInt(base + ".bulk-threshold", 5), true, true);
            case 15 -> shopNumberInput(p, d, shopId, base + ".bulk-step",
                    "editor.shop.bulk-step", c.getDouble(base + ".bulk-step", 0.05), false, true);
            case 16 -> shopNumberInput(p, d, shopId, base + ".bulk-max",
                    "editor.shop.bulk-max", c.getDouble(base + ".bulk-max", 0.5), false, true);
            case 17 -> shopNumberInput(p, d, shopId, base + ".exp-rate",
                    "editor.shop.exp-rate", c.getDouble(base + ".exp-rate", 0.0), false, true);
            case 18 -> shopNumberInput(p, d, shopId, base + ".bulk-count",
                    "editor.shop.bulk-count", c.getInt(base + ".bulk-count", 8), true, true);
            case 22 -> beginInput(p, LanguageManager.get(p, "editor.shop.confirm-delete"), in -> {
                if ("confirm".equalsIgnoreCase(in == null ? "" : in.trim())) {
                    c.set(base, null);
                    saveWorkingQuiet(session(p), d);
                    MessageUtil.sendMessage(p, "editor.shop.deleted", "id", shopId);
                    reopenShopList(p, d, 0);
                } else {
                    openShopEdit(p, d, shopId);
                }
            }, () -> openShopEdit(p, d, shopId));
            default -> { }
        }
    }

    private void shopNumberInput(Player p, String dungeon, String shopId, String path,
                                 String labelKey, Number current, boolean integer, boolean ranged) {
        FileConfiguration c = workingConfig(session(p), dungeon);
        beginInput(p, LanguageManager.get(p, "editor.shop.input-number",
                        "field", LanguageManager.get(p, labelKey), "value", current),
                in -> {
                    String s = in == null ? "" : in.trim();
                    try {
                        if (integer) {
                            int v = Integer.parseInt(s);
                            if (ranged && v < 1) throw new NumberFormatException();
                            c.set(path, v);
                        } else {
                            double v = Double.parseDouble(s);
                            if (ranged && (v < 0.0 || path.endsWith(".bulk-max") || path.endsWith(".bulk-step"))) {
                                if (v < 0.0 || v > 1.0) throw new NumberFormatException();
                            }
                            if (v < 0.0) throw new NumberFormatException();
                            c.set(path, v);
                        }
                        saveWorkingQuiet(session(p), dungeon);
                    } catch (NumberFormatException ex) {
                        MessageUtil.sendError(p, "editor.shop.invalid-number");
                    }
                    openShopEdit(p, dungeon, shopId);
                }, () -> openShopEdit(p, dungeon, shopId));
    }

    public void openShopItems(Player p, String dungeon, String shopId, int page) {
        FileConfiguration c = workingConfig(session(p), dungeon);
        String shopBase = ShopConfig.ROOT + "." + shopId;
        if (c.getConfigurationSection(shopBase) == null) { openShopList(p, dungeon, 0); return; }
        List<String> ids = ShopConfig.entryIds(c, shopId);
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (ids.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String shopTitle = ChatColor.translateAlternateColorCodes('&',
                c.getString(shopBase + ".title", shopId));
        String title = LanguageManager.get(p, "editor.shop.title-items", "shop", shopTitle);
        Inventory inv = createGui(new EditorHolder(P_SHOP_ITEMS, dungeon, shopId, page), 54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < ids.size(); i++) {
            String id = ids.get(start + i);
            String base = shopBase + ".entries." + id;
            List<ItemStack> rewards = ShopConfig.readRewards(c, base);
            ItemStack icon = rewards.isEmpty() ? new ItemStack(Material.BARRIER) : rewards.get(0).clone();
            icon.setAmount(1);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.shop.item-entry-lore",
                    "count", rewards.size(),
                    "buy", c.getDouble(base + ".buy", 100.0),
                    "sell", c.getDouble(base + ".sell", 50.0)));
            lore.add(LanguageManager.get(p, "editor.shop.item-entry-click"));
            inv.setItem(9 + i, namedItem(icon,
                    LanguageManager.get(p, "editor.shop.item-entry", "id", id), lore));
        }
        inv.setItem(0, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER, LanguageManager.get(p, "editor.common.page-info",
                "page", page + 1, "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE, LanguageManager.get(p, "editor.shop.add-entry"),
                List.of(LanguageManager.get(p, "editor.shop.add-entry-lore"))));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-edit"), null));
        showGui(p, inv);
    }

    private void clickShopItems(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        String d = h.dungeonName, shopId = h.contextKey;
        FileConfiguration c = workingConfig(session(p), d);
        String shopBase = ShopConfig.ROOT + "." + shopId;
        if (c.getConfigurationSection(shopBase) == null) { openShopList(p, d, 0); return; }
        if (slot == 0) { openShopItems(p, d, shopId, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { openShopItems(p, d, shopId, h.pageIndex + 1); return; }
        if (slot == 53) { openShopEdit(p, d, shopId); return; }
        if (slot == 45) {
            beginHandPick(p, LanguageManager.get(p, "editor.hand.prompt-main"),
                    pl -> {
                        ItemStack hand = mainHand(pl);
                        if (hand == null) {
                            MessageUtil.sendError(pl, "editor.shop.need-hand");
                            openShopItems(pl, d, shopId, h.pageIndex);
                            return;
                        }
                        FileConfiguration cc = workingConfig(session(pl), d);
                        if (cc.getConfigurationSection(shopBase) == null) {
                            openShopList(pl, d, 0);
                            return;
                        }
                        String newId = ShopConfig.nextEntryId(cc, shopId);
                        String base = shopBase + ".entries." + newId;
                        cc.set(base + ".rewards.0", hand);
                        cc.set(base + ".buy", 100.0);
                        cc.set(base + ".sell", 50.0);
                        cc.set(base + ".exp-buy", 0.0);
                        cc.set(base + ".exp-sell", 0.0);
                        saveWorkingQuiet(session(pl), d);
                        openShopEntry(pl, d, shopId, newId);
                    },
                    () -> openShopItems(p, d, shopId, h.pageIndex));
            return;
        }
        if (slot >= 9 && slot < 45) {
            List<String> ids = ShopConfig.entryIds(c, shopId);
            int idx = h.pageIndex * listPageSize(p) + (slot - 9);
            if (idx < 0 || idx >= ids.size()) return;
            String id = ids.get(idx);
            if (e != null && e.isRightClick()) {
                c.set(shopBase + ".entries." + id, null);
                saveWorkingQuiet(session(p), d);
                openShopItems(p, d, shopId, h.pageIndex);
            } else {
                openShopEntry(p, d, shopId, id);
            }
        }
    }

    public void openShopEntry(Player p, String dungeon, String shopId, String entryId) {
        FileConfiguration c = workingConfig(session(p), dungeon);
        String base = ShopConfig.ROOT + "." + shopId + ".entries." + entryId;
        if (c.getConfigurationSection(base) == null) { openShopItems(p, dungeon, shopId, 0); return; }
        List<ItemStack> rewards = ShopConfig.readRewards(c, base);
        String title = LanguageManager.get(p, "editor.shop.title-entry", "index", entryId);
        Inventory inv = createGui(new EditorHolder(P_SHOP_ENTRY, dungeon,
                shopId + "#" + entryId, 0), 54, title);
        for (int i = 0; i < rewards.size() && i < 27; i++) {
            ItemStack it = rewards.get(i).clone();
            List<String> lore = new ArrayList<>();
            ItemMeta m = it.getItemMeta();
            if (m != null && m.hasLore() && m.getLore() != null) lore.addAll(m.getLore());
            lore.add(LanguageManager.get(p, "editor.shop.reward-entry-lore"));
            inv.setItem(9 + i, namedItem(it, null, lore));
        }
        inv.setItem(4, item(Material.BOOK, LanguageManager.get(p, "editor.shop.rewards-info",
                "count", rewards.size()), null));
        inv.setItem(45, item(Material.LIME_DYE, LanguageManager.get(p, "editor.shop.add-reward"),
                List.of(LanguageManager.get(p, "editor.shop.add-reward-lore"))));
        boolean itemCurrency = "item".equals(ShopConfig.normalizeCurrency(
                c.getString(ShopConfig.ROOT + "." + shopId + ".currency", "vault")));
        List<String> buyLore = new ArrayList<>();
        buyLore.add(LanguageManager.get(p, "editor.shop.value", "value",
                c.getDouble(base + ".buy", 100.0)));
        buyLore.add(LanguageManager.get(p, "editor.shop.price-lore"));
        if (itemCurrency) buyLore.add(LanguageManager.get(p, "editor.shop.price-item-note"));
        inv.setItem(46, item(Material.GOLD_INGOT, LanguageManager.get(p, "editor.shop.buy-price"), buyLore));
        List<String> sellLore = new ArrayList<>();
        sellLore.add(LanguageManager.get(p, "editor.shop.value", "value",
                c.getDouble(base + ".sell", 50.0)));
        sellLore.add(LanguageManager.get(p, "editor.shop.price-lore"));
        if (itemCurrency) sellLore.add(LanguageManager.get(p, "editor.shop.price-item-note"));
        inv.setItem(47, item(Material.EMERALD, LanguageManager.get(p, "editor.shop.sell-price"), sellLore));
        inv.setItem(48, item(Material.EXPERIENCE_BOTTLE, LanguageManager.get(p, "editor.shop.exp-buy"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value",
                        c.getDouble(base + ".exp-buy", 0.0)),
                        LanguageManager.get(p, "editor.shop.click-edit"))));
        inv.setItem(49, item(Material.EXPERIENCE_BOTTLE, LanguageManager.get(p, "editor.shop.exp-sell"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value",
                        c.getDouble(base + ".exp-sell", 0.0)),
                        LanguageManager.get(p, "editor.shop.click-edit"))));
        List<ItemStack> costs = ShopConfig.readCosts(c, base);
        inv.setItem(50, item(Material.GOLD_NUGGET, LanguageManager.get(p, "editor.shop.costs-btn"),
                List.of(LanguageManager.get(p, "editor.shop.costs-btn-lore", "count", costs.size()),
                        LanguageManager.get(p, "editor.shop.costs-btn-click"))));
        inv.setItem(52, item(Material.BARRIER, LanguageManager.get(p, "editor.shop.delete-entry"),
                List.of(LanguageManager.get(p, "editor.shop.delete-entry-lore"))));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-list"), null));
        showGui(p, inv);
    }

    public void openShopCosts(Player p, String dungeon, String shopId, String entryId) {
        FileConfiguration c = workingConfig(session(p), dungeon);
        String base = ShopConfig.ROOT + "." + shopId + ".entries." + entryId;
        if (c.getConfigurationSection(base) == null) { openShopEntry(p, dungeon, shopId, entryId); return; }
        List<ItemStack> costs = ShopConfig.readCosts(c, base);
        String title = LanguageManager.get(p, "editor.shop.title-costs", "index", entryId);
        Inventory inv = createGui(new EditorHolder(P_SHOP_COSTS, dungeon,
                shopId + "#" + entryId, 0), 54, title);
        for (int i = 0; i < costs.size() && i < 27; i++) {
            ItemStack it = costs.get(i).clone();
            List<String> lore = new ArrayList<>();
            ItemMeta meta = it.getItemMeta();
            if (meta != null && meta.hasLore() && meta.getLore() != null) lore.addAll(meta.getLore());
            lore.add(LanguageManager.get(p, "editor.shop.cost-entry-lore"));
            inv.setItem(9 + i, namedItem(it, null, lore));
        }
        inv.setItem(4, item(Material.BOOK, LanguageManager.get(p, "editor.shop.costs-info",
                "count", costs.size()), null));
        inv.setItem(45, item(Material.LIME_DYE, LanguageManager.get(p, "editor.shop.add-cost"),
                List.of(LanguageManager.get(p, "editor.shop.add-cost-lore"))));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-list"), null));
        showGui(p, inv);
    }

    private void clickShopCosts(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName;
        String[] parts = h.contextKey.split("#");
        if (parts.length < 2) { openShopList(p, d, 0); return; }
        String shopId = parts[0], entryId = parts[1];
        String base = ShopConfig.ROOT + "." + shopId + ".entries." + entryId;
        FileConfiguration c = workingConfig(session(p), d);
        if (c.getConfigurationSection(base) == null) { openShopEntry(p, d, shopId, entryId); return; }
        if (slot == 53) { openShopEntry(p, d, shopId, entryId); return; }
        if (slot == 45) {
            beginHandPick(p, LanguageManager.get(p, "editor.hand.prompt-main"),
                    pl -> {
                        ItemStack hand = mainHand(pl);
                        if (hand == null) {
                            MessageUtil.sendError(pl, "editor.shop.need-hand");
                            openShopCosts(pl, d, shopId, entryId);
                            return;
                        }
                        FileConfiguration cc = workingConfig(session(pl), d);
                        if (cc.getConfigurationSection(base) == null) {
                            openShopEntry(pl, d, shopId, entryId);
                            return;
                        }
                        List<ItemStack> costs = ShopConfig.readCosts(cc, base);
                        costs.add(hand);
                        ShopConfig.writeCosts(cc, base, costs);
                        saveWorkingQuiet(session(pl), d);
                        openShopCosts(pl, d, shopId, entryId);
                    },
                    () -> openShopCosts(p, d, shopId, entryId));
            return;
        }
        if (slot >= 9 && slot < 36) {
            List<ItemStack> costs = ShopConfig.readCosts(c, base);
            int idx = slot - 9;
            if (idx >= 0 && idx < costs.size()) {
                costs.remove(idx);
                ShopConfig.writeCosts(c, base, costs);
                saveWorkingQuiet(session(p), d);
                openShopCosts(p, d, shopId, entryId);
            }
        }
    }

    private void clickShopEntry(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName;
        String[] parts = h.contextKey.split("#");
        if (parts.length < 2) { openShopList(p, d, 0); return; }
        String shopId = parts[0], entryId = parts[1];
        FileConfiguration c = workingConfig(session(p), d);
        String base = ShopConfig.ROOT + "." + shopId + ".entries." + entryId;
        if (c.getConfigurationSection(base) == null) { openShopItems(p, d, shopId, 0); return; }
        if (slot == 53) { openShopItems(p, d, shopId, 0); return; }
        if (slot == 50) { openShopCosts(p, d, shopId, entryId); return; }
        if (slot == 45) {
            beginHandPick(p, LanguageManager.get(p, "editor.hand.prompt-main"),
                    pl -> {
                        ItemStack hand = mainHand(pl);
                        if (hand == null) {
                            MessageUtil.sendError(pl, "editor.shop.need-hand");
                            openShopEntry(pl, d, shopId, entryId);
                            return;
                        }
                        FileConfiguration cc = workingConfig(session(pl), d);
                        if (cc.getConfigurationSection(base) == null) {
                            openShopItems(pl, d, shopId, 0);
                            return;
                        }
                        List<ItemStack> rewards = ShopConfig.readRewards(cc, base);
                        rewards.add(hand);
                        ShopConfig.writeRewards(cc, base, rewards);
                        saveWorkingQuiet(session(pl), d);
                        openShopEntry(pl, d, shopId, entryId);
                    },
                    () -> openShopEntry(p, d, shopId, entryId));
            return;
        }
        if (slot >= 9 && slot < 36) {
            List<ItemStack> rewards = ShopConfig.readRewards(c, base);
            int idx = slot - 9;
            if (idx >= 0 && idx < rewards.size()) {
                rewards.remove(idx);
                ShopConfig.writeRewards(c, base, rewards);
                saveWorkingQuiet(session(p), d);
                openShopEntry(p, d, shopId, entryId);
            }
            return;
        }
        switch (slot) {
            case 46 -> shopEntryNumberInput(p, d, shopId, entryId, base + ".buy",
                    "editor.shop.buy-price", c.getDouble(base + ".buy", 100.0), -1.0);
            case 47 -> shopEntryNumberInput(p, d, shopId, entryId, base + ".sell",
                    "editor.shop.sell-price", c.getDouble(base + ".sell", 50.0), -1.0);
            case 48 -> shopEntryNumberInput(p, d, shopId, entryId, base + ".exp-buy",
                    "editor.shop.exp-buy", c.getDouble(base + ".exp-buy", 0.0), 0.0);
            case 49 -> shopEntryNumberInput(p, d, shopId, entryId, base + ".exp-sell",
                    "editor.shop.exp-sell", c.getDouble(base + ".exp-sell", 0.0), 0.0);
            case 52 -> beginInput(p, LanguageManager.get(p, "editor.shop.confirm-delete-entry"), in -> {
                if ("confirm".equalsIgnoreCase(in == null ? "" : in.trim())) {
                    c.set(base, null);
                    saveWorkingQuiet(session(p), d);
                    openShopItems(p, d, shopId, 0);
                } else {
                    openShopEntry(p, d, shopId, entryId);
                }
            }, () -> openShopEntry(p, d, shopId, entryId));
            default -> { }
        }
    }

    private void shopEntryNumberInput(Player p, String dungeon, String shopId, String entryId,
                                      String path, String labelKey, double current, double min) {
        FileConfiguration c = workingConfig(session(p), dungeon);
        beginInput(p, LanguageManager.get(p, "editor.shop.input-number",
                        "field", LanguageManager.get(p, labelKey), "value", current),
                in -> {
                    try {
                        double v = Double.parseDouble(in == null ? "" : in.trim());
                        if (v < min) throw new NumberFormatException();
                        c.set(path, v);
                        saveWorkingQuiet(session(p), dungeon);
                    } catch (NumberFormatException ex) {
                        MessageUtil.sendError(p, "editor.shop.invalid-number");
                    }
                    openShopEntry(p, dungeon, shopId, entryId);
                }, () -> openShopEntry(p, dungeon, shopId, entryId));
    }

    // ==================== Recipe editor ====================

    private String recipeTypeLabel(Player p, String type) {
        String key = DungeonRecipe.normalizeType(type).replace('_', '-');
        return LanguageManager.get(p, "editor.recipe.type-" + key);
    }

    private static boolean isTimedRecipeType(String type) {
        return "furnace".equals(type) || "smoker".equals(type)
                || "blast_furnace".equals(type) || "campfire".equals(type);
    }

    private static boolean isOvenRecipeType(String type) {
        return "furnace".equals(type) || "smoker".equals(type) || "blast_furnace".equals(type);
    }

    private static int recipeInputSlots(String type) {
        if ("workbench".equals(type)) return 9;
        if ("smithing".equals(type)) return 3;
        return 1;
    }

    private static Material recipeIconMaterial(String type) {
        return switch (type) {
            case "furnace" -> Material.FURNACE;
            case "smoker" -> Material.SMOKER;
            case "blast_furnace" -> Material.BLAST_FURNACE;
            case "campfire" -> Material.CAMPFIRE;
            case "stonecutter" -> Material.STONECUTTER;
            case "smithing" -> Material.SMITHING_TABLE;
            default -> Material.CRAFTING_TABLE;
        };
    }

    private static String recipeGridHintKey(String type) {
        if ("workbench".equals(type)) return "editor.recipe.grid-hint";
        if ("smithing".equals(type)) return "editor.recipe.grid-hint-smithing";
        return "editor.recipe.grid-hint-single";
    }

    private static String recipeReadHandLoreKey(String type) {
        if ("workbench".equals(type)) return "editor.recipe.read-hand-workbench";
        if ("smithing".equals(type)) return "editor.recipe.read-hand-smithing";
        if ("stonecutter".equals(type)) return "editor.recipe.read-hand-stonecutter";
        if ("campfire".equals(type)) return "editor.recipe.read-hand-campfire";
        return "editor.recipe.read-hand-cooking";
    }

    public void openRecipeList(Player p, String dungeon, int page) {
        openRecipeList(p, dungeon, page, 0);
    }

    public void openRecipeList(Player p, String dungeon, int page, int backTab) {
        session(p).recipeListBackTab = backTab;
        FileConfiguration c = workingConfig(session(p), dungeon);
        List<String> ids = recipeIds(c);
        int ps = listPageSize(p);
        int maxPage = Math.max(0, (ids.size() - 1) / ps);
        page = Math.max(0, Math.min(page, maxPage));
        String title = LanguageManager.get(p, "editor.recipe.title-list");
        Inventory inv = createGui(new EditorHolder(P_RECIPE_LIST, dungeon, null, page), 54, title);
        int start = page * ps;
        for (int i = 0; i < ps && start + i < ids.size(); i++) {
            String id = ids.get(start + i);
            String base = "dungeonInstance.recipes." + id;
            String type = DungeonRecipe.normalizeType(c.getString(base + ".type", "workbench"));
            boolean shaped = c.getBoolean(base + ".shaped", true);
            int time = c.getInt(base + ".time", DungeonRecipe.defaultTime(type));
            double exp = c.getDouble(base + ".exp", 0.0);
            ItemStack res = c.getItemStack(base + ".result");
            ItemStack icon = (res == null || res.getType().isAir())
                    ? new ItemStack(Material.CRAFTING_TABLE) : res.clone();
            icon.setAmount(1);
            List<String> lore = new ArrayList<>();
            lore.add(LanguageManager.get(p, "editor.recipe.entry-type",
                    "type", recipeTypeLabel(p, type),
                    "shape", LanguageManager.get(p, "workbench".equals(type)
                            ? (shaped ? "editor.recipe.shaped" : "editor.recipe.shapeless")
                            : "editor.recipe.not-shaped")));
            if (isTimedRecipeType(type)) {
                lore.add(LanguageManager.get(p, "editor.recipe.entry-time",
                        "time", time, "exp", exp));
            }
            lore.add(LanguageManager.get(p, "editor.recipe.entry-click"));
            inv.setItem(9 + i, namedItem(icon,
                    LanguageManager.get(p, "editor.recipe.entry", "id", id), lore));
        }
        inv.setItem(0, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-prev"), null));
        inv.setItem(4, item(Material.PAPER, LanguageManager.get(p, "editor.common.page-info",
                "page", page + 1, "total", maxPage + 1), null));
        inv.setItem(8, item(Material.ARROW, LanguageManager.get(p, "editor.common.page-next"), null));
        inv.setItem(45, item(Material.LIME_DYE, LanguageManager.get(p, "editor.recipe.add"),
                List.of(LanguageManager.get(p, "editor.recipe.add-lore"))));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-edit"), null));
        showGui(p, inv);
    }

    private void reopenRecipeList(Player p, String dungeon, int page) {
        openRecipeList(p, dungeon, page, session(p).recipeListBackTab);
    }

    private void clickRecipeList(Player p, EditorHolder h, int slot, InventoryClickEvent e) {
        String d = h.dungeonName;
        FileConfiguration c = workingConfig(session(p), d);
        if (slot == 0) { reopenRecipeList(p, d, Math.max(0, h.pageIndex - 1)); return; }
        if (slot == 8) { reopenRecipeList(p, d, h.pageIndex + 1); return; }
        if (slot == 53) { openDungeonEditor(p, d, session(p).recipeListBackTab); return; }
        if (slot == 45) { openRecipeType(p, d); return; }
        if (slot >= 9 && slot < 45) {
            List<String> ids = recipeIds(c);
            int idx = h.pageIndex * listPageSize(p) + (slot - 9);
            if (idx < 0 || idx >= ids.size()) return;
            String id = ids.get(idx);
            if (e != null && e.isRightClick()) {
                c.set("dungeonInstance.recipes." + id, null);
                saveWorkingQuiet(session(p), d);
                MessageUtil.sendMessage(p, "editor.recipe.deleted", "id", id);
                reopenRecipeList(p, d, h.pageIndex);
            } else {
                openRecipeEdit(p, d, id);
            }
        }
    }

    public void openRecipeType(Player p, String dungeon) {
        String title = LanguageManager.get(p, "editor.recipe.title-type");
        Inventory inv = createGui(new EditorHolder(P_RECIPE_TYPE, dungeon, null, 0), 54, title);
        inv.setItem(10, item(Material.CRAFTING_TABLE,
                LanguageManager.get(p, "editor.recipe.type-workbench-shaped"), null));
        inv.setItem(11, item(Material.CRAFTING_TABLE,
                LanguageManager.get(p, "editor.recipe.type-workbench-shapeless"), null));
        inv.setItem(12, item(Material.FURNACE,
                LanguageManager.get(p, "editor.recipe.type-furnace"), null));
        inv.setItem(13, item(Material.SMOKER,
                LanguageManager.get(p, "editor.recipe.type-smoker"), null));
        inv.setItem(14, item(Material.BLAST_FURNACE,
                LanguageManager.get(p, "editor.recipe.type-blast-furnace"), null));
        inv.setItem(15, item(Material.CAMPFIRE,
                LanguageManager.get(p, "editor.recipe.type-campfire"), null));
        inv.setItem(16, item(Material.STONECUTTER,
                LanguageManager.get(p, "editor.recipe.type-stonecutter"), null));
        inv.setItem(17, item(Material.SMITHING_TABLE,
                LanguageManager.get(p, "editor.recipe.type-smithing"), null));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-list"), null));
        showGui(p, inv);
    }

    private void clickRecipeType(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName;
        if (slot == 53) { reopenRecipeList(p, d, 0); return; }
        String type;
        boolean shaped = true;
        switch (slot) {
            case 10 -> type = "workbench";
            case 11 -> { type = "workbench"; shaped = false; }
            case 12 -> type = "furnace";
            case 13 -> type = "smoker";
            case 14 -> type = "blast_furnace";
            case 15 -> type = "campfire";
            case 16 -> type = "stonecutter";
            case 17 -> type = "smithing";
            default -> { return; }
        }
        FileConfiguration c = workingConfig(session(p), d);
        String id = DungeonRecipe.nextId(c);
        String base = "dungeonInstance.recipes." + id;
        c.set(base + ".type", type);
        c.set(base + ".shaped", shaped);
        c.set(base + ".time", DungeonRecipe.defaultTime(type));
        c.set(base + ".exp", 0.0);
        c.set(base + ".grid", null);
        c.set(base + ".result", null);
        saveWorkingQuiet(session(p), d);
        MessageUtil.sendMessage(p, "editor.recipe.created", "id", id);
        openRecipeEdit(p, d, id);
    }

    public void openRecipeEdit(Player p, String dungeon, String recipeId) {
        FileConfiguration c = workingConfig(session(p), dungeon);
        String base = "dungeonInstance.recipes." + recipeId;
        if (c.getConfigurationSection(base) == null) { openRecipeList(p, dungeon, 0); return; }
        String type = DungeonRecipe.normalizeType(c.getString(base + ".type", "workbench"));
        boolean shaped = c.getBoolean(base + ".shaped", true);
        int time = c.getInt(base + ".time", DungeonRecipe.defaultTime(type));
        double exp = c.getDouble(base + ".exp", 0.0);
        String title = LanguageManager.get(p, "editor.recipe.title-edit", "id", recipeId);
        Inventory inv = createGui(new EditorHolder(P_RECIPE_EDIT, dungeon, recipeId, 0), 54, title);
        boolean workbench = "workbench".equals(type);
        boolean timed = isTimedRecipeType(type);
        List<String> infoLore = new ArrayList<>();
        infoLore.add(LanguageManager.get(p, "editor.recipe.info-type", "type", recipeTypeLabel(p, type)));
        if (timed) {
            infoLore.add(LanguageManager.get(p, "editor.recipe.info-time", "time", time, "exp", exp));
        }
        inv.setItem(4, item(Material.PAPER, LanguageManager.get(p, "editor.recipe.info"), infoLore));
        int[] gridSlots = {10, 11, 12, 19, 20, 21, 28, 29, 30};
        String hintKey = recipeGridHintKey(type);
        int inputSlots = recipeInputSlots(type);
        for (int i = 0; i < inputSlots; i++) {
            ItemStack stored = c.getItemStack(base + ".grid." + i);
            ItemStack display;
            if (stored == null || stored.getType().isAir()) {
                display = item(workbench ? Material.LIGHT_GRAY_STAINED_GLASS_PANE : recipeIconMaterial(type),
                        LanguageManager.get(p, workbench ? "editor.recipe.empty" : "editor.recipe.input-empty"),
                        List.of(LanguageManager.get(p, hintKey)));
            } else {
                display = stored.clone();
                display.setAmount(1);
                display = namedItem(display, null,
                        List.of(LanguageManager.get(p, hintKey)));
            }
            inv.setItem(gridSlots[i], display);
        }
        ItemStack result = c.getItemStack(base + ".result");
        if (result == null || result.getType().isAir()) {
            inv.setItem(33, item(Material.GRAY_STAINED_GLASS_PANE,
                    LanguageManager.get(p, "editor.recipe.result-empty"),
                    List.of(LanguageManager.get(p, "editor.recipe.result-hint"))));
        } else {
            ItemStack res = result.clone();
            res.setAmount(1);
            inv.setItem(33, namedItem(res, null,
                    List.of(LanguageManager.get(p, "editor.recipe.result-hint"))));
        }
        inv.setItem(45, item(Material.BARRIER, LanguageManager.get(p, "editor.recipe.clear"), null));
        inv.setItem(46, item(Material.REPEATER, LanguageManager.get(p, "editor.recipe.cycle-type"),
                List.of(LanguageManager.get(p, "editor.shop.value", "value", recipeTypeLabel(p, type)))));
        if (workbench) {
            inv.setItem(47, item(shaped ? Material.LIME_DYE : Material.GRAY_DYE,
                    LanguageManager.get(p, "editor.recipe.toggle-shape"),
                    List.of(LanguageManager.get(p, "editor.shop.value", "value",
                            LanguageManager.get(p, shaped ? "editor.recipe.shaped" : "editor.recipe.shapeless")))));
        }
        if (timed) {
            inv.setItem(48, item(Material.CLOCK, LanguageManager.get(p, "editor.recipe.set-time"),
                    List.of(LanguageManager.get(p, "editor.shop.value", "value", time))));
        }
        if (isOvenRecipeType(type)) {
            inv.setItem(49, item(Material.EXPERIENCE_BOTTLE, LanguageManager.get(p, "editor.recipe.set-exp"),
                    List.of(LanguageManager.get(p, "editor.shop.value", "value", exp))));
        }
        inv.setItem(50, item(Material.HOPPER, LanguageManager.get(p, "editor.recipe.read-hand"),
                List.of(LanguageManager.get(p, recipeReadHandLoreKey(type)))));
        inv.setItem(52, item(Material.TNT, LanguageManager.get(p, "editor.recipe.delete"),
                List.of(LanguageManager.get(p, "editor.recipe.delete-lore"))));
        inv.setItem(53, item(Material.ARROW, LanguageManager.get(p, "editor.common.back-list"), null));
        showGui(p, inv);
    }

    private void beginRecipeHandPick(Player p, String dungeon, String recipeId) {
        String base = "dungeonInstance.recipes." + recipeId;
        FileConfiguration c = workingConfig(session(p), dungeon);
        if (c.getConfigurationSection(base) == null) { reopenRecipeList(p, dungeon, 0); return; }
        String type = DungeonRecipe.normalizeType(c.getString(base + ".type", "workbench"));
        boolean workbench = "workbench".equals(type);
        boolean smithing = "smithing".equals(type);
        String promptKey = workbench
                ? "editor.hand.prompt-recipe"
                : (smithing ? "editor.hand.prompt-smithing" : "editor.hand.prompt-cooking");
        beginHandPick(p,
                LanguageManager.get(p, promptKey),
                pl -> {
                    FileConfiguration cc = workingConfig(session(pl), dungeon);
                    if (cc.getConfigurationSection(base) == null) {
                        reopenRecipeList(pl, dungeon, 0);
                        return;
                    }
                    ItemStack off = pl.getInventory().getItemInOffHand();
                    if (off == null || off.getType().isAir()) {
                        MessageUtil.sendError(pl, "editor.recipe.need-result");
                        openRecipeEdit(pl, dungeon, recipeId);
                        return;
                    }
                    int limit = recipeInputSlots(type);
                    boolean any = false;
                    boolean all = true;
                    for (int i = 0; i < 9; i++) {
                        if (i >= limit) {
                            cc.set(base + ".grid." + i, null);
                            continue;
                        }
                        ItemStack it = pl.getInventory().getItem(i);
                        if (it == null || it.getType().isAir()) {
                            cc.set(base + ".grid." + i, null);
                            all = false;
                        } else {
                            cc.set(base + ".grid." + i, it.clone());
                            any = true;
                        }
                    }
                    if ((smithing && !all) || (!smithing && !any)) {
                        MessageUtil.sendError(pl, smithing
                                ? "editor.recipe.need-input-smithing" : "editor.recipe.need-input");
                        openRecipeEdit(pl, dungeon, recipeId);
                        return;
                    }
                    cc.set(base + ".result", off.clone());
                    saveWorkingQuiet(session(pl), dungeon);
                    openRecipeEdit(pl, dungeon, recipeId);
                },
                () -> openRecipeEdit(p, dungeon, recipeId));
    }

    private void clickRecipeEdit(Player p, EditorHolder h, int slot) {
        String d = h.dungeonName, recipeId = h.contextKey;
        FileConfiguration c = workingConfig(session(p), d);
        String base = "dungeonInstance.recipes." + recipeId;
        if (c.getConfigurationSection(base) == null) { reopenRecipeList(p, d, 0); return; }
        if (slot == 53) { reopenRecipeList(p, d, 0); return; }
        int gridIdx = recipeGridIndex(slot);
        if (gridIdx >= 0 || slot == 33 || slot == 50) {
            beginRecipeHandPick(p, d, recipeId);
            return;
        }
        switch (slot) {
            case 45 -> {
                c.set(base + ".grid", null);
                c.set(base + ".result", null);
                saveWorkingQuiet(session(p), d);
                openRecipeEdit(p, d, recipeId);
            }
            case 46 -> {
                String cur = DungeonRecipe.normalizeType(c.getString(base + ".type", "workbench"));
                String next = DungeonRecipe.nextType(cur);
                c.set(base + ".type", next);
                if (c.getInt(base + ".time", 0) <= 0) {
                    c.set(base + ".time", DungeonRecipe.defaultTime(next));
                }
                saveWorkingQuiet(session(p), d);
                openRecipeEdit(p, d, recipeId);
            }
            case 47 -> {
                String type = DungeonRecipe.normalizeType(c.getString(base + ".type", "workbench"));
                if ("workbench".equals(type)) {
                    c.set(base + ".shaped", !c.getBoolean(base + ".shaped", true));
                    saveWorkingQuiet(session(p), d);
                }
                openRecipeEdit(p, d, recipeId);
            }
            case 48 -> beginInput(p, LanguageManager.get(p, "editor.recipe.input-time",
                            "value", c.getInt(base + ".time", 200)),
                    in -> {
                        try {
                            int v = Integer.parseInt(in == null ? "" : in.trim());
                            if (v < 1) throw new NumberFormatException();
                            c.set(base + ".time", v);
                            saveWorkingQuiet(session(p), d);
                        } catch (NumberFormatException ex) {
                            MessageUtil.sendError(p, "editor.shop.invalid-number");
                        }
                        openRecipeEdit(p, d, recipeId);
                    }, () -> openRecipeEdit(p, d, recipeId));
            case 49 -> beginInput(p, LanguageManager.get(p, "editor.recipe.input-exp",
                            "value", c.getDouble(base + ".exp", 0.0)),
                    in -> {
                        try {
                            double v = Double.parseDouble(in == null ? "" : in.trim());
                            if (v < 0.0) throw new NumberFormatException();
                            c.set(base + ".exp", v);
                            saveWorkingQuiet(session(p), d);
                        } catch (NumberFormatException ex) {
                            MessageUtil.sendError(p, "editor.shop.invalid-number");
                        }
                        openRecipeEdit(p, d, recipeId);
                    }, () -> openRecipeEdit(p, d, recipeId));
            case 52 -> beginInput(p, LanguageManager.get(p, "editor.recipe.confirm-delete"), in -> {
                if ("confirm".equalsIgnoreCase(in == null ? "" : in.trim())) {
                    c.set(base, null);
                    saveWorkingQuiet(session(p), d);
                    MessageUtil.sendMessage(p, "editor.recipe.deleted", "id", recipeId);
                    reopenRecipeList(p, d, 0);
                } else {
                    openRecipeEdit(p, d, recipeId);
                }
            }, () -> openRecipeEdit(p, d, recipeId));
            default -> { }
        }
    }
}