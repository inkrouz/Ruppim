package su.ruppim.enchants.anvil;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockAnvil;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.inventory.CraftItemEvent;
import cn.nukkit.event.inventory.InventoryOpenEvent;
import cn.nukkit.event.inventory.InventoryTransactionEvent;
import cn.nukkit.event.player.PlayerDeathEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.inventory.AnvilInventory;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;
import cn.nukkit.level.Position;
import cn.nukkit.math.BlockFace;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Replaces the vanilla anvil screen with {@link AnvilMenu} (custom enchantments, enchantments above the vanilla
 * maximum and potion mixing). At a real anvil the fake block takes its place for a moment; for a window asked by
 * a command the fake block is hidden in the ground. The button in the menu opens the vanilla anvil.
 */
public final class AnvilMenus implements Listener {

    private final Plugin plugin;
    private final int openDelay;
    private final Map<UUID, AnvilMenu> menus = new HashMap<>();
    /** players who may open the vanilla anvil once (they pressed the button) */
    private final Set<UUID> bypass = new HashSet<>();

    public AnvilMenus(Plugin plugin, int openDelay) {
        this.plugin = plugin;
        this.openDelay = Math.max(1, openDelay);
    }

    private void later(Runnable task, int ticks) {
        this.plugin.getServer().getScheduler().scheduleDelayedTask(this.plugin, task, ticks);
    }

    // ---------------- opening ----------------

    /**
     * Every attempt to open the vanilla anvil screen is replaced: a tap on an anvil as well as
     * the commands of other plugins (for example /anvil).
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!(event.getInventory() instanceof AnvilInventory vanilla)) {
            return;
        }
        Player player = event.getPlayer();
        // the button of the menu asked for the vanilla anvil
        if (this.bypass.remove(player.getUniqueId()) || player.isSpectator()) {
            return;
        }
        event.setCancelled();
        if (this.menus.containsKey(player.getUniqueId())) {
            return; // a tap often arrives twice
        }
        Position at = vanilla.getHolder() instanceof Position position ? position : null;
        boolean real = at != null && at.getLevel() == player.getLevel() && at.getLevel().getBlock(at) instanceof BlockAnvil;
        this.open(player, real ? at : null);
    }

    /** @param anvil the real anvil, or null if the window was asked by a command */
    private void open(Player player, Position anvil) {
        if (!player.isAlive() || !player.isOnline()) {
            return;
        }
        Vector3 at = anvil != null ? anvil : findHiddenPlace(player);
        if (at == null) {
            player.sendMessage("§eВстаньте на землю (под ногами нужно хотя бы 3 слоя блоков) и повторите");
            return;
        }
        AnvilMenu menu = new AnvilMenu(player, new AnvilMenu.Holder(at), anvil != null);
        this.menus.put(player.getUniqueId(), menu);
        menu.sendBlock();
        // the client needs a moment to create the block before its window can be opened
        this.later(() -> this.show(player, menu), this.openDelay);
    }

    private void show(Player player, AnvilMenu menu) {
        if (this.menus.get(player.getUniqueId()) != menu) {
            return; // closed meanwhile
        }
        boolean fine = player.isOnline() && player.isAlive() && player.getLevel() == menu.level()
                && (!menu.hasButton() || menu.level().getBlock(menu.position()) instanceof BlockAnvil)
                && player.distanceSquared(menu.position()) < 100;
        if (!fine) {
            this.menus.remove(player.getUniqueId());
            menu.restoreBlock();
            return;
        }
        if (player.addWindow(menu) == -1) {
            this.menus.remove(player.getUniqueId());
            menu.restoreBlock();
            player.sendMessage("§cНе удалось открыть наковальню, закройте инвентарь и повторите");
        }
    }

    /** The button: shows the vanilla anvil of this block. */
    private void openVanilla(Player player, AnvilMenu menu) {
        Vector3 at = menu.position();
        this.close(player);
        this.bypass.add(player.getUniqueId());
        // after the real anvil is back on the client
        this.later(() -> {
            Block block = player.getLevel().getBlock(at);
            if (player.isOnline() && player.isAlive() && block instanceof BlockAnvil
                    && player.distanceSquared(at) < 64) {
                block.onActivate(Item.get(Item.AIR), player);
            }
        }, 3);
        // the permission is only for this one window
        this.later(() -> this.bypass.remove(player.getUniqueId()), 30);
    }

    private static final BlockFace[] SIDES = BlockFace.values();

    private static boolean covers(Block block) {
        return block.isSolid() && !block.isTransparent();
    }

    /**
     * For a window asked by a command the fake block must never be seen, not even by the player himself:
     * it goes into the ground, into a block that is closed by full blocks on all six sides. If there is no
     * such place, the block under the feet is used.
     *
     * @return null if the player stands in the air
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
        Block under = level.getBlock(new Vector3(px, py - 1, pz));
        return covers(under) && level.getBlockEntity(under) == null ? new Vector3(under.x, under.y, under.z) : null;
    }

    // ---------------- protection of the menu ----------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTransaction(InventoryTransactionEvent event) {
        AnvilMenu menu = null;
        boolean resultClicked = false;
        boolean buttonClicked = false;
        boolean forbidden = false;
        for (InventoryAction action : event.getTransaction().getActions()) {
            if (action instanceof SlotChangeAction change && change.getInventory() instanceof AnvilMenu anvil) {
                menu = anvil;
                int slot = change.getSlot();
                if (slot == AnvilMenu.RESULT) {
                    resultClicked = true;
                } else if (slot == AnvilMenu.BUTTON && menu.hasButton()) {
                    buttonClicked = true;
                } else if ((slot != AnvilMenu.FIRST && slot != AnvilMenu.SECOND)
                        || !AnvilMenu.accepts(slot, change.getTargetItem())) {
                    forbidden = true;
                }
            } else if (AnvilMenu.isDecoration(action.getSourceItem()) || AnvilMenu.isDecoration(action.getTargetItem())) {
                forbidden = true;
            }
        }
        if (menu == null) {
            if (forbidden) {
                event.setCancelled();
            }
            return;
        }
        if (!resultClicked && !buttonClicked && !forbidden) {
            return;
        }
        // the client's own move is always rejected, the core re-sends the real slots
        event.setCancelled();
        if (forbidden) {
            return;
        }
        AnvilMenu clicked = menu;
        Player player = event.getTransaction().getSource();
        if (buttonClicked) {
            this.later(() -> this.openVanilla(player, clicked), 1);
        } else {
            // next tick: after the rejected transaction has restored the client
            this.later(() -> {
                clicked.combine();
                player.getInventory().sendContents(player);
                player.getCursorInventory().sendContents(player);
                clicked.sendContents(player);
            }, 1);
        }
    }

    // crafting does not call InventoryTransactionEvent, so it is blocked while the menu is open
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        AnvilMenu menu = this.menus.get(event.getPlayer().getUniqueId());
        if (menu != null && event.getPlayer().getWindowId(menu) != -1) {
            event.setCancelled();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        AnvilMenu menu = this.menus.get(event.getEntity().getUniqueId());
        // without keepInventory what lies in the menu is dropped like the rest of the inventory
        if (menu != null && !event.getKeepInventory()) {
            List<Item> drops = new ArrayList<>(Arrays.asList(event.getDrops()));
            drops.addAll(menu.takeInputs());
            event.setDrops(drops.toArray(new Item[0]));
        }
        this.close(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        this.close(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // the core has closed the window (and returned the items) before saving the player
        this.menus.remove(event.getPlayer().getUniqueId());
        this.bypass.remove(event.getPlayer().getUniqueId());
    }

    // ---------------- closing ----------------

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

    public void closeAll() {
        for (UUID id : new ArrayList<>(this.menus.keySet())) {
            this.plugin.getServer().getPlayer(id).ifPresent(this::close);
        }
    }
}
