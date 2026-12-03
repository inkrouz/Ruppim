package cn.nukkit.ruppim;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.block.BlockAnvil;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.form.element.ElementButton;
import cn.nukkit.form.response.FormResponseModal;
import cn.nukkit.form.response.FormResponseSimple;
import cn.nukkit.form.window.FormWindowModal;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.inventory.CustomAnvilRecipe;
import cn.nukkit.inventory.Inventory;
import cn.nukkit.item.Item;
import cn.nukkit.level.Sound;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ruppim: the anvil for custom recipes (custom enchantments, over-level books) made of forms.
 * <p>
 * The vanilla anvil screen cannot show a result the client does not know, and a container window needs a fake block.
 * Forms need neither: tapping an anvil asks which item and which book, shows the result and the price, and the server
 * does the rest ({@link CustomAnvilRecipe}). Sneaking keeps the vanilla anvil (repair, renaming).
 */
public final class AnvilForms {

    private static final int MAX_LEVELS = 39;
    private static final int MAX_BUTTONS = 60;
    private static boolean registered;

    private AnvilForms() {
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        Server.getInstance().getEventBus().subscribe(new Events());
    }

    public static final class Events implements Listener {

        private final Map<UUID, Long> lastTap = new HashMap<>();

        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void onInteract(PlayerInteractEvent event) {
            Player player = event.getPlayer();
            if (event.getAction() != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || !(event.getBlock() instanceof BlockAnvil)
                    || player.isSneaking() || player.isSpectator()) {
                return;
            }
            event.setCancelled();
            long now = System.currentTimeMillis();
            Long last = this.lastTap.put(player.getUniqueId(), now);
            if ((last != null && now - last < 800) || !player.isAlive() || !player.isOnline()) {
                return;
            }
            openItems(player);
        }

        @EventHandler
        public void onQuit(PlayerQuitEvent event) {
            this.lastTap.remove(event.getPlayer().getUniqueId());
        }
    }

    /* ---------- helpers ---------- */

    private static String name(Item item) {
        String custom = item.getCustomName();
        if (custom != null && !custom.isEmpty()) {
            return custom;
        }
        return item.getName();
    }

    private static String where(int slot) {
        return slot < 9 ? "панель " + (slot + 1) : "инвентарь " + (slot - 8);
    }

    private static boolean same(Item a, Item b) {
        return a.equals(b, true, true) && a.getCount() == b.getCount();
    }

    private static CustomAnvilRecipe.Result compute(Item first, Item second) {
        if (first.isNull() || second.isNull() || second.getId() != Item.ENCHANTED_BOOK) {
            return null;
        }
        return CustomAnvilRecipe.compute(first.clone(), second.clone());
    }

    private static List<Integer> booksFor(Inventory inv, int itemSlot) {
        List<Integer> books = new ArrayList<>();
        Item item = inv.getItem(itemSlot);
        for (int slot = 0; slot < inv.getSize(); slot++) {
            if (slot != itemSlot && compute(item, inv.getItem(slot)) != null) {
                books.add(slot);
            }
        }
        return books;
    }

    /* ---------- step 1: the item ---------- */

    public static void openItems(Player player) {
        Inventory inv = player.getInventory();
        List<Integer> slots = new ArrayList<>();
        for (int slot = 0; slot < inv.getSize() && slots.size() < MAX_BUTTONS; slot++) {
            Item item = inv.getItem(slot);
            if (!item.isNull() && item.getId() != Item.ENCHANTED_BOOK && !booksFor(inv, slot).isEmpty()) {
                slots.add(slot);
            }
        }
        if (slots.isEmpty()) {
            player.sendMessage("§7Наковальня: нет предмета и книги, которые можно совместить. "
                    + "Приседая, откроется обычная наковальня.");
            return;
        }
        FormWindowSimple form = new FormWindowSimple("Наковальня", "Выберите предмет, который хотите зачаровать");
        for (int slot : slots) {
            form.addButton(new ElementButton(name(inv.getItem(slot)) + "\n§8" + where(slot)));
        }
        form.addHandler((p, id) -> {
            if (form.wasClosed() || !(form.getResponse() instanceof FormResponseSimple response)) {
                return;
            }
            int index = response.getClickedButtonId();
            if (index >= 0 && index < slots.size()) {
                openBooks(p, slots.get(index));
            }
        });
        player.showFormWindow(form);
    }

    /* ---------- step 2: the book ---------- */

    private static void openBooks(Player player, int itemSlot) {
        Inventory inv = player.getInventory();
        Item item = inv.getItem(itemSlot);
        List<Integer> books = booksFor(inv, itemSlot);
        if (item.isNull() || books.isEmpty()) {
            player.sendMessage("§cПредметы изменились, откройте наковальню заново");
            return;
        }
        FormWindowSimple form = new FormWindowSimple("Наковальня", "Предмет: §f" + name(item) + "\n§rВыберите книгу");
        for (int slot : books) {
            Item book = inv.getItem(slot);
            CustomAnvilRecipe.Result result = compute(item, book);
            form.addButton(new ElementButton(name(book) + "\n§8" + where(slot) + ", " + result.cost() + " ур."));
        }
        Item snapshot = item.clone();
        form.addHandler((p, id) -> {
            if (form.wasClosed() || !(form.getResponse() instanceof FormResponseSimple response)) {
                return;
            }
            int index = response.getClickedButtonId();
            if (index >= 0 && index < books.size()) {
                confirm(p, itemSlot, snapshot, books.get(index));
            }
        });
        player.showFormWindow(form);
    }

    /* ---------- step 3: the result ---------- */

    private static void confirm(Player player, int itemSlot, Item itemSnapshot, int bookSlot) {
        Inventory inv = player.getInventory();
        Item item = inv.getItem(itemSlot);
        Item book = inv.getItem(bookSlot);
        CustomAnvilRecipe.Result result = same(item, itemSnapshot) ? compute(item, book) : null;
        if (result == null) {
            player.sendMessage("§cПредметы изменились, откройте наковальню заново");
            return;
        }
        StringBuilder text = new StringBuilder();
        text.append("Предмет: §f").append(name(item)).append("\n§rКнига: §f").append(name(book)).append("\n\n§rРезультат: §f")
                .append(name(result.item())).append("§r");
        for (String line : result.item().getLore()) {
            text.append("\n").append(line).append("§r");
        }
        text.append("\n\nСтоимость: §e").append(result.cost()).append(" ур.§r (у вас ").append(player.getExperienceLevel()).append(")");
        Item bookSnapshot = book.clone();
        FormWindowModal form = new FormWindowModal("Наковальня", text.toString(), "Зачаровать", "Назад");
        form.addHandler((p, id) -> {
            if (form.wasClosed() || !(form.getResponse() instanceof FormResponseModal response)) {
                return;
            }
            if (response.getClickedButtonId() == 0) {
                apply(p, itemSlot, itemSnapshot, bookSlot, bookSnapshot);
            } else {
                openItems(p);
            }
        });
        player.showFormWindow(form);
    }

    /* ---------- the craft ---------- */

    private static void apply(Player player, int itemSlot, Item itemSnapshot, int bookSlot, Item bookSnapshot) {
        if (!player.isAlive() || !player.isOnline()) {
            return;
        }
        Inventory inv = player.getInventory();
        Item item = inv.getItem(itemSlot);
        Item book = inv.getItem(bookSlot);
        // only what the player saw on the form may be enchanted
        if (!same(item, itemSnapshot) || !same(book, bookSnapshot)) {
            player.sendMessage("§cПредметы изменились, откройте наковальню заново");
            return;
        }
        CustomAnvilRecipe.Result result = compute(item, book);
        if (result == null) {
            player.sendMessage("§cЭти предметы нельзя совместить");
            return;
        }
        if (!player.isCreative()) {
            if (result.cost() > MAX_LEVELS) {
                player.sendMessage("§cСлишком дорого: " + result.cost() + " ур. (максимум " + MAX_LEVELS + ")");
                return;
            }
            if (player.getExperienceLevel() < result.cost()) {
                player.sendMessage("§cНе хватает опыта: нужно " + result.cost() + " ур., у вас " + player.getExperienceLevel());
                return;
            }
        }

        // the ingredients and the levels first, then the result
        inv.setItem(itemSlot, Item.get(Item.AIR));
        Item rest = book.clone();
        rest.setCount(rest.getCount() - 1);
        inv.setItem(bookSlot, rest.getCount() > 0 ? rest : Item.get(Item.AIR));
        if (!player.isCreative()) {
            player.setExperience(player.getExperience(), player.getExperienceLevel() - result.cost());
        }
        for (Item left : inv.addItem(result.item().clone())) {
            player.getLevel().dropItem(player, left);
        }
        player.getLevel().addSound(player, Sound.RANDOM_ANVIL_USE, 1, 1, player);
        player.sendMessage("§aГотово: " + name(result.item()));
    }
}
