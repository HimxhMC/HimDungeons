package com.him.dungeons.provider.item;

import com.him.dungeons.util.DebugUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Slimefun 适配器。
 *
 * <p>要点：</p>
 * <ul>
 *   <li>世界开关：{@code PerWorldSettingsService#isWorldEnabled(World)} /
 *       {@code setEnabled(World, boolean)}；</li>
 *   <li>物品识别：{@code SlimefunItem#getByItem(ItemStack)} / {@code #getById(String)}；</li>
 *   <li>方块数据：Slimefun 的方块信息存在 {@code BlockStorage}（按坐标），
 *       新版不再提供 {@code getBlockInfoAsJson / setBlockInfo}。读取用
 *       {@code BlockStorage#checkID} 取 id、{@code BlockStorage#getLocationInfo}
 *       遍历其余键，自行拼成扁平 JSON；恢复先确保材质，再用
 *       {@code BlockStorage#addBlockInfo("id", ...)} 创建数据、逐键回写；</li>
 *   <li>序列化不依赖 Gson：仅做字符串级 JSON 读写。</li>
 * </ul>
 *
 * <p>全部反射，编译期不依赖 Slimefun。</p>
 */
public final class SlimefunItemProvider implements ItemProvider {

    private static final String ITEM_CLASS = "io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem";
    private static final String STORAGE_CLASS = "me.mrCookieSlime.Slimefun.api.BlockStorage";
    private static final String API_CLASS = "io.github.thebusybiscuit.slimefun4.api.SlimefunAPI";

    private Object slimefun;
    private Object perWorld;
    private boolean resolved;

    @Override public String name() { return "Slimefun"; }

    @Override public boolean isAvailable() {
        return Bukkit.getPluginManager().getPlugin("Slimefun") != null;
    }

    private synchronized void resolve() {
        if (resolved) return;
        resolved = true;
        if (!isAvailable()) return;
        try {
            Class<?> sfClass = resolveMainClass();
            if (sfClass == null) {
                DebugUtil.debug(null, "Slimefun 入口解析失败: 找不到主类（implementation.Slimefun / Slimefun）");
                return;
            }
            slimefun = null;
            try {
                slimefun = sfClass.getMethod("getInstance").invoke(null);
            } catch (Exception ignored) {
            }
            // 现代版本：静态 Slimefun#getWorldSettingsService()
            Object svc = tryStatic(sfClass, "getWorldSettingsService");
            if (svc == null) svc = tryStatic(sfClass, "getPerWorldSettingsService");
            // 旧版本：实例方法
            if (svc == null && slimefun != null) {
                svc = tryCall(slimefun, "getWorldSettingsService");
            }
            if (svc == null && slimefun != null) {
                svc = tryCall(slimefun, "getPerWorldSettingsService");
            }
            perWorld = svc;
        } catch (Throwable t) {
            DebugUtil.debug(null, "Slimefun 入口解析失败: " + t.getMessage());
        }
    }

    /** 主类在 1.16+ 迁到了 implementation 包，旧版仍在顶层包 */
    private static Class<?> resolveMainClass() {
        String[] candidates = {
                "io.github.thebusybiscuit.slimefun4.implementation.Slimefun",
                "io.github.thebusybiscuit.slimefun4.Slimefun"
        };
        for (String n : candidates) {
            try {
                return Class.forName(n);
            } catch (ClassNotFoundException ignored) {
            }
        }
        return null;
    }

    private static Object tryStatic(Class<?> c, String m) {
        try {
            return c.getMethod(m).invoke(null);
        } catch (Exception e) {
            return null;
        }
    }

    private static Object tryCall(Object t, String m, Class<?>[] types, Object... args) {
        try {
            Method mm = t.getClass().getMethod(m, types);
            return mm.invoke(t, args);
        } catch (Exception e) {
            return null;
        }
    }

    private static Object tryCall(Object t, String m) {
        return tryCall(t, m, new Class<?>[0]);
    }

    // ==================== 字符串级 JSON（不依赖 Gson） ====================

    private static String toJson(Map<String, String> data) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> e : data.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append(escapeJson(e.getKey())).append("\":");
            if (e.getValue() == null) sb.append("null");
            else sb.append('"').append(escapeJson(e.getValue())).append('"');
        }
        return sb.append('}').toString();
    }

    private static String escapeJson(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    /** 解析扁平的 JSON 对象（值为字符串/数字/布尔/null）；失败返回 null */
    private static Map<String, String> parseJson(String json) {
        if (json == null) return null;
        Map<String, String> out = new LinkedHashMap<>();
        int n = json.length();
        int i = skipWs(json, 0);
        if (i >= n || json.charAt(i) != '{') return null;
        i++;
        while (true) {
            i = skipWs(json, i);
            if (i >= n) return null;
            char c = json.charAt(i);
            if (c == '}') return out;
            if (c == ',') { i++; continue; }
            if (c != '"') return null;

            StringBuilder key = new StringBuilder();
            i = readJsonString(json, i, key);
            if (i < 0) return null;
            i = skipWs(json, i);
            if (i >= n || json.charAt(i) != ':') return null;
            i = skipWs(json, i + 1);
            if (i >= n) return null;

            if (json.charAt(i) == '"') {
                StringBuilder val = new StringBuilder();
                i = readJsonString(json, i, val);
                if (i < 0) return null;
                out.put(key.toString(), val.toString());
            } else {
                int start = i;
                while (i < n && json.charAt(i) != ',' && json.charAt(i) != '}') i++;
                String raw = json.substring(start, i).trim();
                out.put(key.toString(), raw.isEmpty() || raw.equals("null") ? null : raw);
            }
        }
    }

    private static int skipWs(String s, int i) {
        int n = s.length();
        while (i < n && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    /** 从引号处读取 JSON 字符串，返回闭合引号后的下标；失败返回 -1 */
    private static int readJsonString(String s, int i, StringBuilder out) {
        int n = s.length();
        i++; // 跳过起始引号
        while (i < n) {
            char c = s.charAt(i++);
            if (c == '"') return i;
            if (c == '\\') {
                if (i >= n) return -1;
                char e = s.charAt(i++);
                switch (e) {
                    case '"' -> out.append('"');
                    case '\\' -> out.append('\\');
                    case '/' -> out.append('/');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'b' -> out.append('\b');
                    case 'f' -> out.append('\f');
                    case 'u' -> {
                        if (i + 4 > n) return -1;
                        try {
                            out.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        } catch (NumberFormatException ex) {
                            return -1;
                        }
                        i += 4;
                    }
                    default -> out.append(e);
                }
            } else {
                out.append(c);
            }
        }
        return -1;
    }

    private Object itemByItem(ItemStack item) {
        try {
            Class<?> c = Class.forName(ITEM_CLASS);
            return c.getMethod("getByItem", ItemStack.class).invoke(null, item);
        } catch (Exception e) {
            return null;
        }
    }

    private Object itemById(String id) {
        try {
            Class<?> c = Class.forName(ITEM_CLASS);
            return c.getMethod("getById", String.class).invoke(null, id);
        } catch (Exception e) {
            return null;
        }
    }

    // ==================== ItemProvider ====================

    @Override public boolean isCustomItem(ItemStack item) {
        resolve();
        return item != null && itemByItem(item) != null;
    }

    @Override public boolean isCustomBlock(Block block) {
        resolve();
        return block != null && hasBlockInfo(block);
    }

    @Override public String idOf(ItemStack item) {
        Object sf = itemByItem(item);
        if (sf == null) return null;
        Object id = tryCall(sf, "getId");
        return id == null ? null : String.valueOf(id);
    }

    // ==================== 世界开关 ====================

    /** 该世界是否启用 Slimefun（未注册的世界默认 true） */
    public boolean isWorldEnabled(World world) {
        resolve();
        if (world == null || perWorld == null) return true;
        Object r = tryCall(perWorld, "isWorldEnabled", new Class<?>[]{World.class}, world);
        return !Boolean.FALSE.equals(r);
    }

    /** 启用/禁用某世界的 Slimefun */
    public boolean setWorldEnabled(World world, boolean enabled) {
        resolve();
        if (world == null || perWorld == null) return false;
        try {
            Method m = perWorld.getClass().getMethod("setEnabled", World.class, boolean.class);
            m.invoke(perWorld, world, enabled);
            Object save = tryCall(perWorld, "save", new Class<?>[]{World.class}, world);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 物品在该世界是否可用（全局禁用也算不可用） */
    public boolean isItemEnabledIn(ItemStack item, World world) {
        Object sf = itemByItem(item);
        if (sf == null) return true;
        Object r = tryCall(sf, "isDisabledIn", new Class<?>[]{World.class}, world);
        return !Boolean.TRUE.equals(r);
    }

    // ==================== 方块数据（BlockStorage） ====================

    /** 该坐标是否有 Slimefun 方块数据 */
    public boolean hasBlockInfo(Block block) {
        resolve();
        if (block == null) return false;
        try {
            Object r = Class.forName(STORAGE_CLASS).getMethod("hasBlockInfo", Block.class)
                    .invoke(null, block);
            return Boolean.TRUE.equals(r);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 读取 Slimefun 方块信息，输出扁平 JSON 字符串。
     *
     * <p>id 存在 {@code SlimefunBlockData#getSfId()}（用 {@code BlockStorage#checkID} 取），
     * 其余数据键在 {@code getLocationInfo(Location)} 里。新版没有
     * {@code getBlockInfoAsJson}，故这里手工拼 JSON。</p>
     *
     * @return 扁平 JSON（如 {@code {"id":"FOO","energy-charge":"100"}}）；非 Slimefun 方块返回 null
     */
    public String readInfo(Block block) {
        resolve();
        if (block == null) return null;
        try {
            Class<?> storage = Class.forName(STORAGE_CLASS);
            Object idObj = storage.getMethod("checkID", Block.class).invoke(null, block);
            String id = idObj == null ? null : String.valueOf(idObj);
            if (id == null || id.isEmpty()) return null;

            Map<String, String> data = new LinkedHashMap<>();
            Object cfg = storage.getMethod("getLocationInfo", Location.class)
                    .invoke(null, block.getLocation());
            if (cfg != null) {
                Object keysObj = cfg.getClass().getMethod("getKeys").invoke(cfg);
                if (keysObj instanceof java.util.Set<?> keys) {
                    Method getString = cfg.getClass().getMethod("getString", String.class);
                    for (Object k : keys) {
                        String key = String.valueOf(k);
                        Object v = getString.invoke(cfg, key);
                        if (v != null) data.put(key, String.valueOf(v));
                    }
                }
            }
            data.put("id", id);
            return toJson(data);
        } catch (Exception e) {
            return null;
        }
    }

    /** 读取该坐标的 Slimefun 物品 */
    public ItemStack readItem(Block block) {
        resolve();
        if (block == null) return null;
        try {
            Object r = Class.forName(STORAGE_CLASS).getMethod("retrieve", Block.class)
                    .invoke(null, block);
            return r instanceof ItemStack ? (ItemStack) r : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 用 Slimefun API 放置方块（保留 BlockInfo）。
     *
     * @param block 目标方块
     * @param item  Slimefun 物品
     * @param json  可选的 BlockInfo JSON（来自 {@link #readInfo(Block)}）
     */
    public boolean place(Block block, ItemStack item, String json) {
        resolve();
        if (block == null || item == null) return false;
        try {
            block.setType(item.getType());
            Object sf = itemByItem(item);
            Object idObj = sf == null ? null : tryCall(sf, "getId");
            String id = idObj == null ? null : String.valueOf(idObj);
            if (id == null || id.isEmpty()) return false;

            Class<?> storage = Class.forName(STORAGE_CLASS);
            Method add = storage.getMethod("addBlockInfo", Block.class, String.class, String.class);
            if (!hasBlockInfo(block)) {
                add.invoke(null, block, "id", id);
            }
            if (json != null && !json.trim().isEmpty()) {
                Map<String, String> data = null;
                try { data = parseJson(json.trim()); } catch (Exception ignored) {}
                if (data != null) {
                    for (Map.Entry<String, String> e : data.entrySet()) {
                        if ("id".equals(e.getKey()) || e.getValue() == null) continue;
                        add.invoke(null, block, e.getKey(), e.getValue());
                    }
                }
            }
            return true;
        } catch (Exception e) {
            DebugUtil.debug(null, "Slimefun 放置失败: " + e.getMessage());
            return false;
        }
    }

    /** 从 BlockInfo JSON 放置（平铺格式，含 "id" 字段） */
    public boolean placeFromJson(Block block, String json) {
        resolve();
        if (block == null || json == null) return false;
        String trimmed = json.trim();
        if (!trimmed.startsWith("{")) return false;
        Map<String, String> data;
        try {
            data = parseJson(trimmed);
        } catch (Exception e) {
            return false;
        }
        if (data == null) return false;
        String id = data.get("id");
        if (id == null || id.isEmpty()) return false;
        try {
            Class<?> storage = Class.forName(STORAGE_CLASS);
            // 原理图通常已还原材质，这里按 id 兜底校正材质
            try {
                Object sf = itemById(id);
                if (sf != null) {
                    Object it = tryCall(sf, "getItem");
                    if (it instanceof ItemStack is && block.getType() != is.getType()) {
                        block.setType(is.getType());
                    }
                }
            } catch (Exception ignored) {}

            Method add = storage.getMethod("addBlockInfo", Block.class, String.class, String.class);
            if (!hasBlockInfo(block)) {
                add.invoke(null, block, "id", id);
            }
            for (Map.Entry<String, String> e : data.entrySet()) {
                if ("id".equals(e.getKey()) || e.getValue() == null) continue;
                add.invoke(null, block, e.getKey(), e.getValue());
            }
            return true;
        } catch (Exception e) {
            DebugUtil.debug(null, "Slimefun 放置失败: " + e.getMessage());
            return false;
        }
    }

    /** 世界名 → 是否启用（供配置用） */
    public Map<String, Object> worldStatus(World world) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", world.getName());
        m.put("enabled", isWorldEnabled(world));
        return m;
    }

    @Override public void shutdown() {
        slimefun = null;
        perWorld = null;
        resolved = false;
    }
}