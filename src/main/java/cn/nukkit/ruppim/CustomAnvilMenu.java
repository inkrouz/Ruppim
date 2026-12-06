package cn.nukkit.ruppim;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.math.BlockFace;
import cn.nukkit.utils.Config;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import cn.nukkit.block.BlockAnvil;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.data.EntityMetadata;
import cn.nukkit.network.protocol.AddEntityPacket;
import cn.nukkit.network.protocol.ContainerOpenPacket;
import cn.nukkit.network.protocol.RemoveEntityPacket;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockID;
import cn.nukkit.level.GlobalBlockPalette;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.network.protocol.BlockEntityDataPacket;
import cn.nukkit.network.protocol.UpdateBlockPacket;
import java.io.IOException;
import java.nio.ByteOrder;
import cn.nukkit.inventory.VanillaAnvilRecipe;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.inventory.InventoryTransactionEvent;
import cn.nukkit.event.inventory.InventoryOpenEvent;
import cn.nukkit.event.player.PlayerDeathEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.form.element.ElementInput;
import cn.nukkit.form.window.FormWindowCustom;
import cn.nukkit.inventory.AnvilInventory;
import cn.nukkit.inventory.ContainerInventory;
import cn.nukkit.inventory.CustomAnvilRecipe;
import cn.nukkit.inventory.Inventory;
import cn.nukkit.inventory.InventoryHolder;
import cn.nukkit.inventory.InventoryType;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;
import cn.nukkit.level.Sound;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.plugin.InternalPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ruppim: the anvil. It replaces the vanilla anvil screen completely: custom enchantments, over-level books, mixed
 * potions ({@link CustomAnvilRecipe}), ordinary repair and enchanting ({@link VanillaAnvilRecipe}).
 * <p>
 * No block is faked: the window belongs to an invisible entity ({@link MenuCarrier}) that is sent to its owner only
 * and removed on close. Chests and the older minecart carrier are kept only as a fallback or by an explicit setting
 * in AnvilMenu/config.yml. The result is always computed by the server.
 */
public final class CustomAnvilMenu extends ContainerInventory {

    public static final int FIRST = 10;
    public static final int SECOND = 12;
    public static final int RESULT = 15;
    private static final int PLUS = 11;
    private static final int ARROW = 13;
    /** The button in the top row that asks for a new name. */
    public static final int RENAME = 4;
    private static final int MAX_NAME = 30;
    /** The client needs a moment after the window is closed, otherwise it drops the form. */
    private static final int FORM_DELAY = 10;
    private static final String DECORATION = "ruppimMenu";
    /**
     * The window title. The resource pack resourcepacks/ruppim_anvil_ui recognises the anvil by it and draws the
     * vanilla-like screen, so both must hold exactly the same text. The slot numbers are used by the pack too.
     */
    public static final String TITLE = "§r§u§rНаковальня";
    /** The client needs a moment between the invisible holder and the window. */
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
    private boolean renamePending;
    /** The name typed by the player, empty if the item keeps its name. */
    private String newName = "";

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
        this.setItem(PLUS, decoration("minecraft:anvil", "§r§f+  §7книга, материал или предмет"), false);
        this.setItem(ARROW, decoration("minecraft:arrow", "§r§f=  §7результат справа"), false);
        this.showRenameButton();
        this.setItem(FIRST, first, false);
        this.setItem(SECOND, second, false);
        this.showResult();
    }


    /* ---------- where the invisible carrier of the window goes ---------- */

    private static final String DEFAULT_CONFIG = """
            # Anvil menu. Restart after changes.
            # holder: what the window hangs on. Nothing is placed in the world in the modes entity and auto.
            #   entity  - an invisible entity inventoryui:inventoryui sent to the owner only, no block at all
            #             (needs enable-experiment-mode and the InventoryUIResourcePack, force-resources=true);
            #             if the entity could not be registered the window does not open
            #   auto    - entity, and only if it could not be registered: a hidden spot in the ground near the player
            #             (a chest sent to the owner only, closed by solid blocks on all sides), else the same as behind
            #   behind  - a tiny minecart-like entity sent to the owner only, put inside the ground behind solid blocks
            #             (so it cannot be aimed at: no "ride" prompt); without such a place 1.5 blocks behind the player
            #             (nobody else sees it, it cannot be walked on, jumped on or stumbled over)
            #   hidden  - only the hidden spot near the player, otherwise the menu is not opened
            #   bottom  - the bottom of the world (-64 in the overworld, 0 in the Nether and the End); the client closes
            #             the window when it is far from the player
            #   barrier - like bottom, but the block is a barrier (invisible), experimental
            holder: entity
            # how far from the player (in blocks, 1-4) to look for the hidden spot
            search-radius: 2
            """;
    private static String holderMode = "entity";
    /** the invisible entity type is registered, so no block is needed */
    private static boolean carrierReady;
    private static int searchRadius = 2;

    private static void loadConfig() {
        Server server = Server.getInstance();
        File file = new File(server.getDataPath() + "AnvilMenu", "config.yml");
        try {
            if (!file.exists()) {
                Files.createDirectories(file.getParentFile().toPath());
                Files.writeString(file.toPath(), DEFAULT_CONFIG, StandardCharsets.UTF_8);
            }
            Config config = new Config(file, Config.YAML);
            String mode = config.getString("holder", "auto").toLowerCase();
            holderMode = switch (mode) {
                case "entity", "behind", "hidden", "bottom", "barrier" -> mode;
                default -> "auto";
            };
            searchRadius = Math.max(1, Math.min(4, config.getInt("search-radius", 2)));
        } catch (Exception e) {
            server.getLogger().warning("AnvilMenu: config is unreadable, using the defaults: " + e);
        }
    }

    private static boolean covers(Block block) {
        return block.isSolid() && !block.isTransparent();
    }

    /**
     * A block under the player that is closed by full blocks on all six sides and has no block entity: a chest sent
     * there cannot be seen by anyone. Nearest places first.
     *
     * @return null if there is none
     */
    private static Vector3 findHiddenSpot(Player player) {
        Level level = player.getLevel();
        int px = player.getFloorX();
        int py = player.getFloorY();
        int pz = player.getFloorZ();
        for (int down = 2; down <= 6; down++) {
            for (int ring = 0; ring <= searchRadius; ring++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    for (int dz = -ring; dz <= ring; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != ring || py - down - 1 < level.getMinBlockY()) {
                            continue;
                        }
                        int x = px + dx;
                        int y = py - down;
                        int z = pz + dz;
                        Block block = level.getBlock(x, y, z);
                        if (!covers(block) || level.getBlockEntity(block) != null) {
                            continue;
                        }
                        boolean hidden = true;
                        for (BlockFace side : BlockFace.values()) {
                            if (!covers(level.getBlock(x + side.getXOffset(), y + side.getYOffset(), z + side.getZOffset()))) {
                                hidden = false;
                                break;
                            }
                        }
                        if (hidden) {
                            return new Vector3(x, y, z);
                        }
                    }
                }
            }
        }
        return null;
    }

    private static Vector3 bottomOfWorld(Player player) {
        return new Vector3(player.getFloorX(), player.getLevel().getMinBlockY(), player.getFloorZ());
    }

    /** @return the carrier of the window, null if the menu must not open (mode "hidden" and no hidden spot) */
    private static Holder chooseHolder(Player player) {
        if (carrierReady && ("entity".equals(holderMode) || "auto".equals(holderMode))) {
            // no block at all: the window hangs on an invisible entity at the player
            return new Holder(new Vector3(player.getX(), player.getY(), player.getZ()), true, true);
        }
        if ("entity".equals(holderMode)) {
            return null;
        }
        return switch (holderMode) {
            case "behind" -> behindPlayer(player);
            case "hidden" -> {
                Vector3 spot = findHiddenSpot(player);
                yield spot == null ? null : new Holder(spot, false, false);
            }
            case "bottom", "barrier" -> new Holder(bottomOfWorld(player), false, false);
            default -> {
                Vector3 spot = findHiddenSpot(player);
                yield spot != null ? new Holder(spot, false, false) : behindPlayer(player);
            }
        };
    }

    /**
     * The temporary minecart. It is put inside the ground behind solid blocks when there is such a place: the client
     * cannot aim at it through the blocks, so no "ride" prompt or button appears. Only when there is no hidden place
     * it goes 1.5 blocks behind the player at the feet level.
     */
    private static Holder behindPlayer(Player player) {
        Vector3 spot = findHiddenSpot(player);
        if (spot != null) {
            return new Holder(new Vector3(spot.x + 0.5, spot.y + 0.5, spot.z + 0.5), true, false);
        }
        double yaw = Math.toRadians(player.getYaw());
        return new Holder(new Vector3(player.getX() + Math.sin(yaw) * 1.5, player.getY(), player.getZ() - Math.cos(yaw) * 1.5), true, false);
    }

    /* ---------- entry points ---------- */

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        loadConfig();
        // before the network identifiers are built at the server start, otherwise clients do not know the entity
        carrierReady = MenuCarrier.register();
        if (carrierReady) {
            Server.getInstance().getLogger().info("AnvilMenu: the window hangs on an invisible entity, no block is faked "
                    + "(needs the InventoryUIResourcePack with force-resources=true)");
        } else {
            Server.getInstance().getLogger().warning("AnvilMenu: the entity " + MenuCarrier.ID + " is not registered "
                    + "(enable-experiment-mode must be true), " + ("entity".equals(holderMode)
                    ? "the anvil will not open" : "using the older carrier modes"));
        }
        Server.getInstance().getEventBus().subscribe(new Events());
    }

    /** For commands and plugins: opens the anvil for the player, wherever they are. */
    public static void openFor(Player player) {
        open(player, Item.get(Item.AIR), Item.get(Item.AIR));
    }

    public static void open(Player player, Item first, Item second) {
        open(player, first, second, "");
    }

    private static void open(Player player, Item first, Item second, String name) {
        register();
        UUID id = player.getUniqueId();
        Holder holder = chooseHolder(player);
        if (holder == null) {
            player.sendMessage("entity".equals(holderMode)
                    ? "§cНаковальня сейчас недоступна: на сервере не включено меню без блока (сообщите администратору)"
                    : "§eВстаньте на землю (под ногами нужно хотя бы 3 слоя блоков) и повторите");
            return;
        }
        CustomAnvilMenu menu = new CustomAnvilMenu(player, holder, first, second);
        menu.newName = name;
        menu.showRenameButton();
        menu.showResult();
        PENDING.put(id, menu);
        menu.spawnHolder();
        Server.getInstance().getScheduler().scheduleDelayedTask(InternalPlugin.INSTANCE, () -> {
            // quit, death or teleport during the delay have already returned the items and removed the menu
            if (PENDING.remove(id) != menu || menu.closed) {
                return;
            }
            if (!player.isOnline() || player.getLevel() != menu.level) {
                menu.giveBack(player, true);
                menu.removeHolder();
                return;
            }
            MENUS.put(id, menu);
            if (player.addWindow(menu) == -1) {
                MENUS.remove(id);
                menu.giveBack(player, true);
                menu.removeHolder();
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
        if ((a.getId() == Item.ENCHANTED_BOOK && !b.isNull() && b.getId() != Item.ENCHANTED_BOOK)
                || (a.isNull() && !b.isNull())) {
            return new Object[]{b, a, SECOND, FIRST};
        }
        return new Object[]{a, b, FIRST, SECOND};
    }

    /** Custom recipes go first, then the ordinary ones of the vanilla anvil. */
    private static CustomAnvilRecipe.Result recipe(Item first, Item second) {
        CustomAnvilRecipe.Result result = CustomAnvilRecipe.compute(first, second);
        return result != null ? result : VanillaAnvilRecipe.compute(first, second);
    }

    private void showRenameButton() {
        Item button = decoration("minecraft:name_tag", "§r§eПереименовать");
        button.setLore(this.newName.isEmpty() ? "§r§7Нажмите и введите название"
                : "§r§7Новое название: §f" + this.newName);
        this.setItem(RENAME, button, true);
    }

    /**
     * What the menu would make now: a recipe (renamed if a name was typed), or only the new name when there is a
     * single item and no book or material. Null if there is nothing to do.
     */
    public static CustomAnvilRecipe.Result plan(Item first, Item second, String name) {
        boolean rename = name != null && !name.isEmpty() && !first.isNull() && !name.equals(first.getCustomName());
        CustomAnvilRecipe.Result result = recipe(first, second);
        if (result != null) {
            if (!rename) {
                return result;
            }
            Item named = result.item().clone();
            named.setCustomName(name);
            return new CustomAnvilRecipe.Result(named, result.cost() + 1, result.materialUsed());
        }
        if (!rename || !second.isNull()) {
            return null;
        }
        Item named = first.clone();
        named.setCustomName(name);
        // like in vanilla: one level plus the penalty of the item, never "too expensive" for a plain rename
        return new CustomAnvilRecipe.Result(named, Math.min(MAX_LEVELS, first.getRepairCost() + 1), 0);
    }

    private void showResult() {
        Object[] pair = this.pair();
        CustomAnvilRecipe.Result result = plan((Item) pair[0], (Item) pair[1], this.newName);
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
                    && (change.getSlot() == RESULT || change.getSlot() == RENAME)) {
                if (change.getSlot() == RENAME) {
                    menu.askName();
                    return true;
                }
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

    /**
     * Closes the window (the items go back to the inventory), asks for the name and opens the anvil again with the
     * same items. The items never leave the player while the form is shown, so an ignored form loses nothing.
     */
    private void askName() {
        if (this.closed || this.renamePending) {
            return;
        }
        this.renamePending = true;
        Player player = this.owner;
        Server.getInstance().getScheduler().scheduleDelayedTask(InternalPlugin.INSTANCE, () -> {
            if (this.closed || !player.isOnline()) {
                return;
            }
            Item first = this.getItem(FIRST).clone();
            Item second = this.getItem(SECOND).clone();
            String current = this.newName;
            player.removeWindow(this);
            player.getInventory().sendContents(player);
            player.getCursorInventory().sendContents(player);
            Server.getInstance().getScheduler().scheduleDelayedTask(InternalPlugin.INSTANCE,
                    () -> showNameForm(player, first, second, current), FORM_DELAY);
        }, 1);
    }

    private static void showNameForm(Player player, Item first, Item second, String current) {
        if (!player.isOnline() || !player.isAlive()) {
            return;
        }
        FormWindowCustom form = new FormWindowCustom("Переименовать");
        form.addElement(new ElementInput("Новое название (до " + MAX_NAME + " символов)", "Название", current));
        form.addHandler((who, formId) -> {
            if (!who.isOnline() || !who.isAlive() || MENUS.containsKey(who.getUniqueId())
                    || PENDING.containsKey(who.getUniqueId())) {
                return;
            }
            String name = current;
            if (!form.wasClosed() && form.getResponse() != null) {
                name = cleanName(form.getResponse().getInputResponse(0));
            }
            Item a = takeBack(who, first);
            Item b = takeBack(who, second);
            open(who, a, b, name);
        });
        player.showFormWindow(form);
    }

    private static String cleanName(String name) {
        if (name == null) {
            return "";
        }
        String clean = name.replaceAll("§.?", "").replaceAll("\\p{Cntrl}", "").strip();
        return clean.length() > MAX_NAME ? clean.substring(0, MAX_NAME) : clean;
    }

    /** Takes exactly these items out of the inventory again, or nothing (air) if the player no longer has them all. */
    private static Item takeBack(Player player, Item wanted) {
        if (wanted.isNull()) {
            return Item.get(Item.AIR);
        }
        Map<Integer, Item> contents = player.getInventory().getContents();
        int found = 0;
        for (Item item : contents.values()) {
            if (item.equals(wanted, true, true)) {
                found += item.getCount();
            }
        }
        if (found < wanted.getCount()) {
            return Item.get(Item.AIR);
        }
        int left = wanted.getCount();
        for (Map.Entry<Integer, Item> entry : contents.entrySet()) {
            Item item = entry.getValue();
            if (left == 0 || !item.equals(wanted, true, true)) {
                continue;
            }
            Item rest = item.clone();
            int taken = Math.min(left, rest.getCount());
            left -= taken;
            rest.setCount(rest.getCount() - taken);
            player.getInventory().setItem(entry.getKey(), rest.getCount() > 0 ? rest : Item.get(Item.AIR));
        }
        return wanted.clone();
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
            CustomAnvilRecipe.Result result = plan(first, second, this.newName);
            if (result == null || result.materialUsed() > second.getCount()) {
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
            // mixing potions uses up both stacks, a book is one, a repair takes as many materials as it needs
            Item rest = second.clone();
            rest.setCount(rest.getCount() - result.materialUsed());
            this.setItem(bookSlot, rest.getCount() > 0 ? rest : Item.get(Item.AIR), false);
            if (!this.owner.isCreative()) {
                this.owner.setExperience(this.owner.getExperience(), this.owner.getExperienceLevel() - result.cost());
            }
            for (Item left : this.owner.getInventory().addItem(result.item().clone())) {
                this.level.dropItem(this.owner, left);
            }
            this.level.addSound(this.owner, Sound.RANDOM_ANVIL_USE, 1, 1, this.owner);
            this.newName = "";
            this.showRenameButton();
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
        this.removeHolder();
    }

    /* ---------- the invisible holder of the window ---------- */

    /**
     * Shows the owner what the window hangs on: the invisible {@link MenuCarrier} entity (no block), or in the older
     * modes a chest (hidden spot, bottom of the world, barrier) or a minecart. Only the owner gets these packets,
     * the real world is not changed.
     */
    private void spawnHolder() {
        if (this.position.carrier) {
            MenuCarrier.spawn(this.owner, this.position.entityId, this.getSize(), TITLE);
            return;
        }
        if (this.position.entity) {
            AddEntityPacket add = new AddEntityPacket();
            add.id = "minecraft:chest_minecart";
            add.entityUniqueId = this.position.entityId;
            add.entityRuntimeId = this.position.entityId;
            add.x = (float) this.position.x;
            add.y = (float) this.position.y;
            add.z = (float) this.position.z;
            add.metadata = new EntityMetadata()
                    // no collision, no gravity, no nametag: nothing to aim at, walk into or ride
                    .putLong(Entity.DATA_FLAGS, (1L << Entity.DATA_FLAG_INVISIBLE) | (1L << Entity.DATA_FLAG_IMMOBILE)
                            | (1L << Entity.DATA_FLAG_SILENT))
                    .putString(Entity.DATA_NAMETAG, TITLE)
                    .putString(Entity.DATA_INTERACTIVE_TAG, "")
                    .putFloat(Entity.DATA_SCALE, 0.01f)
                    .putFloat(Entity.DATA_BOUNDING_BOX_WIDTH, 0)
                    .putFloat(Entity.DATA_BOUNDING_BOX_HEIGHT, 0)
                    .putByte(Entity.DATA_CONTAINER_TYPE, 10)
                    .putInt(Entity.DATA_CONTAINER_BASE_SIZE, this.getSize())
                    .putInt(Entity.DATA_CONTAINER_EXTRA_SLOTS_PER_STRENGTH, 0);
            this.owner.dataPacket(add);
            return;
        }
        UpdateBlockPacket block = new UpdateBlockPacket();
        block.x = this.position.getFloorX();
        block.y = this.position.getFloorY();
        block.z = this.position.getFloorZ();
        block.blockRuntimeId = GlobalBlockPalette.getOrCreateRuntimeId(this.owner.protocol,
                Block.get("barrier".equals(holderMode) ? BlockID.BARRIER : BlockID.CHEST).getFullId());
        block.flags = UpdateBlockPacket.FLAG_ALL_PRIORITY;
        block.dataLayer = 0;
        this.owner.dataPacket(block);

        BlockEntityDataPacket data = new BlockEntityDataPacket();
        data.x = block.x;
        data.y = block.y;
        data.z = block.z;
        try {
            data.namedTag = NBTIO.write(new CompoundTag()
                    .putString("id", "Chest")
                    .putString("CustomName", TITLE)
                    .putInt("x", block.x).putInt("y", block.y).putInt("z", block.z), ByteOrder.LITTLE_ENDIAN, true);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        this.owner.dataPacket(data);
    }

    private void removeHolder() {
        if (this.position.carrier) {
            if (this.owner.isOnline()) {
                MenuCarrier.remove(this.owner, this.position.entityId);
            }
            return;
        }
        if (this.position.entity) {
            if (this.owner.isOnline()) {
                RemoveEntityPacket remove = new RemoveEntityPacket();
                remove.eid = this.position.entityId;
                this.owner.dataPacket(remove);
            }
            return;
        }
        if (this.owner.isOnline() && this.owner.getLevel() == this.level) {
            this.level.sendBlocks(new Player[]{this.owner}, new Vector3[]{this.position});
        }
    }

    @Override
    protected void editOpenPacket(ContainerOpenPacket pk) {
        if (this.position.entity) {
            pk.entityId = this.position.entityId;
        }
    }

    @Override
    public boolean canCauseVibration() {
        return false;
    }

    public static final class Holder extends Vector3 implements InventoryHolder {
        private CustomAnvilMenu menu;
        private final long entityId = Entity.entityCount++;
        private final boolean entity;
        /** the entity is the invisible MenuCarrier (and not a minecart), nothing is placed in the world */
        private final boolean carrier;

        Holder(Vector3 at, boolean entity, boolean carrier) {
            super(at.x, at.y, at.z);
            this.entity = entity;
            this.carrier = carrier;
        }

        @Override
        public Inventory getInventory() {
            return this.menu;
        }
    }

    /* ---------- events ---------- */

    public static final class Events implements Listener {

        private final Map<UUID, Long> lastTap = new HashMap<>();

        /** Tapping an anvil opens this menu. Sneaking with an item in hand still places it against the anvil. */
        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void onInteract(PlayerInteractEvent event) {
            Player player = event.getPlayer();
            if (event.getAction() != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || !(event.getBlock() instanceof BlockAnvil)
                    || player.isSpectator()) {
                return;
            }
            if (player.isSneaking() && !player.getInventory().getItemInHand().isNull()) {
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
                menu.removeHolder();
            }
        }
    }
}
