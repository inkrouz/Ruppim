package su.ruppim.potions;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.level.Level;
import cn.nukkit.math.BlockFace;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.PluginBase;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class RuppimPotions extends PluginBase {

    private final Map<UUID, AnvilMenu> menus = new HashMap<>();
    private int cost;
    private int openDelay;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.cost = Math.max(0, getConfig().getInt("cost-levels", 5));
        // ticks between sending the fake chest and opening its window (20 ticks = 1 second)
        this.openDelay = Math.max(1, getConfig().getInt("open-delay-ticks", 10));
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);
    }

    @Override
    public void onDisable() {
        for (UUID id : new ArrayList<>(this.menus.keySet())) {
            getServer().getPlayer(id).ifPresent(this::close);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) {
            this.open(player);
        } else {
            sender.sendMessage("§cКоманда только для игроков");
        }
        return true;
    }

    private void open(Player player) {
        if (!player.isAlive() || !player.isOnline()) {
            return;
        }
        this.close(player);
        Vector3 at = findHiddenPlace(player);
        if (at == null) {
            player.sendMessage("§eВстаньте на землю (под ногами нужно хотя бы 3 слоя блоков) и повторите");
            return;
        }
        AnvilMenu menu = new AnvilMenu(player, new AnvilMenu.Holder(at), this.cost);
        this.menus.put(player.getUniqueId(), menu);
        menu.sendChest();
        // the client needs a moment to create the chest before its window can open
        getServer().getScheduler().scheduleDelayedTask(this, () -> this.show(player, menu), this.openDelay);
    }

    /** Opens the window of the menu once the client has the chest. */
    private void show(Player player, AnvilMenu menu) {
        if (this.menus.get(player.getUniqueId()) != menu) {
            return; // closed or replaced by a newer menu while waiting
        }
        if (!player.isOnline() || !player.isAlive() || player.getLevel() != menu.level()) {
            this.menus.remove(player.getUniqueId());
            menu.restoreBlock();
            return;
        }
        if (player.addWindow(menu) == -1) {
            this.menus.remove(player.getUniqueId());
            menu.restoreBlock();
            player.sendMessage("§cНе удалось открыть меню, закройте инвентарь и повторите");
        }
    }

    private static final BlockFace[] SIDES = BlockFace.values();

    private static boolean covers(Block block) {
        return block.isSolid() && !block.isTransparent();
    }

    /**
     * The fake chest must never be seen: it goes into the ground, at a block that is closed by full blocks
     * on all six sides. Nearest places are tried first.
     *
     * @return null if there is no such place near the player
     */
    static Vector3 findHiddenPlace(Player player) {
        Level level = player.getLevel();
        int px = player.getFloorX();
        int py = player.getFloorY();
        int pz = player.getFloorZ();
        for (int down = 2; down <= 5; down++) {
            for (int ring = 0; ring <= 2; ring++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    for (int dz = -ring; dz <= ring; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != ring || py - down - 1 < level.getMinBlockY()) {
                            continue;
                        }
                        Block block = level.getBlock(new Vector3(px + dx, py - down, pz + dz));
                        if (!covers(block) || level.getBlockEntity(block) != null) {
                            continue;
                        }
                        boolean hidden = true;
                        for (BlockFace side : SIDES) {
                            if (!covers(level.getBlock(block.getSideVec(side)))) {
                                hidden = false;
                                break;
                            }
                        }
                        if (hidden) {
                            return new Vector3(block.x, block.y, block.z);
                        }
                    }
                }
            }
        }
        return null;
    }

    AnvilMenu menuOf(Player player) {
        return this.menus.get(player.getUniqueId());
    }

    void close(Player player) {
        AnvilMenu menu = this.menus.remove(player.getUniqueId());
        if (menu == null) {
            return;
        }
        if (player.getWindowId(menu) != -1) {
            player.removeWindow(menu);
        } else {
            menu.restoreBlock();
        }
    }

    void forget(Player player) {
        this.menus.remove(player.getUniqueId());
    }
}
