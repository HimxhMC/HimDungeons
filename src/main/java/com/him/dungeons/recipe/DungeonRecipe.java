package com.him.dungeons.recipe;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class DungeonRecipe {

    public static final String[] TYPES = {
            "workbench", "furnace", "smoker", "blast_furnace",
            "campfire", "stonecutter", "smithing"
    };

    public final String id;
    public String type = "workbench";
    public boolean shaped = true;
    public final ItemStack[] grid = new ItemStack[9];
    public ItemStack result;
    public int time = 200;
    public double exp = 0.0;

    public DungeonRecipe(String id) {
        this.id = id;
    }

    public boolean isWorkbench() {
        return "workbench".equals(type);
    }

    public boolean isCooking() {
        return "furnace".equals(type) || "smoker".equals(type) || "blast_furnace".equals(type);
    }

    public boolean isCampfire() {
        return "campfire".equals(type);
    }

    public boolean isStonecutter() {
        return "stonecutter".equals(type);
    }

    public boolean isSmithing() {
        return "smithing".equals(type);
    }

    public boolean isTimed() {
        return isCooking() || isCampfire();
    }

    public int inputSlots() {
        if (isWorkbench()) return 9;
        if (isSmithing()) return 3;
        return 1;
    }

    public boolean matchesWorkbench(ItemStack[] matrix) {
        if (matrix == null) return false;
        ItemStack[] m = new ItemStack[9];
        if (matrix.length >= 9) {
            System.arraycopy(matrix, 0, m, 0, 9);
        } else if (matrix.length == 4) {
            m[0] = matrix[0];
            m[1] = matrix[1];
            m[3] = matrix[2];
            m[4] = matrix[3];
        } else {
            for (int i = 0; i < matrix.length && i < 9; i++) m[i] = matrix[i];
        }
        boolean any = false;
        for (int i = 0; i < 9; i++) {
            if (!isEmpty(grid[i])) any = true;
        }
        if (!any) return false;
        if (shaped) {
            for (int i = 0; i < 9; i++) {
                if (!sameItem(grid[i], m[i])) return false;
            }
            return true;
        }
        boolean[] used = new boolean[9];
        for (int i = 0; i < 9; i++) {
            if (isEmpty(m[i])) continue;
            boolean found = false;
            for (int j = 0; j < 9; j++) {
                if (used[j] || isEmpty(grid[j])) continue;
                if (m[i].isSimilar(grid[j])) {
                    used[j] = true;
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        for (int j = 0; j < 9; j++) {
            if (used[j]) continue;
            if (!isEmpty(grid[j])) return false;
        }
        return true;
    }

    public boolean matchesCooking(String kind, ItemStack input) {
        if (!isCooking() || !type.equals(kind)) return false;
        return sameItem(grid[0], input);
    }

    public boolean matchesCampfire(ItemStack input) {
        return isCampfire() && sameItem(grid[0], input);
    }

    public boolean matchesStonecutter(ItemStack input) {
        return isStonecutter() && sameItem(grid[0], input);
    }

    public boolean matchesSmithing(ItemStack template, ItemStack base, ItemStack addition) {
        if (!isSmithing()) return false;
        return sameItem(grid[0], template)
                && sameItem(grid[1], base)
                && sameItem(grid[2], addition);
    }

    public static boolean sameItem(ItemStack a, ItemStack b) {
        boolean ea = isEmpty(a);
        boolean eb = isEmpty(b);
        if (ea || eb) return ea && eb;
        return a.isSimilar(b);
    }

    public static boolean isEmpty(ItemStack it) {
        return it == null || it.getType().isAir();
    }

    public static int defaultTime(String type) {
        if ("smoker".equals(type) || "blast_furnace".equals(type)) return 100;
        if ("campfire".equals(type)) return 600;
        if ("stonecutter".equals(type) || "smithing".equals(type)) return 1;
        return 200;
    }

    public static String normalizeType(String raw) {
        if (raw == null) return "workbench";
        String s = raw.trim().toLowerCase();
        for (String t : TYPES) {
            if (t.equals(s)) return t;
        }
        return "workbench";
    }

    public static String nextType(String current) {
        String c = normalizeType(current);
        for (int i = 0; i < TYPES.length; i++) {
            if (TYPES[i].equals(c)) return TYPES[(i + 1) % TYPES.length];
        }
        return TYPES[0];
    }

    public static List<DungeonRecipe> loadAll(FileConfiguration cfg) {
        List<DungeonRecipe> list = new ArrayList<>();
        if (cfg == null) return list;
        ConfigurationSection sec = cfg.getConfigurationSection("dungeonInstance.recipes");
        if (sec == null) return list;
        for (String id : sec.getKeys(false)) {
            String base = "dungeonInstance.recipes." + id;
            DungeonRecipe r = new DungeonRecipe(id);
            r.type = normalizeType(cfg.getString(base + ".type", "workbench"));
            r.shaped = cfg.getBoolean(base + ".shaped", true);
            for (int i = 0; i < 9; i++) {
                ItemStack it = cfg.getItemStack(base + ".grid." + i);
                r.grid[i] = isEmpty(it) ? null : it.clone();
            }
            ItemStack res = cfg.getItemStack(base + ".result");
            r.result = isEmpty(res) ? null : res.clone();
            r.time = Math.max(1, cfg.getInt(base + ".time", defaultTime(r.type)));
            r.exp = Math.max(0.0, cfg.getDouble(base + ".exp", 0.0));
            list.add(r);
        }
        return list;
    }

    public static String nextId(FileConfiguration cfg) {
        if (cfg == null) return "1";
        ConfigurationSection sec = cfg.getConfigurationSection("dungeonInstance.recipes");
        if (sec == null) return "1";
        long max = 0;
        for (String k : sec.getKeys(false)) {
            try {
                max = Math.max(max, Long.parseLong(k));
            } catch (Exception ignored) {
            }
        }
        return String.valueOf(max + 1);
    }
}
