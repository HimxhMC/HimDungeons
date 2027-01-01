package com.him.dungeons.gui.dialog;

import java.util.List;

/**
 * Dialog 内联配置表单字段描述。由编辑器在 Dialog 模式下构造并交给桥接层渲染。
 */
public final class ConfigFormField {

    public enum Kind { BOOL, INT, TEXT, ENUM, ACTION }

    public final String key;
    public final String path;
    public final String label;
    public final Kind kind;
    public final String current;
    public final boolean boolValue;
    public final List<String> options;
    public final List<String> optionLabels;
    public final String tooltip;
    public final Runnable action;

    private ConfigFormField(String key, String path, String label, Kind kind,
                            String current, boolean boolValue,
                            List<String> options, List<String> optionLabels,
                            String tooltip, Runnable action) {
        this.key = key;
        this.path = path;
        this.label = label;
        this.kind = kind;
        this.current = current;
        this.boolValue = boolValue;
        this.options = options;
        this.optionLabels = optionLabels;
        this.tooltip = tooltip;
        this.action = action;
    }

    public static ConfigFormField bool(String key, String path, String label, boolean value) {
        return new ConfigFormField(key, path, label, Kind.BOOL,
                Boolean.toString(value), value, null, null, null, null);
    }

    public static ConfigFormField number(String key, String path, String label, long value) {
        return new ConfigFormField(key, path, label, Kind.INT,
                Long.toString(value), false, null, null, null, null);
    }

    public static ConfigFormField text(String key, String path, String label, String value) {
        return new ConfigFormField(key, path, label, Kind.TEXT,
                value == null ? "" : value, false, null, null, null, null);
    }

    public static ConfigFormField option(String key, String path, String label, String current,
                                         List<String> options, List<String> optionLabels) {
        return new ConfigFormField(key, path, label, Kind.ENUM,
                current, false, options, optionLabels, null, null);
    }

    public static ConfigFormField action(String key, String path, String label,
                                         String tooltip, Runnable action) {
        return new ConfigFormField(key, path, label, Kind.ACTION,
                null, false, null, null, tooltip, action);
    }
}
