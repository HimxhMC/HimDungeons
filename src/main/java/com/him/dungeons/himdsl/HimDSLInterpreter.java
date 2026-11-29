package com.him.dungeons.himdsl;

import com.him.dungeons.himdsl.HimDslEmbedded;

import com.him.dungeons.himdsl.parser.HimDSLLexer;
import com.him.dungeons.himdsl.parser.HimDSLParser;
import com.him.dungeons.himdsl.parser.HimDSLVisitorImpl;
import com.him.dungeons.himdsl.runtime.HimDSLRuntime;
import com.him.dungeons.himdsl.runtime.Security;
import com.him.dungeons.himdsl.runtime.SecurityConfig;
import com.him.dungeons.himdsl.runtime.SecurityContext;
import com.him.dungeons.himdsl.runtime.SecurityLevel;
import org.antlr.v4.runtime.*;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public class HimDSLInterpreter {

    /** 嵌套执行深度（脚本内再调用 runScript） */
    private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);

    private final File workingDirectory;
    private final HimDSLRuntime runtime;

    public HimDSLInterpreter(File dataFolder) {
        this.workingDirectory = dataFolder;
        this.runtime = new HimDSLRuntime(dataFolder);
    }

    public File getWorkingDirectory() { return workingDirectory; }
    public HimDSLRuntime getRuntime() { return runtime; }

    /** 收集语法错误（ANTLR 默认只抛无消息的异常，玩家会看到 null） */
    private static class CollectingErrorListener extends BaseErrorListener {
        final List<String> errors = new ArrayList<>();
        @Override
        public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol,
                                int line, int charPositionInLine, String msg,
                                RecognitionException e) {
            String where = HimDslMessages.get("compile.at", "第 %line% 行第 %col% 列");
            where = where.replace("%line%", String.valueOf(line))
                         .replace("%col%", String.valueOf(charPositionInLine + 1));
            errors.add(where + ": " + (msg == null ? "未知错误" : msg));
        }
    }

    private static CollectingErrorListener attachErrors(HimDSLLexer lexer, HimDSLParser parser) {
        CollectingErrorListener listener = new CollectingErrorListener();
        lexer.removeErrorListeners();
        lexer.addErrorListener(listener);
        parser.removeErrorListeners();
        parser.addErrorListener(listener);
        return listener;
    }

    public CompileResult compile(File scriptFile) {
        try {
            String code = new String(Files.readAllBytes(scriptFile.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            HimDSLLexer lexer = new HimDSLLexer(CharStreams.fromString(code));
            CommonTokenStream tokens = new CommonTokenStream(lexer);
            HimDSLParser parser = new HimDSLParser(tokens);
            CollectingErrorListener errors = attachErrors(lexer, parser);
            parser.program();
            if (!errors.errors.isEmpty()) {
                return new CompileResult(false,
                        HimDslMessages.get("compile.syntax", "语法错误") + ": "
                                + String.join(" | ", errors.errors));
            }
            return new CompileResult(true, null);
        } catch (IOException e) {
            return new CompileResult(false, HimDslMessages.get("compile.read-fail", "文件读取失败")
                    + ": " + e.getMessage());
        } catch (Exception e) {
            String msg = e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
            return new CompileResult(false, HimDslMessages.get("compile.syntax", "语法错误")
                    + ": " + (msg == null ? e.getClass().getSimpleName() : msg));
        }
    }

    public ExecutionResult run(File scriptFile) {
        return runInternal(scriptFile, new ArrayList<>());
    }

    public ExecutionResult run(File scriptFile, String... args) {
        List<Object> argObjects = new ArrayList<>();
        if (args != null) for (String a : args) argObjects.add(a);
        return runInternal(scriptFile, argObjects);
    }

    private ExecutionResult runInternal(File scriptFile, List<Object> argObjects) {
        if (HimDslEmbedded.DEBUG_MODE) HimDslEmbedded.debug("===== run() 开始 =====");

        // ★ 计算 scriptId 与安全级别
        String scriptId = relativize(scriptFile);
        SecurityConfig cfg = Security.getConfig();
        SecurityLevel level = HimDslEmbedded.resolveLevel(scriptFile, scriptId, cfg);
        SecurityContext ctx = new SecurityContext(scriptId, level);

        // 嵌套执行（脚本里调用 runScript 再跑别的脚本）时，保存调用方状态
        final boolean nested = DEPTH.get() > 0;
        final java.util.Map<String, java.util.List<com.him.dungeons.himdsl.runtime.FunctionDef>> savedFns =
                nested ? runtime.snapshotFunctions() : null;
        final java.util.Map<String, String> savedImports = nested ? com.him.dungeons.himdsl.runtime.ImportRegistry.snapshot() : null;
        final SecurityContext savedCtx = nested ? Security.currentContext() : null;

        if (!nested) {
            runtime.functions.clear();
        }
        // 每次运行都清空，嵌套结束后再恢复调用方的表
        runtime.functions.clear();
        runtime.clearStructs();
        runtime.clearEventCache();
        runtime.clearUserEnums();
        com.him.dungeons.himdsl.runtime.ImportRegistry.clear();

        DEPTH.set(DEPTH.get() + 1);
        Security.clearWarnings();
        Security.set(ctx);
        try {
            String code = new String(Files.readAllBytes(scriptFile.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            if (HimDslEmbedded.CODE_MODE) {
                HimDslEmbedded.info(HimDslMessages.get("debug.source", "脚本内容:") + "\n" + code);
            } else if (HimDslEmbedded.DEBUG_MODE) {
                HimDslEmbedded.debug(HimDslMessages.get("debug.source", "脚本内容:") + "\n" + code);
            }

            HimDSLLexer lexer = new HimDSLLexer(CharStreams.fromString(code));
            CommonTokenStream tokens = new CommonTokenStream(lexer);
            HimDSLParser parser = new HimDSLParser(tokens);
            CollectingErrorListener errors = attachErrors(lexer, parser);
            ParseTree tree = parser.program();
            if (!errors.errors.isEmpty()) {
                String msg = String.join(" | ", errors.errors);
                org.bukkit.Bukkit.getLogger().warning(
                        "[HimDSL] 脚本 " + scriptId + " 编译失败：" + msg);
                return new ExecutionResult(false,
                        HimDslMessages.get("compile.syntax", "语法错误") + ": " + msg);
            }
            if (HimDslEmbedded.DEBUG_MODE)
                HimDslEmbedded.debug("解析树生成成功，根节点: " + tree.getClass().getSimpleName());

            HimDSLVisitorImpl visitor = new HimDSLVisitorImpl(runtime);
            visitor.collectDefinitions(tree);
            if (HimDslEmbedded.DEBUG_MODE)
                HimDslEmbedded.debug("已注册函数: " + runtime.functions.keySet());

            visitor.executeMain(argObjects);
            if (HimDslEmbedded.DEBUG_MODE) HimDslEmbedded.debug("executeMain 完成");

            return new ExecutionResult(true, null);
        } catch (Throwable e) {
            // ★ 出错：WARNING + 中止 + 清理该脚本注册的所有资源
            String raw = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            String msg = HimDslMessages.localize(raw);
            runtime.resources.clear(scriptId);
            org.bukkit.Bukkit.getLogger().warning(HimDslMessages.fmt("run.failed",
                    "脚本 %1 执行失败，已中止并清理资源：%2", scriptId, msg));
            if (HimDslEmbedded.DEBUG_MODE) e.printStackTrace();
            return new ExecutionResult(false, HimDslMessages.get("run.error", "执行错误") + ": " + msg);
        } finally {
            DEPTH.set(DEPTH.get() - 1);
            if (nested) {
                // 恢复调用方的函数表 / import 表 / 安全上下文
                runtime.restoreFunctions(savedFns);
                if (savedImports != null) com.him.dungeons.himdsl.runtime.ImportRegistry.restore(savedImports);
                Security.set(savedCtx);
            } else {
                // 调用结构体析构函数（~Type），再清理安全上下文
                try {
                    HimDSLVisitorImpl.destroyAll(runtime, scriptId);
                } catch (Throwable ignored) {
                }
                Security.clear();
            }
        }
    }

    /** 相对 dataFolder 的路径（用 / 归一） */
    private String relativize(File f) {
        try {
            String base = workingDirectory.getCanonicalPath();
            String path = f.getCanonicalPath();
            if (path.startsWith(base)) {
                String rel = path.substring(base.length());
                if (rel.startsWith(File.separator)) rel = rel.substring(1);
                return rel.replace(File.separatorChar, '/');
            }
            return f.getName();
        } catch (Exception e) {
            return f.getName();
        }
    }

    public static class CompileResult {
        private final boolean success;
        private final String errorMessage;
        public CompileResult(boolean success, String errorMessage) {
            this.success = success;
            this.errorMessage = errorMessage;
        }
        public boolean isSuccess() { return success; }
        public String getErrorMessage() { return errorMessage; }
    }

    public static class ExecutionResult {
        private final boolean success;
        private final String errorMessage;
        public ExecutionResult(boolean success, String errorMessage) {
            this.success = success;
            this.errorMessage = errorMessage;
        }
        public boolean isSuccess() { return success; }
        public String getErrorMessage() { return errorMessage; }
    }
}