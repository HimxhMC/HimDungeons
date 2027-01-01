package com.him.dungeons.himdsl.runtime;

import org.antlr.v4.runtime.tree.ParseTree;

import java.util.*;

public class StructDef {
    public final String name;
    public final List<StructField> fields;
    public final List<StructFunction> functions;
    /** 父结构体 / 父类（脚本内多继承，Java 类只作为接口标记与函数式接口来源） */
    public final List<String> parents;
    /** 构造函数（名字与结构体同名） */
    public final List<StructFunction> constructors;
    /** 析构函数 ~Type() */
    public final StructFunction destructor;
    /** 实例初始化块（Java 风格，字段初始化之后、构造体之前执行） */
    public final List<ParseTree> initBlocks;
    /** 泛型类型参数名（仅用于类型检查，运行时不擦除） */
    public final List<String> typeParams;

    private final Map<String, StructFunction> functionIndex = new HashMap<>();
    private final Set<String> fieldNameSet = new HashSet<>();

    public StructDef(String name,
                     List<StructField> fields,
                     List<StructFunction> functions,
                     List<String> parents,
                     List<StructFunction> constructors,
                     StructFunction destructor,
                     List<ParseTree> initBlocks) {
        this(name, fields, functions, parents, constructors, destructor, initBlocks, new ArrayList<>());
    }

    public StructDef(String name,
                     List<StructField> fields,
                     List<StructFunction> functions,
                     List<String> parents,
                     List<StructFunction> constructors,
                     StructFunction destructor,
                     List<ParseTree> initBlocks,
                     List<String> typeParams) {
        this.name = name;
        this.fields = Collections.unmodifiableList(new ArrayList<>(fields));
        this.functions = Collections.unmodifiableList(new ArrayList<>(functions));
        this.parents = Collections.unmodifiableList(new ArrayList<>(parents));
        this.constructors = Collections.unmodifiableList(new ArrayList<>(constructors));
        this.destructor = destructor;
        this.initBlocks = Collections.unmodifiableList(new ArrayList<>(initBlocks));
        this.typeParams = Collections.unmodifiableList(
                new ArrayList<>(typeParams == null ? Collections.emptyList() : typeParams));
        for (StructField f : fields) fieldNameSet.add(f.name);
        for (StructFunction fn : functions) {
            if (fn.owner == null) fn.owner = name;
            functionIndex.put(fn.name, fn);
        }
        for (StructFunction c : constructors) {
            if (c.owner == null) c.owner = name;
        }
        if (destructor != null && destructor.owner == null) destructor.owner = name;
    }

    public int typeParamCount() {
        return typeParams.size();
    }

    /** 兼容旧的 2 参构造（无成员函数的结构体） */
    public StructDef(String name, List<StructField> fields) {
        this(name, fields, new ArrayList<>());
    }

    /** 兼容旧的 3 参构造 */
    public StructDef(String name, List<StructField> fields, List<StructFunction> functions) {
        this(name, fields, functions, new ArrayList<>(), new ArrayList<>(), null, new ArrayList<>());
    }

    /** 本结构体声明的函数（不含父类） */
    public StructFunction findFunction(String methodName) {
        return functionIndex.get(methodName);
    }

    /** 查找构造函数（按参数个数，优先精确匹配） */
    public StructFunction findConstructor(int argCount) {
        for (StructFunction c : constructors) {
            if (c.parameters.size() == argCount) return c;
        }
        return null;
    }

    public boolean hasField(String fieldName) {
        return fieldNameSet.contains(fieldName);
    }

    // ==================== 内嵌：字段 ====================
    public static class StructField {
        public final String type;
        public final String name;
        public StructField(String type, String name) {
            this.type = type;
            this.name = name;
        }
    }

    // ==================== 内嵌：方法 ====================
    public static class StructFunction {
        public final String name;
        public final List<String> parameters;
        public final List<String> parameterTypes;   // ★ 与 parameters 等长
        public final ParseTree body;
        public final boolean isVoid;
        public final boolean isStatic;
        public final String returnType;             // 声明返回类型
        public final boolean isConstructor;
        /** 声明该函数的结构体名（super 解析用） */
        public String owner;

        public StructFunction(String name,
                              List<String> parameters,
                              List<String> parameterTypes,
                              ParseTree body,
                              boolean isVoid,
                              boolean isStatic,
                              String returnType) {
            this(name, parameters, parameterTypes, body, isVoid, isStatic, returnType, false);
        }

        public StructFunction(String name,
                              List<String> parameters,
                              List<String> parameterTypes,
                              ParseTree body,
                              boolean isVoid,
                              boolean isStatic,
                              String returnType,
                              boolean isConstructor) {
            this(name, parameters, parameterTypes, body, isVoid, isStatic, returnType,
                    isConstructor, null);
        }

        public StructFunction(String name,
                              List<String> parameters,
                              List<String> parameterTypes,
                              ParseTree body,
                              boolean isVoid,
                              boolean isStatic,
                              String returnType,
                              boolean isConstructor,
                              String owner) {
            this.name = name;
            this.parameters = Collections.unmodifiableList(new ArrayList<>(parameters));
            this.parameterTypes = Collections.unmodifiableList(new ArrayList<>(parameterTypes));
            this.body = body;
            this.isVoid = isVoid;
            this.isStatic = isStatic;
            this.returnType = returnType;
            this.isConstructor = isConstructor;
            this.owner = owner;
        }
    }
}