package com.him.dungeons.shop;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ShopConfig {

    public static final String ROOT = "dungeonInstance.shops";
    public static final String[] CURRENCIES = {"vault", "points", "exp", "item"};

    public String shopId;
    public String title;
    public String currency = "vault";
    public boolean allowSell = true;
    public boolean bulkDiscount = true;
    public int bulkThreshold = 5;
    public double bulkStep = 0.05;
    public double bulkMax = 0.5;
    public double expRate = 0.0;
    public int bulkCount = 8;
    public final List<ShopEntry> entries = new ArrayList<>();

    public static ShopConfig load(FileConfiguration cfg, String shopId) {
        if (cfg == null || shopId == null) return null;
        ConfigurationSection sec = cfg.getConfigurationSection(ROOT + "." + shopId);
        if (sec == null) return null;
        ShopConfig sc = new ShopConfig();
        sc.shopId = shopId;
        sc.title = sec.getString("title", shopId);
        sc.currency = normalizeCurrency(sec.getString("currency", "vault"));
        sc.allowSell = sec.getBoolean("allow-sell", true);
        sc.bulkDiscount = sec.getBoolean("bulk-discount", true);
        sc.bulkThreshold = Math.max(1, sec.getInt("bulk-threshold", 5));
        sc.bulkStep = Math.max(0.0, sec.getDouble("bulk-step", 0.05));
        sc.bulkMax = Math.max(0.0, Math.min(1.0, sec.getDouble("bulk-max", 0.5)));
        sc.expRate = Math.max(0.0, sec.getDouble("exp-rate", 0.0));
        sc.bulkCount = Math.max(1, sec.getInt("bulk-count", 8));
        String base = ROOT + "." + shopId + ".entries";
        for (String id : entryIds(cfg, shopId)) {
            String ebase = base + "." + id;
            ShopEntry e = new ShopEntry(id);
            e.rewards.addAll(readRewards(cfg, ebase));
            e.costs.addAll(readCosts(cfg, ebase));
            e.buy = sec.getDouble("entries." + id + ".buy", 100.0);
            e.sell = sec.getDouble("entries." + id + ".sell", 50.0);
            e.expBuy = sec.getDouble("entries." + id + ".exp-buy", 0.0);
            e.expSell = sec.getDouble("entries." + id + ".exp-sell", 0.0);
            sc.entries.add(e);
        }
        return sc;
    }

    public static String normalizeCurrency(String raw) {
        if (raw == null) return "vault";
        String s = raw.trim().toLowerCase();
        if (s.equals("points") || s.equals("playerpoints")) return "points";
        if (s.equals("exp") || s.equals("experience")) return "exp";
        if (s.equals("item") || s.equals("items")) return "item";
        return "vault";
    }

    public static List<String> shopIds(FileConfiguration cfg) {
        if (cfg == null) return new ArrayList<>();
        ConfigurationSection sec = cfg.getConfigurationSection(ROOT);
        if (sec == null) return new ArrayList<>();
        return sortedKeys(sec);
    }

    public static List<String> entryIds(FileConfiguration cfg, String shopId) {
        if (cfg == null || shopId == null) return new ArrayList<>();
        ConfigurationSection sec = cfg.getConfigurationSection(ROOT + "." + shopId + ".entries");
        if (sec == null) return new ArrayList<>();
        return sortedKeys(sec);
    }

    public static List<String> sortedKeys(ConfigurationSection sec) {
        List<String> keys = new ArrayList<>(sec.getKeys(false));
        keys.sort(Comparator.comparingLong(ShopConfig::numericOrMax).thenComparing(Comparator.naturalOrder()));
        return keys;
    }

    private static long numericOrMax(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception ex) {
            return Long.MAX_VALUE;
        }
    }

    public static List<ItemStack> readRewards(FileConfiguration cfg, String basePath) {
        List<ItemStack> list = new ArrayList<>();
        if (cfg == null || basePath == null) return list;
        ConfigurationSection sec = cfg.getConfigurationSection(basePath + ".rewards");
        if (sec != null) {
            for (String k : sortedKeys(sec)) {
                ItemStack it = sec.getItemStack(k);
                if (it == null) it = cfg.getItemStack(basePath + ".rewards." + k);
                if (it != null && !it.getType().isAir()) list.add(it.clone());
            }
        }
        return list;
    }

    public static void writeRewards(FileConfiguration cfg, String basePath, List<ItemStack> rewards) {
        cfg.set(basePath + ".rewards", null);
        if (rewards == null) return;
        int i = 0;
        for (ItemStack it : rewards) {
            if (it == null || it.getType().isAir()) continue;
            cfg.set(basePath + ".rewards." + i, it.clone());
            i++;
        }
    }

    public static List<ItemStack> readCosts(FileConfiguration cfg, String basePath) {
        List<ItemStack> list = new ArrayList<>();
        if (cfg == null || basePath == null) return list;
        ConfigurationSection sec = cfg.getConfigurationSection(basePath + ".costs");
        if (sec != null) {
            for (String k : sortedKeys(sec)) {
                ItemStack it = sec.getItemStack(k);
                if (it == null) it = cfg.getItemStack(basePath + ".costs." + k);
                if (it != null && !it.getType().isAir()) list.add(it.clone());
            }
        }
        return list;
    }

    public static void writeCosts(FileConfiguration cfg, String basePath, List<ItemStack> costs) {
        cfg.set(basePath + ".costs", null);
        if (costs == null) return;
        int i = 0;
        for (ItemStack it : costs) {
            if (it == null || it.getType().isAir()) continue;
            cfg.set(basePath + ".costs." + i, it.clone());
            i++;
        }
    }

    public static String nextEntryId(FileConfiguration cfg, String shopId) {
        long max = 0;
        for (String id : entryIds(cfg, shopId)) {
            try {
                max = Math.max(max, Long.parseLong(id));
            } catch (Exception ignored) {
            }
        }
        return String.valueOf(max + 1);
    }

    public static String nextShopId(FileConfiguration cfg) {
        long max = 0;
        for (String id : shopIds(cfg)) {
            try {
                max = Math.max(max, Long.parseLong(id));
            } catch (Exception ignored) {
            }
        }
        return "shop" + (max + 1);
    }

    public static void createShop(FileConfiguration cfg, String shopId) {
        String base = ROOT + "." + shopId;
        cfg.set(base + ".title", shopId);
        cfg.set(base + ".currency", "vault");
        cfg.set(base + ".allow-sell", true);
        cfg.set(base + ".bulk-discount", true);
        cfg.set(base + ".bulk-threshold", 5);
        cfg.set(base + ".bulk-step", 0.05);
        cfg.set(base + ".bulk-max", 0.5);
        cfg.set(base + ".exp-rate", 0.0);
        cfg.set(base + ".bulk-count", 8);
        cfg.set(base + ".entries", null);
        cfg.createSection(base + ".entries");
    }
}
