package com.him.dungeons.himdsl.runtime;

import java.util.ArrayList;
import java.util.List;

public final class HimDslTypes {
    private HimDslTypes() {}

    public static boolean isPrimitive(String raw) {
        if (raw == null) return false;
        switch (raw) {
            case "int":
            case "long":
            case "float":
            case "double":
            case "bool":
            case "string":
            case "char":
            case "void":
                return true;
            default:
                return false;
        }
    }

    public static String rawType(String text) {
        if (text == null) return null;
        String t = text.trim();
        int lt = t.indexOf('<');
        if (lt >= 0) t = t.substring(0, lt).trim();
        return t;
    }

    public static String genericBody(String text) {
        if (text == null) return null;
        int lt = text.indexOf('<');
        if (lt < 0) return null;
        int gt = text.lastIndexOf('>');
        if (gt < lt) return null;
        return text.substring(lt + 1, gt);
    }

    public static List<String> splitTypeArgs(String body) {
        List<String> out = new ArrayList<>();
        if (body == null || body.isEmpty()) return out;
        int depth = 0;
        int start = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                if (depth > 0) depth--;
            } else if (c == ',' && depth == 0) {
                out.add(body.substring(start, i));
                start = i + 1;
            }
        }
        out.add(body.substring(start));
        return out;
    }
}
