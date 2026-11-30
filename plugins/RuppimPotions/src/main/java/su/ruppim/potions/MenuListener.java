package su.ruppim.potions;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.inventory.InventoryTransactionEvent;
import cn.nukkit.event.player.PlayerDeathEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import cn.nukkit.item.Item;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Protects the menu: nothing but potions moves in, no decoration ever moves out. */
public final class MenuListener implements Listener {

    private final RuppimPotions plugin;

    MenuListener(RuppimPotions plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTransaction(InventoryTransactionEvent event) {
        AnvilMenu menu = null;
        boolean resultClicked = false;
        boolean forbidden = false;
        for (InventoryAction action : event.getTransaction().getActions()) {
            if (action instanceof SlotChangeAction change && change.getInventory() instanceof AnvilMenu anvil) {
                menu = anvil;
                if (change.getSlot() == AnvilMenu.RESULT) {
                    resultClicked = true;
                } else if ((change.getSlot() != AnvilMenu.FIRST && change.getSlot() != AnvilMenu.SECOND)
                        || !AnvilMenu.accepts(change.getTargetItem())) {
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
        if (resultClicked || forbidden) {
            // the client's move is always rejected, the core re-sends the real slots
            event.setCancelled();
            if (resultClicked) {
                AnvilMenu clicked = menu;
                Player player = event.getTransaction().getSource();
                // next tick: after the rejected transaction has restored the client
                this.plugin.getServer().getScheduler().scheduleDelayedTask(this.plugin, () -> {
                    clicked.combine();
                    player.getInventory().sendContents(player);
                    player.getCursorInventory().sendContents(player);
                    clicked.sendContents(player);
                }, 1);
            }
        }
    }

    // crafting does not call InventoryTransactionEvent, so it is blocked while the menu is open
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(cn.nukkit.event.inventory.CraftItemEvent event) {
        AnvilMenu menu = this.plugin.menuOf(event.getPlayer());
        if (menu != null && event.getPlayer().getWindowId(menu) != -1) {
            event.setCancelled();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        AnvilMenu menu = this.plugin.menuOf(event.getEntity());
        // without keepInventory the potions in the menu are dropped like the rest of the inventory
        if (menu != null && !event.getKeepInventory()) {
            List<Item> drops = new ArrayList<>(Arrays.asList(event.getDrops()));
            drops.addAll(menu.takeInputs());
            event.setDrops(drops.toArray(new Item[0]));
        }
        this.plugin.close(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        this.plugin.close(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // the core has closed the window (and returned the potions) before saving the player
        this.plugin.forget(event.getPlayer());
    }
}
