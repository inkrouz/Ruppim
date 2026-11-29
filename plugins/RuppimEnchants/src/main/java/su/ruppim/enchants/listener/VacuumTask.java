package su.ruppim.enchants.listener;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.item.EntityItem;
import cn.nukkit.event.inventory.InventoryPickupItemEvent;
import cn.nukkit.item.Item;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.nbt.tag.ListTag;
import cn.nukkit.scheduler.Task;
import su.ruppim.enchants.enchant.Ids;
import su.ruppim.enchants.util.Settings;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Moves valuable drops around a player into his "Пылесос" shulker box. Runs on the main thread. */
public final class VacuumTask extends Task {

    private static final int SHULKER_SIZE = 27;

    private final double reach;
    private final boolean pauseWhileSneaking;
    private final Set<String> wanted = new HashSet<>();

    private static final List<String> DEFAULT_RESOURCES = List.of(
            "enchanted_golden_apple", "golden_apple", "totem_of_undying", "elytra", "nether_star", "diamond",
            "diamond_block", "emerald", "emerald_block", "netherite_ingot", "netherite_scrap", "netherite_block",
            "ancient_debris", "gold_ingot", "gold_block", "iron_ingot", "iron_block", "copper_ingot", "raw_iron",
            "raw_gold", "raw_copper", "coal", "redstone", "lapis_lazuli", "quartz", "amethyst_shard",
            "ender_pearl", "experience_bottle");

    public VacuumTask(Settings settings) {
        // the same distance at which the player picks items up himself (a new key: old configs have radius: 6)
        this.reach = Math.min(3, Math.max(0.2, settings.dbl("pickup-reach", 1.0)));
        this.pauseWhileSneaking = settings.bool("pause-while-sneaking", true);
        // an old config.yml has no list yet
        List<String> configured = settings.list("resources");
        (configured.isEmpty() ? DEFAULT_RESOURCES : configured)
                .forEach(id -> this.wanted.add(id.contains(":") ? id : "minecraft:" + id));
    }

    public static boolean isShulker(Item item) {
        return item.getId() == Item.SHULKER_BOX || item.getId() == Item.UNDYED_SHULKER_BOX;
    }

    /** Enchanted books, tools, weapons, armor and the configured resources. Everything else is trash. */
    boolean isWanted(Item item) {
        if (isShulker(item)) {
            return false;
        }
        return item.getId() == Item.ENCHANTED_BOOK || item.isTool() || item.isSword() || item.isArmor()
                || item.getMaxDurability() > 0 || item.hasEnchantments()
                || this.wanted.contains(item.getNamespaceId());
    }

    @Override
    public void onRun(int currentTick) {
        for (Player player : cn.nukkit.Server.getInstance().getOnlinePlayers().values()) {
            if (!player.spawned || !player.isAlive() || !(player.isSurvival() || player.isAdventure())
                    || (this.pauseWhileSneaking && player.isSneaking())) {
                continue;
            }
            for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
                Item box = player.getInventory().getItem(slot);
                if (isShulker(box) && box.getCount() == 1
                        && box.hasCompoundTag() && box.hasCustomEnchantment(Ids.VACUUM)) {
                    this.collect(player, slot, box);
                    break;
                }
            }
        }
    }

    private void collect(Player player, int slot, Item box) {
        Entity[] near = player.getLevel().getNearbyEntities(
                player.getBoundingBox().grow(this.reach, 0.5, this.reach), player);
        // the box is only read when there is something to take, the task runs every tick
        if (java.util.Arrays.stream(near).noneMatch(e -> e instanceof EntityItem drop && !drop.closed
                && drop.getPickupDelay() <= 0 && drop.getItem() != null && this.isWanted(drop.getItem()))) {
            return;
        }
        Item[] content = new Item[SHULKER_SIZE];
        CompoundTag tag = box.hasCompoundTag() ? box.getNamedTag() : new CompoundTag();
        for (CompoundTag entry : tag.getList("Items", CompoundTag.class).getAll()) {
            int index = entry.getByte("Slot") & 0xff;
            if (index < SHULKER_SIZE) {
                content[index] = NBTIO.getItemHelper(entry);
            }
        }

        boolean changed = false;
        for (Entity entity : near) {
            if (!(entity instanceof EntityItem drop) || drop.closed || !drop.isAlive() || drop.getPickupDelay() > 0) {
                continue;
            }
            Item item = drop.getItem();
            if (item == null || item.isNull() || item.getCount() <= 0 || !this.isWanted(item)) {
                continue;
            }
            int left = space(content, item);
            if (left <= 0 || !new InventoryPickupItemEvent(player.getInventory(), drop).call()) {
                continue;
            }
            int moved = Math.min(left, item.getCount());
            insert(content, item, moved);
            changed = true;
            if (moved >= item.getCount()) {
                item.setCount(0);
                drop.close();
            } else {
                // the rest stays on the ground, respawn the entity so clients see the new amount
                item.setCount(item.getCount() - moved);
                drop.despawnFromAll();
                drop.spawnToAll();
            }
        }

        if (changed) {
            ListTag<CompoundTag> list = new ListTag<>("Items");
            for (int i = 0; i < SHULKER_SIZE; i++) {
                if (content[i] != null && !content[i].isNull()) {
                    list.add(NBTIO.putItemHelper(content[i], i, true));
                }
            }
            tag.putList("Items", list);
            box.setNamedTag(tag);
            player.getInventory().setItem(slot, box);
        }
    }

    private static int space(Item[] content, Item item) {
        int space = 0;
        for (Item present : content) {
            if (present == null || present.isNull()) {
                space += item.getMaxStackSize();
            } else if (present.equals(item, true, true)) {
                space += Math.max(0, present.getMaxStackSize() - present.getCount());
            }
        }
        return space;
    }

    private static void insert(Item[] content, Item item, int amount) {
        for (Item present : content) {
            if (amount > 0 && present != null && !present.isNull() && present.equals(item, true, true)) {
                int add = Math.min(amount, present.getMaxStackSize() - present.getCount());
                if (add > 0) {
                    present.setCount(present.getCount() + add);
                    amount -= add;
                }
            }
        }
        for (int i = 0; i < content.length && amount > 0; i++) {
            if (content[i] == null || content[i].isNull()) {
                Item copy = item.clone();
                copy.setCount(Math.min(amount, item.getMaxStackSize()));
                content[i] = copy;
                amount -= copy.getCount();
            }
        }
    }
}
