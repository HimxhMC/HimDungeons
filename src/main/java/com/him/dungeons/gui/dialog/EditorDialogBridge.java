package com.him.dungeons.gui.dialog;

import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.function.Consumer;

/**
 * 编辑器 Dialog 桥接接口。实现类只会在支持 Paper Dialog API 的服务端上加载，
 * 其余服务端或旧客户端继续使用传统箱子界面。
 */
public interface EditorDialogBridge {

    /** 当前玩家是否应使用 Dialog 模式（配置开关 + 客户端协议版本） */
    boolean isActive(Player player);

    /** 以 Dialog 形式展示一个编辑器箱子页面 */
    void show(Player player, Inventory inventory);

    /** Dialog 模式下读取当前页面槽位物品；非 Dialog 模式返回 null */
    ItemStack topItem(Player player, int slot);

    /** 打开文本输入 Dialog（单行或多行） */
    void openTextInput(Player player, String title, String label, String initial,
                       boolean multiline, int maxLength,
                       String confirmLabel, String cancelLabel,
                       Consumer<String> apply, Runnable cancel);

    /** 清理玩家状态 */
    void clear(Player player);

    /** 完全关闭当前编辑界面并清理状态，供离开 GUI 操作背包后返回使用 */
    void close(Player player);

    /**
     * 打开带语法高亮预览的脚本编辑 Dialog。
     *
     * <p>由于文本输入框无法边输入边动态高亮，对话框额外提供“刷新颜色”按钮：
     * 点击后读取当前输入内容，重新调用 {@code highlighter} 生成高亮预览并重开对话框。</p>
     *
     * @param highlighter 当前编辑器文本 -> 带 § 颜色码的高亮预览文本
     */
    void openScriptEditor(Player player, String title, String label, String initial,
                          int maxLength,
                          String saveLabel, String refreshLabel, String cancelLabel,
                          java.util.function.Function<String, String> highlighter,
                          Consumer<String> apply, Runnable cancel);

    /** 打开脚本高亮颜色设置 Dialog；保存或取消后执行 back 返回脚本编辑器 */
    void openHighlightSettings(Player player, Runnable back);

    /**
     * 打开内联配置表单 Dialog：标量字段直接以输入控件渲染，复杂字段以按钮打开子编辑器。
     * 表单没有独立的保存按钮；点击底部“保存并返回”或离开本页时自动保存。
     *
     * @param fields     字段定义列表
     * @param backLabel  底部“保存并返回”按钮文字
     * @param apply      点击返回/跳转子编辑器前，把当前表单值写回工作配置
     * @param back       点击保存并返回时调用（apply 之后调用，负责写盘并返回上一级）
     */
    void openConfigForm(Player player, String title, java.util.List<ConfigFormField> fields,
                        String backLabel,
                        Consumer<java.util.Map<String, String>> apply,
                        Runnable back);

    /**
     * 带取消按钮的内联配置表单。点击取消时丢弃当前表单输入并执行 {@code cancel}，不会调用 apply。
     */
    void openConfigForm(Player player, String title, java.util.List<ConfigFormField> fields,
                        String backLabel, String cancelLabel,
                        Consumer<java.util.Map<String, String>> apply,
                        Runnable back, Runnable cancel);

    /** 以 Dialog 形式打开运行时商店界面 */
    void openShop(Player player, ShopDialogView view, ShopDialogCallback callback);
}
