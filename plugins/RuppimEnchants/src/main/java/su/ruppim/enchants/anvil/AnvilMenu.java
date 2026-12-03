package su.ruppim.enchants.anvil;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockID;
import cn.nukkit.inventory.ContainerInventory;
import cn.nukkit.inventory.CustomAnvilRecipe;
import cn.nukkit.inventory.InventoryHolder;
import cn.nukkit.inventory.InventoryType;
import cn.nukkit.item.Item;
import cn.nukkit.item.ItemPotion;
import cn.nukkit.level.GlobalBlockPalette;
import cn.nukkit.level.Level;
import cn.nukkit.level.Sound;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.network.protocol.BlockEntityDataPacket;
import cn.nukkit.network.protocol.UpdateBlockPacket;

import java.io.IOException;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Replaces the anvil screen: a small window of five slots.
 * [item] [book or potion] [result] [glass] [glass, or the button of the vanilla anvil].
 * Nothing else can be put in or taken out.
 * <p>
 * The vanilla client decides the result of its own anvil and knows nothing about custom enchantments,
 * so the result is made by the server ({@link CustomAnvilRecipe}).
 */
final class AnvilMenu extends ContainerInventory {

    static final int FIRST = 0;
    static final int SECOND = 1;
    static final int RESULT = 2;
    private static final int GLASS = 3;
    /** at a real anvil: the button of the vanilla anvil, otherwise glass */
    static final int BUTTON = 4;

    private static final int MAX_LEVELS = 39;
    private static final String DECORATION = "ruppimMenu";

    /** the block of the anvil that was clicked */
    static final class Holder extends Vector3 implements InventoryHolder {
        private AnvilMenu menu;

        Holder(Vector3 at) {
            super(at.getFloorX(), at.getFloorY(), at.getFloorZ());
        }

        @Override
        public cn.nukkit.inventory.Inventory getInventory() {
            return this.menu;
        }
    }

    private final Player owner;
    private final Level level;
    private final Holder position;
    private final boolean real;
    private boolean closed;

    /**
     * @param real true if the window is opened at a real anvil (the fake block takes its place for a moment),
     *             false if it is opened by a command: the fake block is then hidden in the ground
     */
    AnvilMenu(Player owner, Holder position, boolean real) {
        super(position, InventoryType.HOPPER);
        position.menu = this;
        this.owner = owner;
        this.level = owner.getLevel();
        this.position = position;
        this.real = real;
        this.setItem(GLASS, decoration("minecraft:gray_stained_glass_pane", "§r ", null), false);
        this.setItem(BUTTON, real
                ? decoration("minecraft:anvil", "§r§eОбычная наковальня", "§r§7Починка, переименование и обычные чары")
                : decoration("minecraft:gray_stained_glass_pane", "§r ", null), false);
        this.showResult();
    }

    boolean hasButton() {
        return this.real;
    }

    Level level() {
        return this.level;
    }

    Vector3 position() {
        return this.position;
    }

    private static Item decoration(String id, String name, String lore) {
        Item item = Item.fromString(id);
        item.setNamedTag(new CompoundTag().putByte(DECORATION, 1));
        item.setCustomName(name);
        if (lore != null) {
            item.setLore(lore);
        }
        return item;
    }

    static boolean isDecoration(Item item) {
        return item != null && item.hasCompoundTag() && item.getNamedTag().contains(DECORATION);
    }

    /** Only the two input slots take items: any item first, a book or a potion second. */
    static boolean accepts(int slot, Item item) {
        if (item.isNull()) {
            return true;
        }
        if (isDecoration(item)) {
            return false;
        }
        return slot == FIRST || item.getId() == Item.ENCHANTED_BOOK || item instanceof ItemPotion;
    }

    /** Puts the hopper on the client in place of the anvil. The world itself is not changed. */
    void sendBlock() {
        UpdateBlockPacket block = new UpdateBlockPacket();
        block.x = this.position.getFloorX();
        block.y = this.position.getFloorY();
        block.z = this.position.getFloorZ();
        block.blockRuntimeId = GlobalBlockPalette.getOrCreateRuntimeId(
                this.owner.protocol, Block.get(BlockID.HOPPER_BLOCK).getFullId());
        block.flags = UpdateBlockPacket.FLAG_ALL_PRIORITY;
        block.dataLayer = 0;
        this.owner.dataPacket(block);

        BlockEntityDataPacket data = new BlockEntityDataPacket();
        data.x = block.x;
        data.y = block.y;
        data.z = block.z;
        try {
            data.namedTag = NBTIO.write(new CompoundTag()
                    .putString("id", "Hopper")
                    .putString("CustomName", "Наковальня")
                    .putInt("x", block.x).putInt("y", block.y).putInt("z", block.z), ByteOrder.LITTLE_ENDIAN, true);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        this.owner.dataPacket(data);
    }

    /** Shows the real anvil again. */
    void restoreBlock() {
        if (this.owner.isOnline() && this.owner.getLevel() == this.level) {
            this.level.sendBlocks(new Player[]{this.owner}, new Vector3[]{this.position});
        }
    }

    private boolean twoPotions() {
        return this.getItem(FIRST) instanceof ItemPotion && this.getItem(SECOND) instanceof ItemPotion;
    }

    /** How many potion pairs are mixed at once: as many as the player has put in. */
    private int amount() {
        Item first = this.getItem(FIRST);
        Item second = this.getItem(SECOND);
        if (first.isNull() || second.isNull()) {
            return 0;
        }
        return this.twoPotions() ? Math.min(first.getCount(), second.getCount()) : 1;
    }

    private CustomAnvilRecipe.Result compute(int amount) {
        if (amount < 1) {
            return null;
        }
        Item first = this.getItem(FIRST).clone();
        Item second = this.getItem(SECOND).clone();
        if (this.twoPotions()) {
            first.setCount(amount);
            second.setCount(amount);
        }
        return CustomAnvilRecipe.compute(first, second);
    }

    private void showResult() {
        int amount = this.amount();
        CustomAnvilRecipe.Result result = this.compute(amount);
        Item preview;
        if (result == null) {
            preview = decoration("minecraft:barrier",
                    amount == 0 ? "§r§7Результат" : "§r§cЭти предметы нельзя совместить", null);
        } else {
            preview = result.item().clone();
            List<String> lore = new ArrayList<>(List.of(preview.getLore()));
            lore.add("§r§aНажмите, чтобы забрать");
            lore.add("§r§7Стоимость: " + result.cost() + " ур. (у вас " + this.owner.getExperienceLevel() + ")");
            preview.setLore(lore.toArray(new String[0]));
            CompoundTag tag = preview.getNamedTag();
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

    /** The result was clicked: the server takes the inputs itself and gives the result. */
    void combine() {
        if (this.closed || !this.owner.isAlive()) {
            return;
        }
        int amount = this.amount();
        CustomAnvilRecipe.Result result = this.compute(amount);
        if (result == null) {
            return;
        }
        int cost = result.cost();
        if (!this.owner.isCreative()) {
            if (cost > MAX_LEVELS) {
                this.owner.sendMessage("§cСлишком дорого: " + cost + " ур. (максимум " + MAX_LEVELS + ")");
                return;
            }
            if (this.owner.getExperienceLevel() < cost) {
                this.owner.sendMessage("§cНе хватает опыта: нужно " + cost + " ур., у вас " + this.owner.getExperienceLevel());
                return;
            }
            this.owner.setExperience(this.owner.getExperience(), this.owner.getExperienceLevel() - cost);
        }

        boolean potions = this.twoPotions();
        if (potions) {
            for (int slot : new int[]{FIRST, SECOND}) {
                this.shrink(slot, amount);
            }
        } else {
            this.setItem(FIRST, Item.get(Item.AIR));
            this.shrink(SECOND, 1);
        }

        List<Item> give = new ArrayList<>();
        give.add(result.item());
        if (potions) {
            // every pair of potions leaves one empty bottle
            Item bottles = Item.get(Item.GLASS_BOTTLE);
            bottles.setCount(amount);
            give.add(bottles);
        }
        for (Item left : this.owner.getInventory().addItem(give.toArray(new Item[0]))) {
            this.level.dropItem(this.owner, left);
        }
        this.level.addSound(this.owner, Sound.RANDOM_ANVIL_USE, 1, 1, this.owner);
    }

    private void shrink(int slot, int amount) {
        Item rest = this.getItem(slot).clone();
        rest.setCount(rest.getCount() - amount);
        this.setItem(slot, rest.getCount() > 0 ? rest : Item.get(Item.AIR));
    }

    /** Removes what the player has put into the inputs and returns it. */
    List<Item> takeInputs() {
        List<Item> result = new ArrayList<>();
        for (int slot : new int[]{FIRST, SECOND}) {
            Item item = this.getItem(slot);
            if (!item.isNull()) {
                result.add(item.clone());
                this.setItem(slot, Item.get(Item.AIR), false);
            }
        }
        return result;
    }

    @Override
    public void onClose(Player who) {
        super.onClose(who);
        if (who != this.owner || this.closed) {
            return;
        }
        this.closed = true;
        // whatever is left in the inputs goes back to the player
        for (Item item : this.takeInputs()) {
            for (Item left : who.getInventory().addItem(item)) {
                this.level.dropItem(who, left);
            }
        }
        this.restoreBlock();
    }
}
