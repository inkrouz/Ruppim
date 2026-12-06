package su.ruppim.potions;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockID;
import cn.nukkit.inventory.BaseInventory;
import cn.nukkit.inventory.CustomAnvilRecipe;
import cn.nukkit.inventory.InventoryHolder;
import cn.nukkit.inventory.InventoryType;
import cn.nukkit.item.Item;
import cn.nukkit.item.ItemPotion;
import cn.nukkit.item.MixedPotion;
import cn.nukkit.level.Level;
import cn.nukkit.level.Sound;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.network.protocol.BlockEntityDataPacket;
import cn.nukkit.network.protocol.ContainerClosePacket;
import cn.nukkit.network.protocol.ContainerOpenPacket;
import cn.nukkit.network.protocol.UpdateBlockPacket;
import cn.nukkit.network.protocol.types.inventory.ContainerType;
import cn.nukkit.registry.Registries;

import java.io.IOException;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * The potion "anvil" menu that only its owner sees:
 * [input 1] (+) [input 2] (=) [result]. Everything else is decoration.
 * <p>
 * Normally the window is opened through an invisible entity ({@link EntityMenu}) and nothing is placed in the world.
 * Only if that entity type could not be registered, a chest is shown on the client inside solid rock (fallback).
 */
final class AnvilMenu extends BaseInventory {

    static final int FIRST = 10;
    static final int SECOND = 12;
    static final int RESULT = 15;
    private static final int PLUS = 11;
    private static final int ARROW = 13;
    private static final String DECORATION = "ruppimMenu";

    /** the position the window belongs to: the player's feet, or the hidden chest in the fallback mode */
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
    private final int cost;
    private boolean closed;
    /** id of the invisible entity the window is opened through, -1 in the fallback chest mode */
    private long entityId = -1;

    AnvilMenu(Player owner, Holder position, int cost) {
        super(position, InventoryType.CHEST);
        position.menu = this;
        this.owner = owner;
        this.level = owner.getLevel();
        this.position = position;
        this.cost = cost;
        for (int slot = 0; slot < this.getSize(); slot++) {
            if (slot != FIRST && slot != SECOND && slot != RESULT) {
                this.setItem(slot, decoration("minecraft:gray_stained_glass_pane", "§r "), false);
            }
        }
        this.setItem(PLUS, decoration("minecraft:anvil", "§r§f+  §7положите два зелья"), false);
        this.setItem(ARROW, decoration("minecraft:arrow", "§r§f=  §7результат справа"), false);
        this.showResult();
    }

    Level level() {
        return this.level;
    }

    private static Item decoration(String id, String name) {
        Item item = Item.fromString(id);
        item.setNamedTag(new CompoundTag().putByte(DECORATION, 1));
        item.setCustomName(name);
        return item;
    }

    static boolean isDecoration(Item item) {
        return item != null && item.hasCompoundTag() && item.getNamedTag().contains(DECORATION);
    }

    /** only drinkable potions with effects can be put into the inputs */
    static boolean accepts(Item item) {
        if (item.isNull()) {
            return true;
        }
        if (!(item instanceof ItemPotion)) {
            return false;
        }
        Item one = item.clone();
        one.setCount(1);
        return MixedPotion.compute(one, one.clone()) != null;
    }

    /** Sends the invisible entity to the owner; no block is placed anywhere. */
    void spawnEntity() {
        this.entityId = EntityMenu.spawn(this.owner, this.getSize(), "Наковальня зелий");
    }

    /** Fallback only: places the chest block on the client; the real world is not changed. */
    void sendChest() {
        UpdateBlockPacket block = new UpdateBlockPacket();
        block.x = this.position.getFloorX();
        block.y = this.position.getFloorY();
        block.z = this.position.getFloorZ();
        block.blockRuntimeId = cn.nukkit.level.GlobalBlockPalette.getOrCreateRuntimeId(
                this.owner.protocol, Block.get(BlockID.CHEST).getFullId());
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
                    .putString("CustomName", "Наковальня зелий")
                    .putInt("x", block.x).putInt("y", block.y).putInt("z", block.z), ByteOrder.LITTLE_ENDIAN, true);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        this.owner.dataPacket(data);
    }

    /** Takes away whatever was shown to the owner for this window: the entity, or the fallback chest. */
    void release() {
        if (!this.owner.isOnline()) {
            this.entityId = -1;
            return;
        }
        if (this.entityId >= 0) {
            EntityMenu.remove(this.owner, this.entityId);
            this.entityId = -1;
        } else if (this.owner.getLevel() == this.level) {
            this.level.sendBlocks(new Player[]{this.owner}, new Vector3[]{this.position});
        }
    }

    @Override
    public void onOpen(Player who) {
        super.onOpen(who);
        ContainerOpenPacket open = new ContainerOpenPacket();
        open.windowId = who.getWindowId(this);
        open.type = this.getType().getNetworkType();
        open.x = this.position.getFloorX();
        open.y = this.position.getFloorY();
        open.z = this.position.getFloorZ();
        if (this.entityId >= 0) {
            open.entityId = this.entityId;
        }
        who.dataPacket(open);
        this.sendContents(who);
    }

    /** pairs that can be combined: the smaller of the two stacks */
    private int pairs() {
        Item first = this.getItem(FIRST);
        Item second = this.getItem(SECOND);
        return first.isNull() || second.isNull() ? 0 : Math.min(first.getCount(), second.getCount());
    }

    private CustomAnvilRecipe.Result compute(int amount) {
        if (amount < 1) {
            return null;
        }
        Item first = this.getItem(FIRST).clone();
        Item second = this.getItem(SECOND).clone();
        first.setCount(amount);
        second.setCount(amount);
        return MixedPotion.compute(first, second);
    }

    private void showResult() {
        int amount = this.pairs();
        CustomAnvilRecipe.Result result = this.compute(amount);
        Item preview;
        if (result == null) {
            preview = decoration("minecraft:barrier",
                    amount == 0 ? "§r§7Результат" : "§r§cЭти зелья нельзя совместить");
        } else {
            preview = result.item().clone();
            List<String> lore = new ArrayList<>(List.of(preview.getLore()));
            lore.add("§r§aНажмите, чтобы забрать");
            if (this.cost > 0) {
                lore.add("§r§7Стоимость: " + this.cost + " ур.");
            }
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

    /** The result was clicked: the server itself takes the inputs and gives the result. */
    void combine() {
        if (this.closed || !this.owner.isAlive()) {
            return;
        }
        int amount = this.pairs();
        CustomAnvilRecipe.Result result = this.compute(amount);
        if (result == null) {
            return;
        }
        if (this.cost > 0 && !this.owner.isCreative()) {
            if (this.owner.getExperienceLevel() < this.cost) {
                this.owner.sendMessage("§cНужно уровней опыта: " + this.cost);
                return;
            }
            this.owner.setExperience(this.owner.getExperience(), this.owner.getExperienceLevel() - this.cost);
        }
        for (int slot : new int[]{FIRST, SECOND}) {
            Item rest = this.getItem(slot).clone();
            rest.setCount(rest.getCount() - amount);
            this.setItem(slot, rest.getCount() > 0 ? rest : Item.get(Item.AIR));
        }
        Item bottles = Item.get(Item.GLASS_BOTTLE);
        bottles.setCount(amount);
        for (Item left : this.owner.getInventory().addItem(result.item(), bottles)) {
            this.level.dropItem(this.owner, left);
        }
        this.level.addSound(this.owner, Sound.RANDOM_ANVIL_USE, 1, 1, this.owner);
    }

    /** Removes the potions from the inputs and returns them. */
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
        if (who.getClosingWindowId() != Integer.MAX_VALUE) {
            ContainerClosePacket close = new ContainerClosePacket();
            close.windowId = who.getWindowId(this);
            close.wasServerInitiated = who.getClosingWindowId() != close.windowId;
            close.type = ContainerType.from(this.getType().getNetworkType());
            who.dataPacket(close);
        }
        super.onClose(who);
        if (who != this.owner || this.closed) {
            return;
        }
        this.closed = true;
        // potions left in the inputs go back to the player
        for (Item item : this.takeInputs()) {
            for (Item left : who.getInventory().addItem(item)) {
                this.level.dropItem(who, left);
            }
        }
        this.release();
    }
}
