package com.him.dungeons.gui.dialog;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.gui.editor.EditorGuiManager;
import com.him.dungeons.gui.editor.EditorHolder;
import com.him.dungeons.gui.script.ScriptBookUtil;
import com.him.dungeons.util.ConfigUtil;
import com.him.dungeons.util.LanguageManager;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.body.ItemDialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MenuType;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 基于 Paper Dialog API 的编辑器界面桥接实现。
 * 仅在服务端支持 Dialog API 时由 {@link EditorGuiManager} 反射加载。
 */
public final class PaperDialogBridge implements EditorDialogBridge, Listener {

    private static final String NAMESPACE = "himdungeons";
    private static final int MIN_CLIENT_PROTOCOL = 771; // 1.21.6
    private static final int COLUMNS = 3;
    private static final int BUTTON_WIDTH = 150;
    private static final int SMALL_BUTTON_WIDTH = 90;
    private static final int REFRESH_BUTTON_WIDTH = 110;
    /** Dialog Footer 只有 1 个按钮（multi_action 的 exit_action / notice 的 action）时的宽度 */
    private static final int FOOTER_SINGLE_WIDTH = 200;
    /** Dialog Footer 有 2 个按钮（confirmation 的 yes/no）时每个按钮的宽度 */
    private static final int FOOTER_DOUBLE_WIDTH = 150;
    private static final int LIST_COLUMNS = 2;
    private static final int LIST_BUTTON_WIDTH = 200;
    private static final int TEXT_BODY_WIDTH = 240;
    private static final int LIST_ENTRY_START = 9;
    private static final int LIST_ENTRY_END = 45;
    private static final int TOOLTIP_MAX_LINES = 15;
    /** Dialog 功能页正文每页条目数：正文过长会让底部按钮滚出屏幕，故在桥接层分页 */
    private static final int DIALOG_BODY_PAGE_ROWS = 7;
    /** Dialog 内联配置表单每页输入项数 */
    private static final int DIALOG_FORM_PAGE_SIZE = 7;

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    /** 使用 DialogListType 展示子条的列表页 */
    private static final Set<String> LIST_PAGES = Set.of(
            "dungeonList", "configSection", "roomList", "doorList", "chestList",
            "codeFiles", "scriptList", "hookDetail", "listEditor", "mapEditor", "gamerules",
            "decoList", "roomDeco", "decoTags", "doorConnect", "connectEntries",
            "platformSearch", "platformPick", "platformZips", "platformNbt", "platformScripts",
            "roomPicker", "shopList", "shopItems", "shopEntry", "shopCosts", "recipeList");

    /** 会修改配置的页面：禁用 Esc 直接关闭，确保退出/返回都经过保存流程 */
    private static final Set<String> CONFIG_PAGES = Set.of(
            "root", "configCat", "configSection", "roomList", "roomConfig",
            "doorList", "singleDoor", "chestList", "singleChest", "spawn", "checkpoint",
            "decoList", "roomDeco", "decoDetail", "decoTags", "doorConnect",
            "connectDetail", "connectEntries", "listEditor", "mapEditor",
            "gamerules", "objective", "mythic", "roomPicker");

    private static final class InputSession {
        final Consumer<String> apply;
        final Runnable cancel;

        InputSession(Consumer<String> apply, Runnable cancel) {
            this.apply = apply;
            this.cancel = cancel;
        }
    }

    private static final class FormSession {
        final String title;
        final String backLabel;
        final String cancelLabel;
        final List<ConfigFormField> fields;
        final List<ConfigFormField> inputFields = new ArrayList<>();
        final Consumer<Map<String, String>> apply;
        final Runnable back;
        final Runnable cancel;
        final Map<String, String> collected = new LinkedHashMap<>();
        int page;

        FormSession(String title, String backLabel, String cancelLabel,
                    List<ConfigFormField> fields,
                    Consumer<Map<String, String>> apply, Runnable back, Runnable cancel) {
            this.title = title;
            this.backLabel = backLabel;
            this.cancelLabel = cancelLabel;
            this.fields = fields;
            this.apply = apply;
            this.back = back;
            this.cancel = cancel;
            if (fields != null) {
                for (ConfigFormField f : fields) {
                    if (f.kind != ConfigFormField.Kind.ACTION) inputFields.add(f);
                }
            }
        }

        int pageCount() {
            return Math.max(1, (inputFields.size() + DIALOG_FORM_PAGE_SIZE - 1)
                    / DIALOG_FORM_PAGE_SIZE);
        }

        List<ConfigFormField> pageFields() {
            int from = page * DIALOG_FORM_PAGE_SIZE;
            int to = Math.min(inputFields.size(), from + DIALOG_FORM_PAGE_SIZE);
            if (from >= to) return List.of();
            return inputFields.subList(from, to);
        }
    }

    /** 操作按钮条目：记录槽位以便识别返回/退出按钮（52/53 槽）作为 Footer */
    private static final class ActionEntry {
        final int slot;
        final ActionButton button;

        ActionEntry(int slot, ActionButton button) {
            this.slot = slot;
            this.button = button;
        }
    }

    /** Dialog 功能页正文条目：可选分区标题 + 一行物品 */
    private static final class BodyBlock {
        final String headingKey;
        final int slot;
        final ItemStack item;

        BodyBlock(String headingKey, int slot, ItemStack item) {
            this.headingKey = headingKey;
            this.slot = slot;
            this.item = item;
        }
    }

    private static final class ScriptInputSession {
        final String title;
        final String label;
        final int maxLength;
        final String saveLabel;
        final String refreshLabel;
        final String cancelLabel;
        final Function<String, String> highlighter;
        final Consumer<String> apply;
        final Runnable cancel;
        String draft = "";

        ScriptInputSession(String title, String label, int maxLength,
                           String saveLabel, String refreshLabel, String cancelLabel,
                           Function<String, String> highlighter,
                           Consumer<String> apply, Runnable cancel) {
            this.title = title;
            this.label = label;
            this.maxLength = maxLength;
            this.saveLabel = saveLabel;
            this.refreshLabel = refreshLabel;
            this.cancelLabel = cancelLabel;
            this.highlighter = highlighter;
            this.apply = apply;
            this.cancel = cancel;
        }
    }

    private final HimDungeons plugin;
    private static volatile boolean viaProbed;
    private static volatile Object viaApi;
    private static volatile java.lang.reflect.Method viaVersionByUuid;
    private static volatile java.lang.reflect.Method viaVersionByPlayer;
    private static volatile Object viaConnectionManager;
    private static volatile java.lang.reflect.Method viaClientProtocolByUuid;
    private final Map<UUID, Inventory> virtualInventories = new ConcurrentHashMap<>();
    private final Map<UUID, InputSession> inputs = new ConcurrentHashMap<>();
    private final Map<UUID, ScriptInputSession> scriptInputs = new ConcurrentHashMap<>();
    private final Map<UUID, FormSession> formInputs = new ConcurrentHashMap<>();
    private final Map<UUID, Runnable> highlightBack = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> bodyPages = new ConcurrentHashMap<>();
    private final Map<UUID, ShopDialogCallback> shopCallbacks = new ConcurrentHashMap<>();

    public PaperDialogBridge(HimDungeons plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public boolean isActive(Player player) {
        if (player == null || !ConfigUtil.isEditorDialogGui()) return false;
        int protocol = player.getProtocolVersion();
        if (viaPluginPresent()) {
            // ViaVersion 会把 Bukkit 看到的协议版本改写为服务端版本，必须查询真实客户端版本
            Integer real = viaClientProtocol(player);
            if (real == null) return false; // 装有 ViaVersion 但无法查询真实版本时保守回退箱子界面
            if (real > 0) return real >= MIN_CLIENT_PROTOCOL;
            // -1 表示该玩家未经 Via 转换（原生新版客户端），沿用服务端协议判断
        }
        return protocol >= MIN_CLIENT_PROTOCOL;
    }

    private static boolean viaPluginPresent() {
        try {
            return Bukkit.getPluginManager().getPlugin("ViaVersion") != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private static synchronized void probeVia() {
        if (viaProbed) return;
        viaProbed = true;
        for (String name : new String[]{"com.viaversion.viaversion.api.Via", "us.myles.ViaVersion.api.Via"}) {
            try {
                Class<?> viaClass = Class.forName(name);
                try {
                    Object api = viaClass.getMethod("getAPI").invoke(null);
                    viaApi = api;
                    try {
                        viaVersionByUuid = api.getClass().getMethod("getPlayerVersion", UUID.class);
                    } catch (Throwable ignored) {
                    }
                    try {
                        viaVersionByPlayer = api.getClass().getMethod("getPlayerVersion", Player.class);
                    } catch (Throwable ignored) {
                    }
                } catch (Throwable ignored) {
                }
                try {
                    Object manager = viaClass.getMethod("getManager").invoke(null);
                    Object cm = manager.getClass().getMethod("getConnectionManager").invoke(manager);
                    viaConnectionManager = cm;
                    viaClientProtocolByUuid = cm.getClass().getMethod("getClientProtocolVersion", UUID.class);
                } catch (Throwable ignored) {
                }
                if (viaVersionByUuid != null || viaVersionByPlayer != null || viaClientProtocolByUuid != null) {
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** 返回真实客户端协议版本；-1 表示未经 Via 转换；null 表示无法查询 */
    private static Integer viaClientProtocol(Player player) {
        probeVia();
        try {
            if (viaApi != null) {
                if (viaVersionByUuid != null) {
                    Object r = viaVersionByUuid.invoke(viaApi, player.getUniqueId());
                    if (r instanceof Number n) return n.intValue();
                }
                if (viaVersionByPlayer != null) {
                    Object r = viaVersionByPlayer.invoke(viaApi, player);
                    if (r instanceof Number n) return n.intValue();
                }
            }
            if (viaConnectionManager != null && viaClientProtocolByUuid != null) {
                Object r = viaClientProtocolByUuid.invoke(viaConnectionManager, player.getUniqueId());
                if (r instanceof Number n) return n.intValue();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Override
    public ItemStack topItem(Player player, int slot) {
        if (player == null) return null;
        Inventory inv = virtualInventories.get(player.getUniqueId());
        if (inv == null) return null;
        return inv.getItem(slot);
    }

    @Override
    public void clear(Player player) {
        if (player == null) return;
        virtualInventories.remove(player.getUniqueId());
        inputs.remove(player.getUniqueId());
        scriptInputs.remove(player.getUniqueId());
        formInputs.remove(player.getUniqueId());
        highlightBack.remove(player.getUniqueId());
        bodyPages.remove(player.getUniqueId());
        shopCallbacks.remove(player.getUniqueId());
    }

    @Override
    public void close(Player player) {
        if (player == null) return;
        clear(player);
        player.closeInventory();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clear(event.getPlayer());
    }

    // ==================== 箱子页面 -> Dialog ====================

    @Override
    public void show(Player player, Inventory inventory) {
        if (!isActive(player)) {
            virtualInventories.remove(player.getUniqueId());
            player.openInventory(inventory);
            return;
        }
        if (!(inventory.getHolder() instanceof EditorHolder holder)) {
            player.openInventory(inventory);
            return;
        }
        formInputs.remove(player.getUniqueId());
        bodyPages.remove(player.getUniqueId());
        try {
            virtualInventories.put(player.getUniqueId(), inventory);
            player.showDialog(buildInventoryDialog(player, inventory, holder));
        } catch (Throwable t) {
            virtualInventories.remove(player.getUniqueId());
            plugin.getLogger().warning("[Dialog] 打开编辑器对话框失败，回退箱子界面: " + t);
            player.openInventory(inventory);
        }
    }

    private Dialog buildInventoryDialog(Player player, Inventory inventory, EditorHolder holder) {
        if (isListPage(holder)) {
            return buildListDialog(player, inventory, holder);
        }
        return buildButtonDialog(player, inventory, holder);
    }

    private static boolean isListPage(EditorHolder holder) {
        return holder != null && holder.pageId != null && LIST_PAGES.contains(holder.pageId);
    }

    private static boolean isConfigPage(EditorHolder holder) {
        return holder != null && holder.pageId != null && CONFIG_PAGES.contains(holder.pageId);
    }

    /**
     * 普通功能页：物品行以单行紧凑条目展示（详情放悬停），超过一页时在顶部翻页；
     * 45..53 槽的按钮走 Footer 组装（主返回/退出固定在滚动区之外）。
     */
    private Dialog buildButtonDialog(Player player, Inventory inventory, EditorHolder holder) {
        List<DialogBody> bodies = new ArrayList<>();
        List<ActionEntry> entries = new ArrayList<>();
        List<BodyBlock> blocks = new ArrayList<>();
        String pendingHeading = null;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.getType().isAir()) continue;
            if (slot >= LIST_ENTRY_END) {
                entries.add(new ActionEntry(slot, actionButton(item, slot, false)));
                ClickType alt = secondaryClick(holder, slot);
                if (alt != null) {
                    String altName = itemName(item) + " "
                            + altActionText(player, holder, slot, alt);
                    entries.add(new ActionEntry(slot, button(styleLabel(altName), tooltip(item),
                            clickKey(slot, alt), BUTTON_WIDTH)));
                }
                continue;
            }
            String headingKey = sectionHeadingKey(holder, slot);
            if (headingKey != null) pendingHeading = headingKey;
            blocks.add(new BodyBlock(pendingHeading, slot, item));
            pendingHeading = null;
        }

        // 实例修改页与配方编辑页不做正文分页，避免功能项/九宫格被甩到第二页
        boolean singleBodyPage = holder != null && holder.pageId != null
                && ("dungeonEditor".equals(holder.pageId) || "recipeEdit".equals(holder.pageId));
        int pages = singleBodyPage ? 1
                : Math.max(1, (blocks.size() + DIALOG_BODY_PAGE_ROWS - 1) / DIALOG_BODY_PAGE_ROWS);
        int page = singleBodyPage ? 0
                : Math.max(0, Math.min(bodyPages.getOrDefault(player.getUniqueId(), 0), pages - 1));
        bodyPages.put(player.getUniqueId(), page);
        if (pages > 1) {
            bodies.add(pageLine(player, page, pages, "bp"));
        }
        int from = singleBodyPage ? 0 : page * DIALOG_BODY_PAGE_ROWS;
        int to = singleBodyPage ? blocks.size()
                : Math.min(blocks.size(), from + DIALOG_BODY_PAGE_ROWS);
        for (int i = from; i < to; i++) {
            BodyBlock block = blocks.get(i);
            if (block.headingKey != null) {
                if (!bodies.isEmpty()) bodies.add(spacer());
                bodies.add(headingBody(player, block.headingKey));
            }
            bodies.add(listItemBody(player, holder, block.item, block.slot));
        }

        Component title = component(holder.title == null ? "" : holder.title);
        DialogBase.Builder baseBuilder = DialogBase.builder(title)
                .canCloseWithEscape(!isConfigPage(holder))
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE);
        if (!bodies.isEmpty()) {
            baseBuilder.body(bodies);
        }
        return buildActionDialog(player, baseBuilder.build(), entries);
    }

    /**
     * Footer 组装：Minecraft 的 Dialog Footer 固定在滚动区之外，始终可见。
     * multi_action 的 Footer 只有 exit_action 一个按钮，confirmation 的确认/取消两个按钮都在 Footer；
     * 因此 0/1 个操作走 notice，2 个操作走 confirmation（两个都固定在 Footer 同一行），
     * 3 个以上把 53（或 52）槽的返回/退出留在 Footer，其余排在正文下方的可滚动按钮区。
     */
    private Dialog buildActionDialog(Player player, DialogBase base, List<ActionEntry> entries) {
        if (entries.isEmpty()) {
            ActionButton exit = closeFooterButton(player);
            return Dialog.create(factory -> factory.empty().base(base)
                    .type(DialogType.notice(exit)));
        }
        if (entries.size() == 1) {
            ActionButton only = resized(entries.get(0).button, FOOTER_SINGLE_WIDTH);
            return Dialog.create(factory -> factory.empty().base(base)
                    .type(DialogType.notice(only)));
        }
        if (entries.size() == 2) {
            ActionButton yes = resized(entries.get(0).button, FOOTER_DOUBLE_WIDTH);
            ActionButton no = resized(entries.get(1).button, FOOTER_DOUBLE_WIDTH);
            return Dialog.create(factory -> factory.empty().base(base)
                    .type(DialogType.confirmation(yes, no)));
        }
        int footerIndex = footerIndex(entries);
        List<ActionButton> bodyActions = new ArrayList<>();
        ActionButton footer;
        if (footerIndex >= 0) {
            footer = resized(entries.get(footerIndex).button, FOOTER_SINGLE_WIDTH);
            for (int i = 0; i < entries.size(); i++) {
                if (i != footerIndex) bodyActions.add(entries.get(i).button);
            }
        } else {
            footer = closeFooterButton(player);
            for (ActionEntry e : entries) bodyActions.add(e.button);
        }
        int columns = pickColumns(bodyActions.size(), Math.min(2, bodyActions.size()));
        ActionButton exitAction = footer;
        DialogType type = DialogType.multiAction(bodyActions, exitAction, columns);
        return Dialog.create(factory -> factory.empty().base(base).type(type));
    }

    /** Footer 主按钮：优先 53 槽（返回/退出/保存并返回），其次 52 槽 */
    private static int footerIndex(List<ActionEntry> entries) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).slot == 53) return i;
        }
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).slot == 52) return i;
        }
        return -1;
    }

    private static ActionButton closeFooterButton(Player player) {
        return button(styleLabel(LanguageManager.get(player, "editor.dialog.close")),
                null, key("exit"), FOOTER_SINGLE_WIDTH);
    }

    private static ActionButton resized(ActionButton source, int width) {
        ActionButton.Builder builder = ActionButton.builder(source.label())
                .width(width)
                .action(source.action());
        if (source.tooltip() != null) builder.tooltip(source.tooltip());
        return builder.build();
    }

    /**
     * MultiAction 正文按钮区的列数，尽量让最后两个按钮落在同一行。
     */
    private static int pickColumns(int total, int tailCount) {
        if (total <= 0) return 1;
        if (total <= 3) return total;
        int tc = Math.max(1, Math.min(tailCount, total));
        for (int columns = Math.max(2, tc); columns <= 3; columns++) {
            int extras = total - tc;
            int rem = extras % columns;
            if (rem == 0 || rem <= columns - tc) return columns;
        }
        return 3;
    }

    /**
     * 列表页：上方为可点击的翻页文字 + 紧凑条目列表，底部为操作按钮（返回/保存等与退出同区）。
     */
    private Dialog buildListDialog(Player player, Inventory inventory, EditorHolder holder) {
        List<DialogBody> bodies = new ArrayList<>();
        List<ActionEntry> entries = new ArrayList<>();
        int backSlot = listBackSlot(inventory);

        ItemStack info = inventory.getItem(4);
        boolean pageInfoItem = info != null && !info.getType().isAir()
                && info.getType() == Material.PAPER;
        addPaginationBody(player, inventory, bodies);

        if (info != null && !info.getType().isAir() && !pageInfoItem) {
            String infoName = itemName(info);
            if (infoName != null && !infoName.isEmpty()) {
                bodies.add(headerBody(info));
            }
        }

        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (slot == 0 || slot == 4 || slot == 8 || slot == backSlot) continue;
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.getType().isAir()) continue;
            boolean listEntry = slot >= LIST_ENTRY_START && slot < LIST_ENTRY_END;
            if (listEntry) {
                sectionHeading(player, holder, slot, bodies);
                bodies.add(listItemBody(player, holder, item, slot));
                continue;
            }
            entries.add(new ActionEntry(slot, actionButton(item, slot, false)));
            ClickType alt = secondaryClick(holder, slot);
            if (alt != null) {
                String altName = itemName(item) + " "
                        + altActionText(player, holder, slot, alt);
                entries.add(new ActionEntry(slot, button(styleLabel(altName), tooltip(item),
                        clickKey(slot, alt), BUTTON_WIDTH)));
            }
        }

        entries.add(new ActionEntry(backSlot, listExitButton(player, inventory, backSlot)));
        Component title = component(holder.title == null ? "" : holder.title);
        DialogBase.Builder baseBuilder = DialogBase.builder(title)
                .canCloseWithEscape(!isConfigPage(holder))
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE);
        if (!bodies.isEmpty()) {
            baseBuilder.body(bodies);
        }
        if ("scriptList".equals(holder.pageId) || "gamerules".equals(holder.pageId)) {
            String q = holder.contextKey == null ? "" : holder.contextKey;
            Component label = component(LanguageManager.get(player,
                    "gamerules".equals(holder.pageId)
                            ? "editor.dialog.search-rules-label"
                            : "editor.dialog.search-label"));
            TextDialogInput.Builder input = DialogInput.text("q", label)
                    .width(300)
                    .labelVisible(true)
                    .initial(q)
                    .maxLength(128);
            baseBuilder.inputs(List.of(input.build()));
        }
        DialogBase base = baseBuilder.build();
        return buildActionDialog(player, base, entries);
    }

    /** 顶部的窄翻页行：可点击文字 [上一页] 第 x / y 页 [下一页]，不占按钮区域 */
    private static void addPaginationBody(Player player, Inventory inventory,
                                          List<DialogBody> bodies) {
        ItemStack prev = inventory.getItem(0);
        ItemStack next = inventory.getItem(8);
        boolean hasPrev = prev != null && !prev.getType().isAir();
        boolean hasNext = next != null && !next.getType().isAir();
        if (!hasPrev && !hasNext) return;
        ItemStack info = inventory.getItem(4);
        boolean pageInfoItem = info != null && !info.getType().isAir()
                && info.getType() == Material.PAPER;
        Component line = Component.empty();
        if (hasPrev) {
            String label = LanguageManager.get(player, "editor.common.page-prev-short");
            line = line.append(link(component("§e[" + label + "]"), 0, ClickType.LEFT));
        }
        if (pageInfoItem) {
            line = line.append(Component.text(hasPrev ? "  " : ""))
                    .append(component(itemName(info)));
        }
        if (hasNext) {
            String label = LanguageManager.get(player, "editor.common.page-next-short");
            line = line.append(Component.text(
                            (hasPrev || pageInfoItem) ? "  " : ""))
                    .append(link(component("§e[" + label + "]"), 8, ClickType.LEFT));
        }
        bodies.add(DialogBody.plainMessage(line, TEXT_BODY_WIDTH));
    }

    /**
     * 正文顶部的翻页行：点击文字触发 {@code <prefix>/-1} / {@code <prefix>/1}，
     * 用于 Dialog 功能页与内联表单的分页，避免正文把底部按钮顶出屏幕。
     */
    private static DialogBody pageLine(Player player, int page, int pages, String prefix) {
        Component line = Component.empty();
        if (page > 0) {
            line = line.append(link(component("§e["
                    + LanguageManager.get(player, "editor.common.page-prev-short")
                    + "]"), prefix + "/-1"));
        } else {
            line = line.append(component("§8["
                    + LanguageManager.get(player, "editor.common.page-prev-short")
                    + "]"));
        }
        line = line.append(Component.text("  "))
                .append(component(LanguageManager.get(player, "editor.common.page-info",
                        "page", page + 1, "total", pages)))
                .append(Component.text("  "));
        if (page + 1 < pages) {
            line = line.append(link(component("§e["
                    + LanguageManager.get(player, "editor.common.page-next-short")
                    + "]"), prefix + "/1"));
        } else {
            line = line.append(component("§8["
                    + LanguageManager.get(player, "editor.common.page-next-short")
                    + "]"));
        }
        return DialogBody.plainMessage(line, TEXT_BODY_WIDTH);
    }

    private static Component link(Component base, String value) {
        return base.clickEvent(ClickEvent.custom(key(value), "{}"));
    }

    /** 列表内分段标题（仅对长列表页如 gamerules/scriptList 等生效时使用） */
    private static void sectionHeading(Player player, EditorHolder holder, int slot,
                                       List<DialogBody> bodies) {
        if (holder == null || holder.pageId == null) return;
        String key = switch (holder.pageId) {
            case "gamerules" -> slot == LIST_ENTRY_START ? "editor.dialog.section.rules" : null;
            case "scriptList" -> slot == LIST_ENTRY_START ? "editor.dialog.section.files" : null;
            case "dungeonList" -> slot == LIST_ENTRY_START ? "editor.dialog.section.basic" : null;
            default -> null;
        };
        if (key == null) return;
        if (!bodies.isEmpty()) bodies.add(spacer());
        bodies.add(headingBody(player, key));
    }

    private static DialogBody headingBody(Player player, String key) {
        return DialogBody.plainMessage(styleLabel(LanguageManager.get(player, key)),
                TEXT_BODY_WIDTH);
    }

    private static DialogBody spacer() {
        return DialogBody.plainMessage(Component.text(" "), TEXT_BODY_WIDTH);
    }

    /** 顶部信息行：只显示图标 + 加粗标题，说明放进悬停提示，避免占用正文高度 */
    private static ItemDialogBody headerBody(ItemStack item) {
        Component desc = withHover(styleLabel(itemName(item), 26), loreHover(item));
        return DialogBody.item(item)
                .showDecorations(true)
                .showTooltip(true)
                .width(16).height(16)
                .description(DialogBody.plainMessage(desc, TEXT_BODY_WIDTH))
                .build();
    }

    /** 功能页分区标题：每个分区前插入加粗标题，区块之间插入空行 */
    private static String sectionHeadingKey(EditorHolder holder, int slot) {
        if (holder == null || holder.pageId == null) return null;
        return switch (holder.pageId) {
            case "main" -> slot == 9 ? "editor.dialog.section.functions" : null;
            case "root" -> slot == 0 ? "editor.dialog.section.basic"
                    : slot == 9 ? "editor.dialog.section.advanced"
                    : slot == 18 ? "editor.dialog.section.actions" : null;
            case "dungeonEditor" -> slot == 9 ? switch (holder.pageIndex) {
                case 0 -> "editor.dialog.section.add";
                case 1 -> "editor.dialog.section.remove";
                case 2 -> "editor.dialog.section.config";
                default -> "editor.dialog.section.other";
            } : null;
            case "configCat" -> slot == 10 ? "editor.dialog.section.categories" : null;
            case "configSection" -> slot == 9 ? "editor.dialog.section.items" : null;
            case "roomConfig" -> slot == 0 ? "editor.dialog.section.basic-config"
                    : slot == 2 ? "editor.dialog.section.use"
                    : slot == 7 ? "editor.dialog.section.count"
                    : slot == 9 ? "editor.dialog.section.files"
                    : slot == 13 ? "editor.dialog.section.deco" : null;
            case "objective" -> slot == 10 ? "editor.dialog.section.settings"
                    : slot == 19 ? "editor.dialog.section.conditions"
                    : slot == 28 ? "editor.dialog.section.actions" : null;
            case "mythic" -> slot == 10 ? "editor.dialog.section.settings"
                    : slot == 19 ? "editor.dialog.section.rules" : null;
            case "packGen" -> slot == 10 ? "editor.dialog.section.info"
                    : slot == 22 ? "editor.dialog.section.generate"
                    : slot == 26 ? "editor.dialog.section.actions" : null;
            case "platform" -> slot == 10 ? "editor.dialog.section.info"
                    : slot == 20 ? "editor.dialog.section.functions"
                    : slot == 30 ? "editor.dialog.section.settings" : null;
            case "platformReview" -> slot == 4 ? "editor.dialog.section.info"
                    : slot == 10 ? "editor.dialog.section.checks" : null;
            case "singleDoor", "singleChest", "spawn", "checkpoint", "decoDetail", "connectDetail"
                    -> slot == 10 ? "editor.dialog.section.properties" : null;
            case "hookOverview" -> slot == 0 ? "editor.dialog.section.hooks" : null;
            default -> null;
        };
    }

    private static ActionButton actionButton(ItemStack item, int slot, boolean listEntry) {
        int width = listEntry ? LIST_BUTTON_WIDTH
                : (item.getType() == Material.ARROW ? SMALL_BUTTON_WIDTH : BUTTON_WIDTH);
        return button(styleLabel(itemName(item)), tooltip(item),
                clickKey(slot, ClickType.LEFT), width);
    }

    private static String primaryButtonLabel(Player player, EditorHolder holder, int slot, ItemStack item) {
        String name = itemName(item);
        if (holder != null && "root".equals(holder.pageId) && slot == 11) {
            return name + " " + LanguageManager.get(player, "editor.dialog.alt-increase");
        }
        return name;
    }


    private static int listBackSlot(Inventory inventory) {
        ItemStack back = inventory.getItem(53);
        if (back != null && !back.getType().isAir()) return 53;
        ItemStack alt = inventory.getItem(52);
        if (alt != null && !alt.getType().isAir()) return 52;
        return 53;
    }

    private ActionButton listExitButton(Player player, Inventory inventory, int backSlot) {
        ItemStack back = inventory.getItem(backSlot);
        if (back != null && !back.getType().isAir()) {
            return button(styleLabel(itemName(back)), tooltip(back),
                    clickKey(backSlot, ClickType.LEFT), SMALL_BUTTON_WIDTH);
        }
        return button(styleLabel(LanguageManager.get(player, "editor.dialog.close")),
                null, key("exit"), SMALL_BUTTON_WIDTH);
    }

    /**
     * 列表条目：仅显示名称（+ 副操作链接），完整 lore 放进名称的悬停事件里，
     * 避免正文过长导致 Dialog 省略号与按钮被顶出屏幕。
     * 描述文本挂 ClickEvent，点击文字即可进入（ItemDisplayWidget 图标本身不响应点击）。
     */
    private static ItemDialogBody listItemBody(Player player, EditorHolder holder,
                                               ItemStack item, int slot) {
        ItemDialogBody.Builder builder = DialogBody.item(item)
                .showDecorations(true)
                .showTooltip(true)
                .width(16)
                .height(16);
        Component lore = loreHover(item);
        Component desc = withHover(link(styleLabel(itemName(item), 22), slot, ClickType.LEFT),
                lore);
        ClickType alt = secondaryClick(holder, slot);
        if (alt != null) {
            String altText = altActionText(player, holder, slot, alt);
            desc = desc.append(Component.text("  "))
                    .append(withHover(
                            link(component("§7[" + altText + "§7]"), slot, alt), lore));
        }
        builder.description(DialogBody.plainMessage(desc, TEXT_BODY_WIDTH));
        return builder.build();
    }

    /** 悬停提示：完整 lore 文本（自动把箱子式的“左键”提示换成 Dialog 表述） */
    private static Component loreHover(ItemStack item) {
        String text = loreText(item, TOOLTIP_MAX_LINES);
        if (text == null || text.isEmpty()) return null;
        return LEGACY.deserialize(text);
    }

    private static Component withHover(Component base, Component hover) {
        return hover == null ? base : base.hoverEvent(HoverEvent.showText(hover));
    }

    private static Component link(Component base, int slot, ClickType type) {
        return base.clickEvent(ClickEvent.custom(clickKey(slot, type), "{}"));
    }

    private static String altActionText(Player player, EditorHolder holder, int slot, ClickType type) {
        if (holder != null && holder.pageId != null) {
            switch (holder.pageId) {
                case "root":
                    if (slot == 11 && type == ClickType.RIGHT) {
                        return LanguageManager.get(player, "editor.dialog.alt-decrease");
                    }
                    break;
                case "gamerules":
                    return LanguageManager.get(player, "editor.dialog.alt-reset");
                case "codeFiles":
                    return LanguageManager.get(player, "editor.dialog.alt-level");
                case "mapEditor", "platformZips", "shopList", "shopItems", "recipeList":
                    return LanguageManager.get(player, "editor.dialog.alt-delete");
                case "platformScripts":
                    return LanguageManager.get(player, "editor.dialog.alt-review");
                case "hookOverview", "hookDetail":
                    if (slot == 45 && type == ClickType.SHIFT_LEFT) {
                        return LanguageManager.get(player, "editor.dialog.alt-confirm");
                    }
                    break;
                default:
                    break;
            }
        }
        return altLabel(player, type);
    }

    private static ClickType secondaryClick(EditorHolder holder, int slot) {
        if (holder == null || holder.pageId == null) return null;
        return switch (holder.pageId) {
            case "root" -> slot == 11 ? ClickType.RIGHT : null;
            case "gamerules", "codeFiles", "mapEditor", "platformZips", "platformScripts",
                    "shopList", "shopItems", "recipeList"
                    -> (slot >= LIST_ENTRY_START && slot < LIST_ENTRY_END) ? ClickType.RIGHT : null;
            case "hookOverview", "hookDetail" -> slot == 45 ? ClickType.SHIFT_LEFT : null;
            default -> null;
        };
    }

    private static String altLabel(Player player, ClickType type) {
        return LanguageManager.get(player,
                type == ClickType.SHIFT_LEFT ? "editor.dialog.alt.shift" : "editor.dialog.alt.right");
    }

    private static Key clickKey(int slot, ClickType type) {
        String code = switch (type) {
            case RIGHT -> "r";
            case SHIFT_LEFT -> "sl";
            default -> "l";
        };
        return Key.key(NAMESPACE, "c/" + slot + "/" + code);
    }

    private static Key key(String value) {
        return Key.key(NAMESPACE, value);
    }

    private static ActionButton button(Component label, Component tooltip, Key actionKey, int width) {
        ActionButton.Builder builder = ActionButton.builder(label)
                .width(width)
                .action(DialogAction.customClick(actionKey, null));
        if (tooltip != null) builder.tooltip(tooltip);
        return builder.build();
    }

    private static Component component(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        return LEGACY.deserialize(raw);
    }

    /**
     * 统一 Dialog 按钮文字样式：全部加粗，并把容易在灰色按钮上显得突兀的绿色等
     * 收敛为白/金/红/青/灰几种高对比颜色（白色 §f、金色 §6、红色 §c、青色 §b、灰色 §7）。
     */
    private static Component styleLabel(String raw) {
        return styleLabel(raw, 0);
    }

    /**
     * @param maxVisible > 0 时限制可见字符数（不把颜色码算进去），超出部分用省略号截断，
     *                   防止长名称在 Dialog 内被客户端直接显示成 "..."
     */
    private static Component styleLabel(String raw, int maxVisible) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        String s = raw.replace('&', '\u00a7');
        StringBuilder out = new StringBuilder(s.length() + 16);
        out.append("§l");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u00a7' && i + 1 < s.length()) {
                char code = Character.toLowerCase(s.charAt(i + 1));
                char mapped = mapButtonColor(code);
                if (mapped != 0) {
                    out.append('\u00a7').append(mapped).append("§l");
                }
                i++; // 丢弃原格式码（重置/斜体/绿色等），保持加粗
                continue;
            }
            out.append(c);
        }
        String styled = out.toString();
        if (maxVisible > 0) styled = clipVisible(styled, maxVisible);
        return LEGACY.deserialize(styled);
    }

    /** 按可见字符数截断带 § 颜色码的字符串，超出补省略号 */
    private static String clipVisible(String styled, int maxVisible) {
        int visible = 0;
        StringBuilder result = new StringBuilder(styled.length());
        for (int i = 0; i < styled.length(); i++) {
            char c = styled.charAt(i);
            if (c == '\u00a7' && i + 1 < styled.length()) {
                result.append(c).append(styled.charAt(i + 1));
                i++;
                continue;
            }
            if (visible >= maxVisible) {
                result.append('…');
                return result.toString();
            }
            result.append(c);
            visible++;
        }
        return result.toString();
    }

    private static char mapButtonColor(char code) {
        return switch (code) {
            case '0', '1', '2', 'a', 'f' -> 'f';   // 黑/深蓝/深绿/绿/白 -> 白
            case '3', '5', 'b', 'd' -> 'b';        // 深青/深紫/青/浅紫 -> 青
            case '4', 'c' -> 'c';                  // 深红/红 -> 红
            case '6', 'e' -> '6';                  // 金/黄 -> 金
            case '7', '8', '9' -> '7';             // 灰系 -> 灰
            default -> 0;                          // 格式码（k-o/r）直接删除
        };
    }

    private static String itemName(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            String name = meta.getDisplayName();
            if (name != null && !name.isEmpty()) return name;
        }
        return item.getType().name();
    }

    private static Component tooltip(ItemStack item) {
        String text = loreText(item, TOOLTIP_MAX_LINES);
        if (text == null || text.isEmpty()) return null;
        return LEGACY.deserialize(text);
    }

    private static String loreText(ItemStack item, int maxLines) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasLore()) return null;
        List<String> lore = meta.getLore();
        if (lore == null || lore.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(maxLines, lore.size());
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append('\n');
            sb.append(dialogHint(lore.get(i) == null ? "" : lore.get(i)));
        }
        if (lore.size() > limit) sb.append("\n§7...");
        return sb.toString();
    }

    /** Dialog 中不显示“左键/Left-click”这类箱子操作提示，统一改为点击文字/按钮的表述 */
    private static String dialogHint(String line) {
        if (line == null || line.isEmpty()) return line;
        return line.replace("左键", "点击")
                .replace("Left-click", "Click")
                .replace("left-click", "click");
    }

    // ==================== 文本输入 Dialog ====================

    @Override
    public void openTextInput(Player player, String title, String label, String initial,
                              boolean multiline, int maxLength,
                              String confirmLabel, String cancelLabel,
                              Consumer<String> apply, Runnable cancel) {
        if (!isActive(player)) {
            cancel.run();
            return;
        }
        scriptInputs.remove(player.getUniqueId());
        formInputs.remove(player.getUniqueId());
        highlightBack.remove(player.getUniqueId());
        String initialText = initial == null ? "" : initial;
        int limit = Math.max(1, Math.min(32_768, Math.max(maxLength, initialText.length())));

        TextDialogInput.Builder inputBuilder = DialogInput.text("v", component(label))
                .width(multiline ? 420 : 300)
                .labelVisible(true)
                .initial(initialText)
                .maxLength(limit);
        if (multiline) {
            inputBuilder.multiline(TextDialogInput.MultilineOptions.create(null, 220));
        }

        ActionButton yes = button(styleLabel(confirmLabel), null, key("in/ok"), FOOTER_DOUBLE_WIDTH);
        ActionButton no = button(styleLabel(cancelLabel), null, key("in/cancel"), FOOTER_DOUBLE_WIDTH);

        DialogBase base = DialogBase.builder(component(title))
                .canCloseWithEscape(false)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .inputs(List.of(inputBuilder.build()))
                .build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.confirmation(yes, no)));

        inputs.put(player.getUniqueId(), new InputSession(apply, cancel));
        try {
            player.showDialog(dialog);
        } catch (Throwable t) {
            inputs.remove(player.getUniqueId());
            plugin.getLogger().warning("[Dialog] 打开输入对话框失败: " + t);
            cancel.run();
        }
    }

    @Override
    public void openScriptEditor(Player player, String title, String label, String initial,
                                 int maxLength,
                                 String saveLabel, String refreshLabel, String cancelLabel,
                                 Function<String, String> highlighter,
                                 Consumer<String> apply, Runnable cancel) {
        if (!isActive(player)) {
            cancel.run();
            return;
        }
        inputs.remove(player.getUniqueId());
        formInputs.remove(player.getUniqueId());
        highlightBack.remove(player.getUniqueId());
        ScriptInputSession session = new ScriptInputSession(title, label, maxLength,
                saveLabel, refreshLabel, cancelLabel, highlighter, apply, cancel);
        scriptInputs.put(player.getUniqueId(), session);
        showScriptDialog(player, session, initial == null ? "" : initial, false);
    }

    /**
     * 刷新颜色：把高亮颜色码直接注入可编辑的多行输入框（文本输入框会渲染 § 颜色码，
     * 且颜色仅对当前行生效，高亮器已按行重新着色）。点击“刷新颜色”时用当前输入内容
     * 去掉颜色码后重新高亮并重开对话框，未保存的输入内容不会丢失。
     */
    private void showScriptDialog(Player player, ScriptInputSession session, String text,
                                  boolean copyReady) {
        try {
            String raw = text == null ? "" : text;
            session.draft = raw;
            String colored = session.highlighter == null ? raw : session.highlighter.apply(raw);
            if (colored == null) colored = raw;
            int limit = Math.max(1, Math.max(session.maxLength, colored.length() + 2048));
            TextDialogInput.Builder inputBuilder = DialogInput.text("v", component(session.label))
                    .width(420)
                    .labelVisible(true)
                    .initial(colored)
                    .maxLength(limit)
                    .multiline(TextDialogInput.MultilineOptions.create(null, 220));

            ActionButton save = button(styleLabel(session.saveLabel), null, key("in/ok"), BUTTON_WIDTH);
            ActionButton copy = button(styleLabel(LanguageManager.get(player,
                    "editor.dialog.script-copy")), null, key("in/copy"), REFRESH_BUTTON_WIDTH);
            ActionButton refresh = button(styleLabel(session.refreshLabel), null, key("in/refresh"),
                    REFRESH_BUTTON_WIDTH);
            ActionButton colors = button(styleLabel(LanguageManager.get(player,
                    "editor.dialog.script-colors")), null, key("in/colors"), REFRESH_BUTTON_WIDTH);
            ActionButton cancel = button(styleLabel(session.cancelLabel), null, key("in/cancel"),
                    SMALL_BUTTON_WIDTH);

            List<DialogBody> bodies = new ArrayList<>();
            if (copyReady) {
                Component copyLink = component(LanguageManager.get(player,
                                "editor.dialog.script-copy-ready"))
                        .clickEvent(ClickEvent.copyToClipboard(raw));
                bodies.add(DialogBody.plainMessage(copyLink, TEXT_BODY_WIDTH));
            }

            DialogBase.Builder baseBuilder = DialogBase.builder(component(session.title))
                    .canCloseWithEscape(false)
                    .pause(false)
                    .afterAction(DialogBase.DialogAfterAction.CLOSE)
                    .inputs(List.of(inputBuilder.build()));
            if (!bodies.isEmpty()) baseBuilder.body(bodies);
            DialogBase base = baseBuilder.build();
            List<ActionEntry> entries = new ArrayList<>();
            entries.add(new ActionEntry(-1, copy));
            entries.add(new ActionEntry(-1, refresh));
            entries.add(new ActionEntry(-1, colors));
            entries.add(new ActionEntry(-1, save));
            entries.add(new ActionEntry(53, cancel));
            player.showDialog(buildActionDialog(player, base, entries));
        } catch (Throwable t) {
            scriptInputs.remove(player.getUniqueId());
            plugin.getLogger().warning("[Dialog] 打开脚本编辑对话框失败: " + t);
            session.cancel.run();
        }
    }

    @Override
    public void openHighlightSettings(Player player, Runnable back) {
        if (!isActive(player)) {
            if (back != null) back.run();
            return;
        }
        try {
            Map<String, String> palette = ScriptBookUtil.loadHighlightPalette();
            List<DialogInput> dialogInputs = new ArrayList<>();
            String colors = "0123456789abcdef";
            for (String key : ScriptBookUtil.HIGHLIGHT_KEYS) {
                String current = palette.getOrDefault(key,
                        ScriptBookUtil.defaultHighlightColor(key));
                List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
                for (int i = 0; i < colors.length(); i++) {
                    String code = String.valueOf(colors.charAt(i));
                    Component disp = LEGACY.deserialize("§" + code + "■ " + code.toUpperCase());
                    entries.add(SingleOptionDialogInput.OptionEntry.create(code, disp,
                            code.equals(current)));
                }
                Component label = styleLabel(LanguageManager.get(player,
                        "editor.dialog.highlight." + key));
                dialogInputs.add(DialogInput.singleOption("c_" + key, label, entries)
                        .width(240).labelVisible(true).build());
            }
            ActionButton save = button(styleLabel(LanguageManager.get(player,
                    "editor.dialog.highlight-save")), null, key("hl/save"), BUTTON_WIDTH);
            ActionButton cancel = button(styleLabel(LanguageManager.get(player,
                    "editor.dialog.highlight-cancel")), null, key("hl/cancel"), SMALL_BUTTON_WIDTH);
            Component hint = component(LanguageManager.get(player,
                    "editor.dialog.highlight-hint"));
            DialogBase base = DialogBase.builder(component(LanguageManager.get(player,
                            "editor.dialog.highlight-title")))
                    .canCloseWithEscape(false)
                    .pause(false)
                    .afterAction(DialogBase.DialogAfterAction.CLOSE)
                    .body(List.of(DialogBody.plainMessage(hint, TEXT_BODY_WIDTH)))
                    .inputs(dialogInputs)
                    .build();
            highlightBack.put(player.getUniqueId(), back == null ? () -> {} : back);
            List<ActionEntry> entries = new ArrayList<>();
            entries.add(new ActionEntry(-1, save));
            entries.add(new ActionEntry(53, cancel));
            player.showDialog(buildActionDialog(player, base, entries));
        } catch (Throwable t) {
            highlightBack.remove(player.getUniqueId());
            plugin.getLogger().warning("[Dialog] 打开高亮颜色设置对话框失败: " + t);
            if (back != null) back.run();
        }
    }

    // ==================== 内联配置表单 ====================

    @Override
    public void openConfigForm(Player player, String title, List<ConfigFormField> fields,
                               String backLabel,
                               Consumer<Map<String, String>> apply, Runnable back) {
        openConfigForm(player, title, fields, backLabel, null, apply, back, null);
    }

    @Override
    public void openConfigForm(Player player, String title, List<ConfigFormField> fields,
                               String backLabel, String cancelLabel,
                               Consumer<Map<String, String>> apply,
                               Runnable back, Runnable cancel) {
        if (!isActive(player)) {
            back.run();
            return;
        }
        inputs.remove(player.getUniqueId());
        scriptInputs.remove(player.getUniqueId());
        highlightBack.remove(player.getUniqueId());
        List<ConfigFormField> safeFields = fields == null ? List.of() : fields;
        FormSession session = new FormSession(title == null ? "" : title,
                backLabel == null ? "" : backLabel,
                cancelLabel == null ? "" : cancelLabel,
                safeFields, apply, back, cancel);
        formInputs.put(player.getUniqueId(), session);
        showConfigForm(player, session);
    }

    /** 渲染配置表单当前页：每页最多 {@link #DIALOG_FORM_PAGE_SIZE} 个输入项 + 顶部翻页 */
    private void showConfigForm(Player player, FormSession session) {
        try {
            int pages = session.pageCount();
            session.page = Math.max(0, Math.min(session.page, pages - 1));
            List<ConfigFormField> visible = session.pageFields();
            List<io.papermc.paper.registry.data.dialog.input.DialogInput> dialogInputs = new ArrayList<>();
            for (ConfigFormField f : visible) {
                Component label = inputLabel(f);
                String collected = session.collected.get(f.path);
                switch (f.kind) {
                    case BOOL -> {
                        boolean initial = f.boolValue;
                        if (collected != null) initial = Boolean.parseBoolean(collected.trim());
                        dialogInputs.add(DialogInput.bool(f.key, label)
                                .initial(initial).onTrue("true").onFalse("false").build());
                    }
                    case INT -> dialogInputs.add(DialogInput.text(f.key, label)
                            .width(150).labelVisible(true)
                            .initial(collected != null ? collected
                                    : (f.current == null ? "" : f.current))
                            .maxLength(32).build());
                    case ENUM -> {
                        List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
                        List<String> opts = f.options == null ? List.of() : f.options;
                        List<String> labels = f.optionLabels == null ? List.of() : f.optionLabels;
                        String current = collected != null ? collected : f.current;
                        for (int j = 0; j < opts.size(); j++) {
                            String opt = opts.get(j);
                            Component disp = component(j < labels.size() ? labels.get(j) : opt);
                            boolean init = current != null && current.equalsIgnoreCase(opt);
                            entries.add(SingleOptionDialogInput.OptionEntry.create(opt, disp, init));
                        }
                        dialogInputs.add(DialogInput.singleOption(f.key, label, entries)
                                .width(240).labelVisible(true).build());
                    }
                    default -> dialogInputs.add(DialogInput.text(f.key, label)
                            .width(280).labelVisible(true)
                            .initial(collected != null ? collected
                                    : (f.current == null ? "" : f.current))
                            .maxLength(512).build());
                }
            }
            List<ActionEntry> entries = new ArrayList<>();
            for (int i = 0; i < session.fields.size(); i++) {
                ConfigFormField f = session.fields.get(i);
                if (f.kind != ConfigFormField.Kind.ACTION) continue;
                Component tip = f.tooltip == null ? null : component(f.tooltip);
                entries.add(new ActionEntry(-1,
                        button(styleLabel(f.label), tip, key("cfg/a/" + i), BUTTON_WIDTH)));
            }
            ActionButton backBtn = button(styleLabel(session.backLabel), null,
                    key("cfg/back"), SMALL_BUTTON_WIDTH);

            List<DialogBody> bodies = new ArrayList<>();
            Component hint = component(LanguageManager.get(player, "editor.dialog.form-hint"));
            if (pages > 1) {
                bodies.add(pageLine(player, session.page, pages, "fp"));
            } else {
                bodies.add(DialogBody.plainMessage(hint, 320));
            }
            DialogBase base = DialogBase.builder(component(session.title))
                    .canCloseWithEscape(false)
                    .pause(false)
                    .afterAction(DialogBase.DialogAfterAction.CLOSE)
                    .body(bodies)
                    .inputs(dialogInputs)
                    .build();
            entries.add(new ActionEntry(53, backBtn));
            if (session.cancel != null) {
                String cancelText = session.cancelLabel.isEmpty()
                        ? LanguageManager.get(player, "editor.dialog.cancel")
                        : session.cancelLabel;
                entries.add(new ActionEntry(52, button(styleLabel(cancelText), null,
                        key("cfg/cancel"), SMALL_BUTTON_WIDTH)));
            }
            player.showDialog(buildActionDialog(player, base, entries));
        } catch (Throwable t) {
            formInputs.remove(player.getUniqueId());
            plugin.getLogger().warning("[Dialog] 打开配置表单失败: " + t);
            if (session.back != null) session.back.run();
        }
    }

    private static Component inputLabel(ConfigFormField f) {
        String raw = f.label == null || f.label.isEmpty() ? f.path : f.label;
        return styleLabel(raw);
    }

    private static Map<String, String> readFormValues(DialogResponseView response,
                                                      List<ConfigFormField> fields) {
        Map<String, String> out = new LinkedHashMap<>();
        for (ConfigFormField f : fields) {
            if (f.kind == ConfigFormField.Kind.ACTION) continue;
            String value;
            if (f.kind == ConfigFormField.Kind.BOOL) {
                Boolean b = response == null ? null : response.getBoolean(f.key);
                String t = response == null ? null : response.getText(f.key);
                if (b == null) {
                    if (t != null) b = "true".equalsIgnoreCase(t.trim());
                    else b = f.boolValue;
                }
                value = Boolean.toString(b);
            } else {
                String t = response == null ? null : response.getText(f.key);
                value = t == null ? (f.current == null ? "" : f.current) : t;
            }
            out.put(f.path, value);
        }
        return out;
    }

    private void handleFormClick(Player player, String value, DialogResponseView response) {
        FormSession session = formInputs.get(player.getUniqueId());
        if (session == null) return;
        mergeFormPage(session, response);
        Map<String, String> values = new LinkedHashMap<>(session.collected);
        if (value.equals("cfg/back")) {
            formInputs.remove(player.getUniqueId());
            runSync(() -> {
                session.apply.accept(values);
                session.back.run();
            });
            return;
        }
        if (value.equals("cfg/cancel")) {
            formInputs.remove(player.getUniqueId());
            runSync(() -> {
                if (session.cancel != null) session.cancel.run();
            });
            return;
        }
        if (value.startsWith("cfg/a/")) {
            int idx;
            try {
                idx = Integer.parseInt(value.substring("cfg/a/".length()));
            } catch (NumberFormatException ex) {
                return;
            }
            if (idx < 0 || idx >= session.fields.size()) return;
            ConfigFormField f = session.fields.get(idx);
            if (f.action == null) return;
            formInputs.remove(player.getUniqueId());
            runSync(() -> {
                session.apply.accept(values);
                f.action.run();
            });
        }
    }

    /** 把当前页输入框的值并入会话草稿，翻页或保存时都不丢修改 */
    private static void mergeFormPage(FormSession session, DialogResponseView response) {
        Map<String, String> values = readFormValues(response, session.pageFields());
        session.collected.putAll(values);
    }

    private void handleFormPage(Player player, String value, DialogResponseView response) {
        FormSession session = formInputs.get(player.getUniqueId());
        if (session == null) return;
        mergeFormPage(session, response);
        int delta;
        try {
            delta = Integer.parseInt(value.substring("fp/".length()));
        } catch (NumberFormatException ex) {
            return;
        }
        int pages = session.pageCount();
        session.page = Math.max(0, Math.min(session.page + delta, pages - 1));
        UUID uid = player.getUniqueId();
        runSync(() -> {
            if (player.isOnline() && formInputs.get(uid) == session) {
                showConfigForm(player, session);
            }
        });
    }

    // ==================== 自定义点击事件 ====================

    @Override
    public void openShop(Player player, ShopDialogView view, ShopDialogCallback callback) {
        if (!isActive(player) || view == null || callback == null) return;
        UUID uid = player.getUniqueId();
        inputs.remove(uid);
        scriptInputs.remove(uid);
        formInputs.remove(uid);
        highlightBack.remove(uid);
        bodyPages.remove(uid);
        virtualInventories.remove(uid);
        shopCallbacks.put(uid, callback);
        try {
            player.showDialog(buildShopDialog(player, view));
        } catch (Throwable t) {
            shopCallbacks.remove(uid);
            plugin.getLogger().warning("[Dialog] 打开商店对话框失败: " + t);
            callback.onClose(player);
        }
    }

    private Dialog buildShopDialog(Player player, ShopDialogView view) {
        List<DialogBody> bodies = new ArrayList<>();
        if (view.header != null && !view.header.isEmpty()) {
            bodies.add(DialogBody.plainMessage(component(view.header), TEXT_BODY_WIDTH));
        }
        if (view.pages > 1) bodies.add(shopPageLine(view));
        for (ShopDialogView.Row row : view.rows) {
            if (row.icon == null || row.icon.getType().isAir()) continue;
            Component full = shopHover(row.details);
            Component desc = link(withHover(styleLabel(row.name, 26), full),
                    "shop/c/" + row.slot + "/l");
            StringBuilder visible = new StringBuilder();
            int lines = 0;
            if (row.details != null) {
                for (String d : row.details) {
                    if (lines >= 4) break;
                    if (d == null || d.isEmpty()) continue;
                    if (visible.length() > 0) visible.append('\n');
                    visible.append(clipColored(d, 54));
                    lines++;
                }
            }
            if (visible.length() > 0) {
                desc = desc.append(Component.text("\n"))
                        .append(withHover(component(visible.toString()), full));
            }
            desc = desc.append(Component.text("  "))
                    .append(link(component("§7[" + LanguageManager.get(player, "shop.dialog.bulk") + "§7]"),
                            "shop/c/" + row.slot + "/r"));
            ItemDialogBody body = DialogBody.item(row.icon)
                    .showDecorations(true)
                    .showTooltip(true)
                    .width(16)
                    .height(16)
                    .description(DialogBody.plainMessage(desc, TEXT_BODY_WIDTH))
                    .build();
            bodies.add(body);
        }
        if (view.hint != null && !view.hint.isEmpty()) {
            bodies.add(DialogBody.plainMessage(component(view.hint), TEXT_BODY_WIDTH));
        }
        DialogBase base = DialogBase.builder(component(view.title))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(bodies)
                .build();
        ActionButton close = button(styleLabel(view.closeLabel == null
                        ? LanguageManager.get(player, "editor.dialog.close") : view.closeLabel),
                null, key("shop/close"),
                view.allowToggle ? FOOTER_DOUBLE_WIDTH : FOOTER_SINGLE_WIDTH);
        if (view.allowToggle && view.toggleLabel != null) {
            ActionButton toggle = button(styleLabel(view.toggleLabel),
                    null, key("shop/toggle"), FOOTER_DOUBLE_WIDTH);
            return Dialog.create(factory -> factory.empty().base(base)
                    .type(DialogType.confirmation(toggle, close)));
        }
        return Dialog.create(factory -> factory.empty().base(base)
                .type(DialogType.notice(close)));
    }

    private static DialogBody shopPageLine(ShopDialogView view) {
        Component line = Component.empty();
        if (view.page > 0) {
            line = line.append(link(component("§e[" + view.pagePrevLabel + "]"), "shop/page/-1"));
        } else {
            line = line.append(component("§8[" + view.pagePrevLabel + "]"));
        }
        line = line.append(Component.text("  "))
                .append(component(view.pageInfo))
                .append(Component.text("  "));
        if (view.page + 1 < view.pages) {
            line = line.append(link(component("§e[" + view.pageNextLabel + "]"), "shop/page/1"));
        } else {
            line = line.append(component("§8[" + view.pageNextLabel + "]"));
        }
        return DialogBody.plainMessage(line, TEXT_BODY_WIDTH);
    }

    private static Component shopHover(List<String> details) {
        if (details == null || details.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (String d : details) {
            if (d == null || d.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(d);
        }
        if (sb.length() == 0) return null;
        return LEGACY.deserialize(sb.toString());
    }

    private static String clipColored(String raw, int maxVisible) {
        if (raw == null) return "";
        int visible = 0;
        int i = 0;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (c == '§' && i + 1 < raw.length()) {
                i += 2;
                continue;
            }
            if (visible >= maxVisible) return raw.substring(0, i) + "...";
            visible++;
            i++;
        }
        return raw;
    }

    private void handleShopClick(Player player, String value) {
        ShopDialogCallback callback = shopCallbacks.get(player.getUniqueId());
        if (callback == null) return;
        if (value.startsWith("shop/c/")) {
            String[] parts = value.split("/");
            if (parts.length < 4) return;
            int slot;
            try {
                slot = Integer.parseInt(parts[2]);
            } catch (NumberFormatException ex) {
                return;
            }
            boolean bulk = "r".equals(parts[3]);
            runSync(() -> callback.onItemClick(player, slot, bulk));
            return;
        }
        if (value.equals("shop/toggle")) {
            runSync(() -> callback.onToggle(player));
            return;
        }
        if (value.startsWith("shop/page/")) {
            int delta;
            try {
                delta = Integer.parseInt(value.substring("shop/page/".length()));
            } catch (NumberFormatException ex) {
                return;
            }
            runSync(() -> callback.onPage(player, delta));
            return;
        }
        if (value.equals("shop/close")) {
            shopCallbacks.remove(player.getUniqueId());
            runSync(() -> callback.onClose(player));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (!(event.getCommonConnection() instanceof PlayerGameConnection connection)) return;
        Player player = connection.getPlayer();
        if (player == null || !player.isOnline()) return;
        Key id = event.getIdentifier();
        if (id == null || !NAMESPACE.equals(id.namespace())) return;
        String value = id.value();

        if (value.startsWith("shop/")) {
            handleShopClick(player, value);
            return;
        }

        if (value.equals("exit")) {
            EditorGuiManager manager = plugin.getEditorGuiManager();
            if (manager != null) runSync(() -> manager.autoSaveCurrent(player));
            return;
        }

        if (value.startsWith("c/")) {
            String[] parts = value.split("/");
            if (parts.length < 3) return;
            int slot;
            try {
                slot = Integer.parseInt(parts[1]);
            } catch (NumberFormatException ex) {
                return;
            }
            ClickType click = switch (parts[2]) {
                case "r" -> ClickType.RIGHT;
                case "sl" -> ClickType.SHIFT_LEFT;
                default -> ClickType.LEFT;
            };
            Inventory inv = virtualInventories.get(player.getUniqueId());
            if (inv != null && inv.getHolder() instanceof EditorHolder h) {
                DialogResponseView response = event.getDialogResponseView();
                EditorGuiManager manager = plugin.getEditorGuiManager();
                if (manager != null) {
                    if ("scriptList".equals(h.pageId) && slot == 45) {
                        String q = response == null ? null : response.getText("q");
                        manager.setScriptSearchQuery(player, q == null ? "" : q);
                    } else if ("gamerules".equals(h.pageId) && slot == 46) {
                        String q = response == null ? null : response.getText("q");
                        manager.setGameruleSearchQuery(player, q == null ? "" : q);
                    }
                }
            }
            runSync(() -> dispatchClick(player, slot, click));
            return;
        }

        if (value.startsWith("fp/")) {
            handleFormPage(player, value, event.getDialogResponseView());
            return;
        }

        if (value.startsWith("bp/")) {
            handleBodyPage(player, value);
            return;
        }

        if (value.startsWith("cfg/")) {
            handleFormClick(player, value, event.getDialogResponseView());
            return;
        }

        if (value.equals("hl/save") || value.equals("hl/cancel")) {
            Runnable back = highlightBack.remove(player.getUniqueId());
            if (value.equals("hl/save")) {
                DialogResponseView response = event.getDialogResponseView();
                Map<String, String> values = new LinkedHashMap<>();
                for (String k : ScriptBookUtil.HIGHLIGHT_KEYS) {
                    String t = response == null ? null : response.getText("c_" + k);
                    if (t != null) values.put(k, t);
                }
                runSync(() -> {
                    ScriptBookUtil.saveHighlightPalette(values);
                    if (back != null) back.run();
                });
            } else if (back != null) {
                runSync(back);
            }
            return;
        }

        if (value.startsWith("in/")) {
            // 脚本编辑对话框（带高亮预览与刷新按钮）
            ScriptInputSession scriptSession = scriptInputs.get(player.getUniqueId());
            if (scriptSession != null) {
                DialogResponseView response = event.getDialogResponseView();
                String text = response == null ? null : response.getText("v");
                String current = text == null ? "" : text;
                String raw = ScriptBookUtil.stripFormatting(current);
                if (value.equals("in/refresh")) {
                    runSync(() -> {
                        if (player.isOnline() && scriptInputs.get(player.getUniqueId()) == scriptSession) {
                            showScriptDialog(player, scriptSession, raw, false);
                        }
                    });
                    return;
                }
                if (value.equals("in/copy")) {
                    runSync(() -> {
                        if (player.isOnline() && scriptInputs.get(player.getUniqueId()) == scriptSession) {
                            showScriptDialog(player, scriptSession, raw, true);
                        }
                    });
                    return;
                }
                if (value.equals("in/colors")) {
                    runSync(() -> {
                        if (player.isOnline() && scriptInputs.get(player.getUniqueId()) == scriptSession) {
                            scriptSession.draft = raw;
                            openHighlightSettings(player, () -> {
                                if (player.isOnline()
                                        && scriptInputs.get(player.getUniqueId()) == scriptSession) {
                                    showScriptDialog(player, scriptSession,
                                            scriptSession.draft, false);
                                }
                            });
                        }
                    });
                    return;
                }
                if (value.equals("in/ok")) {
                    scriptInputs.remove(player.getUniqueId());
                    runSync(() -> scriptSession.apply.accept(raw));
                    return;
                }
                if (value.equals("in/cancel")) {
                    scriptInputs.remove(player.getUniqueId());
                    runSync(scriptSession.cancel);
                    return;
                }
                return;
            }

            if (value.equals("in/ok") || value.equals("in/cancel")) {
                InputSession session = inputs.remove(player.getUniqueId());
                if (session == null) return;
                if (value.equals("in/cancel")) {
                    runSync(session.cancel);
                    return;
                }
                DialogResponseView response = event.getDialogResponseView();
                String text = response == null ? null : response.getText("v");
                String result = text == null ? "" : text;
                runSync(() -> session.apply.accept(result));
            }
        }
    }

    /** 功能页正文翻页：重新展示同一虚拟背包，但只渲染对应页的正文条目 */
    private void handleBodyPage(Player player, String value) {
        UUID uid = player.getUniqueId();
        Inventory inv = virtualInventories.get(uid);
        if (inv == null || !(inv.getHolder() instanceof EditorHolder holder)) return;
        int delta;
        try {
            delta = Integer.parseInt(value.substring("bp/".length()));
        } catch (NumberFormatException ex) {
            return;
        }
        bodyPages.put(uid, Math.max(0, bodyPages.getOrDefault(uid, 0) + delta));
        runSync(() -> {
            if (player.isOnline() && virtualInventories.get(uid) == inv) {
                try {
                    player.showDialog(buildButtonDialog(player, inv, holder));
                } catch (Throwable t) {
                    plugin.getLogger().warning("[Dialog] 功能页翻页失败: " + t);
                }
            }
        });
    }

    private void runSync(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    private void dispatchClick(Player player, int slot, ClickType click) {
        Inventory inventory = virtualInventories.get(player.getUniqueId());
        if (inventory == null || !(inventory.getHolder() instanceof EditorHolder)) return;
        ItemStack item = inventory.getItem(slot);
        if (item == null || item.getType().isAir()) return;
        EditorGuiManager manager = plugin.getEditorGuiManager();
        if (manager == null) return;

        InventoryAction action = switch (click) {
            case RIGHT -> InventoryAction.PICKUP_HALF;
            case SHIFT_LEFT -> InventoryAction.MOVE_TO_OTHER_INVENTORY;
            default -> InventoryAction.PICKUP_ALL;
        };
        InventoryView view = new DialogInventoryView(player, inventory);
        InventoryClickEvent event = new InventoryClickEvent(
                view, InventoryType.SlotType.CONTAINER, slot, click, action);
        manager.onClick(event);
    }

    // ==================== 合成 InventoryView ====================

    private static final class DialogInventoryView implements InventoryView {

        private final Player player;
        private final Inventory top;
        private final Inventory bottom;
        private final int topSize;
        private final int bottomSize;

        private DialogInventoryView(Player player, Inventory top) {
            this.player = player;
            this.top = top;
            this.bottom = player.getInventory();
            this.topSize = top.getSize();
            this.bottomSize = bottom.getSize();
        }

        @Override
        public Inventory getTopInventory() {
            return top;
        }

        @Override
        public Inventory getBottomInventory() {
            return bottom;
        }

        @Override
        public HumanEntity getPlayer() {
            return player;
        }

        @Override
        public InventoryType getType() {
            return InventoryType.CHEST;
        }

        @Override
        public void setItem(int slot, ItemStack item) {
            if (slot < 0) return;
            if (slot < topSize) top.setItem(slot, item);
            else if (slot - topSize < bottomSize) bottom.setItem(slot - topSize, item);
        }

        @Override
        public ItemStack getItem(int slot) {
            if (slot < 0) return null;
            if (slot < topSize) return top.getItem(slot);
            int b = slot - topSize;
            return (b >= 0 && b < bottomSize) ? bottom.getItem(b) : null;
        }

        @Override
        public void setCursor(ItemStack item) {
            player.setItemOnCursor(item);
        }

        @Override
        public ItemStack getCursor() {
            return player.getItemOnCursor();
        }

        @Override
        public Inventory getInventory(int rawSlot) {
            return rawSlot < topSize ? top : bottom;
        }

        @Override
        public int convertSlot(int rawSlot) {
            return rawSlot;
        }

        @Override
        public InventoryType.SlotType getSlotType(int slot) {
            return slot < topSize ? InventoryType.SlotType.CONTAINER : InventoryType.SlotType.QUICKBAR;
        }

        @Override
        public void open() {
            player.openInventory(top);
        }

        @Override
        public void close() {
            player.closeInventory();
        }

        @Override
        public int countSlots() {
            return topSize + bottomSize;
        }

        @Override
        public boolean setProperty(Property prop, int value) {
            return false;
        }

        @Override
        public String getTitle() {
            if (top.getHolder() instanceof EditorHolder holder && holder.title != null) {
                return holder.title;
            }
            return "";
        }

        @Override
        public String getOriginalTitle() {
            return getTitle();
        }

        @Override
        public void setTitle(String title) {
        }

        @Override
        public Component title() {
            return component(getTitle());
        }

        @Override
        public MenuType getMenuType() {
            return null;
        }
    }
}
