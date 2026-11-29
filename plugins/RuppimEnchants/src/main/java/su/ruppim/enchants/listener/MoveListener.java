package su.ruppim.enchants.listener;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockID;
import cn.nukkit.block.BlockLava;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockFormEvent;
import cn.nukkit.event.player.PlayerMoveEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;
import cn.nukkit.math.Vector3;
import cn.nukkit.scheduler.Task;
import su.ruppim.enchants.RuppimEnchants;
import su.ruppim.enchants.enchant.Ids;
import su.ruppim.enchants.util.Cooldowns;
import su.ruppim.enchants.util.Settings;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** "Лаваход": lava under the feet turns into obsidian (3x3 for level I, 5x5 for level II by default). */
public class MoveListener implements Listener {

    private final RuppimEnchants plugin;
    private final Set<String> converted = ConcurrentHashMap.newKeySet();

    public MoveListener(RuppimEnchants plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Cooldowns.forget(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!this.plugin.isEnabled("lavawalker")) {
            return;
        }
        Player player = event.getPlayer();
        if (event.getTo().getFloorX() == event.getFrom().getFloorX()
                && event.getTo().getFloorY() == event.getFrom().getFloorY()
                && event.getTo().getFloorZ() == event.getFrom().getFloorZ()) {
            return;
        }
        Item boots = player.getInventory().getBoots();
        if (boots == null || boots.isNull() || !boots.hasCompoundTag()) {
            return;
        }
        int level = boots.getCustomEnchantmentLevel(Ids.LAVAWALKER);
        if (level <= 0 || player.isSneaking()) {
            return;
        }
        Settings settings = this.plugin.custom("lavawalker");
        List<Integer> sizes = settings.ints("sizes");
        int size = sizes.isEmpty() ? 2 * level + 1 : sizes.get(Math.min(level, sizes.size()) - 1);
        int radius = Math.max(0, (size - 1) / 2);
        long revert = settings.lng("revert-seconds", 0) * 20L;

        Level world = player.getLevel();
        int px = player.getFloorX();
        int py = player.getFloorY();
        int pz = player.getFloorZ();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                // the layer under the feet and the one at the feet, so the player does not sink
                for (int dy = -1; dy <= 0; dy++) {
                    Vector3 pos = new Vector3(px + dx, py + dy, pz + dz);
                    Block block = world.getBlock(pos);
                    if (!(block instanceof BlockLava)) {
                        continue;
                    }
                    Block obsidian = Block.get(BlockID.OBSIDIAN);
                    obsidian.position(block);
                    BlockFormEvent form = new BlockFormEvent(block, obsidian);
                    this.plugin.getServer().getPluginManager().callEvent(form);
                    if (form.isCancelled()) {
                        continue;
                    }
                    world.setBlock(pos, obsidian, true, true);
                    if (revert > 0) {
                        this.scheduleRevert(world, pos, revert);
                    }
                }
            }
        }
    }

    private void scheduleRevert(Level world, Vector3 pos, long ticks) {
        String key = world.getFolderName() + ":" + pos.getFloorX() + ":" + pos.getFloorY() + ":" + pos.getFloorZ();
        this.converted.add(key);
        this.plugin.getServer().getScheduler().scheduleDelayedTask(new Task() {
            @Override
            public void onRun(int currentTick) {
                if (MoveListener.this.converted.remove(key) && world.getBlock(pos).getId() == BlockID.OBSIDIAN) {
                    world.setBlock(pos, Block.get(BlockID.LAVA), true, true);
                }
            }
        }, (int) ticks);
    }
}
