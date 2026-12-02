package cn.nukkit.inventory.transaction;

import cn.nukkit.Player;
import cn.nukkit.inventory.CustomBooks;
import cn.nukkit.inventory.PlayerCursorInventory;
import cn.nukkit.inventory.PlayerInventory;
import cn.nukkit.inventory.PlayerUIInventory;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import cn.nukkit.item.Item;
import cn.nukkit.level.Sound;

import java.util.List;

/**
 * Ruppim: applies a custom enchanted book by tapping the book and then the tool.
 * The vanilla client cannot show custom enchantments in the anvil, but in the inventory it sends
 * this action as an ordinary swap of the two stacks.
 */
public class DrillApplyTransaction extends InventoryTransaction {

    private final SlotChangeAction toolSlot;
    private final SlotChangeAction bookSlot;
    private final Item result;

    private DrillApplyTransaction(Player source, List<InventoryAction> actions,
                                  SlotChangeAction toolSlot, SlotChangeAction bookSlot, Item result) {
        super(source, actions);
        this.toolSlot = toolSlot;
        this.bookSlot = bookSlot;
        this.result = result;
    }

    /** @return a transaction if the actions are "book put onto a tool", otherwise null */
    public static DrillApplyTransaction match(Player player, List<InventoryAction> actions) {
        if (actions.size() != 2
                || !(actions.get(0) instanceof SlotChangeAction first)
                || !(actions.get(1) instanceof SlotChangeAction second)) {
            return null;
        }
        DrillApplyTransaction transaction = match(player, actions, first, second);
        return transaction != null ? transaction : match(player, actions, second, first);
    }

    private static DrillApplyTransaction match(Player player, List<InventoryAction> actions,
                                               SlotChangeAction tool, SlotChangeAction book) {
        // the clicked tool must be a real inventory slot; tapping a tool onto the book stays a normal swap.
        // On PC (mouse and keyboard) the book is first picked up into the cursor, and the client reports the cursor
        // as slot 0 of the UI window (PlayerUIInventory), on touch devices the two stacks are swapped inside the inventory.
        if (!(tool.getInventory() instanceof PlayerInventory) || !isBookPlace(book)) {
            return null;
        }
        Item toolItem = tool.getSourceItem();
        Item bookItem = book.getSourceItem();
        if (toolItem.isNull() || bookItem.getId() != Item.ENCHANTED_BOOK
                || !tool.getTargetItem().equals(bookItem, true, true)
                || !book.getTargetItem().equals(toolItem, true, true)
                || !tool.isValid(player) || !book.isValid(player)) {
            return null;
        }
        Item result = CustomBooks.apply(toolItem, bookItem);
        return result == null ? null : new DrillApplyTransaction(player, actions, tool, book, result);
    }

    private static boolean isBookPlace(SlotChangeAction book) {
        if (book.getInventory() instanceof PlayerInventory || book.getInventory() instanceof PlayerCursorInventory) {
            return true;
        }
        return book.getInventory() instanceof PlayerUIInventory && book.getSlot() == 0;
    }

    @Override
    public boolean execute() {
        if (!this.hasExecuted && this.callExecuteEvent()
                && this.toolSlot.isValid(this.source) && this.bookSlot.isValid(this.source)) {
            Item rest = this.bookSlot.getSourceItem().clone();
            rest.setCount(rest.getCount() - 1);
            this.toolSlot.getInventory().setItem(this.toolSlot.getSlot(), this.result);
            this.bookSlot.getInventory().setItem(this.bookSlot.getSlot(), rest.getCount() > 0 ? rest : Item.get(Item.AIR));
            this.hasExecuted = true;
            this.source.getLevel().addSound(this.source, Sound.RANDOM_ANVIL_USE, 1, 1, this.source);
        }
        // the client has predicted a swap, so send the real contents back
        this.sendInventories();
        this.source.getInventory().sendContents(this.source);
        this.source.getCursorInventory().sendContents(this.source);
        return true;
    }
}
