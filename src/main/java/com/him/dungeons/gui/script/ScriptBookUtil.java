package com.him.dungeons.gui.script;

import com.him.dungeons.util.ConfigUtil;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 书本脚本编辑器工具：分页 / 合并 / 打开。
 *
 * <p>书本页面的真实几何（客户端硬限制）：</p>
 * <ul>
 *   <li>每页宽 <b>114 像素</b>，最多 <b>14 行</b>；超出的行客户端直接丢弃；</li>
 *   <li>换行按<b>字形像素宽度</b>计算，不是字符个数：Mojangles 下 i=2px、W=6px，
 *       空格=4px；</li>
 *   <li>客户端“强制 Unicode 字体”开启时，{@code minecraft:default} 会被硬编码别名到
 *       {@code minecraft:uniform}（GNU Unifont，等宽 8px），同一页能放下的字符数随之改变
 *       （见 MC-248605 / MC-87605）。</li>
 * </ul>
 *
 * <p>因此本类按<b>最坏情况字形宽度</b>估算每行占几行（{@link PageMode#SAFE}：每字符 8px），
 * 保证无论客户端是否开启强制 Unicode 都不会出现“文字被丢掉”；同时提供
 * {@link PageMode#COMPACT}（ASCII 6px / CJK 8px）给愿意接受风险的服主提高密度。</p>
 *
 * <p>分页以<b>逻辑行</b>为单位整行放入，由客户端自行折行，不会把一行代码从中间切开；
 * 只有单行自身超过一整页时才硬切，并用 {@code continuations} 记录续页。</p>
 */
public final class ScriptBookUtil {

    /** 每页可用宽度（像素） */
    public static final int PAGE_WIDTH_PX = 114;
    /** 每页最大行数 */
    public static final int PAGE_LINES = 14;
    /** 最大页数（Java 版上限 100） */
    public static final int MAX_PAGES = 100;
    /** 书本标题，同时作为“这是脚本编辑器”的标记（<=32 字符） */
    public static final String BOOK_TITLE = "HimDSL Script";

    private ScriptBookUtil() {}

    /** 分页密度模式 */
    public enum PageMode {
        /** 最坏情况字形宽度（默认）：任何客户端都不会丢字 */
        SAFE,
        /** 紧凑：按 Mojangles 平均宽度，强制 Unicode 客户端可能溢出 */
        COMPACT
    }

    public static PageMode currentMode() {
        String v = ConfigUtil.getBookPageMode();
        return "compact".equalsIgnoreCase(v) ? PageMode.COMPACT : PageMode.SAFE;
    }

    /** 单字符像素宽度 */
    private static int charWidth(char c, PageMode mode) {
        if (mode == PageMode.COMPACT) {
            return isWide(c) ? 8 : 6;
        }
        return 8;
    }

    private static boolean isWide(char c) {
        return (c >= 0x1100 && c <= 0x115F)
                || (c >= 0x2E80 && c <= 0xA4CF)
                || (c >= 0xAC00 && c <= 0xD7A3)
                || (c >= 0xF900 && c <= 0xFAFF)
                || (c >= 0xFE30 && c <= 0xFE6F)
                || (c >= 0xFF00 && c <= 0xFF60)
                || (c >= 0xFFE0 && c <= 0xFFE6)
                || (c >= 0x20000 && c <= 0x3FFFD);
    }

    /** 每行可容纳的字符数（按最宽字符估算，保证不溢出） */
    private static int lineCapacity(PageMode mode) {
        int unit = (mode == PageMode.COMPACT) ? 6 : 8;
        int cap = PAGE_WIDTH_PX / unit;
        return Math.max(1, cap);
    }

    /** 字符串的像素宽度 */
    private static int displayWidth(String s, PageMode mode) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) w += charWidth(s.charAt(i), mode);
        return w;
    }

    /** 该逻辑行在客户端会占几行（至少 1） */
    private static int displayLines(String s, PageMode mode) {
        if (s == null || s.isEmpty()) return 1;
        int w = displayWidth(s, mode);
        return Math.max(1, (w + PAGE_WIDTH_PX - 1) / PAGE_WIDTH_PX);
    }

    public static class Paginated {
        public final List<String> pages;
        /** 这些页是上一页的续页（合并时不补换行） */
        public final Set<Integer> continuations;
        public final boolean truncated;
        public final PageMode mode;

        Paginated(List<String> pages, Set<Integer> continuations, boolean truncated, PageMode mode) {
            this.pages = pages;
            this.continuations = continuations;
            this.truncated = truncated;
            this.mode = mode;
        }
    }

    // ==================== 分页 ====================

    public static Paginated paginate(String text) {
        return paginate(text, currentMode());
    }

    /**
     * 分页：按“逻辑行”整行放入，由客户端自己折行，因此不会把一行代码从中间切开。
     * 只有当单行自身超过一整页（约 14 个满行）时才硬切，并记录续页标记。
     */
    public static Paginated paginate(String text, PageMode mode) {
        if (text == null) text = "";
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        int capacity = lineCapacity(mode);

        List<String> entries = new ArrayList<>();
        List<Boolean> hardStart = new ArrayList<>();
        for (String line : normalized.split("\n", -1)) {
            if (displayLines(line, mode) <= PAGE_LINES) {
                entries.add(line);
                hardStart.add(false);
                continue;
            }
            // 单行超过整页：只能硬切
            int idx = 0;
            boolean first = true;
            while (idx < line.length()) {
                int chunk = Math.min(capacity, line.length() - idx);
                entries.add(line.substring(idx, idx + chunk));
                hardStart.add(!first);
                first = false;
                idx += chunk;
            }
        }
        if (entries.isEmpty()) {
            entries.add("");
            hardStart.add(false);
        }

        List<String> pages = new ArrayList<>();
        Set<Integer> continuations = new LinkedHashSet<>();
        boolean truncated = false;

        StringBuilder cur = new StringBuilder();
        int used = 0;
        int curEntries = 0;
        for (int i = 0; i < entries.size(); i++) {
            int dl = displayLines(entries.get(i), mode);
            if (used + dl > PAGE_LINES && curEntries > 0) {
                pages.add(cur.toString());
                cur.setLength(0);
                used = 0;
                curEntries = 0;
                if (pages.size() >= MAX_PAGES) { truncated = true; break; }
                if (hardStart.get(i)) continuations.add(pages.size());
            }
            // 硬续行不补换行，其余条目之间补 '\n'
            if (curEntries > 0 && !hardStart.get(i)) cur.append('\n');
            cur.append(entries.get(i));
            curEntries++;
            used += dl;
        }
        if (!truncated && curEntries > 0) pages.add(cur.toString());
        if (pages.isEmpty()) pages.add("");

        return new Paginated(pages, continuations, truncated, mode);
    }

    // ==================== 合并 ====================

    /**
     * 把书本分页合并回原文。
     *
     * @param pages         当前页内容
     * @param continuations 原始分页的硬断点页索引
     * @param originalCount 原始页数（页数被改动时退回“全部补换行”）
     */
    public static String merge(List<String> pages, Set<Integer> continuations, int originalCount) {
        if (pages == null || pages.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        boolean useContinuations = continuations != null && pages.size() == originalCount;
        for (int i = 0; i < pages.size(); i++) {
            if (i > 0 && !(useContinuations && continuations.contains(i))) {
                sb.append('\n');
            }
            String p = pages.get(i);
            if (p != null) sb.append(p);
        }
        return sb.toString();
    }

    // ==================== 打开书本 ====================

    /** 统一换行符为 \n（避免 Windows 文件残留 \r 在客户端显示为方块字符） */
    public static String normalizeNewlines(String text) {
        if (text == null || text.indexOf('\r') < 0) return text;
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** 文件内容 -> 编辑器显示文本：\ 转义为 \\，§ 转义为 \u00a7 */
    public static String encodeForEditor(String content) {
        if (content == null || content.isEmpty()) return "";
        content = normalizeNewlines(content);
        StringBuilder sb = new StringBuilder(content.length() + 16);
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '\u00a7') sb.append("\\u00a7");
            else sb.append(c);
        }
        return sb.toString();
    }

    public static String decodeFromEditor(String text) {
        if (text == null || text.isEmpty()) return "";
        text = normalizeNewlines(text);
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                char n = text.charAt(i + 1);
                if (n == '\\') {
                    sb.append('\\');
                    i++;
                    continue;
                }
                if (n == 'u' && i + 5 < text.length()) {
                    String hex = text.substring(i + 2, i + 6);
                    if (hex.equalsIgnoreCase("00a7")) {
                        sb.append('\u00a7');
                        i += 5;
                        continue;
                    }
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static final String COLOR_CODE_CHARS = "0123456789AaBbCcDdEeFfKkLlMmNnOoRr";

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    // ==================== 代码高亮（预览用） ====================

    private static final java.util.Set<String> KEYWORDS = java.util.Set.of(
            "import", "enum", "struct", "extends", "static", "var",
            "player", "world", "server", "boss", "haveVar",
            "if", "else", "for", "while", "do", "return",
            "try", "catch", "finally", "switch", "case", "default",
            "break", "continue", "true", "false", "null",
            "this", "super", "new", "sche");

    private static final java.util.Set<String> TYPE_WORDS = java.util.Set.of(
            "int", "long", "float", "double", "bool", "string", "char", "void");

    private static final int PREVIEW_MAX_LINES = 80;
    private static final int PREVIEW_MAX_CHARS = 12_000;

    /** 高亮调色板键（顺序固定，供设置界面使用） */
    public static final String[] HIGHLIGHT_KEYS = {
            "comment", "string", "number", "keyword", "type", "call", "plain"
    };
    private static final String[] HIGHLIGHT_DEFAULTS = {
            "7", "a", "6", "d", "b", "e", "f"
    };

    /** 读取当前高亮调色板（颜色字母，如 "a"、"7"） */
    public static Map<String, String> loadHighlightPalette() {
        FileConfiguration cfg = ConfigUtil.getGlobalConfig();
        Map<String, String> palette = new LinkedHashMap<>();
        for (int i = 0; i < HIGHLIGHT_KEYS.length; i++) {
            String key = HIGHLIGHT_KEYS[i];
            String def = HIGHLIGHT_DEFAULTS[i];
            String raw = cfg.getString("editor.highlight." + key, def);
            palette.put(key, sanitizeColorLetter(raw, def));
        }
        return palette;
    }

    /** 保存高亮调色板（非法值回退默认） */
    public static void saveHighlightPalette(Map<String, String> values) {
        FileConfiguration cfg = ConfigUtil.getGlobalConfig();
        for (int i = 0; i < HIGHLIGHT_KEYS.length; i++) {
            String key = HIGHLIGHT_KEYS[i];
            String def = HIGHLIGHT_DEFAULTS[i];
            String raw = values == null ? null : values.get(key);
            cfg.set("editor.highlight." + key, sanitizeColorLetter(raw, def));
        }
        ConfigUtil.saveGlobalConfig(cfg);
    }

    public static String defaultHighlightColor(String key) {
        for (int i = 0; i < HIGHLIGHT_KEYS.length; i++) {
            if (HIGHLIGHT_KEYS[i].equals(key)) return HIGHLIGHT_DEFAULTS[i];
        }
        return "f";
    }

    private static String sanitizeColorLetter(String raw, String def) {
        if (raw == null) raw = def;
        raw = raw.trim();
        if (raw.startsWith("§") || raw.startsWith("&")) raw = raw.substring(1);
        if (raw.length() != 1) return def.toLowerCase();
        char c = Character.toLowerCase(raw.charAt(0));
        if (c < '0' || c > '9') {
            if (c < 'a' || c > 'f') return def.toLowerCase();
        }
        return String.valueOf(c);
    }

    /** 合法颜色/格式码字符（含颜色与格式码） */
    private static boolean isAnyColorCode(char c) {
        return COLOR_CODE_CHARS.indexOf(c) >= 0;
    }

    /** 源码位置 i 是否是 \u00a7x 颜色码的开头；返回 token 长度（7）或 0 */
    private static int colorTokenLength(String source, int i) {
        int n = source.length();
        if (i + 7 > n || source.charAt(i) != '\\') return 0;
        if (!source.regionMatches(true, i, "\\u00a7", 0, 6)) return 0;
        if (!isAnyColorCode(source.charAt(i + 6))) return 0;
        int backslashes = 0;
        for (int k = i - 1; k >= 0 && source.charAt(k) == '\\'; k--) backslashes++;
        if ((backslashes & 1) == 1) return 0;
        return 7;
    }

    /** 渲染颜色码 token：\u00a7a -> §a\u00a7a§r */
    private static void appendColorToken(StringBuilder out, String source, int i) {
        char cc = Character.toLowerCase(source.charAt(i + 6));
        out.append('§').append(cc).append(source, i, i + 7).append("§r");
    }

    /**
     * 对注释/字符串片段着色，同时把其中的颜色码 token（\u00a7a、\u00a7l 等）
     * 单独渲染成对应颜色，避免整段被统一颜色吞掉。
     */
    private static void appendWithTokens(StringBuilder out, String color, String source,
                                         int start, int end) {
        int segStart = start;
        int k = start;
        while (k < end) {
            char c = source.charAt(k);
            if (c == '\\' && k + 7 <= end && colorTokenLength(source, k) == 7) {
                if (k > segStart) appendColored(out, color, source.substring(segStart, k));
                appendColorToken(out, source, k);
                k += 7;
                segStart = k;
            } else {
                k++;
            }
        }
        if (segStart < end) appendColored(out, color, source.substring(segStart, end));
    }

    /**
     * 生成 Dialog 预览用的高亮文本（旧版 § 颜色码格式）。
     * 注释、字符串、数字、关键字、类型、函数调用分别着色，其他符号保持默认颜色。
     */
    public static String highlightForPreview(String text) {
        return highlight(text, PREVIEW_MAX_LINES, PREVIEW_MAX_CHARS);
    }

    /** 生成可编辑输入框内使用的完整高亮文本（不截断行数/字符数）。 */
    public static String highlightForEditor(String text) {
        return highlight(text, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    /** 移除 § 颜色/格式码，还原编辑器原始文本（供输入框高亮后保存/刷新使用）。 */
    public static String stripFormatting(String text) {
        if (text == null) return null;
        text = normalizeNewlines(text);
        if (text.indexOf('\u00a7') < 0) return text;
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00a7') {
                if (i + 1 < text.length()) i++;
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String highlight(String text, int maxLines, int maxChars) {
        if (text == null || text.isEmpty()) return "";
        String source = normalizeNewlines(text);
        Map<String, String> palette = loadHighlightPalette();
        String cComment = "§" + palette.get("comment");
        String cString = "§" + palette.get("string");
        String cNumber = "§" + palette.get("number");
        String cKeyword = "§" + palette.get("keyword");
        String cType = "§" + palette.get("type");
        String cCall = "§" + palette.get("call");
        String cPlain = "§" + palette.get("plain");
        int capacity = maxChars == Integer.MAX_VALUE
                ? Math.min(source.length() * 3 + 16, 1_000_000)
                : Math.min(source.length() * 2, maxChars + 512);
        StringBuilder out = new StringBuilder(capacity);
        int n = source.length();
        int i = 0;
        while (i < n) {
            char c = source.charAt(i);
            // 颜色码 token：\u00a7x -> §x\u00a7x§r（x 可以是 0-9、a-f 颜色或 k-o 格式码）
            if (c == '\\' && colorTokenLength(source, i) == 7) {
                appendColorToken(out, source, i);
                i += 7;
                continue;
            }
            // 行注释（内部颜色码仍按自身颜色渲染）
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                int end = source.indexOf('\n', i);
                if (end < 0) end = n;
                appendWithTokens(out, cComment, source, i, end);
                i = end;
                continue;
            }
            // 块注释
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                appendWithTokens(out, cComment, source, i, end);
                i = end;
                continue;
            }
            // 字符串 / 字符（内部颜色码也单独渲染）
            if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n) {
                    char d = source.charAt(j);
                    if (d == '\\' && j + 1 < n) {
                        j += 2;
                        continue;
                    }
                    if (d == c) {
                        j++;
                        break;
                    }
                    if (d == '\n') break;
                    j++;
                }
                appendWithTokens(out, cString, source, i, j);
                i = j;
                continue;
            }
            // 数字
            if (Character.isDigit(c) && (i == 0 || !isWordChar(source.charAt(i - 1)))) {
                int j = i + 1;
                while (j < n && (Character.isDigit(source.charAt(j)) || source.charAt(j) == '.')) j++;
                appendColored(out, cNumber, source.substring(i, j));
                i = j;
                continue;
            }
            // 标识符 / 关键字
            if (Character.isLetter(c) || c == '_') {
                int j = i + 1;
                while (j < n && isWordChar(source.charAt(j))) j++;
                String word = source.substring(i, j);
                String color;
                if (KEYWORDS.contains(word)) color = cKeyword;
                else if (TYPE_WORDS.contains(word)) color = cType;
                else if (nextNonSpaceIsCall(source, j)) color = cCall;
                else color = cPlain;
                appendColored(out, color, word);
                i = j;
                continue;
            }
            out.append(c);
            i++;
        }
        String result = out.toString();
        if (maxLines != Integer.MAX_VALUE) {
            // 预览太长时截断，避免对话框内容过大
            int lines = 0;
            int cut = result.length();
            for (int k = 0; k < result.length(); k++) {
                if (result.charAt(k) == '\n') {
                    lines++;
                    if (lines >= maxLines) {
                        cut = k;
                        break;
                    }
                }
            }
            if (cut < result.length()) {
                result = result.substring(0, cut) + "\n§7...";
            }
        }
        if (maxChars != Integer.MAX_VALUE && result.length() > maxChars) {
            int cutChars = maxChars;
            if (cutChars > 0 && result.charAt(cutChars - 1) == '\u00a7') cutChars--;
            result = result.substring(0, cutChars) + "§r§7...";
        }
        return result;
    }

    private static void appendColored(StringBuilder out, String color, String chunk) {
        if (chunk == null || chunk.isEmpty()) return;
        // 逐行重新着色：文本输入框内颜色码仅对当前行生效
        String[] parts = chunk.split("\n", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) out.append('\n');
            if (!parts[i].isEmpty()) out.append(color).append(parts[i]).append("§r");
        }
    }

    private static boolean nextNonSpaceIsCall(String text, int from) {
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') continue;
            return c == '(';
        }
        return false;
    }

    /** 构建可编辑的书本物品 */
    public static ItemStack buildBook(List<String> pages) {
        ItemStack book = new ItemStack(Material.WRITABLE_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        if (meta != null) {
            meta.setTitle(BOOK_TITLE);
            meta.setAuthor("HimDungeons");
            meta.setPages(pages == null || pages.isEmpty()
                    ? List.of("")
                    : new ArrayList<>(pages));
            book.setItemMeta(meta);
        }
        return book;
    }

    /**
     * 打开脚本编辑书。
     *
     * <p>Paper 26.1+ 的 {@code openBook(ItemStack)} 要求物品带
     * {@code written_book_content} 组件，可编辑的 {@code WRITABLE_BOOK} 没有该组件，
     * 会直接抛异常。因此这里先尝试直接打开，失败则把书放进背包让玩家右键打开
     * （原版编辑流程，兼容性最好）。</p>
     *
     * @return {@link #OPEN_OK} 直接打开；{@link #OPEN_GIVEN} 已放入背包；{@link #OPEN_FAIL} 失败
     */
    public static final int OPEN_FAIL = 0;
    public static final int OPEN_OK = 1;
    public static final int OPEN_GIVEN = 2;

    public static int open(Player player, String content) {
        Paginated p = paginate(content);
        ItemStack book = buildBook(p.pages);
        try {
            player.closeInventory();
            player.openBook(book);
            return OPEN_OK;
        } catch (Throwable t) {
            // 记录真实原因，便于排查（Paper 26.1 需要 written_book_content 组件）
            if (player.getServer().getPluginManager().getPlugin("HimDungeons") != null) {
                player.getServer().getPluginManager().getPlugin("HimDungeons")
                        .getLogger().warning("[HimDSL] openBook 失败，改用背包发放书本: " + t);
            }
            try {
                java.util.Map<Integer, ItemStack> left = player.getInventory().addItem(book);
                if (!left.isEmpty()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), book);
                }
                return OPEN_GIVEN;
            } catch (Throwable ignored) {
                return OPEN_FAIL;
            }
        }
    }

    /** 保存/关闭后移除背包里的编辑书本（书与笔 / 已签名书都清），避免堆积 */
    public static void removeEditorBook(Player player) {
        if (player == null) return;
        try {
            org.bukkit.inventory.PlayerInventory inv = player.getInventory();
            ItemStack[] contents = inv.getContents();
            for (int i = 0; i < contents.length; i++) {
                ItemStack it = contents[i];
                if (it == null) continue;
                Material type = it.getType();
                if (type != Material.WRITABLE_BOOK && type != Material.WRITTEN_BOOK) continue;
                BookMeta meta = (BookMeta) it.getItemMeta();
                if (meta == null) continue;
                boolean ours = BOOK_TITLE.equals(meta.getTitle())
                        || "HimDungeons".equals(meta.getAuthor());
                if (ours) {
                    inv.setItem(i, null);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 是否是脚本编辑书（按标题判定） */
    public static boolean isScriptBook(BookMeta meta) {
        return meta != null && BOOK_TITLE.equals(meta.getTitle());
    }
}