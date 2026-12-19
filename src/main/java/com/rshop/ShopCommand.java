package com.rshop;

import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class ShopCommand implements CommandExecutor, TabCompleter {

    private final RShop plugin;

    public ShopCommand(RShop plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // Stand-alone /addhanditem <shop> <price>
        if (command.getName().equalsIgnoreCase("addhanditem")) {
            addHandItem(sender, args);
            return true;
        }

        if (args.length == 0) {
            openMain(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);

        switch (sub) {
            case "reload" -> {
                if (!sender.hasPermission("shop.reload")) { plugin.send(sender, "no-permission"); return true; }
                plugin.loadAll();
                plugin.send(sender, "reload-success");
            }
            case "edit" -> {
                if (!(sender instanceof Player p)) { plugin.send(sender, "player-only"); return true; }
                if (!p.hasPermission("shop.edit")) { plugin.send(p, "no-permission"); return true; }
                Menus.clearSelection(p);
                Menus.openMain(p, true);
            }
            case "addhanditem" -> addHandItem(sender, rest);
            case "removeitem" -> removeItem(sender, rest);
            case "addshop" -> addShop(sender, rest);
            case "removeshop" -> removeShop(sender, rest);
            default -> {
                if (!(sender instanceof Player p)) { plugin.send(sender, "player-only"); return true; }
                if (!p.hasPermission("shop.use")) { plugin.send(p, "no-permission"); return true; }
                if (sub.equals(plugin.shardsCfg().getString("command", "shards").toLowerCase(Locale.ROOT))) {
                    Menus.openShards(p);
                    return true;
                }
                Category c = plugin.getConfig().getBoolean("command-shops", true) ? plugin.category(sub) : null;
                if (c == null) {
                    plugin.send(p, "shop-unavailable");
                    return true;
                }
                Menus.openCategory(p, c, 1);
            }
        }
        return true;
    }

    private void openMain(CommandSender sender) {
        if (!(sender instanceof Player p)) { plugin.send(sender, "player-only"); return; }
        if (!p.hasPermission("shop.use")) { plugin.send(p, "no-permission"); return; }
        Menus.openMain(p);
    }

    /* ------------------------------------------------ /addhanditem <shop> <price> */

    private void addHandItem(CommandSender sender, String[] a) {
        if (!(sender instanceof Player p)) { plugin.send(sender, "player-only"); return; }
        if (!p.hasPermission("shop.add")) { plugin.send(p, "no-permission"); return; }
        if (a.length < 2) { plugin.send(p, "addhanditem-usage"); return; }

        Category c = plugin.category(a[0]);
        if (c == null) { plugin.send(p, "addhanditem-shop-not-exist", "shop", a[0]); return; }

        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand == null || hand.getType().isAir()) { plugin.send(p, "addhanditem-no-item"); return; }

        double price;
        try {
            price = Double.parseDouble(a[1]);
        } catch (NumberFormatException ex) {
            plugin.send(p, "addhanditem-invalid-price");
            return;
        }
        if (Double.isNaN(price) || Double.isInfinite(price) || price < 0) {
            plugin.send(p, "addhanditem-invalid-price");
            return;
        }

        try {
            int[] pos = c.addAuto(hand, price);   // slot + page are picked automatically
            plugin.sound(p, "add-item-sound");
            plugin.send(p, "addhanditem-success", "shop", c.key(),
                    "page", String.valueOf(pos[0]), "slot", String.valueOf(pos[1]));
        } catch (Exception ex) {
            plugin.sound(p, "failed-sound");
            plugin.send(p, "addhanditem-failed", "error", String.valueOf(ex.getMessage()));
        }
    }

    /* ------------------------------------------------ /shop removeitem <shop> <slot> [page] */

    private void removeItem(CommandSender sender, String[] a) {
        if (!sender.hasPermission("shop.remove")) { plugin.send(sender, "no-permission"); return; }
        if (a.length < 2) { plugin.send(sender, "removeitem-usage"); return; }

        Category c = plugin.category(a[0]);
        if (c == null) { plugin.send(sender, "removeitem-shop-not-exist"); return; }

        int slot, page = 1;
        try {
            slot = Integer.parseInt(a[1]);
        } catch (NumberFormatException ex) {
            plugin.send(sender, "removeitem-invalid-slot");
            return;
        }
        if (slot < 0 || slot >= c.rows() * 9) { plugin.send(sender, "removeitem-invalid-slot"); return; }
        if (a.length >= 3) {
            try {
                page = Integer.parseInt(a[2]);
            } catch (NumberFormatException ex) {
                plugin.send(sender, "removeitem-invalid-page");
                return;
            }
            if (page < 1) { plugin.send(sender, "removeitem-invalid-page"); return; }
        }

        try {
            if (c.remove(page, slot)) {
                plugin.send(sender, "removeitem-success", "shop", c.key(), "slot", String.valueOf(slot), "page", String.valueOf(page));
            } else {
                plugin.send(sender, "removeitem-item-not-found", "shop", c.key(), "slot", String.valueOf(slot), "page", String.valueOf(page));
            }
        } catch (Exception ex) {
            plugin.send(sender, "removeitem-failed", "error", String.valueOf(ex.getMessage()));
        }
    }

    /* ------------------------------------------------ /shop addshop <name> <slot> <item> <displayname> <guiname> */

    private void addShop(CommandSender sender, String[] a) {
        if (!sender.hasPermission("shop.addshop")) { plugin.send(sender, "no-permission"); return; }
        if (a.length < 5) { plugin.send(sender, "addshop-usage"); return; }

        String name = a[0].toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_-]+")) { plugin.send(sender, "addshop-failed", "error", "invalid name"); return; }
        File file = new File(plugin.getDataFolder(), "shops/" + name + ".yml");
        if (plugin.category(name) != null || file.exists()) {
            plugin.send(sender, "addshop-already-exists", "name", name);
            return;
        }

        YamlConfiguration main = plugin.mainGui();
        int mainRows = Math.max(1, Math.min(6, main.getInt("main-menu.rows", 3)));
        int slot;
        try {
            slot = Integer.parseInt(a[1]);
        } catch (NumberFormatException ex) {
            plugin.send(sender, "addshop-invalid-slot");
            return;
        }
        if (slot < 0 || slot >= mainRows * 9) { plugin.send(sender, "addshop-invalid-slot"); return; }

        Material mat = Material.matchMaterial(a[2]);
        if (mat == null || !mat.isItem()) { plugin.send(sender, "addshop-invalid-material", "material", a[2]); return; }

        String display = a[3].replace('_', ' ');
        String guiName = a[4].replace('_', ' ');

        try {
            // 1) category file
            YamlConfiguration cat = new YamlConfiguration();
            cat.set("rows", 3);
            cat.set("pages", 1);
            cat.set("auto-slots", "1-7,9-17,20-25");
            cat.set("back-button.displayname", "&#FF0000ʙᴀᴄᴋ");
            cat.set("back-button.material", "RED_STAINED_GLASS_PANE");
            cat.set("back-button.slot", 18);
            cat.set("back-button.lore", List.of("&fClick to return"));
            cat.set("icons.previous-page-slot", 18);
            cat.set("icons.previous-page.material", "ARROW");
            cat.set("icons.previous-page.displayname", "&#00fc88ᴘʀᴇᴠɪᴏᴜѕ");
            cat.set("icons.previous-page.lore", List.of("&fClick to go to the previous page"));
            cat.set("icons.next-page-slot", 26);
            cat.set("icons.next-page.material", "ARROW");
            cat.set("icons.next-page.displayname", "&#00fc88ɴᴇxᴛ");
            cat.set("icons.next-page.lore", List.of("&fClick to go to the next page"));
            cat.createSection("items");
            cat.save(file);

            // 2) main menu entry
            File mainFile = new File(plugin.getDataFolder(), "gui/maingui.yml");
            YamlConfiguration mg = YamlConfiguration.loadConfiguration(mainFile);
            String p = "main-menu.categories." + name;
            mg.set(p + ".displayname", display);
            mg.set(p + ".material", mat.name());
            mg.set(p + ".action", name);
            mg.set(p + ".slot", slot);
            mg.set(p + ".command", "");
            mg.set(p + ".lore", List.of("&fClick to view the " + guiName + " shop"));
            mg.save(mainFile);

            // 3) title in config.yml
            plugin.getConfig().set("gui-titles." + name, "&8ᴄᴇʟᴇѕᴛɪᴄ ѕʜᴏᴘ - " + guiName + " %page%");
            plugin.saveConfig();

            plugin.loadAll();
            plugin.send(sender, "addshop-success", "name", name);
        } catch (Exception ex) {
            plugin.send(sender, "addshop-failed", "error", String.valueOf(ex.getMessage()));
        }
    }

    /* ------------------------------------------------ /shop removeshop <slot> */

    private void removeShop(CommandSender sender, String[] a) {
        if (!sender.hasPermission("shop.removeshop")) { plugin.send(sender, "no-permission"); return; }
        if (a.length < 1) { plugin.send(sender, "removeshop-usage"); return; }

        int slot;
        try {
            slot = Integer.parseInt(a[0]);
        } catch (NumberFormatException ex) {
            plugin.send(sender, "removeshop-invalid-slot");
            return;
        }

        try {
            File mainFile = new File(plugin.getDataFolder(), "gui/maingui.yml");
            YamlConfiguration mg = YamlConfiguration.loadConfiguration(mainFile);
            ConfigurationSection cats = mg.getConfigurationSection("main-menu.categories");
            String found = null;
            if (cats != null) {
                for (String k : cats.getKeys(false)) {
                    if (cats.getInt(k + ".slot", -1) == slot) { found = k; break; }
                }
            }
            if (found == null) {
                plugin.send(sender, "removeshop-no-shop-found", "slot", String.valueOf(slot));
                return;
            }
            mg.set("main-menu.categories." + found, null);
            mg.save(mainFile);

            // keep a backup instead of deleting the category file
            File f = new File(plugin.getDataFolder(), "shops/" + found + ".yml");
            if (f.exists()) {
                Files.move(f.toPath(), new File(plugin.getDataFolder(), "shops/" + found + ".yml.bak").toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            plugin.loadAll();
            plugin.send(sender, "removeshop-success", "slot", String.valueOf(slot));
        } catch (Exception ex) {
            plugin.send(sender, "removeshop-failed", "error", String.valueOf(ex.getMessage()));
        }
    }

    /* ------------------------------------------------ tab completion */

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        boolean standalone = command.getName().equalsIgnoreCase("addhanditem");

        if (standalone) {
            if (args.length == 1) out.addAll(plugin.categories().keySet());
            else if (args.length == 2) out.add("<price>");
            return filter(out, args[args.length - 1]);
        }

        if (args.length == 1) {
            if (sender.hasPermission("shop.reload")) out.add("reload");
            if (sender.hasPermission("shop.edit")) out.add("edit");
            if (sender.hasPermission("shop.add")) out.add("addhanditem");
            if (sender.hasPermission("shop.remove")) out.add("removeitem");
            if (sender.hasPermission("shop.addshop")) out.add("addshop");
            if (sender.hasPermission("shop.removeshop")) out.add("removeshop");
            if (plugin.getConfig().getBoolean("command-shops", true)) out.addAll(plugin.categories().keySet());
            if (plugin.shardsEnabled()) out.add(plugin.shardsCfg().getString("command", "shards"));
        } else {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (args.length == 2 && (sub.equals("addhanditem") || sub.equals("removeitem"))) out.addAll(plugin.categories().keySet());
            else if (args.length == 3 && sub.equals("addhanditem")) out.add("<price>");
            else if (args.length == 3 && sub.equals("removeitem")) out.add("<slot>");
            else if (args.length == 4 && sub.equals("removeitem")) out.add("[page]");
        }
        return filter(out, args[args.length - 1]);
    }

    private static List<String> filter(List<String> in, String prefix) {
        List<String> res = new ArrayList<>();
        for (String s : in) if (s.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) res.add(s);
        return res;
    }
}
