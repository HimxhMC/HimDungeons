package com.him.dungeons.gui.script;

import com.him.dungeons.util.ConfigUtil;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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