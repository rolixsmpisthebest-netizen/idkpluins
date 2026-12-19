package com.rshop;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/** Reflection bridge to PlayerPoints (used as the "shards" balance). */
public final class ShardBridge {
    private ShardBridge() {}

    private static Object api() {
        Plugin pp = Bukkit.getPluginManager().getPlugin("PlayerPoints");
        if (pp == null || !pp.isEnabled()) return null;
        try {
            return pp.getClass().getMethod("getAPI").invoke(pp);
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean available() { return api() != null; }

    public static int look(Player p) {
        Object api = api();
        if (api == null) return 0;
        try {
            Object r = api.getClass().getMethod("look", UUID.class).invoke(api, p.getUniqueId());
            return r instanceof Number ? ((Number) r).intValue() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public static boolean take(Player p, int amount) {
        Object api = api();
        if (api == null) return false;
        try {
            Object r = api.getClass().getMethod("take", UUID.class, int.class).invoke(api, p.getUniqueId(), amount);
            return r instanceof Boolean && (Boolean) r;
        } catch (Exception e) {
            return false;
        }
    }
}
