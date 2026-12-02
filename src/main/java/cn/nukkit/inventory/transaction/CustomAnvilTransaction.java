package cn.nukkit.inventory.transaction;

import cn.nukkit.Player;
import cn.nukkit.event.inventory.RepairItemEvent;
import cn.nukkit.inventory.AnvilInventory;
import cn.nukkit.inventory.CustomAnvilRecipe;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.RepairItemAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import cn.nukkit.item.Item;
import cn.nukkit.network.protocol.types.NetworkInventoryAction;

import java.util.ArrayList;
import java.util.List;

/**
 * Ruppim: taking the result of a custom anvil recipe (custom enchantments, over-level books, mixed potions).
 * <p>
 * The client knows nothing about these recipes: it treats the output slot as an ordinary container slot, so it
 * never sends the vanilla "craft" actions and never consumes the ingredients itself. That is why the vanilla
 * {@link RepairItemTransaction} refused the transaction and everything rolled back when the anvil was closed.
 * <p>
 * Here the client is only trusted for <b>where</b> the result goes. What the player receives is always the result
 * computed by the server, the ingredients and the levels are taken by the server, and the transaction is refused
 * if it would create anything else.
 */
public class CustomAnvilTransaction extends InventoryTransaction {

    private final AnvilInventory anvil;
    private boolean told;

    public CustomAnvilTransaction(Player source, List<InventoryAction> actions, AnvilInventory anvil) {
        super(source, actions);
        this.anvil = anvil;
    }

    /**
     * @return the anvil if these actions take the output of a custom recipe out of it, otherwise null
     */
    public static AnvilInventory match(Player player, List<InventoryAction> actions) {
        if (!(player.getWindowById(Player.ANVIL_WINDOW_ID) instanceof AnvilInventory anvil)) {
            return null;
        }
        Item custom = anvil.getCustomResult();
        if (custom == null) {
            return null;
        }
        if (isCraftPart(actions)) {
            return anvil;
        }
        for (InventoryAction action : actions) {
            Item taken = action instanceof cn.nukkit.inventory.transaction.action.CraftingTakeResultAction
                    && action.getSourceItem().isNull() ? action.getTargetItem() : action.getSourceItem();
            if (taken == null || taken.isNull() || !taken.equals(custom, true, false)) {
                continue;
            }
            if (action instanceof SlotChangeAction change && change.getInventory() instanceof AnvilInventory
                    && isResultSlot(change.getSlot()) && change.getTargetItem().isNull()) {
                return anvil;
            }
            if (action instanceof RepairItemAction repair
                    && repair.getType() == NetworkInventoryAction.SOURCE_TYPE_ANVIL_RESULT) {
                return anvil;
            }
            // the client may also report the output slot as a "crafting result"
            if (action instanceof cn.nukkit.inventory.transaction.action.CraftingTakeResultAction
                    && taken.equals(custom, true, true)) {
                return anvil;
            }
        }
        return null;
    }

    /**
     * The client crafts in several parts: when it takes the output it reports the use of the ingredients with these
     * anvil actions. For a custom result this is all the server needs to know, the rest it does itself.
     */
    public static boolean isCraftPart(List<InventoryAction> actions) {
        for (InventoryAction action : actions) {
            if (action instanceof RepairItemAction) {
                return true;
            }
        }
        return false;
    }

    /** The network layer reports the output slot as anvil slot 2, the server keeps it in {@link AnvilInventory#RESULT}. */
    private static boolean isResultSlot(int slot) {
        return slot == 2 || slot == AnvilInventory.RESULT;
    }

    @Override
    protected boolean allowsServiceAction(InventoryAction action) {
        // the client may send vanilla "craft" bookkeeping actions, they are ignored: only real slots count
        return !(action instanceof cn.nukkit.inventory.transaction.action.CreativeInventoryAction);
    }

    private void tell(String message) {
        if (!this.told) {
            this.told = true;
            this.source.sendMessage(message);
        }
    }

    private boolean reject(String reason) {
        return false;
    }

    /** Slot changes outside of the anvil: where the result and the rest of the player's items end up. */
    private List<SlotChangeAction> realChanges() {
        List<SlotChangeAction> changes = new ArrayList<>();
        for (InventoryAction action : this.actions) {
            if (action instanceof SlotChangeAction change && !(change.getInventory() instanceof AnvilInventory)) {
                changes.add(change);
            }
        }
        return changes;
    }

    @Override
    public boolean canExecute() {
        if (this.invalid || this.actions.isEmpty()) {
            return this.reject("the transaction is invalid");
        }
        if (this.source.getWindowById(Player.ANVIL_WINDOW_ID) != this.anvil) {
            return this.reject("the anvil was closed");
        }

        // the anvil itself may only report items being taken out of it
        for (InventoryAction action : this.actions) {
            if (action instanceof SlotChangeAction change && change.getInventory() instanceof AnvilInventory
                    && !change.getTargetItem().isNull()) {
                return this.reject("an item was put into the anvil together with the result");
            }
        }

        CustomAnvilRecipe.Result fresh = CustomAnvilRecipe.compute(this.anvil.getInputSlot(), this.anvil.getMaterialSlot());
        if (fresh == null) {
            return this.reject("the server has no result for the items in the anvil");
        }

        List<SlotChangeAction> changes = this.realChanges();
        for (SlotChangeAction change : changes) {
            if (!change.isValid(this.source)) {
                return this.reject("slot " + change.getSlot() + " does not hold what the client claims");
            }
        }

        // nothing but the result may appear in the player's inventory
        List<Item> kinds = new ArrayList<>();
        List<Integer> nets = new ArrayList<>();
        for (SlotChangeAction change : changes) {
            this.count(kinds, nets, change.getTargetItem(), 1);
            this.count(kinds, nets, change.getSourceItem(), -1);
        }
        boolean resultFound = false;
        for (int i = 0; i < kinds.size(); i++) {
            int net = nets.get(i);
            if (net <= 0) {
                continue;
            }
            if (resultFound || !kinds.get(i).equals(fresh.item(), true, false) || net != fresh.item().getCount()) {
                return this.reject("the player would receive something other than the result");
            }
            resultFound = true;
        }
        if (!resultFound) {
            return this.reject("the result does not go to the player's inventory");
        }

        if (!this.source.isCreative()) {
            if (fresh.cost() > 39) {
                this.tell("§cСлишком дорого: " + fresh.cost() + " ур. (максимум 39)");
                return false;
            }
            if (this.source.getExperienceLevel() < fresh.cost()) {
                this.tell("§cНе хватает опыта: нужно " + fresh.cost() + " ур., у вас " + this.source.getExperienceLevel());
                return false;
            }
        }
        return true;
    }

    private void count(List<Item> kinds, List<Integer> nets, Item item, int sign) {
        if (item == null || item.isNull()) {
            return;
        }
        for (int i = 0; i < kinds.size(); i++) {
            if (kinds.get(i).equals(item, true, true)) {
                nets.set(i, nets.get(i) + sign * item.getCount());
                return;
            }
        }
        kinds.add(item);
        nets.add(sign * item.getCount());
    }

    private void resend() {
        this.sendInventories();
        this.anvil.sendSlot(AnvilInventory.TARGET, this.source);
        this.anvil.sendSlot(AnvilInventory.SACRIFICE, this.source);
        this.anvil.sendSlot(AnvilInventory.RESULT, this.source);
    }

    @Override
    public boolean execute() {
        if (this.hasExecuted()) {
            this.resend();
            return false;
        }
        if (!this.canExecute()) {
            if (this.told) {
                this.resend();
                return false;
            }
            return this.grantDirectly();
        }

        Item input = this.anvil.getInputSlot().clone();
        Item material = this.anvil.getMaterialSlot().clone();
        CustomAnvilRecipe.Result fresh = CustomAnvilRecipe.compute(input, material);
        if (fresh == null) {
            this.resend();
            return false;
        }

        RepairItemEvent event = new RepairItemEvent(this.anvil, input, fresh.item().clone(), material, fresh.cost(), this.source);
        if (!event.call()) {
            this.resend();
            return true;
        }

        // the player gets the item made by the server, never the copy that the client sent back
        for (SlotChangeAction change : this.realChanges()) {
            Item target = change.getTargetItem();
            if (!target.isNull() && target.equals(fresh.item(), true, false)) {
                Item given = fresh.item().clone();
                given.setCount(target.getCount());
                change.getInventory().setItem(change.getSlot(), given, false);
            } else {
                change.getInventory().setItem(change.getSlot(), target, false);
            }
        }

        // the server takes the ingredients and the result slot itself
        this.anvil.setItem(AnvilInventory.TARGET, Item.get(Item.AIR), true);
        this.anvil.setItem(AnvilInventory.SACRIFICE, Item.get(Item.AIR), true);
        this.anvil.clear(AnvilInventory.RESULT, true);

        RepairItemTransaction.useAnvil(this.source, this.anvil);

        if (!this.source.isCreative()) {
            this.source.setExperience(this.source.getExperience(), this.source.getExperienceLevel() - event.getCost());
        }

        this.anvil.markTaken();
        this.hasExecuted = true;
        this.resend();
        return true;
    }

    /**
     * The client did not say where the result goes (it reports the craft in parts, the destination comes in another
     * part or not at all): the server takes the ingredients and the levels and puts the result into the inventory.
     */
    private boolean grantDirectly() {
        Item input = this.anvil.getInputSlot().clone();
        Item material = this.anvil.getMaterialSlot().clone();
        CustomAnvilRecipe.Result fresh = CustomAnvilRecipe.compute(input, material);
        if (fresh == null) {
            this.resend();
            return false;
        }
        if (!this.source.isCreative()) {
            if (fresh.cost() > 39) {
                this.tell("§cСлишком дорого: " + fresh.cost() + " ур. (максимум 39)");
                this.resend();
                return false;
            }
            if (this.source.getExperienceLevel() < fresh.cost()) {
                this.tell("§cНе хватает опыта: нужно " + fresh.cost() + " ур., у вас " + this.source.getExperienceLevel());
                this.resend();
                return false;
            }
        }

        RepairItemEvent event = new RepairItemEvent(this.anvil, input, fresh.item().clone(), material, fresh.cost(), this.source);
        if (!event.call()) {
            this.resend();
            return true;
        }

        this.anvil.setItem(AnvilInventory.TARGET, Item.get(Item.AIR), true);
        this.anvil.setItem(AnvilInventory.SACRIFICE, Item.get(Item.AIR), true);
        this.anvil.clear(AnvilInventory.RESULT, true);

        for (Item left : this.source.getInventory().addItem(fresh.item().clone())) {
            this.source.getLevel().dropItem(this.source, left);
        }

        RepairItemTransaction.useAnvil(this.source, this.anvil);
        if (!this.source.isCreative()) {
            this.source.setExperience(this.source.getExperience(), this.source.getExperienceLevel() - event.getCost());
        }

        this.anvil.markTaken();
        this.hasExecuted = true;
        this.resend();
        this.source.getInventory().sendContents(this.source);
        this.source.getCursorInventory().sendContents(this.source);
        return true;
    }
}
