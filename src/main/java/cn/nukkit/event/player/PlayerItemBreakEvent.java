package cn.nukkit.event.player;

import cn.nukkit.Player;
import cn.nukkit.event.HandlerList;
import cn.nukkit.item.Item;

/**
 * Ruppim: a durable item of a player has just worn out.
 * A plugin may set a replacement which stays in place of the broken item.
 */
public class PlayerItemBreakEvent extends PlayerEvent {

    private static final HandlerList handlers = new HandlerList();

    private final Item item;
    private Item replacement;

    public static HandlerList getHandlers() {
        return handlers;
    }

    public PlayerItemBreakEvent(Player player, Item item) {
        this.player = player;
        this.item = item;
    }

    public Item getItem() {
        return item;
    }

    public Item getReplacement() {
        return replacement;
    }

    public void setReplacement(Item replacement) {
        this.replacement = replacement;
    }

    /**
     * Calls the event and, if a replacement is given, writes it into the broken stack itself.
     *
     * @return true if the item was saved and must not disappear
     */
    public static boolean rescue(Player player, Item broken) {
        if (player == null || broken.isNull()) {
            return false;
        }
        Item copy = broken.clone();
        copy.setCount(1);
        PlayerItemBreakEvent event = new PlayerItemBreakEvent(player, copy);
        event.call();
        Item replacement = event.getReplacement();
        if (replacement == null || replacement.getId() != broken.getId()) {
            return false;
        }
        broken.setCount(1);
        broken.setDamage(replacement.getDamage());
        broken.setNamedTag(replacement.getNamedTag());
        return true;
    }
}
