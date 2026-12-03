package cn.nukkit.inventory;

import cn.nukkit.Player;
import cn.nukkit.item.Item;
import cn.nukkit.level.Position;

/**
 * @author MagicDroidX
 * Nukkit Project
 */
public class AnvilInventory extends FakeBlockUIComponent {

    public static final int ANVIL_INPUT_UI_SLOT = 1;
    public static final int ANVIL_MATERIAL_UI_SLOT = 2;
    public static final int ANVIL_OUTPUT_UI_SLOT = CREATED_ITEM_OUTPUT_UI_SLOT;

    public static final int TARGET = 0;
    public static final int SACRIFICE = 1;
    public static final int RESULT = ANVIL_OUTPUT_UI_SLOT - 1; //1: offset

    private int cost;

    /** Result computed on the server for custom enchantments (null if the vanilla logic applies). */
    private Item customResult;
    private int customCost;

    public AnvilInventory(PlayerUIInventory playerUI, Position position) {
        super(playerUI, InventoryType.ANVIL, 1, position);
    }

    @Override
    public void onSlotChange(int index, Item before, boolean send) {
        super.onSlotChange(index, before, send);
        if (index == TARGET || index == SACRIFICE) {
            this.updateCustomResult();
        }
    }

    private void updateCustomResult() {
        CustomAnvilRecipe.Result result = CustomAnvilRecipe.compute(this.getInputSlot(), this.getMaterialSlot());
        if (result != null) {
            this.customResult = result.item();
            this.customCost = result.cost();
            this.cost = result.cost();
            this.setItem(RESULT, result.item().clone(), true);
            // the client knows nothing about this recipe and shows no price
            for (Player viewer : this.getViewers()) {
                viewer.sendTip("§aСтоимость: " + result.cost() + " ур. §7(у вас " + viewer.getExperienceLevel() + ")");
                // the real anvil cannot show a recipe the client does not know: move the player to the custom anvil
                this.scheduleRedirect(viewer);
            }
        } else if (this.customResult != null) {
            this.customResult = null;
            this.customCost = 0;
            this.clear(RESULT, true);
        }
    }

    /** The client needs a moment to settle after the items are put in, then the player is moved to the custom anvil. */
    private void scheduleRedirect(Player viewer) {
        cn.nukkit.Server.getInstance().getScheduler().scheduleDelayedTask(cn.nukkit.plugin.InternalPlugin.INSTANCE, () -> {
            if (viewer.isOnline() && viewer.getWindowById(Player.ANVIL_WINDOW_ID) == this && this.customResult != null) {
                cn.nukkit.ruppim.CustomAnvilMenu.redirect(viewer, this);
            }
        }, 8);
    }

    private long takenAt;

    /** The server has just handed out a custom result. */
    public void markTaken() {
        this.takenAt = System.currentTimeMillis();
    }

    public boolean recentlyTaken() {
        return System.currentTimeMillis() - this.takenAt < 1500;
    }

    public Item getCustomResult() {
        return this.customResult;
    }

    public int getCustomCost() {
        return this.customCost;
    }

    @Override
    public void onClose(Player who) {
        super.onClose(who);
        who.craftingType = Player.CRAFTING_SMALL;
        who.resetCraftingGridType();
        this.customResult = null;
        this.customCost = 0;
        this.clear(RESULT, true);

        for (int i = 0; i < 2; ++i) {
            this.getHolder().getLevel().dropItem(this.getHolder().add(0.5, 0.5, 0.5), this.getItem(i));
            this.clear(i);
        }
    }

    @Override
    public void onOpen(Player who) {
        super.onOpen(who);
        who.craftingType = Player.ANVIL_WINDOW_ID;
    }

    public Item getInputSlot() {
        return this.getItem(TARGET);
    }

    public Item getMaterialSlot() {
        return this.getItem(SACRIFICE);
    }

    public Item getOutputSlot() {
        return this.getItem(RESULT);
    }

    public int getCost() {
        return this.cost;
    }

    public void setCost(int cost) {
        this.cost = cost;
    }
}
