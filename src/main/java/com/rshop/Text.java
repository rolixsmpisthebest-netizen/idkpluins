package com.rshop;

import org.bukkit.ChatColor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Colour + slot-spec helpers. */
public final class Text {
    private static final Pattern HEX = Pattern.compile("&#([A-Fa-f0-9]{6})");

    private Text() {}

    /** Translates &a style codes and &#RRGGBB hex codes. */
    public static String color(String in) {
        if (in == null) return "";
        Matcher m = HEX.matcher(in);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            StringBuilder r = new StringBuilder("\u00A7x");
            for (char c : m.group(1).toCharArray()) r.append('\u00A7').append(c);
            m.appendReplacement(sb, Matcher.quoteReplacement(r.toString()));
        }
        m.appendTail(sb);
        return ChatColor.translateAlternateColorCodes('&', sb.toString());
    }

    public static List<String> color(List<String> in) {
        List<String> out = new ArrayList<>();
        for (String s : in) out.add(color(s));
        return out;
    }

    /** Parses "0-8,9-17,22" into a list of slots (bounded by size). */
    public static List<Integer> slots(String spec, int size) {
        List<Integer> out = new ArrayList<>();
        if (spec == null || spec.isBlank()) return out;
        for (String part : spec.split(",")) {
            part = part.trim();
            if (part.isEmpty()) continue;
            try {
                if (part.contains("-")) {
                    String[] p = part.split("-", 2);
                    int a = Integer.parseInt(p[0].trim());
                    int b = Integer.parseInt(p[1].trim());
                    for (int i = Math.min(a, b); i <= Math.max(a, b); i++) {
                        if (i >= 0 && i < size && !out.contains(i)) out.add(i);
                    }
                } else {
                    int i = Integer.parseInt(part);
                    if (i >= 0 && i < size && !out.contains(i)) out.add(i);
                }
            } catch (NumberFormatException ignored) {
                // skip bad part
            }
        }
        return out;
    }

    public static String pretty(String materialName) {
        String[] words = materialName.toLowerCase().split("_");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }
}
