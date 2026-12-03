package cn.nukkit.ruppim;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockAnvil;
import cn.nukkit.blockentity.BlockEntity;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.inventory.InventoryTransactionEvent;
import cn.nukkit.event.inventory.InventoryOpenEvent;
import cn.nukkit.event.player.PlayerDeathEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.inventory.AnvilInventory;
import cn.nukkit.inventory.ContainerInventory;
import cn.nukkit.inventory.CustomAnvilRecipe;
import cn.nukkit.inventory.Inventory;
import cn.nukkit.inventory.InventoryHolder;
import cn.nukkit.inventory.InventoryType;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import cn.nukkit.item.Item;
import cn.nukkit.item.MixedPotion;
import cn.nukkit.level.GlobalBlockPalette;
import cn.nukkit.level.Level;
import cn.nukkit.level.Sound;
import cn.nukkit.math.BlockFace;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.network.protocol.BlockEntityDataPacket;
import cn.nukkit.network.protocol.UpdateBlockPacket;
import cn.nukkit.plugin.InternalPlugin;

import java.io.IOException;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ruppim: the anvil for custom recipes (custom enchantments, over-level books, mixed potions).
 * <p>
 * The Bedrock client computes the result of its anvil itself and never shows a result it does not know, so the
 * server cannot fill the output slot of the real anvil. When the real anvil holds a custom recipe, the player is moved
 * to this menu: a chest-shaped container that every client (PC, mobile, console) treats as plain slots.
 * The result is always computed by the server ({@link CustomAnvilRecipe}).
 */
public final class CustomAnvilMenu extends ContainerInventory {

    public static final int FIRST = 10;
    public static final int SECOND = 12;
    public static final int RESULT = 15;
    private static final int PLUS = 11;
    private static final int ARROW = 13;
    private static final String DECORATION = "ruppimMenu";
    /** The client needs a moment between the fake block and the window. */
    private static final int OPEN_DELAY = 9;
    private static final int MAX_LEVELS = 39;

    private static final Map<UUID, CustomAnvilMenu> MENUS = new HashMap<>();
    private static final Map<UUID, CustomAnvilMenu> PENDING = new HashMap<>();
    private static boolean registered;

    private final Player owner;
    private final Level level;
    private final Holder position;
    private boolean closed;
    private boolean busy;
    private boolean takePending;

    private CustomAnvilMenu(Player owner, Holder position, Item first, Item second) {
        super(position, InventoryType.CHEST);
        position.menu = this;
        this.owner = owner;
        this.level = owner.getLevel();
        this.position = position;
        for (int slot = 0; slot < this.getSize(); ++slot) {
            if (slot == FIRST || slot == SECOND || slot == RESULT) {
                continue;
            }
            this.setItem(slot, decoration("minecraft:gray_stained_glass_pane", "§r "), false);
        }
        this.setItem(PLUS, decoration("minecraft:anvil", "§r§f+  §7предмет и книга"), false);
        this.setItem(ARROW, decoration("minecraft:arrow", "§r§f=  §7результат справа"), false);
        this.setItem(FIRST, first, false);
        this.setItem(SECOND, second, false);
        this.showResult();
    }

    /* ---------- entry points ---------- */

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        Server.getInstance().getEventBus().subscribe(new Events());
    }

    /** Moves the player from the real anvil to the custom menu, the items go with them. */
    public static void redirect(Player player, AnvilInventory anvil) {
        register();
        if (player == null || !player.isOnline() || MENUS.containsKey(player.getUniqueId())
                || PENDING.containsKey(player.getUniqueId())) {
            return;
        }
        Item first = anvil.getInputSlot().clone();
        Item second = anvil.getMaterialSlot().clone();
        if (CustomAnvilRecipe.compute(first, second) == null) {
            return;
        }
        // the items leave the anvil first, so closing it drops nothing and nothing exists twice
        anvil.setItem(AnvilInventory.TARGET, Item.get(Item.AIR), true);
        anvil.setItem(AnvilInventory.SACRIFICE, Item.get(Item.AIR), true);
        anvil.clear(AnvilInventory.RESULT, true);
        player.removeWindow(anvil);
        open(player, first, second);
    }

    /** Opens the menu with the given items already inside. */
    /** For commands and plugins: opens the custom anvil for the player, wherever they are. */
    public static void openFor(Player player) {
        open(player, Item.get(Item.AIR), Item.get(Item.AIR));
    }

    public static void open(Player player, Item first, Item second) {
        register();
        UUID id = player.getUniqueId();
        Vector3 at = findHidden(player);
        if (at == null) {
            at = findPlace(player);
        }
        CustomAnvilMenu menu = new CustomAnvilMenu(player, new Holder(at), first, second);
        PENDING.put(id, menu);
        menu.sendChest();
        Server.getInstance().getScheduler().scheduleDelayedTask(InternalPlugin.INSTANCE, () -> {
            // quit, death or teleport during the delay have already returned the items and removed the menu
            if (PENDING.remove(id) != menu || menu.closed) {
                return;
            }
            if (!player.isOnline() || player.getLevel() != menu.level) {
                menu.giveBack(player, true);
                menu.restoreBlock();
                return;
            }
            MENUS.put(id, menu);
            if (player.addWindow(menu) == -1) {
                MENUS.remove(id);
                menu.giveBack(player, true);
                menu.restoreBlock();
                player.sendMessage("§cНе удалось открыть наковальню, предметы возвращены");
            }
        }, OPEN_DELAY);
    }

    /* ---------- items ---------- */

    private static Item decoration(String id, String name) {
        Item item = Item.fromString(id);
        item.setNamedTag(new CompoundTag().putByte(DECORATION, 1));
        item.setCustomName(name);
        return item;
    }

    private static boolean isDecoration(Item item) {
        return item != null && item.hasCompoundTag() && item.getNamedTag().contains(DECORATION);
    }

    /** Item and book, whichever way round the player put them: {item, book, itemSlot, bookSlot}. */
    private Object[] pair() {
        Item a = this.getItem(FIRST);
        Item b = this.getItem(SECOND);
        if (a.getId() == Item.ENCHANTED_BOOK && !b.isNull() && b.getId() != Item.ENCHANTED_BOOK) {
            return new Object[]{b, a, SECOND, FIRST};
        }
        return new Object[]{a, b, FIRST, SECOND};
    }

    private void showResult() {
        Object[] pair = this.pair();
        CustomAnvilRecipe.Result result = CustomAnvilRecipe.compute((Item) pair[0], (Item) pair[1]);
        Item preview;
        if (result == null) {
            boolean any = !this.getItem(FIRST).isNull() && !this.getItem(SECOND).isNull();
            preview = decoration("minecraft:barrier", any ? "§r§cЭти предметы нельзя совместить" : "§r§7Результат");
            String reason = any ? CustomAnvilRecipe.explain((Item) pair[0], (Item) pair[1]) : null;
            if (reason != null) {
                preview.setLore("§r§7" + reason);
            }
        } else {
            preview = result.item().clone();
            List<String> lore = new ArrayList<>(List.of(preview.getLore()));
            lore.add("§r§aНажмите, чтобы забрать");
            lore.add("§r§7Стоимость: " + result.cost() + " ур.");
            preview.setLore(lore.toArray(new String[0]));
            CompoundTag tag = preview.hasCompoundTag() ? preview.getNamedTag() : new CompoundTag();
            tag.putByte(DECORATION, 1);
            preview.setNamedTag(tag);
        }
        this.setItem(RESULT, preview, true);
    }

    @Override
    public void onSlotChange(int index, Item before, boolean send) {
        super.onSlotChange(index, before, send);
        if (!this.closed && (index == FIRST || index == SECOND)) {
            this.showResult();
        }
    }

    /**
     * A click on the result slot. It is handled before the usual transaction checks: the client's copy of the preview
     * may differ from the server's one, the whole transaction was then refused and the menu never heard of the click.
     * Nothing the client sent is used, only the fact of the click.
     *
     * @return true if these actions are a click on the result of a custom anvil menu
     */
    public static boolean takeResult(Player player, List<InventoryAction> actions) {
        for (InventoryAction action : actions) {
            if (action instanceof SlotChangeAction change && change.getInventory() instanceof CustomAnvilMenu menu
                    && change.getSlot() == RESULT) {
                if (menu.owner == player && !menu.closed && !menu.takePending) {
                    menu.takePending = true;
                    Server.getInstance().getScheduler().scheduleDelayedTask(InternalPlugin.INSTANCE, () -> {
                        menu.takePending = false;
                        menu.combine();
                        player.getInventory().sendContents(player);
                        player.getCursorInventory().sendContents(player);
                        menu.sendContents(player);
                    }, 1);
                }
                return true;
            }
        }
        return false;
    }

    /** Takes the result: everything is computed here, nothing comes from the client. */
    private void combine() {
        if (this.closed || this.busy || !this.owner.isAlive()) {
            return;
        }
        this.busy = true;
        try {
            Object[] pair = this.pair();
            Item first = ((Item) pair[0]).clone();
            Item second = ((Item) pair[1]).clone();
            int itemSlot = (int) pair[2];
            int bookSlot = (int) pair[3];
            CustomAnvilRecipe.Result result = CustomAnvilRecipe.compute(first, second);
            if (result == null) {
                return;
            }
            if (!this.owner.isCreative()) {
                if (result.cost() > MAX_LEVELS) {
                    this.owner.sendMessage("§cСлишком дорого: " + result.cost() + " ур. (максимум " + MAX_LEVELS + ")");
                    return;
                }
                if (this.owner.getExperienceLevel() < result.cost()) {
                    this.owner.sendMessage("§cНе хватает опыта: нужно " + result.cost() + " ур., у вас " + this.owner.getExperienceLevel());
                    return;
                }
            }
            // take the ingredients and the levels first, then hand out the result
            this.setItem(itemSlot, Item.get(Item.AIR), false);
            // mixing potions uses up both stacks (the result has as many potions as each of them), a book is one
            Item rest = second.clone();
            rest.setCount(rest.getCount() - (MixedPotion.compute(first, second) != null ? first.getCount() : 1));
            this.setItem(bookSlot, rest.getCount() > 0 ? rest : Item.get(Item.AIR), false);
            if (!this.owner.isCreative()) {
                this.owner.setExperience(this.owner.getExperience(), this.owner.getExperienceLevel() - result.cost());
            }
            for (Item left : this.owner.getInventory().addItem(result.item().clone())) {
                this.level.dropItem(this.owner, left);
            }
            this.level.addSound(this.owner, Sound.RANDOM_ANVIL_USE, 1, 1, this.owner);
            this.showResult();
        } finally {
            this.busy = false;
        }
    }

    private void giveBack(Player who, boolean always) {
        for (int slot : new int[]{FIRST, SECOND}) {
            Item item = this.getItem(slot);
            if (!item.isNull() && !isDecoration(item)) {
                for (Item left : who.getInventory().addItem(item.clone())) {
                    this.level.dropItem(who, left);
                }
            }
            this.setItem(slot, Item.get(Item.AIR), false);
        }
        if (always) {
            this.closed = true;
        }
    }

    @Override
    public void onClose(Player who) {
        super.onClose(who);
        if (who != this.owner || this.closed) {
            return;
        }
        this.closed = true;
        MENUS.remove(who.getUniqueId());
        this.giveBack(who, false);
        this.restoreBlock();
    }

    /* ---------- the fake chest block ---------- */

    private void sendChest() {
        UpdateBlockPacket block = new UpdateBlockPacket();
        block.x = this.position.getFloorX();
        block.y = this.position.getFloorY();
        block.z = this.position.getFloorZ();
        block.blockRuntimeId = GlobalBlockPalette.getOrCreateRuntimeId(this.owner.protocol, Block.get(54).getFullId());
        block.flags = 11;
        block.dataLayer = 0;
        this.owner.dataPacket(block);

        BlockEntityDataPacket data = new BlockEntityDataPacket();
        data.x = block.x;
        data.y = block.y;
        data.z = block.z;
        try {
            data.namedTag = NBTIO.write(new CompoundTag()
                    .putString("id", "Chest")
                    .putString("CustomName", "Наковальня")
                    .putInt("x", block.x)
                    .putInt("y", block.y)
                    .putInt("z", block.z), ByteOrder.LITTLE_ENDIAN, true);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        this.owner.dataPacket(data);
    }

    private void restoreBlock() {
        if (this.owner.isOnline() && this.owner.getLevel() == this.level) {
            this.level.sendBlocks(new Player[]{this.owner}, new Vector3[]{this.position});
        }
    }

    /** The menu opens wherever the player is: the fake chest goes next to them, preferably over the head. */
    private static Vector3 findPlace(Player player) {
        Level level = player.getLevel();
        int px = player.getFloorX();
        int py = player.getFloorY();
        int pz = player.getFloorZ();
        int minY = level.getMinBlockY() + 1;
        int maxY = level.getMaxBlockY() - 1;
        int[] heights = {2, 3, 4, -2, -3};
        int[][] ring = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}};
        for (int pass = 0; pass < 2; ++pass) {
            for (int dy : heights) {
                int y = py + dy;
                if (y < minY || y > maxY) {
                    continue;
                }
                for (int[] r : ring) {
                    Vector3 pos = new Vector3(px + r[0], y, pz + r[1]);
                    if (isFree(level, pos, pass == 0)) {
                        return pos;
                    }
                }
            }
        }
        return new Vector3(px, Math.max(minY, Math.min(maxY, py + 2)), pz);
    }

    /**
     * The fake chest goes into the ground under the player, between solid blocks on every side: nobody can see it,
     * not even the player. Null if there is no such place (caves, water, a platform in the air).
     */
    private static Vector3 findHidden(Player player) {
        Level level = player.getLevel();
        int px = player.getFloorX();
        int py = player.getFloorY();
        int pz = player.getFloorZ();
        int minY = level.getMinBlockY() + 1;
        int maxY = level.getMaxBlockY() - 1;
        int[][] ring = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int dy = -2; dy >= -5; --dy) {
            int y = py + dy;
            if (y < minY || y > maxY) {
                continue;
            }
            for (int[] r : ring) {
                Vector3 pos = new Vector3(px + r[0], y, pz + r[1]);
                if (buried(level, pos)) {
                    return pos;
                }
            }
        }
        return null;
    }

    private static boolean buried(Level level, Vector3 pos) {
        Block block = level.getBlock(pos);
        if (block.getId() == 0 || !block.isSolid() || block.isTransparent() || level.getBlockEntity(pos) != null) {
            return false;
        }
        for (BlockFace side : BlockFace.values()) {
            Block next = level.getBlock(block.getSideVec(side));
            if (!next.isSolid() || next.isTransparent() || next.getId() == Block.CHEST || next.getId() == Block.TRAPPED_CHEST) {
                return false;
            }
        }
        return true;
    }

    private static boolean isFree(Level level, Vector3 pos, boolean airOnly) {
        Block block = level.getBlock(pos);
        if (airOnly && block.getId() != 0) {
            return false;
        }
        if (level.getBlockEntity(pos) != null) {
            return false;
        }
        // no real chest next to it, otherwise the client would join them into a double chest
        for (BlockFace side : BlockFace.values()) {
            int id = level.getBlock(block.getSideVec(side)).getId();
            if (id == Block.CHEST || id == Block.TRAPPED_CHEST) {
                return false;
            }
        }
        return true;
    }

    public static final class Holder extends Vector3 implements InventoryHolder {
        private CustomAnvilMenu menu;

        Holder(Vector3 at) {
            super(at.getFloorX(), at.getFloorY(), at.getFloorZ());
        }

        @Override
        public Inventory getInventory() {
            return this.menu;
        }
    }

    /* ---------- events ---------- */

    public static final class Events implements Listener {

        private final Map<UUID, Long> lastTap = new HashMap<>();

        private final Map<UUID, Long> vanillaTap = new HashMap<>();

        /** Tapping an anvil opens this menu instead of the vanilla screen. Sneaking keeps the vanilla anvil. */
        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void onInteract(PlayerInteractEvent event) {
            Player player = event.getPlayer();
            if (event.getAction() != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || !(event.getBlock() instanceof BlockAnvil)
                    || player.isSpectator()) {
                return;
            }
            if (player.isSneaking()) {
                this.vanillaTap.put(player.getUniqueId(), System.currentTimeMillis());
                return;
            }
            event.setCancelled();
            this.show(player);
        }

        /** Commands and plugins that open an anvil (like /anvil) get the custom one, wherever the player is. */
        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void onOpen(InventoryOpenEvent event) {
            if (!(event.getInventory() instanceof AnvilInventory)) {
                return;
            }
            Player player = event.getPlayer();
            Long tapped = this.vanillaTap.get(player.getUniqueId());
            if (tapped != null && System.currentTimeMillis() - tapped < 1500) {
                return; // the player sneaked on an anvil: the vanilla one is wanted
            }
            event.setCancelled();
            this.show(player);
        }

        private void show(Player player) {
            UUID id = player.getUniqueId();
            long now = System.currentTimeMillis();
            Long last = this.lastTap.put(id, now);
            if ((last != null && now - last < 500) || !player.isAlive() || !player.isOnline()) {
                return;
            }
            if (PENDING.containsKey(id)) {
                return;
            }
            CustomAnvilMenu shown = MENUS.get(id);
            if (shown != null) {
                if (player.getWindowId(shown) != -1) {
                    return;
                }
                MENUS.remove(id); // a stale entry: the window is not open any more
            }
            openFor(player);
        }

        @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
        public void onTransaction(InventoryTransactionEvent event) {
            CustomAnvilMenu menu = null;
            boolean resultClicked = false;
            boolean forbidden = false;
            for (InventoryAction action : event.getTransaction().getActions()) {
                if (action instanceof SlotChangeAction change && change.getInventory() instanceof CustomAnvilMenu inMenu) {
                    menu = inMenu;
                    if (change.getSlot() == RESULT) {
                        resultClicked = true;
                    } else if (!((change.getSlot() == FIRST || change.getSlot() == SECOND)
                            && !isDecoration(change.getTargetItem()))) {
                        forbidden = true;
                    }
                    continue;
                }
                if (isDecoration(action.getSourceItem()) || isDecoration(action.getTargetItem())) {
                    forbidden = true;
                }
            }
            if (menu == null) {
                if (forbidden) {
                    event.setCancelled();
                }
                return;
            }
            if (resultClicked || forbidden) {
                event.setCancelled();
                if (resultClicked) {
                    CustomAnvilMenu clicked = menu;
                    Player player = event.getTransaction().getSource();
                    Server.getInstance().getScheduler().scheduleDelayedTask(InternalPlugin.INSTANCE, () -> {
                        clicked.combine();
                        player.getInventory().sendContents(player);
                        player.getCursorInventory().sendContents(player);
                        clicked.sendContents(player);
                    }, 1);
                } else {
                    // the client moved something it must not: show it the real state again
                    Player player = event.getTransaction().getSource();
                    CustomAnvilMenu clicked = menu;
                    Server.getInstance().getScheduler().scheduleDelayedTask(InternalPlugin.INSTANCE, () -> {
                        player.getInventory().sendContents(player);
                        player.getCursorInventory().sendContents(player);
                        clicked.sendContents(player);
                    }, 1);
                }
            }
        }

        private static CustomAnvilMenu active(Player player) {
            CustomAnvilMenu menu = MENUS.get(player.getUniqueId());
            return menu != null ? menu : PENDING.get(player.getUniqueId());
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onDeath(PlayerDeathEvent event) {
            Player player = event.getEntity();
            CustomAnvilMenu menu = active(player);
            if (menu == null) {
                return;
            }
            if (!event.getKeepInventory()) {
                List<Item> drops = new ArrayList<>(List.of(event.getDrops()));
                for (int slot : new int[]{FIRST, SECOND}) {
                    Item item = menu.getItem(slot);
                    if (!item.isNull() && !isDecoration(item)) {
                        drops.add(item.clone());
                    }
                    menu.setItem(slot, Item.get(Item.AIR), false);
                }
                event.setDrops(drops.toArray(new Item[0]));
            }
            this.finish(player, menu);
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onTeleport(PlayerTeleportEvent event) {
            Player player = event.getPlayer();
            CustomAnvilMenu menu = active(player);
            if (menu != null) {
                this.finish(player, menu);
            }
        }

        @EventHandler
        public void onQuit(PlayerQuitEvent event) {
            Player player = event.getPlayer();
            this.lastTap.remove(player.getUniqueId());
            this.vanillaTap.remove(player.getUniqueId());
            CustomAnvilMenu menu = active(player);
            if (menu != null) {
                // the items go back into the inventory before it is saved
                menu.giveBack(player, true);
                this.finish(player, menu);
            }
        }

        /** The menu is over: forget it and close its window if it is open. */
        private void finish(Player player, CustomAnvilMenu menu) {
            MENUS.remove(player.getUniqueId());
            PENDING.remove(player.getUniqueId());
            if (player.getWindowId(menu) != -1) {
                player.removeWindow(menu);
            } else {
                menu.closed = true;
                menu.restoreBlock();
            }
        }
    }
}
