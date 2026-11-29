package su.ruppim.enchants.listener;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockID;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.item.Item;
import cn.nukkit.item.ItemTool;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.level.GameRule;
import cn.nukkit.level.Level;
import cn.nukkit.math.BlockFace;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.registry.Registries;
import cn.nukkit.scheduler.Task;
import su.ruppim.enchants.enchant.*;
import su.ruppim.enchants.util.HoeEnchantments;

import java.util.ArrayList;
import java.util.List;

/** Drill, Magnet, Auto smelt, Protector and Farmer. */
public class BlockListener implements Listener {

    private final PluginBase plugin;
    /** true while the drill breaks its extra blocks, so they do not start a drill of their own */
    private boolean drilling;

    public BlockListener(PluginBase plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProtect(BlockBreakEvent event) {
        Item item = event.getItem();
        if (item != null && item.isHoe() && item.hasCustomEnchantment(EnchantmentProtector.IDENTIFIER)
                && HoeEnchantments.isUnripe(event.getBlock())) {
            event.setCancelled();
            event.getPlayer().sendTip("§eКультура ещё не выросла");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Item item = event.getItem();
        Block block = event.getBlock();
        if (item == null || item.isNull() || !item.hasCompoundTag()) {
            return;
        }

        if (item.isHoe() && item.hasCustomEnchantment(EnchantmentFarmer.IDENTIFIER)) {
            Block replant = HoeEnchantments.replanted(block);
            if (replant != null) {
                Level level = block.getLevel();
                Vector3 pos = block.clone();
                // planted for free, the harvest itself stays with the player
                this.later(() -> {
                    if (level.getBlock(pos).getId() == BlockID.AIR) {
                        level.setBlock(pos, replant, true, true);
                    }
                });
            }
        }

        if (!player.isCreative()) {
            Item[] drops = event.getDrops();
            boolean silkTouch = item.hasEnchantment(Enchantment.ID_SILK_TOUCH);
            if (!silkTouch && item.isPickaxe() && isOre(block)
                    && item.hasCustomEnchantment(EnchantmentAutoSmelt.IDENTIFIER)) {
                drops = smelt(drops);
            }
            if (item.hasCustomEnchantment(EnchantmentMagnet.IDENTIFIER)
                    && block.getLevel().getGameRules().getBoolean(GameRule.DO_TILE_DROPS)) {
                // what does not fit stays on the ground
                List<Item> rest = new ArrayList<>();
                for (Item drop : drops) {
                    if (drop.getCount() > 0) {
                        for (Item left : player.getInventory().addItem(drop.clone())) {
                            rest.add(left);
                        }
                    }
                }
                drops = rest.toArray(new Item[0]);
            }
            event.setDrops(drops);
        }

        BlockFace face = event.getFace();
        if (!this.drilling && face != null && (item.isPickaxe() || item.isShovel())
                && item.hasCustomEnchantment(EnchantmentDrill.IDENTIFIER)) {
            Vector3 center = block.clone();
            this.later(() -> this.drill(player, center, face));
        }
    }

    private void later(Runnable runnable) {
        this.plugin.getServer().getScheduler().scheduleDelayedTask(new Task() {
            @Override
            public void onRun(int currentTick) {
                runnable.run();
            }
        }, 1);
    }

    /** Additionally mines a 3x3 area, 2 blocks deep (away from the player). */
    private void drill(Player player, Vector3 center, BlockFace face) {
        if (!player.isOnline() || !player.isAlive()) {
            return;
        }
        Item item = player.getInventory().getItemInHand();
        if (item.isNull() || !(item.isPickaxe() || item.isShovel())
                || !item.hasCustomEnchantment(EnchantmentDrill.IDENTIFIER)) {
            return;
        }
        Level level = player.getLevel();
        this.drilling = true;
        try {
            int cx = center.getFloorX();
            int cy = center.getFloorY();
            int cz = center.getFloorZ();
            BlockFace inward = face.getOpposite();
            for (int d = 0; d < 2 && !item.isNull(); d++) {
                int ox = inward.getXOffset() * d;
                int oy = inward.getYOffset() * d;
                int oz = inward.getZOffset() * d;
                for (int a = -1; a <= 1 && !item.isNull(); a++) {
                    for (int b = -1; b <= 1 && !item.isNull(); b++) {
                        if (d == 0 && a == 0 && b == 0) {
                            continue;
                        }
                        Vector3 pos = switch (face.getAxis()) {
                            case Y -> new Vector3(cx + a + ox, cy + oy, cz + b + oz);
                            case X -> new Vector3(cx + ox, cy + a + oy, cz + b + oz);
                            default -> new Vector3(cx + a + ox, cy + b + oy, cz + oz);
                        };
                        Block block = level.getBlock(pos);
                        if (block.getId() == BlockID.AIR || block.getHardness() < 0 || block.canBeFlowedInto()) {
                            continue;
                        }
                        int toolType = block.getToolType();
                        if (!((item.isPickaxe() && toolType == ItemTool.TYPE_PICKAXE)
                                || (item.isShovel() && toolType == ItemTool.TYPE_SHOVEL))) {
                            continue;
                        }
                        player.lastBreak = -1;
                        Item result = level.useBreakOn(pos, face, item, player, true);
                        if (result != null) {
                            item = result;
                        }
                    }
                }
            }
            player.getInventory().setItemInHand(item);
            player.lastBreak = System.currentTimeMillis();
        } finally {
            this.drilling = false;
        }
    }

    private static boolean isOre(Block block) {
        String name = block.getClass().getSimpleName();
        return name.contains("Ore") || name.contains("AncientDebris");
    }

    private static Item[] smelt(Item[] drops) {
        Item[] result = new Item[drops.length];
        for (int i = 0; i < drops.length; i++) {
            var recipe = Registries.RECIPE.matchFurnaceRecipe(drops[i]);
            if (recipe == null) {
                result[i] = drops[i];
            } else {
                Item smelted = recipe.getResult().clone();
                smelted.setCount(drops[i].getCount());
                result[i] = smelted;
            }
        }
        return result;
    }
}
