package su.ruppim.enchants.anvil;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockAnvil;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.inventory.CraftItemEvent;
import cn.nukkit.event.inventory.InventoryTransactionEvent;
import cn.nukkit.event.player.PlayerDeathEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import cn.nukkit.item.Item;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tapping an anvil opens {@link AnvilMenu} instead of the vanilla anvil screen
 * (custom enchantments, enchantments above the vanilla maximum and potion mixing). Sneaking keeps the vanilla screen,
 * and the button in the menu opens it as well.
 */
public final class AnvilMenus implements Listener {

    private final Plugin plugin;
    private final int openDelay;
    private final Map<UUID, AnvilMenu> menus = new HashMap<>();
    private final Map<UUID, Long> lastTap = new HashMap<>();

    public AnvilMenus(Plugin plugin, int openDelay) {
        this.plugin = plugin;
        this.openDelay = Math.max(1, openDelay);
    }

    private void later(Runnable task, int ticks) {
        this.plugin.getServer().getScheduler().scheduleDelayedTask(this.plugin, task, ticks);
    }

    // ---------------- opening ----------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getBlock();
        Player player = event.getPlayer();
        if (event.getAction() != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || !(block instanceof BlockAnvil)
                || player.isSneaking() || player.isSpectator()) {
            return;
        }
        event.setCancelled();
        // a tap often arrives twice
        long now = System.currentTimeMillis();
        Long last = this.lastTap.put(player.getUniqueId(), now);
        if ((last != null && now - last < 500) || this.menus.containsKey(player.getUniqueId())) {
            return;
        }
        this.open(player, block);
    }

    private void open(Player player, Block anvil) {
        if (!player.isAlive() || !player.isOnline()) {
            return;
        }
        try {
            AnvilMenu menu = new AnvilMenu(player, new AnvilMenu.Holder(anvil));
            // the entry must go away when the window is closed, otherwise the anvil never opens again
            menu.whenClosed(() -> this.menus.remove(player.getUniqueId(), menu));
            this.menus.put(player.getUniqueId(), menu);
            menu.sendBlock();
            // the client needs a moment to create the block before its window can be opened
            this.later(() -> this.show(player, menu), this.openDelay);
        } catch (RuntimeException e) {
            this.plugin.getLogger().warning("The anvil menu could not be opened: " + e);
            this.menus.remove(player.getUniqueId());
            this.showVanilla(player, anvil);
        }
    }

    /** The menu failed: the player still gets the usual anvil. */
    private void showVanilla(Player player, Vector3 at) {
        Block block = player.getLevel().getBlock(at);
        if (player.isOnline() && player.isAlive() && block instanceof BlockAnvil) {
            block.onActivate(Item.get(Item.AIR), player);
        }
    }

    private void show(Player player, AnvilMenu menu) {
        if (this.menus.get(player.getUniqueId()) != menu) {
            return; // closed meanwhile
        }
        boolean fine = player.isOnline() && player.isAlive() && player.getLevel() == menu.level()
                && menu.level().getBlock(menu.position()) instanceof BlockAnvil
                && player.distanceSquared(menu.position()) < 64;
        if (!fine) {
            this.menus.remove(player.getUniqueId());
            menu.restoreBlock();
            return;
        }
        if (player.addWindow(menu) == -1) {
            this.menus.remove(player.getUniqueId());
            menu.restoreBlock();
            this.showVanilla(player, menu.position());
        }
    }

    /** The button: shows the vanilla anvil of this block. */
    private void openVanilla(Player player, AnvilMenu menu) {
        Vector3 at = menu.position();
        this.close(player);
        // after the real anvil is back on the client
        this.later(() -> {
            Block block = player.getLevel().getBlock(at);
            if (player.isOnline() && player.isAlive() && block instanceof BlockAnvil
                    && player.distanceSquared(at) < 64) {
                block.onActivate(Item.get(Item.AIR), player);
            }
        }, 3);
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
                } else if (slot == AnvilMenu.BUTTON) {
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
        this.lastTap.remove(event.getPlayer().getUniqueId());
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
