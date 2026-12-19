package com.him.dungeons.provider;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 适配器用的极简字符串级 JSON 读写（不引入 Gson）。
 *
 * <p>只处理“扁平对象”：值为字符串 / 数字 / 布尔 / null。用于在
 * {@code ItemProvider#saveBlock} 与 {@code #placeFromJson} 之间传递少量字段。</p>
 */
public final class ProviderJson {

    private ProviderJson() {}

    public static String toJson(Map<String, String> data) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> e : data.entrySet()) {
            if (e.getValue() == null) continue;
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append(escape(e.getKey())).append("\":\"")
                    .append(escape(e.getValue())).append('"');
        }
        return sb.append('}').toString();
    }

    public static String escape(String s) {
        if (s == null) return "";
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

    /** 解析扁平 JSON 对象；失败返回 null */
    public static Map<String, String> parse(String json) {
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
            i = readString(json, i, key);
            if (i < 0) return null;
            i = skipWs(json, i);
            if (i >= n || json.charAt(i) != ':') return null;
            i = skipWs(json, i + 1);
            if (i >= n) return null;

            if (json.charAt(i) == '"') {
                StringBuilder val = new StringBuilder();
                i = readString(json, i, val);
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

    private static int readString(String s, int i, StringBuilder out) {
        int n = s.length();
        i++;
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
}
