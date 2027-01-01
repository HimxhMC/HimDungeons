package com.him.dungeons.himdsl;

import com.him.dungeons.util.LanguageManager;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 内置 HimDSL 的消息 i18n 入口。
 *
 * <p>所有面向玩家/控制台的提示都走 {@code lang/<code>.yml} 的 {@code himdsl.*} 节点，
 * 未翻译时回退到英文默认值，避免出现 Missing lang key。</p>
 *
 * <p>{@link #localize(String)} 在解释器出口统一做一次「中文原文 → 本地化」映射，
 * 这样散落在 70 多个 throw 点里的错误信息无需逐个改造也能翻译。</p>
 */
public final class HimDslMessages {

    private HimDslMessages() {}

    public static String get(String key, String fallback) {
        String v = LanguageManager.getGlobal("himdsl." + key, "\u0000");
        if (v == null || v.isEmpty() || v.charAt(0) == '\u0000') return fallback;
        return v;
    }

    /** 取本地化模板并按 %1/%2… 填参 */
    public static String fmt(String key, String fallback, Object... args) {
        String s = get(key, fallback);
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                s = s.replace("%" + (i + 1), String.valueOf(args[i]));
            }
        }
        return s;
    }

    // ==================== 统一出口翻译 ====================

    private record Rule(Pattern pattern, String key, String fallback) {}

    private static final List<Rule> RULES = new ArrayList<>();

    private static void rule(String regex, String key, String fallback) {
        RULES.add(new Rule(Pattern.compile(regex), key, fallback));
    }

    static {
        rule("变量 (.+?) 未定义或为 null", "error.var-null", "变量 %1 未定义或为 null");
        rule("变量 (.+?) 未定义", "error.var-undefined", "变量 %1 未定义");
        rule("未定义函数或者参数不匹配: (.+)", "error.func-mismatch", "未定义函数或者参数不匹配: %1");
        rule("未定义函数: (.+)", "error.func-undefined", "未定义函数: %1");
        rule("结构体 (.+?) 没有方法: (.+)", "error.struct-no-method", "结构体 %1 没有方法: %2");
        rule("结构体 (.+?) 没有接受 (\\d+) 个参数的构造函数",
                "error.struct-no-ctor", "结构体 %1 没有接受 %2 个参数的构造函数");
        rule("结构体 (.+?) 已存在", "error.struct-exists", "结构体 %1 已存在");
        rule("未注册的结构体: (.+)", "error.struct-unregistered", "未注册的结构体: %1");
        rule("找不到类: (.+)", "error.class-not-found", "找不到类: %1");
        rule("父结构体没有方法: (.+)", "error.super-no-method", "父结构体没有方法: %1");
        rule("父结构体没有接受 (\\d+) 个参数的构造函数",
                "error.super-no-ctor", "父结构体没有接受 %1 个参数的构造函数");
        rule("this 只能在结构体的方法 / 构造函数中使用", "error.this-outside",
                "this 只能在结构体的方法 / 构造函数中使用");
        rule("super 只能在结构体的方法 / 构造函数中使用", "error.super-outside",
                "super 只能在结构体的方法 / 构造函数中使用");
        rule("this\\(\\.\\.\\.\\) 只能在结构体构造函数中使用", "error.this-ctor-only",
                "this(...) 只能在结构体构造函数中使用");
        rule("super\\(\\.\\.\\.\\) 只能在结构体构造函数中使用", "error.super-ctor-only",
                "super(...) 只能在结构体构造函数中使用");
        rule("数组索引越界: (.+?)，大小: (\\d+)", "error.index-oob",
                "数组索引越界: %1，大小: %2");
        rule("列表索引越界: (.+?)，大小: (\\d+)", "error.index-oob",
                "数组索引越界: %1，大小: %2");
        rule("字符串索引越界: (.+?)，长度: (\\d+)", "error.str-index-oob",
                "字符串索引越界: %1，长度: %2");
        rule("字段不存在: (.+)", "error.field-missing", "字段不存在: %1");
        rule("无法访问 null 对象的字段: (.+)", "error.null-field",
                "无法访问 null 对象的字段: %1");
        rule("无法调用null对象的方法", "error.null-method", "无法调用 null 对象的方法");
        rule("未找到 0 参 main 函数", "error.no-main", "未找到 0 参 main 函数");
        rule("无法调用函数，因为 primary 不是标识符", "error.no-callee",
                "无法调用函数，因为 primary 不是标识符");
        rule("无法在非结构体/引用上设置字段: (.+)", "error.field-set-target",
                "无法在非结构体/引用上设置字段: %1");
        rule("无法在非结构体/引用上访问字段: (.+)", "error.field-get-target",
                "无法在非结构体/引用上访问字段: %1");
        rule("无法将 (.+?) 强制转换为 (.+)", "error.cast-failed",
                "无法将 %1 强制转换为 %2");
        rule("不能强制转换为 void", "error.cast-void", "不能强制转换为 void");
        rule("未知的类型: (.+)", "error.unknown-type", "未知的类型: %1");
        rule("缺少类型名: (.+)", "error.missing-type", "缺少类型名: %1");
        rule("void 不能用于此处: (.+)", "error.void-invalid", "void 不能用于此处: %1");
        rule("泛型类型参数不能是基本类型: (.+)", "error.primitive-in-type-arg",
                "泛型类型参数不能是基本类型: %1");
        rule("此处不能使用基本类型: (.+)", "error.primitive-not-allowed",
                "此处不能使用基本类型: %1");
        rule("基本类型不支持泛型参数: (.+)", "error.primitive-generic",
                "基本类型不支持泛型参数: %1");
        rule("类型变量 (.+?) 不能带泛型参数", "error.typevar-generic",
                "类型变量 %1 不能带泛型参数");
        rule("泛型类型缺少类型参数（<> 只能用于 new 表达式）: (.+)", "error.diamond-only-new",
                "泛型类型缺少类型参数（<> 只能用于 new 表达式）: %1");
        rule("(.+?) (.+?) 不是泛型类型，不能使用 <>", "error.not-generic-diamond",
                "%1 %2 不是泛型类型，不能使用 <>");
        rule("(.+?) (.+?) 不是泛型类型，不能带泛型参数: (.+)", "error.not-generic",
                "%1 %2 不是泛型类型，不能带泛型参数: %3");
        rule("(.+?) (.+?) 需要 (\\d+) 个泛型参数，实际 (\\d+) 个", "error.generic-arity",
                "%1 %2 需要 %3 个泛型参数，实际 %4 个");
        rule("泛型参数不能为空: (.+)", "error.type-arg-empty", "泛型参数不能为空: %1");
        rule("通配符缺少上界类型: \\? extends", "error.wildcard-missing-extends",
                "通配符缺少上界类型: ? extends");
        rule("通配符缺少下界类型: \\? super", "error.wildcard-missing-super",
                "通配符缺少下界类型: ? super");
        rule("非法的泛型通配符: (.+)", "error.wildcard-invalid", "非法的泛型通配符: %1");
        rule("重复的类型参数: (.+)", "error.type-param-dup", "重复的类型参数: %1");
        rule("结构体不能继承基本类型: (.+)", "error.struct-extends-primitive",
                "结构体不能继承基本类型: %1");
        rule("结构体不能继承类型变量: (.+)", "error.struct-extends-typevar",
                "结构体不能继承类型变量: %1");

        // ---------- 调试日志 ----------
        rule("===== run\\(\\) 开始 =====", "debug.run-start", "===== run() 开始 =====");
        rule("脚本内容:", "debug.source", "脚本内容:");
        rule(">>> visitProgram 进入，import 数量: (\\d+), structDef 数量: (\\d+), declaration 数量: (\\d+), functionDef 数量: (\\d+)",
                "debug.program-enter",
                ">>> visitProgram 进入，import 数量: %1, structDef 数量: %2, declaration 数量: %3, functionDef 数量: %4");
        rule("<<< visitProgram 退出", "debug.program-exit", "<<< visitProgram 退出");
        rule("import 通配包: (.+)", "debug.import-wild", "import 通配包: %1");
        rule("注册结构体: (.+?)，字段 (\\d+)，方法 (\\d+)，构造 (\\d+)，父 (.+)",
                "debug.struct-reg", "注册结构体: %1，字段 %2，方法 %3，构造 %4，父 %5");
        rule("遇到函数定义: (.+)", "debug.func-def", "遇到函数定义: %1");
        rule("已注册函数 (.+?)/(\\d+)，当前同名重载数: (\\d+)",
                "debug.func-reg", "已注册函数 %1/%2，当前同名重载数: %3");
        rule("已注册函数: (.+)", "debug.funcs", "已注册函数: %1");
        rule("解析树生成成功，根节点: (.+)", "debug.tree-ok", "解析树生成成功，根节点: %1");
        rule("解析数字 \\(int\\): (.+)", "debug.num-int", "解析数字 (int): %1");
        rule("解析数字 \\(double\\): (.+)", "debug.num-double", "解析数字 (double): %1");
        rule("ANTLR 解析字符串: (.+)", "debug.str", "ANTLR 解析字符串: %1");
        rule("变量声明: (.+?) = (.+?) \\(声明类型: (.+?), 实际类型: (.+?)\\)",
                "debug.var-decl", "变量声明: %1 = %2 (声明类型: %3, 实际类型: %4)");
        rule("读取变量 (.+?) = (.+)", "debug.read-var", "读取变量 %1 = %2");
        rule("进入 block，语句数量: (\\d+)", "debug.block-enter", "进入 block，语句数量: %1");
        rule("退出 block", "debug.block-exit", "退出 block");
        rule("执行语句 #(\\d+), 类型: (.+)", "debug.stmt-exec", "执行语句 #%1, 类型: %2");
        rule("visitStatement 进入: (.+)", "debug.stmt-enter", "visitStatement 进入: %1");
        rule("变量 (.+?) 未定义", "error.var-undefined", "变量 %1 未定义");
    }

    /** 把解释器抛出的中文错误翻译成当前语言；未命中规则时原样返回 */
    public static String localize(String msg) {
        if (msg == null || msg.isEmpty()) return msg;
        for (Rule r : RULES) {
            Matcher m = r.pattern.matcher(msg);
            if (m.matches()) {
                String t = get(r.key, r.fallback);
                for (int i = 1; i <= m.groupCount(); i++) {
                    t = t.replace("%" + i, m.group(i));
                }
                return t;
            }
        }
        return msg;
    }
}