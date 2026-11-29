package com.him.dungeons.gui.script;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.himdsl.HimDslBridge;
import com.him.dungeons.util.LanguageManager;
import com.him.dungeons.util.MessageUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChatEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.meta.BookMeta;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * HimDSL 脚本书本编辑器。
 *
 * <p>两个入口共用同一套逻辑：</p>
 * <ul>
 *   <li>实例详情页（运行中实例）→ 基目录为 HimDSL 脚本根目录；</li>
 *   <li>{@code /dg edit → 实例 → 脚本列表} → 基目录为 {@code <dungeon>/code}。</li>
 * </ul>
 *
 * <p>流程：点击按钮 → 关闭 GUI → 聊天栏输入相对路径（或 {@code cancel}）→
 * 打开可编辑书本 → 点“完成/签名”→ 合并分页写盘 → 自动编译检查。</p>
 */
public final class ScriptEditorListener implements Listener {

    private static final long CHAT_TIMEOUT_MS = 120_000L;

    private static class PendingChat {
        final File baseDir;
        final String dungeonName;
        final String worldName;
        final long createdAt;
        PendingChat(File baseDir, String dungeonName, String worldName) {
            this.baseDir = baseDir;
            this.dungeonName = dungeonName;
            this.worldName = worldName;
            this.createdAt = System.currentTimeMillis();
        }
    }

    private static class OpenBook {
        final File target;
        final String relativePath;
        final String dungeonName;
        final Set<Integer> continuations;
        final int originalCount;
        OpenBook(File target, String relativePath, String dungeonName,
                 Set<Integer> continuations, int originalCount) {
            this.target = target;
            this.relativePath = relativePath;
            this.dungeonName = dungeonName;
            this.continuations = continuations;
            this.originalCount = originalCount;
        }
    }

    private final HimDungeons plugin;
    private final Map<UUID, PendingChat> waiting = new ConcurrentHashMap<>();
    private final Map<UUID, OpenBook> editing = new ConcurrentHashMap<>();

    public ScriptEditorListener(HimDungeons plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    /** 编辑脚本的门槛：OP + 创造模式 + 专属权限 + 管理权限 */
    public static boolean canEdit(Player player) {
        if (player == null) return false;
        if (!player.isOp()) return false;
        if (player.getGameMode() != org.bukkit.GameMode.CREATIVE) return false;
        if (!player.hasPermission("himdungeons.script.edit")) return false;
        return player.hasPermission("himdungeons.admin");
    }

    // ==================== 入口 ====================

    /** 运行中实例：基目录 = HimDSL 脚本根目录 */
    public void beginEdit(Player player, String dungeonName, String worldName) {
        if (player == null) return;
        if (!canEdit(player)) {
            MessageUtil.sendError(player, "script.no-permission");
            return;
        }
        if (!HimDslBridge.isAvailable()) {
            MessageUtil.sendError(player, "script.unavailable");
            return;
        }
        File root = HimDslBridge.scriptRoot();
        if (root == null) {
            MessageUtil.sendError(player, "script.unavailable");
            return;
        }
        waiting.put(player.getUniqueId(), new PendingChat(root, dungeonName, worldName));
        MessageUtil.sendMessage(player, "script.prompt-path",
                "root", root.getPath(),
                "dungeon", dungeonName == null ? "-" : dungeonName);
    }

    public void cancel(Player player) {
        if (player == null) return;
        waiting.remove(player.getUniqueId());
        editing.remove(player.getUniqueId());
    }

    // ==================== 聊天输入 ====================

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(PlayerChatEvent event) {
        Player player = event.getPlayer();
        PendingChat pending = waiting.get(player.getUniqueId());
        if (pending == null) return;

        if (System.currentTimeMillis() - pending.createdAt > CHAT_TIMEOUT_MS) {
            waiting.remove(player.getUniqueId());
            return;
        }

        String raw = event.getMessage();
        event.setCancelled(true);

        String input = raw == null ? "" : raw.trim();
        waiting.remove(player.getUniqueId());

        if (input.isEmpty()) return;
        if (input.equalsIgnoreCase("cancel") || input.equalsIgnoreCase("取消")) {
            MessageUtil.sendMessage(player, "script.cancelled");
            return;
        }

        String path = normalizePath(input);
        if (path == null) {
            MessageUtil.sendError(player, "script.bad-path");
            return;
        }

        final File base = pending.baseDir;
        Bukkit.getScheduler().runTask(plugin, () -> openEditor(player, base, path, pending.dungeonName));
    }

    /** 规范化相对路径；越界/绝对路径返回 null */
    public static String normalizePath(String input) {
        if (input == null) return null;
        String p = input.replace('\\', '/').trim();
        while (p.startsWith("./")) p = p.substring(2);
        if (p.isEmpty()) return null;
        if (p.startsWith("/") || p.matches("^[A-Za-z]:.*")) return null;
        if (p.contains("..")) return null;
        return p;
    }

    // ==================== 打开 / 读取 ====================

    /** 打开脚本编辑书（基目录 + 相对路径） */
    public boolean openEditor(Player player, File baseDir, String relativePath, String dungeonName) {
        if (player == null || !player.isOnline() || baseDir == null) return false;
        if (!canEdit(player)) {
            MessageUtil.sendError(player, "script.no-permission");
            return false;
        }

        File target = new File(baseDir, relativePath);
        String content;
        boolean isNew = !target.exists();
        if (!isNew) {
            try {
                content = new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8);
            } catch (Exception e) {
                MessageUtil.sendError(player, "script.read-fail", "error", e.getMessage());
                return false;
            }
        } else {
            content = "";
        }

        ScriptBookUtil.Paginated p = ScriptBookUtil.paginate(content);
        editing.put(player.getUniqueId(),
                new OpenBook(target, relativePath, dungeonName, p.continuations, p.pages.size()));

        int opened = ScriptBookUtil.open(player, content);
        if (opened == ScriptBookUtil.OPEN_FAIL) {
            editing.remove(player.getUniqueId());
            MessageUtil.sendError(player, "script.open-fail");
            return false;
        }

        MessageUtil.sendMessage(player, isNew ? "script.new-file" : "script.readed",
                "path", relativePath,
                "pages", p.pages.size());
        if (opened == ScriptBookUtil.OPEN_GIVEN) {
            MessageUtil.sendMessage(player, "script.given");
        }
        MessageUtil.sendMessage(player, "script.finish-hint");
        if (p.truncated) {
            MessageUtil.sendError(player, "script.truncated", "max", ScriptBookUtil.MAX_PAGES);
        }
        return true;
    }

    // ==================== 保存 ====================

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBookEdit(PlayerEditBookEvent event) {
        Player player = event.getPlayer();
        OpenBook open = editing.get(player.getUniqueId());
        if (open == null) return;

        BookMeta meta = event.getNewBookMeta();
        if (meta == null) return;
        if (!ScriptBookUtil.isScriptBook(meta)) {
            // 标题被改过：仍然按脚本保存，避免内容丢失
            plugin.getLogger().warning("[HimDSL] 书本标题被修改，仍按脚本保存: " + open.relativePath);
        }

        event.setCancelled(true);
        editing.remove(player.getUniqueId());

        List<String> pages = new ArrayList<>();
        for (String page : meta.getPages()) pages.add(page == null ? "" : page);

        String content = ScriptBookUtil.merge(pages, open.continuations, open.originalCount);

        // 先落盘，再在下一 tick 关书 + 发消息（书本界面打开时聊天消息会被遮住）
        HimDslBridge.Result saved = HimDslBridge.saveScript(open.target, content);
        final boolean savedOk = saved.success;
        final String saveErr = saved.message;
        boolean compileOk = false;
        String compileErr = null;
        if (savedOk) {
            HimDslBridge.Result compiled = HimDslBridge.compile(open.target);
            compileOk = compiled.success;
            compileErr = compiled.message;
        }
        final boolean finalCompileOk = compileOk;
        final String finalCompileErr = compileErr;

        Bukkit.getScheduler().runTask(plugin, () -> {
            ScriptBookUtil.removeEditorBook(player);
            player.closeInventory();
            if (!savedOk) {
                MessageUtil.sendError(player, "script.save-fail",
                        "error", saveErr == null ? "" : saveErr);
                return;
            }
            MessageUtil.sendMessage(player, "script.saved",
                    "path", open.relativePath, "pages", pages.size());
            if (finalCompileOk) {
                MessageUtil.sendMessage(player, "script.compile-ok");
            } else {
                MessageUtil.sendError(player, "script.compile-fail",
                        "error", finalCompileErr == null ? "" : finalCompileErr);
            }
        });
    }

    // ==================== 清理 ====================

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        waiting.remove(id);
        editing.remove(id);
        ScriptBookUtil.removeEditorBook(event.getPlayer());
    }

    /** 供主类在 disable 时调用 */
    public void clearAll() {
        waiting.clear();
        editing.clear();
    }

    /** 供调试/排错使用 */
    public String status(Player player) {
        PendingChat p = waiting.get(player.getUniqueId());
        OpenBook o = editing.get(player.getUniqueId());
        return LanguageManager.get(player, "script.status",
                "backend", HimDslBridge.backendName(),
                "waiting", p == null ? "no" : "yes",
                "editing", o == null ? "-" : o.relativePath);
    }
}