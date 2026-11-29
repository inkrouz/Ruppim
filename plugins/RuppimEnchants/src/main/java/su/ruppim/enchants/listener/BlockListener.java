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
import cn.nukkit.registry.Registries;
import cn.nukkit.scheduler.Task;
import su.ruppim.enchants.RuppimEnchants;
import su.ruppim.enchants.enchant.Ids;
import su.ruppim.enchants.util.Cooldowns;
import su.ruppim.enchants.util.HoeEnchantments;
import su.ruppim.enchants.util.Settings;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Drill, Lumberjack, Magnet, Auto smelt, Protector and Farmer. */
public class BlockListener implements Listener {

    private final RuppimEnchants plugin;
    /** true while the drill or the lumberjack break their extra blocks, so they do not start themselves again */
    private boolean busy;

    public BlockListener(RuppimEnchants plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProtect(BlockBreakEvent event) {
        Item item = event.getItem();
        if (this.plugin.isEnabled("protector") && item != null && item.isHoe()
                && item.hasCustomEnchantment(Ids.PROTECTOR) && HoeEnchantments.isUnripe(event.getBlock())) {
            event.setCancelled();
            event.getPlayer().sendTip("§eКультура ещё не выросла");
        }
    }

    // MONITOR: with an earlier priority another plugin could still cancel after the magnet gave the drops (dupe)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Item item = event.getItem();
        Block block = event.getBlock();
        if (item == null || item.isNull() || !item.hasCompoundTag()) {
            return;
        }

        if (this.plugin.isEnabled("farmer") && item.isHoe() && item.hasCustomEnchantment(Ids.FARMER)) {
            Block replant = HoeEnchantments.replanted(block);
            if (replant != null) {
                Level level = block.getLevel();
                Vector3 pos = block.clone();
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
            if (this.plugin.isEnabled("auto_smelt") && !silkTouch && item.isPickaxe() && isOre(block)
                    && item.hasCustomEnchantment(Ids.AUTO_SMELT)) {
                drops = smelt(drops);
            }
            if (this.plugin.isEnabled("magnet") && item.hasCustomEnchantment(Ids.MAGNET)
                    && block.getLevel().getGameRules().getBoolean(GameRule.DO_TILE_DROPS)) {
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

        if (this.busy) {
            return;
        }
        BlockFace face = event.getFace();
        if (this.plugin.isEnabled("drill") && face != null && (item.isPickaxe() || item.isShovel())
                && item.hasCustomEnchantment(Ids.DRILL)) {
            Settings settings = this.plugin.custom("drill");
            if (Cooldowns.tryUse("drill", player.getUniqueId(), settings.lng("cooldown-ms", 0))) {
                Vector3 center = block.clone();
                this.later(() -> this.drill(player, center, face, settings));
            }
        } else if (this.plugin.isEnabled("lumberjack") && item.isAxe() && isLog(block)
                && item.hasCustomEnchantment(Ids.LUMBERJACK)) {
            Settings settings = this.plugin.custom("lumberjack");
            if (!player.isSneaking() || !settings.bool("sneak-disables", true)) {
                if (Cooldowns.tryUse("lumberjack", player.getUniqueId(), settings.lng("cooldown-ms", 2000))) {
                    Vector3 origin = block.clone();
                    this.later(() -> this.chop(player, origin, settings));
                }
            }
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

    /** Mines an area of size x size (3 for level I, 5 for level II by default), a few blocks deep. */
    private void drill(Player player, Vector3 center, BlockFace face, Settings settings) {
        if (!player.isOnline() || !player.isAlive()) {
            return;
        }
        Item item = player.getInventory().getItemInHand();
        int level = item.isNull() ? 0 : item.getCustomEnchantmentLevel(Ids.DRILL);
        if (level <= 0 || !(item.isPickaxe() || item.isShovel())) {
            return;
        }
        List<Integer> sizes = settings.ints("sizes");
        int size = sizes.isEmpty() ? 2 * level + 1 : sizes.get(Math.min(level, sizes.size()) - 1);
        int radius = Math.max(0, (size - 1) / 2);
        int depth = Math.max(1, settings.integer("depth", 2));
        Level world = player.getLevel();
        this.busy = true;
        try {
            int cx = center.getFloorX();
            int cy = center.getFloorY();
            int cz = center.getFloorZ();
            BlockFace inward = face.getOpposite();
            for (int d = 0; d < depth && !item.isNull(); d++) {
                int ox = inward.getXOffset() * d;
                int oy = inward.getYOffset() * d;
                int oz = inward.getZOffset() * d;
                for (int a = -radius; a <= radius && !item.isNull(); a++) {
                    for (int b = -radius; b <= radius && !item.isNull(); b++) {
                        if (d == 0 && a == 0 && b == 0) {
                            continue;
                        }
                        Vector3 pos = switch (face.getAxis()) {
                            case Y -> new Vector3(cx + a + ox, cy + oy, cz + b + oz);
                            case X -> new Vector3(cx + ox, cy + a + oy, cz + b + oz);
                            default -> new Vector3(cx + a + ox, cy + b + oy, cz + oz);
                        };
                        item = this.breakWith(player, world, pos, face, item,
                                item.isPickaxe() ? ItemTool.TYPE_PICKAXE : ItemTool.TYPE_SHOVEL);
                    }
                }
            }
            player.getInventory().setItemInHand(item);
            player.lastBreak = System.currentTimeMillis();
        } finally {
            this.busy = false;
        }
    }

    private Item breakWith(Player player, Level world, Vector3 pos, BlockFace face, Item item, int toolType) {
        Block block = world.getBlock(pos);
        if (block.getId() == BlockID.AIR || block.getHardness() < 0 || block.canBeFlowedInto()
                || block.getToolType() != toolType) {
            return item;
        }
        player.lastBreak = -1;
        Item result = world.useBreakOn(pos, face, item, player, true);
        return result != null ? result : item;
    }

    /** Fells the whole tree: every connected log (and the leaves, if the config says so). */
    private void chop(Player player, Vector3 origin, Settings settings) {
        if (!player.isOnline() || !player.isAlive()) {
            return;
        }
        Item item = player.getInventory().getItemInHand();
        if (item.isNull() || !item.isAxe() || !item.hasCustomEnchantment(Ids.LUMBERJACK)) {
            return;
        }
        Level world = player.getLevel();
        int max = Math.max(1, settings.integer("max-logs", 256));
        int radius = Math.max(1, settings.integer("max-radius", 12));
        boolean needLeaves = settings.bool("require-leaves", true);
        boolean leaves = settings.bool("break-leaves", false);

        List<Vector3> logs = new ArrayList<>();
        List<Vector3> leafBlocks = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        ArrayDeque<Vector3> queue = new ArrayDeque<>();
        queue.add(origin);
        seen.add(key(origin));
        boolean foundLeaves = false;
        while (!queue.isEmpty() && logs.size() < max) {
            Vector3 current = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        Vector3 next = new Vector3(current.x + dx, current.y + dy, current.z + dz);
                        if (Math.abs(next.x - origin.x) > radius || Math.abs(next.z - origin.z) > radius
                                || Math.abs(next.y - origin.y) > 48 || !seen.add(key(next))) {
                            continue;
                        }
                        Block neighbour = world.getBlock(next);
                        if (isLog(neighbour)) {
                            logs.add(next);
                            queue.add(next);
                        } else if (isLeaves(neighbour)) {
                            foundLeaves = true;
                            leafBlocks.add(next);
                        }
                    }
                }
            }
        }
        // logs of a player's building have no leaves around them and stay untouched
        if (logs.isEmpty() || (needLeaves && !foundLeaves)) {
            return;
        }
        logs.sort((a, b) -> Double.compare(a.y, b.y));
        this.busy = true;
        try {
            for (Vector3 pos : logs) {
                if (item.isNull()) {
                    break;
                }
                item = this.breakAny(player, world, pos, item);
            }
            if (leaves) {
                for (Vector3 pos : leafBlocks) {
                    if (item.isNull()) {
                        break;
                    }
                    item = this.breakAny(player, world, pos, item);
                }
            }
            player.getInventory().setItemInHand(item);
            player.lastBreak = System.currentTimeMillis();
        } finally {
            this.busy = false;
        }
    }

    private Item breakAny(Player player, Level world, Vector3 pos, Item item) {
        Block block = world.getBlock(pos);
        if (block.getId() == BlockID.AIR) {
            return item;
        }
        player.lastBreak = -1;
        Item result = world.useBreakOn(pos, BlockFace.UP, item, player, true);
        return result != null ? result : item;
    }

    private static long key(Vector3 v) {
        return ((long) v.getFloorX() & 0x3FFFFFFL) << 38 | ((long) v.getFloorZ() & 0x3FFFFFFL) << 12 | ((long) v.getFloorY() & 0xFFFL);
    }

    private static boolean isLog(Block block) {
        String name = block.getClass().getSimpleName();
        if (name.contains("Planks") || name.contains("Wooden") || name.contains("Slab") || name.contains("Stair")
                || name.contains("Fence") || name.contains("Door") || name.contains("Button") || name.contains("Plate")
                || name.contains("Sign") || name.contains("Trapdoor") || name.contains("Melon")
                || name.contains("Pumpkin") || name.contains("Mushroom")) {
            return false;
        }
        return name.contains("Log") || name.equals("BlockWood") || name.contains("Hyphae") || name.contains("Stem");
    }

    private static boolean isLeaves(Block block) {
        return block.getClass().getSimpleName().contains("Leaves");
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
