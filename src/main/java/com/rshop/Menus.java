package com.rshop;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** All inventory GUIs of the shop. */
public final class Menus {
    private Menus() {}

    private static RShop pl() { return RShop.get(); }

    /* ------------------------------------------------------------ helpers */

    public abstract static class ShopHolder implements InventoryHolder {
        protected Inventory inventory;
        /** Set by the listener right before click(). */
        public ClickType clickType = ClickType.LEFT;

        @Override
        public Inventory getInventory() { return inventory; }

        public abstract void click(Player p, int slot);
    }

    private static int rows(int r) { return Math.max(1, Math.min(6, r)); }

    private static String rep(String in, Map<String, String> ph) {
        if (in == null) return "";
        String out = in;
        if (ph != null) for (Map.Entry<String, String> e : ph.entrySet()) out = out.replace(e.getKey(), e.getValue());
        return out;
    }

    private static ItemStack icon(ConfigurationSection s, Map<String, String> ph) {
        Material m = Category.material(rep(s.getString("material", "STONE"), ph), Material.STONE);
        ItemStack it = new ItemStack(m, Math.max(1, Math.min(64, s.getInt("amount", 1))));
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            String dn = s.getString("displayname");
            if (dn != null) meta.setDisplayName(Text.color(rep(dn, ph)));
            List<String> lore = s.getStringList("lore");
            if (!lore.isEmpty()) {
                List<String> out = new ArrayList<>();
                for (String l : lore) out.add(Text.color(rep(l, ph)));
                meta.setLore(out);
            }
            if (s.getBoolean("glow", false)) meta.setEnchantmentGlintOverride(true);
            it.setItemMeta(meta);
        }
        return it;
    }

    private static ItemStack iconOrDefault(ConfigurationSection s, Material m, String name) {
        if (s != null) return icon(s, null);
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(Text.color(name));
            it.setItemMeta(meta);
        }
        return it;
    }

    private static void fill(Inventory inv, ConfigurationSection f) {
        if (f == null || !f.getBoolean("enabled", false)) return;
        Material m = Category.material(f.getString("material", "BLACK_STAINED_GLASS_PANE"), Material.BLACK_STAINED_GLASS_PANE);
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(Text.color(f.getString("display-name", " ")));
            it.setItemMeta(meta);
        }
        for (int s : Text.slots(f.getString("slots", "0-" + (inv.getSize() - 1)), inv.getSize())) inv.setItem(s, it.clone());
    }

    private static String title(String key, String fallback, Map<String, String> ph) {
        return Text.color(rep(pl().getConfig().getString("gui-titles." + key, fallback), ph));
    }

    /* ------------------------------------------------------------ editor selection */

    private record Selection(String category, String itemKey) {}

    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    public static void clearSelection(Player p) { SELECTIONS.remove(p.getUniqueId()); }

    private static String editSuffix() {
        return Text.color(pl().getConfig().getString("gui-titles.edit-suffix", " &c(ᴇᴅɪᴛ)"));
    }

    /* ------------------------------------------------------------ opening */

    public static void openMain(Player p) { openMain(p, false); }

    public static void openMain(Player p, boolean edit) {
        MainHolder h = new MainHolder(edit);
        p.openInventory(h.getInventory());
        pl().sound(p, "open-sound");
    }

    public static void openCategory(Player p, Category c, int page) { openCategory(p, c, page, false); }

    public static void openCategory(Player p, Category c, int page, boolean edit) {
        String perm = c.permission();
        if (!edit && perm != null && !perm.isEmpty() && !p.hasPermission(perm)) {
            pl().send(p, "no-access", "permission", perm);
            pl().sound(p, "failed-sound");
            return;
        }
        int maxPage = edit ? c.pages() + 1 : c.pages();
        CategoryHolder h = new CategoryHolder(c, Math.max(1, Math.min(page, maxPage)), edit, p.getUniqueId());
        p.openInventory(h.getInventory());
        pl().sound(p, "open-sound");
    }

    public static void openShards(Player p) {
        if (!pl().shardsEnabled()) {
            pl().send(p, "shards-unavailable");
            pl().sound(p, "failed-sound");
            return;
        }
        ShardsHolder h = new ShardsHolder();
        p.openInventory(h.getInventory());
        pl().sound(p, "open-sound");
    }

    /* ------------------------------------------------------------ main menu */

    public static final class MainHolder extends ShopHolder {
        private final Map<Integer, String[]> actions = new HashMap<>();
        private final boolean edit;

        MainHolder(boolean edit) {
            this.edit = edit;
            ConfigurationSection mm = pl().mainGui().getConfigurationSection("main-menu");
            int rows = rows(mm == null ? 3 : mm.getInt("rows", 3));
            inventory = Bukkit.createInventory(this, rows * 9, title("main", "&8ᴄᴇʟᴇѕᴛɪᴄ ѕʜᴏᴘ", null) + (edit ? editSuffix() : ""));
            if (mm == null) return;
            fill(inventory, mm.getConfigurationSection("fill"));

            ConfigurationSection cats = mm.getConfigurationSection("categories");
            if (cats != null) {
                for (String key : cats.getKeys(false)) {
                    ConfigurationSection s = cats.getConfigurationSection(key);
                    if (s == null) continue;
                    int slot = s.getInt("slot", -1);
                    if (slot < 0 || slot >= inventory.getSize()) continue;
                    inventory.setItem(slot, icon(s, null));
                    actions.put(slot, new String[]{s.getString("action", key), s.getString("command", "")});
                }
            }

            if (!edit && pl().shardsEnabled()) {
                ConfigurationSection sm = pl().shardsCfg().getConfigurationSection("main-menu");
                if (sm != null) {
                    int slot = sm.getInt("slot", -1);
                    if (slot >= 0 && slot < inventory.getSize()) {
                        inventory.setItem(slot, icon(sm, null));
                        actions.put(slot, new String[]{"__shards", ""});
                    }
                }
            }
        }

        @Override
        public void click(Player p, int slot) {
            String[] a = actions.get(slot);
            if (a == null) return;
            pl().sound(p, "click-sound");
            if (edit) {
                if (!clickType.isLeftClick()) return;
                Category ec = pl().category(a[0]);
                if (ec != null) openCategory(p, ec, 1, true);
                return;
            }
            String cmd = a[1] == null ? "" : a[1].trim();
            if (!cmd.isEmpty()) {
                p.closeInventory();
                p.performCommand(cmd.replace("%player%", p.getName()));
                return;
            }
            if (a[0].equals("__shards")) {
                openShards(p);
                return;
            }
            Category c = pl().category(a[0]);
            if (c == null) {
                pl().send(p, "shop-unavailable");
                pl().sound(p, "failed-sound");
                return;
            }
            openCategory(p, c, 1);
        }
    }

    /* ------------------------------------------------------------ category */

    public static final class CategoryHolder extends ShopHolder {
        private final Category category;
        private final int page;
        private final boolean edit;
        private final Map<Integer, ShopItem> shown = new HashMap<>();
        private final Map<Integer, String> nav = new HashMap<>();

        CategoryHolder(Category c, int page, boolean edit, UUID viewer) {
            this.viewer = viewer;
            this.category = c;
            this.page = page;
            this.edit = edit;

            Map<String, String> ph = new HashMap<>();
            ph.put("%page%", String.valueOf(page));
            ph.put("%category%", pl().categoryName(c.key()));
            String raw = pl().getConfig().contains("gui-titles." + c.key()) ? c.key() : "default";
            inventory = Bukkit.createInventory(this, c.rows() * 9,
                    title(raw, "&8ᴄᴇʟᴇѕᴛɪᴄ ѕʜᴏᴘ - %category% %page%", ph) + (edit ? editSuffix() : ""));

            int size = inventory.getSize();
            for (ShopItem it : c.items()) {
                if (it.page() != page || it.slot() < 0 || it.slot() >= size) continue;
                ItemStack shownStack = pl().display(it);
                if (edit) shownStack = editLore(shownStack, it);
                inventory.setItem(it.slot(), shownStack);
                shown.put(it.slot(), it);
            }

            ConfigurationSection cfg = c.config();
            int backSlot = cfg.getInt("back-button.slot", size - 9);
            int prevSlot = cfg.getInt("icons.previous-page-slot", size - 9);
            int nextSlot = cfg.getInt("icons.next-page-slot", size - 1);

            if (page > 1 && prevSlot >= 0 && prevSlot < size) {
                inventory.setItem(prevSlot, iconOrDefault(cfg.getConfigurationSection("icons.previous-page"), Material.ARROW, "&#00fc88ᴘʀᴇᴠɪᴏᴜѕ"));
                nav.put(prevSlot, "prev");
            }
            if (!(page > 1 && backSlot == prevSlot) && backSlot >= 0 && backSlot < size) {
                inventory.setItem(backSlot, iconOrDefault(cfg.getConfigurationSection("back-button"), Material.RED_STAINED_GLASS_PANE, "&#FF0000ʙᴀᴄᴋ"));
                nav.put(backSlot, "back");
            }
            int maxPage = edit ? c.pages() + 1 : c.pages();
            if (page < maxPage && nextSlot >= 0 && nextSlot < size) {
                inventory.setItem(nextSlot, iconOrDefault(cfg.getConfigurationSection("icons.next-page"), Material.ARROW, "&#00fc88ɴᴇxᴛ"));
                nav.put(nextSlot, "next");
            }
        }

        private ItemStack editLore(ItemStack stack, ShopItem it) {
            Selection sel = SELECTIONS.get(currentViewer());
            boolean selected = sel != null && sel.category().equals(category.key()) && sel.itemKey().equals(it.key());
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                List<String> lore = meta.hasLore() && meta.getLore() != null ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                lore.add("");
                lore.add(Text.color(selected ? "&a▶ Selected &7- click a slot to move it" : "&eLeft click &7to pick up & move"));
                if (!selected) lore.add(Text.color("&cRight click &7to remove"));
                meta.setLore(lore);
                if (selected) meta.setEnchantmentGlintOverride(true);
                stack.setItemMeta(meta);
            }
            return stack;
        }

        private final UUID viewer;

        private UUID currentViewer() { return viewer; }

        private void handleEdit(Player p, int slot, ShopItem clicked) {
            if (clickType.isRightClick()) {
                if (clicked == null) return;
                if (!p.hasPermission("shop.remove")) {
                    pl().send(p, "no-permission");
                    pl().sound(p, "failed-sound");
                    return;
                }
                try {
                    category.remove(clicked.page(), clicked.slot());
                    Selection s = SELECTIONS.get(p.getUniqueId());
                    if (s != null && s.category().equals(category.key()) && s.itemKey().equals(clicked.key())) {
                        SELECTIONS.remove(p.getUniqueId());
                    }
                    pl().sound(p, "decline-sound");
                    pl().send(p, "edit-removed", "shop", category.key(),
                            "page", String.valueOf(clicked.page()), "slot", String.valueOf(clicked.slot()));
                } catch (Exception ex) {
                    pl().sound(p, "failed-sound");
                    pl().send(p, "edit-failed", "error", String.valueOf(ex.getMessage()));
                }
                openCategory(p, category, page, true);
                return;
            }
            if (!clickType.isLeftClick()) return;
            Selection sel = SELECTIONS.get(p.getUniqueId());
            boolean hasSel = sel != null && sel.category().equals(category.key());

            if (!hasSel) {
                if (clicked == null) return;
                SELECTIONS.put(p.getUniqueId(), new Selection(category.key(), clicked.key()));
                pl().sound(p, "click-sound");
                pl().send(p, "edit-selected");
                openCategory(p, category, page, true);
                return;
            }

            if (clicked != null && clicked.key().equals(sel.itemKey())) {
                SELECTIONS.remove(p.getUniqueId());
                pl().sound(p, "click-sound");
                pl().send(p, "edit-cancelled");
                openCategory(p, category, page, true);
                return;
            }

            try {
                category.move(sel.itemKey(), page, slot);
                SELECTIONS.remove(p.getUniqueId());
                pl().sound(p, "add-item-sound");
                pl().send(p, "edit-moved", "page", String.valueOf(page), "slot", String.valueOf(slot));
            } catch (Exception ex) {
                SELECTIONS.remove(p.getUniqueId());
                pl().sound(p, "failed-sound");
                pl().send(p, "edit-failed", "error", String.valueOf(ex.getMessage()));
            }
            openCategory(p, category, page, true);
        }

        @Override
        public void click(Player p, int slot) {
            String n = nav.get(slot);
            if (n != null) {
                pl().sound(p, "click-sound");
                switch (n) {
                    case "back" -> openMain(p, edit);
                    case "prev" -> openCategory(p, category, page - 1, edit);
                    case "next" -> openCategory(p, category, page + 1, edit);
                    default -> { }
                }
                return;
            }
            ShopItem it = shown.get(slot);
            if (edit) {
                handleEdit(p, slot, it);
                return;
            }
            if (it == null) return;
            pl().sound(p, "click-sound");
            ConfirmHolder ch = new ConfirmHolder(category, it);
            p.openInventory(ch.getInventory());
        }
    }

    /* editor helpers live in CategoryHolder via these statics */

    /* ------------------------------------------------------------ confirm (money) */

    public static final class ConfirmHolder extends ShopHolder {
        private static final Pattern ACTION = Pattern.compile("(add|remove)(\\d+)");

        private final Category category;
        private final ShopItem item;
        private final ConfigurationSection menu;
        private final Map<Integer, String> acts = new HashMap<>();
        private int qty = 1;
        private boolean bulk = false;

        ConfirmHolder(Category c, ShopItem item) {
            this.category = c;
            this.item = item;
            this.menu = pl().buyGui().getConfigurationSection("confirm-menu");
            int rows = rows(menu == null ? 3 : menu.getInt("rows", 3));
            inventory = Bukkit.createInventory(this, rows * 9, title("confirm", "&8ᴄᴇʟᴇѕᴛɪᴄ ѕʜᴏᴘ - ʙᴜʏɪɴɢ", null));
            render();
        }

        private int maxQty() { return Math.max(1, pl().getConfig().getInt("max-amount", 64)); }

        private void render() {
            inventory.clear();
            acts.clear();
            if (menu == null) return;
            fill(inventory, pl().buyGui().getConfigurationSection("fill"));

            int total = item.stack().getAmount() * qty;
            double cost = item.price() * qty;
            Map<String, String> ph = new HashMap<>();
            ph.put("%price%", pl().formatPrice(cost));
            ph.put("%amount%", String.valueOf(total));
            ph.put("%clicked-item%", item.stack().getType().name());
            ph.put("%clicked-name%", pl().itemName(item.stack()));
            ph.put("%clicked-amount%", String.valueOf(item.stack().getAmount()));

            for (String key : menu.getKeys(false)) {
                ConfigurationSection s = menu.getConfigurationSection(key);
                if (s == null) continue;
                int slot = s.getInt("slot", -1);
                if (slot < 0 || slot >= inventory.getSize()) continue;

                if (key.equals("item-purchase")) {
                    ItemStack it = item.stack().clone();
                    it.setAmount(Math.max(1, Math.min(it.getMaxStackSize(), total)));
                    ItemMeta meta = it.getItemMeta();
                    if (meta != null) {
                        List<String> lore = new ArrayList<>();
                        for (String l : s.getStringList("lore")) lore.add(Text.color(rep(l, ph)));
                        if (!lore.isEmpty()) meta.setLore(lore);
                        it.setItemMeta(meta);
                    }
                    inventory.setItem(slot, it);
                } else if (key.equals("confirm-purchase")) {
                    inventory.setItem(slot, icon(s, ph));
                    acts.put(slot, "confirm");
                } else if (key.equals("decline-purchase")) {
                    inventory.setItem(slot, icon(s, ph));
                    acts.put(slot, "decline");
                } else {
                    String action = s.getString("action", "");
                    Matcher m = ACTION.matcher(action);
                    if (m.matches()) {
                        inventory.setItem(slot, icon(s, ph));
                        acts.put(slot, m.group(1) + ":" + m.group(2));
                    }
                }
            }
            placeBulkToggle();
        }

        private void placeBulkToggle() {
            org.bukkit.configuration.file.FileConfiguration cfg = pl().getConfig();
            if (!cfg.getBoolean("bulk-buy.enabled", true)) return;
            int slot = cfg.getInt("bulk-buy.slot", 4);
            if (slot < 0 || slot >= inventory.getSize()) return;
            int stacks = Math.max(1, cfg.getInt("bulk-buy.stacks", 9));

            Material m = Category.material(cfg.getString("bulk-buy.material", "BUNDLE"), Material.CHEST);
            ItemStack it = new ItemStack(m);
            ItemMeta meta = it.getItemMeta();
            if (meta != null) {
                String name;
                List<String> lore;
                if (bulk) {
                    name = cfg.getString("bulk-buy.name-on", "&aBulk Buy &7(ON)");
                    lore = cfg.getStringList("bulk-buy.lore-on");
                    if (lore.isEmpty()) lore = List.of("&7Confirm will buy &a{stacks} &7stacks", "&7of the amount shown.", "", "&aActive - click to turn off");
                } else {
                    name = cfg.getString("bulk-buy.name-off", "&cBulk Buy");
                    lore = cfg.getStringList("bulk-buy.lore-off");
                    if (lore.isEmpty()) lore = List.of("&7Confirm will buy &a1x &7the amount", "&7shown, per stack.", "", "&eClick to enable bulk mode");
                }
                meta.setDisplayName(Text.color(name));
                List<String> out = new ArrayList<>();
                for (String l : lore) out.add(Text.color(l.replace("{stacks}", String.valueOf(stacks))));
                meta.setLore(out);
                if (bulk) meta.setEnchantmentGlintOverride(true);
                it.setItemMeta(meta);
            }
            inventory.setItem(slot, it);
            acts.put(slot, "bulk");
        }

        @Override
        public void click(Player p, int slot) {
            String a = acts.get(slot);
            if (a == null) return;
            if (a.equals("decline")) {
                pl().sound(p, "decline-sound");
                openCategory(p, category, item.page());
                return;
            }
            if (a.equals("bulk")) {
                bulk = !bulk;
                pl().sound(p, "click-sound");
                render();
                return;
            }
            if (a.equals("confirm")) {
                boolean ok;
                if (bulk) {
                    ok = pl().purchaseBulk(p, item, qty, Math.max(1, pl().getConfig().getInt("bulk-buy.stacks", 9)));
                } else {
                    ok = pl().purchase(p, item, qty);
                }
                if (ok && pl().getConfig().getBoolean("close-on-purchase", false)) p.closeInventory();
                return;
            }
            String[] parts = a.split(":");
            int n = Integer.parseInt(parts[1]);
            qty = parts[0].equals("add") ? qty + n : qty - n;
            qty = Math.max(1, Math.min(maxQty(), qty));
            pl().sound(p, "click-sound");
            render();
        }
    }

    /* ------------------------------------------------------------ shard shop */

    public static final class ShardsHolder extends ShopHolder {
        private final Map<Integer, ShardItem> shown = new HashMap<>();
        private final int backSlot;

        ShardsHolder() {
            ConfigurationSection sec = pl().shardsCfg().getConfigurationSection("shard-shop");
            int rows = rows(sec == null ? 3 : sec.getInt("rows", 3));
            inventory = Bukkit.createInventory(this, rows * 9, title("shards", "&8ᴄᴇʟᴇѕᴛɪᴄ ѕʜᴏᴘ - ꜱʜᴀʀᴅ ꜱʜᴏᴘ", null));
            backSlot = sec == null ? rows * 9 - 9 : sec.getInt("back-button-slot", rows * 9 - 9);

            for (ShardItem si : pl().shardItems()) {
                if (si.slot < 0 || si.slot >= inventory.getSize()) continue;
                ItemStack it = new ItemStack(si.material, Math.min(64, si.amount));
                ItemMeta meta = it.getItemMeta();
                if (meta != null) {
                    meta.setDisplayName(Text.color(si.displayName));
                    meta.setLore(Text.color(si.lore));
                    if (si.glow) meta.setEnchantmentGlintOverride(true);
                    it.setItemMeta(meta);
                }
                inventory.setItem(si.slot, it);
                shown.put(si.slot, si);
            }
            if (backSlot >= 0 && backSlot < inventory.getSize()) {
                inventory.setItem(backSlot, iconOrDefault(null, Material.RED_STAINED_GLASS_PANE, "&#FF0000ʙᴀᴄᴋ"));
            }
        }

        @Override
        public void click(Player p, int slot) {
            if (slot == backSlot) {
                pl().sound(p, "click-sound");
                openMain(p);
                return;
            }
            ShardItem si = shown.get(slot);
            if (si == null) return;
            pl().sound(p, "click-sound");
            p.openInventory(new ShardConfirmHolder(si).getInventory());
        }
    }

    public static final class ShardConfirmHolder extends ShopHolder {
        private final ShardItem item;
        private final Map<Integer, String> acts = new HashMap<>();

        ShardConfirmHolder(ShardItem item) {
            this.item = item;
            ConfigurationSection menu = pl().shardsBuyGui().getConfigurationSection("confirm-menu");
            int rows = rows(menu == null ? 3 : menu.getInt("rows", 3));
            inventory = Bukkit.createInventory(this, rows * 9, title("shards-confirm", "&8ᴄᴇʟᴇѕᴛɪᴄ ѕʜᴏᴘ - ʙᴜʏɪɴɢ ꜱʜᴀʀᴅ", null));
            if (menu == null) return;
            fill(inventory, pl().shardsBuyGui().getConfigurationSection("fill"));

            Map<String, String> ph = new HashMap<>();
            ph.put("%price%", String.valueOf(item.price));
            ph.put("%amount%", String.valueOf(item.amount));
            ph.put("%clicked-item%", item.material.name());
            ph.put("%clicked-name%", Text.color(item.displayName));
            ph.put("%clicked-amount%", String.valueOf(item.amount));

            for (String key : menu.getKeys(false)) {
                ConfigurationSection s = menu.getConfigurationSection(key);
                if (s == null) continue;
                int slot = s.getInt("slot", -1);
                if (slot < 0 || slot >= inventory.getSize()) continue;
                if (key.equals("item-purchase")) {
                    ItemStack it = new ItemStack(item.material, Math.min(64, item.amount));
                    ItemMeta meta = it.getItemMeta();
                    if (meta != null) {
                        meta.setDisplayName(Text.color(item.displayName));
                        List<String> lore = new ArrayList<>();
                        for (String l : s.getStringList("lore")) lore.add(Text.color(rep(l, ph)));
                        meta.setLore(lore);
                        if (item.glow) meta.setEnchantmentGlintOverride(true);
                        it.setItemMeta(meta);
                    }
                    inventory.setItem(slot, it);
                } else if (key.equals("confirm-purchase")) {
                    inventory.setItem(slot, icon(s, ph));
                    acts.put(slot, "confirm");
                } else if (key.equals("decline-purchase")) {
                    inventory.setItem(slot, icon(s, ph));
                    acts.put(slot, "decline");
                }
            }
        }

        @Override
        public void click(Player p, int slot) {
            String a = acts.get(slot);
            if (a == null) return;
            if (a.equals("decline")) {
                pl().sound(p, "decline-sound");
                openShards(p);
                return;
            }
            if (pl().purchaseShard(p, item) && pl().getConfig().getBoolean("close-on-purchase", false)) p.closeInventory();
        }
    }
}
