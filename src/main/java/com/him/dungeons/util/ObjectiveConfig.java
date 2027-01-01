package com.him.dungeons.util;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 地牢目标（Objective）配置读写。
 *
 * <p>配置节点：{@code dungeonInstance.objective}</p>
 *
 * <pre>
 * objective:
 *   requireBoss: true          # 是否必须击杀 Boss
 *   requireAfterBoss: true     # Boss 死后是否还要完成附加条件
 *   logic: AND                 # AND = 同时满足 / OR = 满足其一
 *   requireRoom: false         # 是否要求玩家处于指定房间
 *   rooms: [start, boss1]      # 房间基础名（可多个）
 *   requireRoomType: false     # 是否要求房间类型
 *   roomTypes: [mainpath]      # start / mainpath / branch / fallback
 *   conditions:
 *     - type: BREAK
 *       material: STONE
 *     - type: PLACE
 *       material: DIRT
 *     - type: INTERACT
 *       item: {==: org.bukkit.inventory.ItemStack, type: ...}
 *     - type: ENTITY
 *       entityType: ZOMBIE
 *       entityName: ""
 * </pre>
 */
public final class ObjectiveConfig {

    private ObjectiveConfig() {}

    public static final String PATH = "dungeonInstance.objective";

    public enum Type { BREAK, PLACE, INTERACT, ENTITY, RETURN_SPAWN, INVENTORY, BLOCK_STATE, BOSS }

    public enum Logic { AND, OR }

    /** 完成顺序：SEQUENTIAL = 必须按列表顺序逐项完成；ANY = 任意顺序/可连带 */
    public enum Order { SEQUENTIAL, ANY }

    /** 单条附加条件 */
    public static final class Condition {
        public final Type type;
        public final Material material;
        public final Map<String, Object> item;
        public final String entityType;
        public final String entityName;
        /** BLOCK_STATE 的“目标状态” */
        public final Material toMaterial;
        /** BLOCK_STATE 的完整 BlockData 字符串（含状态，如红石灯亮灭） */
        public final String fromState;
        public final String toState;
        /** 需要完成的次数（min/max 之间随机） */
        public final int count;
        public final int minCount;
        public final int maxCount;
        public final String spawnRoom;

        public Condition(Type type, Material material, Map<String, Object> item,
                         String entityType, String entityName) {
            this(type, material, item, entityType, entityName, null, null, null, 1, 1, 1);
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", type.name());
            if (material != null) m.put("material", material.name());
            if (item != null) m.put("item", item);
            if (entityType != null) m.put("entityType", entityType);
            if (entityName != null) m.put("entityName", entityName);
            if (toMaterial != null) m.put("toMaterial", toMaterial.name());
            if (fromState != null) m.put("fromState", fromState);
            if (toState != null) m.put("toState", toState);
            if (type == Type.BOSS) {
                m.put("spawnRoom", "player".equalsIgnoreCase(spawnRoom) ? "player" : "boss");
            } else if (spawnRoom != null) {
                m.put("spawnRoom", spawnRoom);
            }
            if (count > 1 || minCount > 1 || maxCount > 1) {
                m.put("count", count);
                m.put("minCount", minCount);
                m.put("maxCount", maxCount);
            }
            return m;
        }

        public Condition(Type type, Material material, Map<String, Object> item,
                         String entityType, String entityName, Material toMaterial,
                         String fromState, String toState,
                         int count, int minCount, int maxCount) {
            this(type, material, item, entityType, entityName, toMaterial,
                    fromState, toState, count, minCount, maxCount, null);
        }

        public Condition(Type type, Material material, Map<String, Object> item,
                         String entityType, String entityName, Material toMaterial,
                         String fromState, String toState,
                         int count, int minCount, int maxCount, String spawnRoom) {
            this.type = type;
            this.material = material;
            this.item = item;
            this.entityType = entityType;
            this.entityName = entityName;
            this.toMaterial = toMaterial;
            this.fromState = fromState;
            this.toState = toState;
            this.count = Math.max(1, count);
            this.minCount = Math.max(1, minCount);
            this.maxCount = Math.max(this.minCount, maxCount);
            this.spawnRoom = spawnRoom;
        }

        /** 本次运行需要的次数（min~max 随机） */
        public int rollCount() {
            if (minCount >= maxCount) return minCount;
            return minCount + (int) (Math.random() * (maxCount - minCount + 1));
        }

        @SuppressWarnings("unchecked")
        public static Condition fromMap(Map<?, ?> m) {
            Type t = Type.valueOf(String.valueOf(m.get("type")));
            Material mat = m.get("material") == null ? null : Material.matchMaterial(String.valueOf(m.get("material")));
            Map<String, Object> item = null;
            if (m.get("item") instanceof Map) {
                item = (Map<String, Object>) m.get("item");
            }
            String et = m.get("entityType") == null ? null : String.valueOf(m.get("entityType"));
            String en = m.get("entityName") == null ? null : String.valueOf(m.get("entityName"));
            Material to = m.get("toMaterial") == null ? null
                    : Material.matchMaterial(String.valueOf(m.get("toMaterial")));
            String fs = m.get("fromState") == null ? null : String.valueOf(m.get("fromState"));
            String ts = m.get("toState") == null ? null : String.valueOf(m.get("toState"));
            int c = m.get("count") == null ? 1 : toInt(m.get("count"));
            int mn = m.get("minCount") == null ? c : toInt(m.get("minCount"));
            int mx = m.get("maxCount") == null ? Math.max(mn, c) : toInt(m.get("maxCount"));
            String sr = m.get("spawnRoom") == null ? null : String.valueOf(m.get("spawnRoom"));
            if (t == Type.BOSS) sr = "player".equalsIgnoreCase(sr) ? "player" : "boss";
            return new Condition(t, mat, item, et, en, to, fs, ts, c, mn, mx, sr);
        }

        private static int toInt(Object o) {
            try { return Integer.parseInt(String.valueOf(o).trim()); }
            catch (Exception e) { return 1; }
        }
    }

    // ==================== 读取 ====================

    public static ConfigurationSection section(FileConfiguration cfg) {
        return cfg == null ? null : cfg.getConfigurationSection(PATH);
    }

    public static boolean isRequireBoss(FileConfiguration cfg) {
        ConfigurationSection s = section(cfg);
        return s == null || s.getBoolean("requireBoss", true);
    }

    public static boolean isRequireAfterBoss(FileConfiguration cfg) {
        ConfigurationSection s = section(cfg);
        return s != null && s.getBoolean("requireAfterBoss", false);
    }

    /**
     * 目标系统是否真的会影响通关结果。
     *
     * <p>两种情况有意义：</p>
     * <ul>
     *   <li>{@code requireBoss=false}：目标完成即通关；</li>
     *   <li>{@code requireAfterBoss=true}：Boss 死后还要等目标完成。</li>
     * </ul>
     * 反之（必须打 Boss 且 Boss 后不再要求目标）时目标只是装饰，
     * 不应显示任何进度提示 / BossBar。
     */
    public static boolean isEffective(FileConfiguration cfg) {
        return !conditions(cfg).isEmpty();
    }

    public static Logic logic(FileConfiguration cfg) {
        ConfigurationSection s = section(cfg);
        if (s == null) return Logic.AND;
        return "OR".equalsIgnoreCase(s.getString("logic", "AND")) ? Logic.OR : Logic.AND;
    }

    public static Order order(FileConfiguration cfg) {
        ConfigurationSection s = section(cfg);
        if (s == null) return Order.SEQUENTIAL;
        if (s.contains("parallel")) {
            return s.getBoolean("parallel", false) ? Order.ANY : Order.SEQUENTIAL;
        }
        if (s.contains("order")) {
            return "SEQUENTIAL".equalsIgnoreCase(s.getString("order", "ANY"))
                    ? Order.SEQUENTIAL : Order.ANY;
        }
        return Order.ANY;
    }

    public static boolean isParallel(FileConfiguration cfg) {
        return order(cfg) == Order.ANY;
    }

    public static void setParallel(FileConfiguration cfg, boolean parallel) {
        ConfigurationSection s = ensureSection(cfg);
        s.set("parallel", parallel);
        s.set("order", null);
    }

    /** 是否用橙色 BossBar 显示下一个目标 */
    public static boolean isShowNext(FileConfiguration cfg) {
        ConfigurationSection s = section(cfg);
        return s != null && s.getBoolean("showNext", false);
    }

    public static boolean isRequireRoom(FileConfiguration cfg) {
        ConfigurationSection s = section(cfg);
        return s != null && s.getBoolean("requireRoom", false);
    }

    public static List<String> rooms(FileConfiguration cfg) {
        ConfigurationSection s = section(cfg);
        return s == null ? List.of() : s.getStringList("rooms");
    }

    public static boolean isRequireRoomType(FileConfiguration cfg) {
        ConfigurationSection s = section(cfg);
        return s != null && s.getBoolean("requireRoomType", false);
    }

    public static List<String> roomTypes(FileConfiguration cfg) {
        ConfigurationSection s = section(cfg);
        return s == null ? List.of() : s.getStringList("roomTypes");
    }

    public static List<Condition> conditions(FileConfiguration cfg) {
        List<Condition> out = new ArrayList<>();
        ConfigurationSection s = section(cfg);
        if (s == null) {
            out.add(bossCondition("boss"));
            return out;
        }
        for (Map<?, ?> m : s.getMapList("conditions")) {
            try {
                out.add(Condition.fromMap(m));
            } catch (IllegalArgumentException ignored) {
            }
        }
        // 旧配置兼容：requireBoss=true 时自动补一个 Boss 房间的 Boss 条件
        boolean legacy = !s.contains("conditions")
                || s.contains("requireBoss") || s.contains("requireAfterBoss");
        if (legacy) {
            boolean needBoss = s.getBoolean("requireBoss", true);
            boolean hasBoss = false;
            for (Condition c : out) if (c.type == Type.BOSS) { hasBoss = true; break; }
            if (needBoss && !hasBoss) out.add(0, bossCondition("boss"));
        }
        return out;
    }

    public static boolean materialize(FileConfiguration cfg) {
        if (cfg == null) return false;
        ConfigurationSection s = section(cfg);
        if (s == null) {
            ConfigurationSection sec = ensureSection(cfg);
            sec.set("parallel", false);
            sec.set("logic", "AND");
            setConditions(cfg, List.of(bossCondition("boss")));
            return true;
        }
        boolean legacy = s.contains("requireBoss") || s.contains("requireAfterBoss")
                || !s.contains("conditions");
        if (!legacy) return false;
        List<Condition> conds = new ArrayList<>(conditions(cfg));
        if (!s.contains("parallel")) {
            if (s.contains("order")) {
                s.set("parallel", !"SEQUENTIAL".equalsIgnoreCase(s.getString("order", "ANY")));
            } else {
                s.set("parallel", true);
            }
        }
        setConditions(cfg, conds);
        return true;
    }

    public static Condition bossCondition(String spawnRoom) {
        String sr = "player".equalsIgnoreCase(spawnRoom) ? "player" : "boss";
        return new Condition(Type.BOSS, null, null, null, null,
                null, null, null, 1, 1, 1, sr);
    }

    // ==================== 写入 ====================

    public static ConfigurationSection ensureSection(FileConfiguration cfg) {
        ConfigurationSection s = cfg.getConfigurationSection(PATH);
        return s != null ? s : cfg.createSection(PATH);
    }

    public static void setConditions(FileConfiguration cfg, List<Condition> list) {
        ConfigurationSection s = ensureSection(cfg);
        List<Map<String, Object>> maps = new ArrayList<>();
        for (Condition c : list) maps.add(c.toMap());
        s.set("conditions", maps);
        s.set("requireBoss", null);
        s.set("requireAfterBoss", null);
        s.set("order", null);
    }

    /** 反序列化 INTERACT 条件里保存的物品（保留全部 meta） */
    @SuppressWarnings("unchecked")
    public static ItemStack itemOf(Condition c) {
        if (c == null || c.item == null) return null;
        try {
            return ItemStack.deserialize(c.item);
        } catch (Exception e) {
            return null;
        }
    }
}