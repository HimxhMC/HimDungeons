package com.him.dungeons.shop;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.gui.dialog.EditorDialogBridge;
import com.him.dungeons.gui.dialog.ShopDialogCallback;
import com.him.dungeons.gui.dialog.ShopDialogView;
import com.him.dungeons.gui.editor.EditorGuiManager;
import com.him.dungeons.util.ConfigUtil;
import com.him.dungeons.util.LanguageManager;
import com.him.dungeons.util.MessageUtil;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ShopService implements Listener {

    private static final int DIALOG_PAGE_SIZE = 8;
    private static final int CHEST_PAGE_SIZE = 36;

    private final HimDungeons plugin;
    private final Map<UUID, ShopSession> sessions = new ConcurrentHashMap<>();

    public ShopService(HimDungeons plugin) {
        this.plugin = plugin;
    }

    public static final class ShopHolder implements InventoryHolder {
        public final String dungeon;
        public final String shopId;
        public final int page;
        public final boolean sellMode;

        public ShopHolder(String dungeon, String shopId, int page, boolean sellMode) {
            this.dungeon = dungeon;
            this.shopId = shopId;
            this.page = page;
            this.sellMode = sellMode;
        }

        @Override
        public Inventory getInventory() {
            return null;
        }
    }

    private static final class ShopChooserHolder implements InventoryHolder {
        final String dungeon;
        final List<String> ids;

        ShopChooserHolder(String dungeon, List<String> ids) {
            this.dungeon = dungeon;
            this.ids = ids;
        }

        @Override
        public Inventory getInventory() {
            return null;
        }
    }

    private static final class ShopSession {
        final String dungeon;
        final String shopId;
        int page;
        boolean sellMode;

        ShopSession(String dungeon, String shopId) {
            this.dungeon = dungeon;
            this.shopId = shopId;
        }
    }

    // ==================== open / render ====================

    public void openShop(Player player, String dungeon, String shopId) {
        if (player == null || dungeon == null) return;
        FileConfiguration cfg = ConfigUtil.getDungeonConfig(dungeon);
        if (cfg == null) {
            MessageUtil.sendError(player, "shop.msg.not-found", "shop", String.valueOf(shopId));
            return;
        }
        if (shopId == null || shopId.isEmpty()) {
            List<String> ids = ShopConfig.shopIds(cfg);
            if (ids.isEmpty()) {
                MessageUtil.sendError(player, "shop.msg.no-shops", "dungeon", dungeon);
                return;
            }
            if (ids.size() > 1) {
                openChooser(player, dungeon, ids);
                return;
            }
            shopId = ids.get(0);
        }
        ShopConfig sc = ShopConfig.load(cfg, shopId);
        if (sc == null) {
            MessageUtil.sendError(player, "shop.msg.not-found", "shop", shopId);
            return;
        }
        ShopSession s = new ShopSession(dungeon, shopId);
        sessions.put(player.getUniqueId(), s);
        render(player, s);
    }

    private void openChooser(Player player, String dungeon, List<String> ids) {
        FileConfiguration cfg = ConfigUtil.getDungeonConfig(dungeon);
        if (dialogActive(player)) {
            EditorGuiManager mgr = plugin.getEditorGuiManager();
            EditorDialogBridge bridge = mgr == null ? null : mgr.getDialogBridge();
            if (bridge == null) return;
            ShopDialogView view = new ShopDialogView(
                    tr(LanguageManager.get(player, "shop.chooser.title")),
                    tr(LanguageManager.get(player, "shop.chooser.header")),
                    tr(LanguageManager.get(player, "shop.chooser.hint")));
            view.closeLabel = tr(LanguageManager.get(player, "shop.dialog.close"));
            int shown = Math.min(ids.size(), DIALOG_PAGE_SIZE);
            for (int i = 0; i < shown; i++) {
                String id = ids.get(i);
                ShopConfig sc = ShopConfig.load(cfg, id);
                String name = sc == null ? id : tr(sc.title);
                List<String> details = new ArrayList<>();
                details.add(tr(LanguageManager.get(player, "shop.chooser.detail-id", "id", id)));
                if (sc != null) {
                    details.add(tr(LanguageManager.get(player, "shop.chooser.detail-count",
                            "count", sc.entries.size())));
                }
                ItemStack icon = new ItemStack(Material.EMERALD);
                ItemMeta meta = icon.getItemMeta();
                if (meta != null) {
                    meta.setDisplayName(name);
                    icon.setItemMeta(meta);
                }
                view.rows.add(new ShopDialogView.Row(9 + i, icon, stripColors(name), details));
            }
            sessions.remove(player.getUniqueId());
            bridge.openShop(player, view, new ShopDialogCallback() {
                @Override
                public void onItemClick(Player p, int slot, boolean bulk) {
                    int idx = slot - 9;
                    if (idx >= 0 && idx < ids.size()) openShop(p, dungeon, ids.get(idx));
                }

                @Override
                public void onToggle(Player p) {
                }

                @Override
                public void onPage(Player p, int delta) {
                }

                @Override
                public void onClose(Player p) {
                }
            });
            return;
        }
        Inventory inv = Bukkit.createInventory(new ShopChooserHolder(dungeon, ids), 54,
                tr(LanguageManager.get(player, "shop.chooser.title")));
        for (int i = 0; i < ids.size() && i < 45; i++) {
            String id = ids.get(i);
            ShopConfig sc = ShopConfig.load(cfg, id);
            List<String> lore = new ArrayList<>();
            lore.add(tr(LanguageManager.get(player, "shop.chooser.detail-id", "id", id)));
            if (sc != null) {
                lore.add(tr(LanguageManager.get(player, "shop.chooser.detail-count",
                        "count", sc.entries.size())));
            }
            ItemStack icon = new ItemStack(Material.EMERALD);
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(sc == null ? id : tr(sc.title));
                meta.setLore(lore);
                icon.setItemMeta(meta);
            }
            inv.setItem(i, icon);
        }
        inv.setItem(53, simpleItem(Material.BARRIER,
                tr(LanguageManager.get(player, "shop.dialog.close")), null));
        player.openInventory(inv);
    }

    private void render(Player player, ShopSession s) {
        FileConfiguration cfg = ConfigUtil.getDungeonConfig(s.dungeon);
        ShopConfig sc = ShopConfig.load(cfg, s.shopId);
        if (sc == null) {
            sessions.remove(player.getUniqueId(), s);
            MessageUtil.sendError(player, "shop.msg.not-found", "shop", s.shopId);
            return;
        }
        boolean dialog = dialogActive(player);
        int ps = dialog ? DIALOG_PAGE_SIZE : CHEST_PAGE_SIZE;
        int pages = Math.max(1, (sc.entries.size() + ps - 1) / ps);
        s.page = Math.max(0, Math.min(s.page, pages - 1));
        if (!sc.allowSell) s.sellMode = false;
        if (dialog) renderDialog(player, s, sc, ps, pages);
        else renderChest(player, s, sc, ps, pages);
    }

    private void renderDialog(Player player, ShopSession s, ShopConfig sc, int ps, int pages) {
        EditorGuiManager mgr = plugin.getEditorGuiManager();
        EditorDialogBridge bridge = mgr == null ? null : mgr.getDialogBridge();
        if (bridge == null || !bridge.isActive(player)) {
            renderChest(player, s, sc, ps, pages);
            return;
        }
        String modeLabel = tr(LanguageManager.get(player, s.sellMode
                ? "shop.dialog.mode-sell" : "shop.dialog.mode-buy"));
        String curLabel = currencyLabel(player, sc.currency);
        ShopDialogView view = new ShopDialogView(
                tr(sc.title),
                tr(LanguageManager.get(player, "shop.dialog.header",
                        "currency", curLabel, "mode", modeLabel)),
                tr(LanguageManager.get(player, "shop.dialog.hint", "bulk", sc.bulkCount)));
        view.page = s.page;
        view.pages = pages;
        view.allowToggle = sc.allowSell;
        view.toggleLabel = tr(LanguageManager.get(player, s.sellMode
                ? "shop.dialog.switch-buy" : "shop.dialog.switch-sell"));
        view.closeLabel = tr(LanguageManager.get(player, "shop.dialog.close"));
        view.pagePrevLabel = LanguageManager.get(player, "editor.common.page-prev-short");
        view.pageNextLabel = LanguageManager.get(player, "editor.common.page-next-short");
        view.pageInfo = LanguageManager.get(player, "editor.common.page-info",
                "page", s.page + 1, "total", pages);

        int start = s.page * ps;
        for (int i = 0; i < ps && start + i < sc.entries.size(); i++) {
            ShopEntry entry = sc.entries.get(start + i);
            ItemStack icon = entry.icon();
            if (icon == null) icon = new ItemStack(Material.BARRIER);
            icon = icon.clone();
            icon.setAmount(1);
            List<String> details = buildDetails(player, sc, entry, s.sellMode);
            view.rows.add(new ShopDialogView.Row(9 + i, icon,
                    tr(entry.displayName()), details));
        }
        bridge.openShop(player, view, new ShopDialogCallback() {
            @Override
            public void onItemClick(Player p, int slot, boolean bulk) {
                if (!p.isOnline()) return;
                int idx = s.page * DIALOG_PAGE_SIZE + (slot - 9);
                handleEntryIndex(p, s, idx, bulk, s.sellMode);
            }

            @Override
            public void onToggle(Player p) {
                if (!p.isOnline()) return;
                s.sellMode = !s.sellMode;
                render(p, s);
            }

            @Override
            public void onPage(Player p, int delta) {
                if (!p.isOnline()) return;
                s.page = Math.max(0, s.page + delta);
                render(p, s);
            }

            @Override
            public void onClose(Player p) {
                sessions.remove(p.getUniqueId(), s);
            }
        });
    }

    private void renderChest(Player player, ShopSession s, ShopConfig sc, int ps, int pages) {
        Inventory inv = Bukkit.createInventory(new ShopHolder(s.dungeon, s.shopId, s.page, s.sellMode),
                54, tr(sc.title));
        int start = s.page * ps;
        for (int i = 0; i < ps && start + i < sc.entries.size(); i++) {
            ShopEntry entry = sc.entries.get(start + i);
            ItemStack icon = entry.icon();
            if (icon == null) icon = new ItemStack(Material.BARRIER);
            icon = icon.clone();
            icon.setAmount(1);
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(tr(entry.displayName()));
                meta.setLore(buildDetails(player, sc, entry, s.sellMode));
                icon.setItemMeta(meta);
            }
            inv.setItem(9 + i, icon);
        }
        inv.setItem(0, simpleItem(Material.ARROW,
                tr(LanguageManager.get(player, "editor.common.page-prev")), null));
        inv.setItem(8, simpleItem(Material.ARROW,
                tr(LanguageManager.get(player, "editor.common.page-next")), null));
        inv.setItem(4, simpleItem(Material.PAPER,
                tr(LanguageManager.get(player, "shop.dialog.page-info",
                        "page", s.page + 1, "total", pages, "bulk", sc.bulkCount)),
                List.of(tr(LanguageManager.get(player, "shop.dialog.hint", "bulk", sc.bulkCount)))));
        if (sc.allowSell) {
            inv.setItem(45, simpleItem(s.sellMode ? Material.RED_DYE : Material.LIME_DYE,
                    tr(LanguageManager.get(player, s.sellMode
                            ? "shop.dialog.switch-buy" : "shop.dialog.switch-sell")), null));
        }
        inv.setItem(53, simpleItem(Material.BARRIER,
                tr(LanguageManager.get(player, "shop.dialog.close")), null));
        player.openInventory(inv);
    }

    // ==================== click handling ====================

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Inventory top = e.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (holder instanceof ShopChooserHolder ch) {
            e.setCancelled(true);
            int raw = e.getRawSlot();
            if (raw < 0 || raw >= top.getSize()) return;
            if (raw == 53) {
                p.closeInventory();
                return;
            }
            if (raw < ch.ids.size()) {
                openShop(p, ch.dungeon, ch.ids.get(raw));
            }
            return;
        }
        if (!(holder instanceof ShopHolder sh)) return;
        e.setCancelled(true);
        int raw = e.getRawSlot();
        if (raw < 0 || raw >= top.getSize()) return;
        ShopSession s = sessions.get(p.getUniqueId());
        if (s == null || !sh.dungeon.equals(s.dungeon) || !sh.shopId.equals(s.shopId)) {
            s = new ShopSession(sh.dungeon, sh.shopId);
            sessions.put(p.getUniqueId(), s);
        }
        s.page = sh.page;
        s.sellMode = sh.sellMode;
        if (raw == 0) {
            s.page = Math.max(0, s.page - 1);
            render(p, s);
            return;
        }
        if (raw == 8) {
            s.page = s.page + 1;
            render(p, s);
            return;
        }
        if (raw == 45) {
            s.sellMode = !s.sellMode;
            render(p, s);
            return;
        }
        if (raw == 53) {
            p.closeInventory();
            sessions.remove(p.getUniqueId(), s);
            return;
        }
        if (raw >= 9 && raw < 45) {
            int idx = s.page * CHEST_PAGE_SIZE + (raw - 9);
            boolean bulk = e.isRightClick() || e.isShiftClick();
            handleEntryIndex(p, s, idx, bulk, s.sellMode);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }

    private void handleEntryIndex(Player p, ShopSession s, int idx, boolean bulk, boolean sellMode) {
        FileConfiguration cfg = ConfigUtil.getDungeonConfig(s.dungeon);
        ShopConfig sc = ShopConfig.load(cfg, s.shopId);
        if (sc == null) {
            MessageUtil.sendError(p, "shop.msg.not-found", "shop", s.shopId);
            return;
        }
        if (idx < 0 || idx >= sc.entries.size()) return;
        transact(p, sc, sc.entries.get(idx), bulk, sellMode);
        if (p.isOnline()) render(p, s);
    }

    // ==================== transactions ====================

    private void transact(Player p, ShopConfig sc, ShopEntry entry, boolean bulk, boolean sellMode) {
        boolean itemCurrency = "item".equals(scNormalize(sc.currency));
        if (!sellMode) {
            if (!entry.canBuy(sc.currency)) {
                MessageUtil.sendError(p, "shop.msg.buy-disabled");
                return;
            }
            int mult = bulk ? Math.max(1, sc.bulkCount) : 1;
            long totalItems = 0;
            for (ItemStack r : entry.rewards) totalItems += (long) r.getAmount() * mult;
            if (itemCurrency) {
                if (availableBundles(p, entry.costs) < mult) {
                    MessageUtil.sendError(p, "shop.msg.not-enough-cost");
                    return;
                }
                if (!takeRewards(p, entry.costs, mult)) {
                    MessageUtil.sendError(p, "shop.msg.not-enough-cost");
                    return;
                }
                giveRewards(p, entry.rewards, mult);
                int expBonus = (int) Math.round(entry.expBuy * mult);
                if (expBonus > 0) p.giveExp(expBonus);
                MessageUtil.sendMessage(p, "shop.msg.bought-items",
                        "item", tr(entry.displayName()),
                        "count", totalItems,
                        "cost", describeItems(entry.costs, mult));
                if (expBonus > 0) {
                    MessageUtil.sendMessage(p, "shop.msg.exp-gain", "exp", expBonus);
                }
                return;
            }
            double base = entry.buy * mult;
            double rate = 0.0;
            if (sc.bulkDiscount && totalItems >= sc.bulkThreshold) {
                rate = Math.min(sc.bulkMax,
                        sc.bulkStep * (totalItems - sc.bulkThreshold + 1));
            }
            rate = Math.max(0.0, Math.min(1.0, rate));
            double cost = round2(base * (1.0 - rate));
            String err = currencyError(p, sc.currency, cost);
            if (err != null) {
                MessageUtil.sendError(p, err);
                return;
            }
            if (!takeCurrency(p, sc.currency, cost)) {
                MessageUtil.sendError(p, "shop.msg.buy-failed");
                return;
            }
            giveRewards(p, entry.rewards, mult);
            int expBonus = (int) Math.round(entry.expBuy * mult + cost * sc.expRate);
            if (expBonus > 0) p.giveExp(expBonus);
            MessageUtil.sendMessage(p, "shop.msg.bought",
                    "item", tr(entry.displayName()),
                    "count", totalItems,
                    "cost", fmt(cost),
                    "currency", currencyLabel(p, sc.currency));
            if (rate > 0) {
                MessageUtil.sendMessage(p, "shop.msg.bought-discount",
                        "percent", fmt(round2(rate * 100.0)));
            }
            if (expBonus > 0) {
                MessageUtil.sendMessage(p, "shop.msg.exp-gain", "exp", expBonus);
            }
            return;
        }

        if (!sc.allowSell || !entry.canSell(sc.currency)) {
            MessageUtil.sendError(p, "shop.msg.sell-disabled");
            return;
        }
        int available = availableBundles(p, entry.rewards);
        int bundles = bulk ? available : (available >= 1 ? 1 : 0);
        if (bundles <= 0) {
            MessageUtil.sendError(p, "shop.msg.not-enough-items");
            return;
        }
        if (!takeRewards(p, entry.rewards, bundles)) {
            MessageUtil.sendError(p, "shop.msg.not-enough-items");
            return;
        }
        long totalItems = 0;
        for (ItemStack r : entry.rewards) totalItems += (long) r.getAmount() * bundles;
        if (itemCurrency) {
            giveRewards(p, entry.costs, bundles);
            int expBonus = (int) Math.round(entry.expSell * bundles);
            if (expBonus > 0) p.giveExp(expBonus);
            MessageUtil.sendMessage(p, "shop.msg.sold-items",
                    "item", tr(entry.displayName()),
                    "count", totalItems,
                    "gain", describeItems(entry.costs, bundles));
            if (expBonus > 0) {
                MessageUtil.sendMessage(p, "shop.msg.exp-gain", "exp", expBonus);
            }
            return;
        }
        double payment = round2(entry.sell * bundles);
        int expBonus = (int) Math.round(entry.expSell * bundles + payment * sc.expRate);
        giveCurrency(p, sc.currency, payment);
        if (expBonus > 0) p.giveExp(expBonus);
        MessageUtil.sendMessage(p, "shop.msg.sold",
                "item", tr(entry.displayName()),
                "count", totalItems,
                "gain", fmt(payment),
                "currency", currencyLabel(p, sc.currency));
        if (expBonus > 0) {
            MessageUtil.sendMessage(p, "shop.msg.exp-gain", "exp", expBonus);
        }
    }

    private static String describeItems(List<ItemStack> items, int mult) {
        StringBuilder sb = new StringBuilder();
        if (items == null) return sb.toString();
        for (ItemStack it : items) {
            if (it == null || it.getType().isAir()) continue;
            if (sb.length() > 0) sb.append("&7, ");
            sb.append("&f").append(it.getAmount() * Math.max(1, mult)).append("x ")
                    .append(tr(ShopEntry.itemName(it)));
        }
        return sb.toString();
    }

    private List<String> buildDetails(Player p, ShopConfig sc, ShopEntry entry, boolean sellMode) {
        List<String> lines = new ArrayList<>();
        lines.add(tr(LanguageManager.get(p, "shop.dialog.rewards")));
        for (ItemStack reward : entry.rewards) {
            lines.add(tr(LanguageManager.get(p, "shop.dialog.reward-line",
                    "amount", reward.getAmount(),
                    "item", tr(ShopEntry.itemName(reward)))));
        }
        String cur = currencyLabel(p, sc.currency);
        if ("item".equals(scNormalize(sc.currency))) {
            if (entry.canBuy(sc.currency)) {
                lines.add(tr(LanguageManager.get(p, "shop.dialog.cost")));
                for (ItemStack cost : entry.costs) {
                    if (cost == null || cost.getType().isAir()) continue;
                    lines.add(tr(LanguageManager.get(p, "shop.dialog.cost-line",
                            "amount", cost.getAmount(),
                            "item", tr(ShopEntry.itemName(cost)))));
                }
            } else {
                lines.add(tr(LanguageManager.get(p, "shop.dialog.buy-disabled")));
            }
            if (sc.allowSell) {
                if (entry.canSell(sc.currency)) {
                    lines.add(tr(LanguageManager.get(p, "shop.dialog.sell-give")));
                    for (ItemStack cost : entry.costs) {
                        if (cost == null || cost.getType().isAir()) continue;
                        lines.add(tr(LanguageManager.get(p, "shop.dialog.cost-line",
                                "amount", cost.getAmount(),
                                "item", tr(ShopEntry.itemName(cost)))));
                    }
                } else {
                    lines.add(tr(LanguageManager.get(p, "shop.dialog.sell-disabled")));
                }
            } else {
                lines.add(tr(LanguageManager.get(p, "shop.dialog.sell-disabled")));
            }
        } else {
            if (entry.buy >= 0) {
                lines.add(tr(LanguageManager.get(p, "shop.dialog.buy-price",
                        "price", fmt(entry.buy), "currency", cur)));
            } else {
                lines.add(tr(LanguageManager.get(p, "shop.dialog.buy-disabled")));
            }
            if (sc.allowSell) {
                if (entry.sell >= 0) {
                    lines.add(tr(LanguageManager.get(p, "shop.dialog.sell-price",
                            "price", fmt(entry.sell), "currency", cur)));
                } else {
                    lines.add(tr(LanguageManager.get(p, "shop.dialog.sell-disabled")));
                }
            } else {
                lines.add(tr(LanguageManager.get(p, "shop.dialog.sell-disabled")));
            }
        }
        if (entry.expBuy > 0) {
            lines.add(tr(LanguageManager.get(p, "shop.dialog.exp-buy",
                    "exp", fmt(entry.expBuy))));
        }
        if (entry.expSell > 0) {
            lines.add(tr(LanguageManager.get(p, "shop.dialog.exp-sell",
                    "exp", fmt(entry.expSell))));
        }
        if (sc.bulkDiscount && entry.buy >= 0
                && !"item".equals(scNormalize(sc.currency))) {
            lines.add(tr(LanguageManager.get(p, "shop.dialog.bulk-info",
                    "threshold", sc.bulkThreshold,
                    "step", fmt(round2(sc.bulkStep * 100.0)),
                    "max", fmt(round2(sc.bulkMax * 100.0)))));
        }
        lines.add(tr(LanguageManager.get(p, sellMode
                ? "shop.dialog.click-sell" : "shop.dialog.click-buy",
                "bulk", sc.bulkCount)));
        return lines;
    }

    private int availableBundles(Player p, List<ItemStack> rewards) {
        if (rewards.isEmpty()) return 0;
        int min = Integer.MAX_VALUE;
        for (ItemStack reward : rewards) {
            if (reward == null || reward.getType().isAir()) continue;
            int need = Math.max(1, reward.getAmount());
            long available = 0;
            for (int slot = 0; slot < 36; slot++) {
                ItemStack it = p.getInventory().getItem(slot);
                if (it == null || it.getType().isAir()) continue;
                if (it.isSimilar(reward)) available += it.getAmount();
            }
            int b = (int) Math.min(Integer.MAX_VALUE, available / need);
            min = Math.min(min, b);
        }
        return min == Integer.MAX_VALUE ? 0 : min;
    }

    private boolean takeRewards(Player p, List<ItemStack> rewards, int bundles) {
        Map<Integer, Integer> remaining = new HashMap<>();
        for (ItemStack reward : rewards) {
            if (reward == null || reward.getType().isAir()) continue;
            int need = reward.getAmount() * bundles;
            for (int slot = 0; slot < 36 && need > 0; slot++) {
                ItemStack it = p.getInventory().getItem(slot);
                if (it == null || it.getType().isAir() || !it.isSimilar(reward)) continue;
                int have = remaining.containsKey(slot) ? remaining.get(slot) : it.getAmount();
                if (have <= 0) continue;
                int take = Math.min(need, have);
                remaining.put(slot, have - take);
                need -= take;
            }
            if (need > 0) return false;
        }
        for (Map.Entry<Integer, Integer> e : remaining.entrySet()) {
            ItemStack it = p.getInventory().getItem(e.getKey());
            if (it == null) continue;
            if (e.getValue() <= 0) p.getInventory().setItem(e.getKey(), null);
            else it.setAmount(e.getValue());
        }
        p.updateInventory();
        return true;
    }

    private void giveRewards(Player p, List<ItemStack> rewards, int bundles) {
        for (ItemStack reward : rewards) {
            if (reward == null || reward.getType().isAir()) continue;
            int remaining = reward.getAmount() * bundles;
            int max = Math.max(1, reward.getType().getMaxStackSize());
            while (remaining > 0) {
                int amt = Math.min(max, remaining);
                ItemStack give = reward.clone();
                give.setAmount(amt);
                Map<Integer, ItemStack> leftover = p.getInventory().addItem(give);
                for (ItemStack l : leftover.values()) {
                    p.getWorld().dropItemNaturally(p.getLocation(), l);
                }
                remaining -= amt;
            }
        }
    }

    // ==================== currency ====================

    private String currencyError(Player p, String currency, double amount) {
        if (amount <= 0) return null;
        switch (scNormalize(currency)) {
            case "points": {
                Object api = pointsApi();
                if (api == null) return "shop.msg.no-points-plugin";
                int bal = pointsLook(api, p);
                return bal >= (int) Math.ceil(amount) ? null : "shop.msg.no-points";
            }
            case "exp":
                return p.getTotalExperience() >= (int) Math.ceil(amount)
                        ? null : "shop.msg.no-exp";
            default: {
                net.milkbowl.vault.economy.Economy eco = vaultEconomy();
                if (eco == null) return "shop.msg.no-economy";
                try {
                    return eco.has(p, amount) ? null : "shop.msg.no-money";
                } catch (Exception ex) {
                    return "shop.msg.no-economy";
                }
            }
        }
    }

    private boolean takeCurrency(Player p, String currency, double amount) {
        int units = (int) Math.ceil(amount);
        if (units <= 0) return true;
        switch (scNormalize(currency)) {
            case "points": {
                Object api = pointsApi();
                return api != null && pointsTake(api, p, units);
            }
            case "exp": {
                int cur = p.getTotalExperience();
                if (cur < units) return false;
                setTotalExp(p, cur - units);
                return true;
            }
            default: {
                net.milkbowl.vault.economy.Economy eco = vaultEconomy();
                if (eco == null) return false;
                try {
                    return eco.withdrawPlayer(p, amount).transactionSuccess();
                } catch (Exception ex) {
                    return false;
                }
            }
        }
    }

    private void giveCurrency(Player p, String currency, double amount) {
        int units = (int) Math.floor(amount);
        switch (scNormalize(currency)) {
            case "points": {
                Object api = pointsApi();
                if (api != null && units > 0) pointsGive(api, p, units);
                break;
            }
            case "exp":
                if (units > 0) p.giveExp(units);
                break;
            default: {
                net.milkbowl.vault.economy.Economy eco = vaultEconomy();
                if (eco == null) break;
                try {
                    eco.depositPlayer(p, amount);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static void setTotalExp(Player p, int total) {
        int safe = Math.max(0, total);
        p.setTotalExperience(0);
        p.setLevel(0);
        p.setExp(0f);
        if (safe > 0) p.giveExp(safe);
    }

    private net.milkbowl.vault.economy.Economy vaultEconomy() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) return null;
        try {
            var reg = Bukkit.getServicesManager()
                    .getRegistration(net.milkbowl.vault.economy.Economy.class);
            return reg == null ? null : reg.getProvider();
        } catch (Throwable t) {
            return null;
        }
    }

    private Object pointsApi() {
        if (Bukkit.getPluginManager().getPlugin("PlayerPoints") == null) return null;
        try {
            Object plugin = Bukkit.getPluginManager().getPlugin("PlayerPoints");
            return plugin.getClass().getMethod("getAPI").invoke(plugin);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int pointsLook(Object api, Player p) {
        try {
            return (int) api.getClass().getMethod("look", String.class)
                    .invoke(api, p.getName());
        } catch (NoSuchMethodException e) {
            try {
                return (int) api.getClass().getMethod("look", UUID.class)
                        .invoke(api, p.getUniqueId());
            } catch (Exception ex) {
                return 0;
            }
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean pointsTake(Object api, Player p, int amount) {
        if (amount <= 0) return true;
        try {
            Object r = api.getClass().getMethod("take", String.class, int.class)
                    .invoke(api, p.getName(), amount);
            return !(r instanceof Boolean) || (Boolean) r;
        } catch (NoSuchMethodException e) {
            try {
                Object r = api.getClass().getMethod("take", UUID.class, int.class)
                        .invoke(api, p.getUniqueId(), amount);
                return !(r instanceof Boolean) || (Boolean) r;
            } catch (Exception ex) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean pointsGive(Object api, Player p, int amount) {
        try {
            Object r = api.getClass().getMethod("give", String.class, int.class)
                    .invoke(api, p.getName(), amount);
            return !(r instanceof Boolean) || (Boolean) r;
        } catch (NoSuchMethodException e) {
            try {
                Object r = api.getClass().getMethod("give", UUID.class, int.class)
                        .invoke(api, p.getUniqueId(), amount);
                return !(r instanceof Boolean) || (Boolean) r;
            } catch (Exception ex) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== helpers ====================

    private boolean dialogActive(Player p) {
        EditorGuiManager mgr = plugin.getEditorGuiManager();
        EditorDialogBridge bridge = mgr == null ? null : mgr.getDialogBridge();
        return bridge != null && bridge.isActive(p);
    }

    private static String scNormalize(String currency) {
        return ShopConfig.normalizeCurrency(currency);
    }

    private static String currencyLabel(Player p, String currency) {
        return tr(LanguageManager.get(p, "shop.currency." + scNormalize(currency)));
    }

    private static String tr(String raw) {
        return raw == null ? "" : ChatColor.translateAlternateColorCodes('&', raw);
    }

    private static String stripColors(String raw) {
        if (raw == null) return "";
        return ChatColor.stripColor(raw);
    }

    private static String fmt(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) {
            return Long.toString((long) Math.rint(v));
        }
        return String.format(Locale.US, "%.2f", v);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static ItemStack simpleItem(Material mat, String name, List<String> lore) {
        ItemStack it = new ItemStack(mat);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            if (name != null) meta.setDisplayName(name);
            if (lore != null && !lore.isEmpty()) meta.setLore(lore);
            it.setItemMeta(meta);
        }
        return it;
    }
}
