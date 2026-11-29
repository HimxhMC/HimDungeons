package com.him.dungeons.himdsl.runtime;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class StructInstance {
    private final String structName;
    private final Map<String, Object> fields = new HashMap<>();
    private final Set<String> declaredFields = new HashSet<>();
    private final Map<String, String> fieldTypes = new HashMap<>();
    private volatile String scriptId;
    private volatile boolean destroyed;

    public StructInstance(String structName) {
        this.structName = structName;
    }

    public String getScriptId() { return scriptId; }
    public void setScriptId(String scriptId) { this.scriptId = scriptId; }
    public boolean isDestroyed() { return destroyed; }
    public void markDestroyed() { this.destroyed = true; }
    
    public void set(String field, Object value) {
        String t = fieldTypes.get(field);
        if (t != null) value = TypeCoerce.convert(value, t);
        fields.put(field, value);
    }
    
    public Object get(String field) {
        return fields.get(field);
    }
    
    public String getStructName() { return structName; }
    
    public void declareField(String name) {
        declaredFields.add(name);
    }
    
    /** 是否为该结构体声明过的字段（含未赋值的） */
    public boolean hasField(String name) {
        return declaredFields.contains(name) || fields.containsKey(name);
    }
    
    public void declareField(String name, String type) {
        declaredFields.add(name);
        if (type != null) fieldTypes.put(name, type);
        // 未显式赋值的字段按类型给默认值，避免 get() 返回 null 被当成“未定义”
        if (!fields.containsKey(name)) {
            fields.put(name, TypeCoerce.defaultValue(type));
        }
    }
    
    public String getFieldType(String name) { return fieldTypes.get(name); }
}