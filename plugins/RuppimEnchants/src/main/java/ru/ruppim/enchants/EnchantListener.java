package ru.ruppim.enchants;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockID;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityLiving;
import cn.nukkit.entity.projectile.EntityProjectile;
import cn.nukkit.entity.projectile.EntityThrownTrident;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.event.entity.EntityDamageByChildEntityEvent;
import cn.nukkit.event.entity.EntityShootBowEvent;
import cn.nukkit.event.entity.ProjectileLaunchEvent;
import cn.nukkit.event.inventory.InventoryTransactionEvent;
import cn.nukkit.event.player.PlayerItemBreakEvent;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.inventory.PlayerCursorInventory;
import cn.nukkit.inventory.PlayerInventory;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import cn.nukkit.item.Item;
import cn.nukkit.item.ItemTool;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.custom.CustomEnchantmentDisplayLore;
import cn.nukkit.level.Level;
import cn.nukkit.level.Location;
import cn.nukkit.level.Sound;
import cn.nukkit.math.BlockFace;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.nbt.tag.ListTag;
import cn.nukkit.plugin.Plugin;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class EnchantListener implements Listener {

    private static final String TELEPORT_TAG = "ruppimTeleport";

    private final Plugin plugin;
    /** players whose drill is digging right now */
    private final Set<UUID> drilling = new HashSet<>();

    EnchantListener(Plugin plugin) {
        this.plugin = plugin;
    }

    private static boolean has(Item item, String id) {
        return item != null && !item.isNull() && item.hasCustomEnchantment(id);
    }

    private void nextTick(Runnable runnable) {
        this.plugin.getServer().getScheduler().scheduleDelayedTask(this.plugin, runnable, 1);
    }

    // ---------------- books: tap the book, then the item ----------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTransaction(InventoryTransactionEvent event) {
        List<InventoryAction> actions = new ArrayList<>(event.getTransaction().getActions());
        if (actions.size() != 2
                || !(actions.get(0) instanceof SlotChangeAction first)
                || !(actions.get(1) instanceof SlotChangeAction second)) {
            return;
        }
        Player player = event.getTransaction().getSource();
        if (!this.applyBook(player, first, second, event)) {
            this.applyBook(player, second, first, event);
        }
    }

    private boolean applyBook(Player player, SlotChangeAction tool, SlotChangeAction book,
                              InventoryTransactionEvent event) {
        // the clicked item must be in a real inventory slot; tapping an item onto the book stays a swap
        if (!(tool.getInventory() instanceof PlayerInventory)
                || !(book.getInventory() instanceof PlayerInventory || book.getInventory() instanceof PlayerCursorInventory)
                || (tool.getInventory() == book.getInventory() && tool.getSlot() == book.getSlot())) {
            return false;
        }
        Item toolItem = tool.getSourceItem();
        Item bookItem = book.getSourceItem();
        if (toolItem.isNull() || toolItem.getCount() != 1 || bookItem.getId() != Item.ENCHANTED_BOOK
                || !tool.getTargetItem().equals(bookItem, true, true)
                || !book.getTargetItem().equals(toolItem, true, true)
                || !tool.isValid(player) || !book.isValid(player)) {
            return false;
        }
        Item result = CustomBooks.apply(toolItem, bookItem);
        if (result == null) {
            return false;
        }
        // the server inventory is untouched so far; the core re-sends it after the cancelled transaction
        event.setCancelled();
        Item rest = bookItem.clone();
        rest.setCount(rest.getCount() - 1);
        tool.getInventory().setItem(tool.getSlot(), result);
        book.getInventory().setItem(book.getSlot(), rest.getCount() > 0 ? rest : Item.get(Item.AIR));
        player.getLevel().addSound(player, Sound.RANDOM_ANVIL_USE, 1, 1, player);
        return true;
    }

    // ---------------- mining ----------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreakCheck(BlockBreakEvent event) {
        Item item = event.getItem();
        if (item.isHoe() && has(item, EnchantmentProtector.IDENTIFIER) && HoeEnchantments.isUnripe(event.getBlock())) {
            event.setCancelled();
            event.getPlayer().sendTip("§eКультура ещё не выросла");
            return;
        }
        if (item.isPickaxe() && has(item, EnchantmentAutoSmelt.IDENTIFIER)
                && !item.hasEnchantment(Enchantment.ID_SILK_TOUCH) && isOre(event.getBlock())) {
            Item[] drops = event.getDrops();
            Item[] smelted = new Item[drops.length];
            for (int i = 0; i < drops.length; i++) {
                var recipe = cn.nukkit.registry.Registries.RECIPE.matchFurnaceRecipe(drops[i]);
                smelted[i] = drops[i];
                if (recipe != null) {
                    smelted[i] = recipe.getResult().clone();
                    smelted[i].setCount(drops[i].getCount());
                }
            }
            event.setDrops(smelted);
        }
    }

    private static boolean isOre(Block block) {
        String name = block.getClass().getSimpleName();
        return name.contains("Ore") || name.contains("AncientDebris");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Item item = event.getItem();
        Block block = event.getBlock();
        Level level = block.getLevel();

        if (has(item, EnchantmentMagnet.IDENTIFIER) && !player.isCreative() && event.getDrops().length > 0) {
            Item[] drops = Arrays.stream(event.getDrops()).map(Item::clone).toArray(Item[]::new);
            event.setDrops(new Item[0]);
            this.nextTick(() -> {
                // give the drops only if the block is really gone
                if (level.getBlockIdAt(block.getFloorX(), block.getFloorY(), block.getFloorZ()) == block.getId()) {
                    return;
                }
                for (Item drop : drops) {
                    if (drop.isNull() || drop.getCount() <= 0) {
                        continue;
                    }
                    if (player.isOnline() && player.isAlive()) {
                        for (Item rest : player.getInventory().addItem(drop)) {
                            level.dropItem(block.add(0.5, 0.5, 0.5), rest);
                        }
                    } else {
                        level.dropItem(block.add(0.5, 0.5, 0.5), drop);
                    }
                }
            });
        }

        if (item.isHoe() && has(item, EnchantmentFarmer.IDENTIFIER)) {
            Block replant = HoeEnchantments.replanted(block);
            if (replant != null) {
                this.nextTick(() -> {
                    Block now = level.getBlock(block);
                    boolean soil = block.getId() == BlockID.COCOA
                            || now.down().getId() == (block.getId() == BlockID.NETHER_WART ? BlockID.SOUL_SAND : BlockID.FARMLAND);
                    if (now.getId() == BlockID.AIR && soil) {
                        level.setBlock(now, replant, true, true);
                    }
                });
            }
        }

        if (event.getFace() != null && (item.isPickaxe() || item.isShovel())
                && has(item, EnchantmentDrill.IDENTIFIER) && !this.drilling.contains(player.getUniqueId())) {
            BlockFace face = event.getFace();
            int slot = player.getInventory().getHeldItemIndex();
            this.nextTick(() -> this.drill(player, slot, block, face));
        }
    }

    /** "Бур": digs a 3x3 area, 2 blocks deep, away from the player. */
    private void drill(Player player, int slot, Block center, BlockFace face) {
        if (!player.isOnline() || !player.isAlive() || player.getLevel() != center.getLevel()
                || player.getInventory().getHeldItemIndex() != slot) {
            return;
        }
        Item tool = player.getInventory().getItemInHand();
        if (!has(tool, EnchantmentDrill.IDENTIFIER)) {
            return;
        }
        Level level = center.getLevel();
        this.drilling.add(player.getUniqueId());
        try {
            BlockFace inward = face.getOpposite();
            for (int d = 0; d < 2 && !tool.isNull(); d++) {
                for (int a = -1; a <= 1 && !tool.isNull(); a++) {
                    for (int b = -1; b <= 1 && !tool.isNull(); b++) {
                        if (d == 0 && a == 0 && b == 0) {
                            continue;
                        }
                        int ox = inward.getXOffset() * d;
                        int oy = inward.getYOffset() * d;
                        int oz = inward.getZOffset() * d;
                        int cx = center.getFloorX();
                        int cy = center.getFloorY();
                        int cz = center.getFloorZ();
                        Vector3 pos = switch (face.getAxis()) {
                            case Y -> new Vector3(cx + a + ox, cy + oy, cz + b + oz);
                            case X -> new Vector3(cx + ox, cy + a + oy, cz + b + oz);
                            default -> new Vector3(cx + a + ox, cy + b + oy, cz + oz);
                        };
                        Block block = level.getBlock(pos);
                        if (block.getId() == BlockID.AIR || block.getHardness() < 0 || block.canBeFlowedInto()) {
                            continue;
                        }
                        int type = block.getToolType();
                        if (!((tool.isPickaxe() && type == ItemTool.TYPE_PICKAXE)
                                || (tool.isShovel() && type == ItemTool.TYPE_SHOVEL))) {
                            continue;
                        }
                        player.lastBreak = -1;
                        Item after = level.useBreakOn(pos, face, tool, player, true);
                        if (after != null) {
                            tool = after;
                        }
                    }
                }
            }
            player.lastBreak = System.currentTimeMillis();
            if (!player.isCreative()) {
                player.getInventory().setItem(slot, tool);
            }
        } finally {
            this.drilling.remove(player.getUniqueId());
        }
    }

    // ---------------- "Шанс" ----------------

    @EventHandler(priority = EventPriority.NORMAL)
    public void onItemBreak(PlayerItemBreakEvent event) {
        Item broken = event.getItem();
        if (!has(broken, EnchantmentChance.IDENTIFIER)) {
            return;
        }
        Item restored = broken.clone();
        restored.setCount(1);
        restored.setDamage(0);
        CompoundTag tag = restored.getNamedTag();
        ListTag<CompoundTag> kept = new ListTag<>("custom_ench");
        for (CompoundTag entry : tag.getList("custom_ench", CompoundTag.class).getAll()) {
            if (!entry.getString("id").equals(EnchantmentChance.IDENTIFIER)) {
                kept.add(entry);
            }
        }
        if (kept.size() > 0) {
            tag.putList("custom_ench", kept);
        } else {
            tag.remove("custom_ench");
        }
        restored.setNamedTag(tag);
        new CustomEnchantmentDisplayLore().apply(restored, Arrays.stream(restored.getEnchantments())
                .filter(e -> e.getId() == Enchantment.CUSTOM_ENCHANTMENT_ID).toList());
        event.setReplacement(restored);
        event.getPlayer().sendMessage("§aШанс спас ваш предмет! Чар «Шанс» израсходован.");
    }

    // ---------------- "Телепорт" ----------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (has(event.getBow(), EnchantmentTeleport.IDENTIFIER)) {
            event.getProjectile().namedTag.putBoolean(TELEPORT_TAG, true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof EntityThrownTrident trident
                && has(trident.getItem(), EnchantmentTeleport.IDENTIFIER)) {
            trident.namedTag.putBoolean(TELEPORT_TAG, true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByChildEntityEvent event) {
        if (!(event.getChild() instanceof EntityProjectile projectile)
                || !projectile.namedTag.getBoolean(TELEPORT_TAG)
                || !(event.getDamager() instanceof Player shooter)
                || !(event.getEntity() instanceof EntityLiving target) || target == shooter
                || (target instanceof Player victim && !victim.isSurvival() && !victim.isAdventure())
                || ThreadLocalRandom.current().nextBoolean()) {
            return;
        }
        this.nextTick(() -> swap(shooter, target));
    }

    private static void swap(Player shooter, Entity target) {
        if (!shooter.isOnline() || !shooter.isAlive() || !target.isAlive() || target.getLevel() != shooter.getLevel()) {
            return;
        }
        Location from = shooter.getLocation();
        Location to = target.getLocation();
        if (shooter.teleport(new Location(to.x, to.y, to.z, from.yaw, from.pitch, to.level),
                PlayerTeleportEvent.TeleportCause.PLUGIN)) {
            target.teleport(new Location(from.x, from.y, from.z, to.yaw, to.pitch, from.level),
                    PlayerTeleportEvent.TeleportCause.PLUGIN);
        }
    }
}
