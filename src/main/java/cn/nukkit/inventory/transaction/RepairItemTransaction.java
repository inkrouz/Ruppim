package cn.nukkit.inventory.transaction;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockAnvil;
import cn.nukkit.block.BlockID;
import cn.nukkit.event.block.AnvilDamageEvent;
import cn.nukkit.event.block.AnvilDamageEvent.DamageCause;
import cn.nukkit.event.inventory.RepairItemEvent;
import cn.nukkit.inventory.AnvilInventory;
import cn.nukkit.inventory.FakeBlockMenu;
import cn.nukkit.inventory.Inventory;
import cn.nukkit.inventory.PlayerInventory;
import cn.nukkit.inventory.transaction.action.InventoryAction;
import cn.nukkit.inventory.transaction.action.RepairItemAction;
import cn.nukkit.inventory.transaction.action.SlotChangeAction;
import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentID;
import cn.nukkit.network.protocol.LevelEventPacket;
import cn.nukkit.network.protocol.types.NetworkInventoryAction;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class RepairItemTransaction extends InventoryTransaction {

    private Item inputItem;
    private Item materialItem;
    private Item outputItem;

    private int cost;

    private boolean isError = false;

    public RepairItemTransaction(Player source, List<InventoryAction> actions) {
        super(source, actions);
        //额外检查 保证在所有action处理完成后再检查
        boolean hasSlotChangeAction = false;
        for (InventoryAction action : actions) {
            if (action instanceof SlotChangeAction slotChangeAction) {
                if (slotChangeAction.getInventory() instanceof PlayerInventory) { //真正给玩家背包物品的操作
                    if (hasSlotChangeAction) {
                        this.isError = true;
                        return;
                    }
                    hasSlotChangeAction = true;
                    this.outputItem = slotChangeAction.getTargetItem();
                }
            }
        }
    }

    /**
     * Ruppim: for a custom enchantment the server puts the result into the output slot itself, so the client
     * reports that slot as taken (UI slot 50 is the anvil slot 2 or {@link AnvilInventory#RESULT}).
     * Only the removal of the item counts, putting anything into that slot is never allowed.
     */
    @Override
    protected boolean isVirtual(InventoryAction action) {
        return action instanceof SlotChangeAction change && change.getInventory() instanceof AnvilInventory
                && (change.getSlot() == 2 || change.getSlot() == AnvilInventory.RESULT)
                && change.getTargetItem().isNull();
    }

    private boolean told;

    private boolean reject(AnvilInventory anvil, String reason) {
        // only for the custom recipe: a plain anvil failure is not worth a line in the log
        if (anvil.getCustomResult() != null) {
            this.source.getServer().getLogger().warning("Custom anvil: " + this.source.getName() + " was rejected: " + reason);
        }
        return false;
    }

    private void tell(String message) {
        if (!this.told) {
            this.told = true;
            this.source.sendMessage(message);
        }
    }

    @Override
    public boolean canExecute() {
        if (!(getSource().getWindowById(Player.ANVIL_WINDOW_ID) instanceof AnvilInventory anvilInventory)) {
            return false;
        }
        if (!super.canExecute()) {
            return this.reject(anvilInventory, "the items of the transaction do not balance");
        }
        if (!this.source.isCreative() && (this.invalid || this.outputItem == null || !this.slotsAreReal()
                || !this.onlyCreates(this.outputItem, anvilInventory.getInputSlot(),
                this.hasMaterial() ? anvilInventory.getMaterialSlot() : null))) {
            return this.reject(anvilInventory, "the result is not made out of the used items");
        }
        if (this.isError || this.inputItem == null || this.outputItem == null) {
            return this.reject(anvilInventory, "the transaction is incomplete");
        }
        if (!this.inputItem.equals(anvilInventory.getInputSlot(), true, true)
                || (this.hasMaterial() && !this.materialItem.equals(anvilInventory.getMaterialSlot(), true, true))
                || this.inputItem.getCount() != this.outputItem.getCount()) {
            return this.reject(anvilInventory, "the items do not match the anvil slots");
        }
        return this.matchCustomRecipe(anvilInventory) || this.checkRecipeValid()
                || this.reject(anvilInventory, "the result differs from the one made by the server");
    }

    /** Ruppim: anvil recipe for custom enchantments, computed on the server. */
    private boolean matchCustomRecipe(AnvilInventory anvil) {
        Item custom = anvil.getCustomResult();
        if (custom == null || !this.hasMaterial() || !custom.equals(this.outputItem, true, true)) {
            return false;
        }
        int customCost = anvil.getCustomCost();
        if (!this.source.isCreative() && customCost > 39) {
            this.tell("§cСлишком дорого: " + customCost + " ур. (максимум 39)");
            return false;
        }
        if (!this.source.isCreative() && this.source.getExperienceLevel() < customCost) {
            this.tell("§cНе хватает опыта: нужно " + customCost + " ур., у вас " + this.source.getExperienceLevel());
            return false;
        }
        this.cost = customCost;
        return true;
    }

    @Override
    public boolean execute() {
        if (this.hasExecuted() || !this.canExecute()) {
            this.source.removeAllWindows(false);
            this.sendInventories();
            return false;
        }
        AnvilInventory inventory = (AnvilInventory) getSource().getWindowById(Player.ANVIL_WINDOW_ID);

        if (inventory.getCost() != this.cost && !this.source.isCreative()) {
            this.source.getServer().getLogger().debug("Got unexpected cost " + inventory.getCost() + " from " + this.source.getName() + "(expected " + this.cost + ')');
        }

        RepairItemEvent event = new RepairItemEvent(inventory, this.inputItem, this.outputItem, this.materialItem, this.cost, this.source);
        if (!event.call()) {
            this.source.removeAllWindows(false);
            this.sendInventories();
            return true;
        }

        for (InventoryAction action : this.actions) {
            if (action.execute(this.source)) {
                action.onExecuteSuccess(this.source);
            } else {
                action.onExecuteFail(this.source);
            }
        }

        useAnvil(this.source, inventory);

        if (!this.source.isCreative()) {
            this.source.setExperience(this.source.getExperience(), this.source.getExperienceLevel() - event.getCost());
        }
        return true;
    }

    /** Anvil wear and the use sound after a successful repair or enchant. */
    static void useAnvil(Player source, AnvilInventory inventory) {
        FakeBlockMenu holder = inventory.getHolder();
        Block oldBlock = source.level.getBlock(holder.getFloorX(), holder.getFloorY(), holder.getFloorZ());
        if (oldBlock instanceof BlockAnvil) {
            int id = switch (oldBlock.getId()) {
                case BlockID.ANVIL -> BlockID.CHIPPED_ANVIL;
                case BlockID.CHIPPED_ANVIL -> BlockID.DAMAGED_ANVIL;
                default -> BlockID.AIR;
            };

            if (!source.isCreative() && ThreadLocalRandom.current().nextInt(100) < 12) {
                Block newBlock = Block.get(id);
                newBlock.setDamage(oldBlock.getDamage());
                AnvilDamageEvent ev = new AnvilDamageEvent(oldBlock, newBlock, DamageCause.USE, source);
                if (ev.call()) {
                    source.level.setBlock(oldBlock, ev.getNewBlock(), true);
                    if (id == Block.AIR) {
                        source.level.addLevelEvent(oldBlock, LevelEventPacket.EVENT_SOUND_ANVIL_BREAK);
                    }
                }
            }

            source.level.addLevelEvent(oldBlock, LevelEventPacket.EVENT_SOUND_ANVIL_USE);
        }
    }

    @Override
    public void addAction(InventoryAction action) {
        super.addAction(action);
        if (action instanceof RepairItemAction) {
            switch (((RepairItemAction) action).getType()) {
                case NetworkInventoryAction.SOURCE_TYPE_ANVIL_INPUT:
                    this.inputItem = action.getTargetItem();
                    break;
                case NetworkInventoryAction.SOURCE_TYPE_ANVIL_RESULT:
                    this.outputItem = action.getSourceItem();
                    break;
                case NetworkInventoryAction.SOURCE_TYPE_ANVIL_MATERIAL:
                    this.materialItem = action.getTargetItem();
                    break;
            }
        }
    }

    private boolean checkRecipeValid() {
        int cost = 0;
        int baseRepairCost = this.inputItem.getRepairCost();

        if (this.isMapRecipe()) {
            if (!this.matchMapRecipe()) {
                return false;
            }
            baseRepairCost = 0;
        } else if (this.hasMaterial()) {
            baseRepairCost += this.materialItem.getRepairCost();

            if (this.inputItem.getMaxDurability() != -1 && this.matchRepairItem()) {
                int maxRepairDamage = this.inputItem.getMaxDurability() / 4;
                int repairDamage = Math.min(this.inputItem.getDamage(), maxRepairDamage);
                if (repairDamage <= 0) {
                    return false;
                }

                int damage = this.inputItem.getDamage();
                for (; repairDamage > 0 && cost < this.materialItem.getCount(); cost++) {
                    damage = damage - repairDamage;
                    repairDamage = Math.min(damage, maxRepairDamage);
                }
                if (this.outputItem.getDamage() != damage) {
                    return false;
                }
            } else {
                boolean consumeEnchantedBook = this.materialItem.getId() == Item.ENCHANTED_BOOK && this.materialItem.hasEnchantments();
                if (!consumeEnchantedBook && (this.inputItem.getMaxDurability() == -1 || this.inputItem.getId() != this.materialItem.getId())) {
                    return false;
                }

                if (!consumeEnchantedBook && this.inputItem.getMaxDurability() != -1) {
                    int damage = this.inputItem.getDamage() - this.inputItem.getMaxDurability() + this.materialItem.getDamage() - this.inputItem.getMaxDurability() * 12 / 100 + 1;
                    if (damage < 0) {
                        damage = 0;
                    }

                    if (damage < this.inputItem.getDamage()) {
                        if (this.outputItem.getDamage() != damage) {
                            return false;
                        }
                        cost += 2;
                    }
                }

                Int2IntMap enchantments = new Int2IntOpenHashMap();
                enchantments.defaultReturnValue(-1);
                for (Enchantment enchantment : this.inputItem.getEnchantments()) {
                    enchantments.put(enchantment.getId(), enchantment.getLevel());
                }

                boolean hasCompatibleEnchantments = false;
                boolean hasIncompatibleEnchantments = false;
                for (Enchantment materialEnchantment : this.materialItem.getEnchantments()) {
                    Enchantment enchantment = this.inputItem.getEnchantment(materialEnchantment.getId());
                    int inputLevel = enchantment != null ? enchantment.getLevel() : 0;
                    int materialLevel = materialEnchantment.getLevel();
                    int outputLevel = inputLevel == materialLevel ? materialLevel + 1 : Math.max(materialLevel, inputLevel);

                    boolean canEnchant = materialEnchantment.canEnchant(this.inputItem) || this.inputItem.getId() == Item.ENCHANTED_BOOK;
                    for (Enchantment inputEnchantment : this.inputItem.getEnchantments()) {
                        if (inputEnchantment.getId() != materialEnchantment.getId() && !materialEnchantment.isCompatibleWith(inputEnchantment)) {
                            canEnchant = false;
                            cost++;
                        }
                    }

                    if (!canEnchant) {
                        hasIncompatibleEnchantments = true;
                    } else {
                        hasCompatibleEnchantments = true;
                        if (outputLevel > materialEnchantment.getMaxLevel()) {
                            outputLevel = materialEnchantment.getMaxLevel();
                        }

                        enchantments.put(materialEnchantment.getId(), outputLevel);
                        int rarityFactor;
                        switch (materialEnchantment.getRarity()) {
                            case COMMON:
                                rarityFactor = 1;
                                break;
                            case UNCOMMON:
                                rarityFactor = 2;
                                break;
                            case RARE:
                                rarityFactor = 4;
                                break;
                            case VERY_RARE:
                            default:
                                rarityFactor = 8;
                                break;
                        }

                        if (consumeEnchantedBook) {
                            rarityFactor = Math.max(1, rarityFactor / 2);
                        }

                        cost += rarityFactor * Math.max(0, outputLevel - inputLevel);
                        if (this.inputItem.getCount() > 1) {
                            cost = 40;
                        }
                    }
                }

                Enchantment[] outputEnchantments = this.outputItem.getEnchantments();
                if (hasIncompatibleEnchantments && (!hasCompatibleEnchantments || enchantments.size() != outputEnchantments.length)) {
                    return false;
                }

                if(enchantments.size() != outputEnchantments.length) return false;

                for (Enchantment enchantment : outputEnchantments) {
                    if (enchantments.get(enchantment.getId()) != enchantment.getLevel()) {
                        return false;
                    }
                }
            }
        }

        //通查情况下输出物品应该和输入物品是同一个id，特殊情况需要在这里添加额外判断
        if (this.outputItem.getId() != this.inputItem.getId()
                || (this.inputItem.getId() == Item.STRING_IDENTIFIED_ITEM && !this.inputItem.getNamespaceId().equalsIgnoreCase(this.outputItem.getNamespaceId()))) {
            return false;
        }

        int renameCost = 0;
        if (!this.inputItem.getCustomName().equals(this.outputItem.getCustomName())) {
            if (this.outputItem.getCustomName().length() > 30) {
                return false;
            }
            renameCost = 1;
            cost += renameCost;
        }

        this.cost = baseRepairCost + cost;
        if (renameCost == cost && renameCost > 0 && this.cost >= 40) {
            this.cost = 39;
        }
        if (baseRepairCost < 0 || cost < 0 || cost == 0 && !this.isMapRecipe() || this.cost > 39 && !this.source.isCreative()) {
            return false;
        }

        int nextBaseRepairCost = this.inputItem.getRepairCost();
        if (!this.isMapRecipe()) {
            if (this.hasMaterial() && nextBaseRepairCost < this.materialItem.getRepairCost()) {
                nextBaseRepairCost = this.materialItem.getRepairCost();
            }
            if (renameCost == 0 || renameCost != cost) {
                nextBaseRepairCost = 2 * nextBaseRepairCost + 1;
            }
        }
        if (this.outputItem.getRepairCost() != nextBaseRepairCost) {
            this.source.getServer().getLogger().debug("Got unexpected base cost " + this.outputItem.getRepairCost() + " from " + this.source.getName() + "(expected " + nextBaseRepairCost + ')');
            return false;
        }

        return true;
    }

    private boolean hasMaterial() {
        return this.materialItem != null && !this.materialItem.isNull();
    }

    private boolean isMapRecipe() {
        return this.hasMaterial() && (this.inputItem.getId() == Item.MAP || this.inputItem.getId() == Item.EMPTY_MAP)
                && (this.materialItem.getId() == Item.EMPTY_MAP || this.materialItem.getId() == Item.PAPER || this.materialItem.getId() == Item.COMPASS);
    }

    private boolean matchMapRecipe() {
        if (this.inputItem.getId() == Item.EMPTY_MAP) {
            return this.inputItem.getDamage() != 2 && this.materialItem.getId() == Item.COMPASS // locator
                    && this.outputItem.getId() == Item.EMPTY_MAP && this.outputItem.getDamage() == 2 && this.outputItem.getCount() == 1;
        } else if (this.inputItem.getId() == Item.MAP && this.outputItem.getDamage() == this.inputItem.getDamage()) {
            if (this.materialItem.getId() == Item.COMPASS) { // locator
                return this.inputItem.getDamage() != 2 && this.outputItem.getId() == Item.MAP && this.outputItem.getCount() == 1;
            } else if (this.materialItem.getId() == Item.EMPTY_MAP) { // clone
                return this.outputItem.getId() == Item.MAP && this.outputItem.getCount() == 2;
            } else if (this.materialItem.getId() == Item.PAPER && this.materialItem.getCount() >= 8) { // zoom out
                return this.inputItem.getDamage() < 3 && this.outputItem.getId() == Item.MAP && this.outputItem.getCount() == 1;
            }
        }
        return false;
    }

    private boolean matchRepairItem() {
        switch (this.inputItem.getId()) {
            case Item.LEATHER_CAP:
            case Item.LEATHER_TUNIC:
            case Item.LEATHER_PANTS:
            case Item.LEATHER_BOOTS:
                return this.materialItem.getId() == Item.LEATHER;
            case Item.WOODEN_SWORD:
            case Item.WOODEN_PICKAXE:
            case Item.WOODEN_SHOVEL:
            case Item.WOODEN_AXE:
            case Item.WOODEN_HOE:
            case Item.SHIELD:
                return this.materialItem.getId() == Item.PLANKS;
            case Item.STONE_SWORD:
            case Item.STONE_PICKAXE:
            case Item.STONE_SHOVEL:
            case Item.STONE_AXE:
            case Item.STONE_HOE:
                return this.materialItem.getId() == Item.COBBLESTONE;
            case Item.IRON_SWORD:
            case Item.IRON_PICKAXE:
            case Item.IRON_SHOVEL:
            case Item.IRON_AXE:
            case Item.IRON_HOE:
            case Item.IRON_HELMET:
            case Item.IRON_CHESTPLATE:
            case Item.IRON_LEGGINGS:
            case Item.IRON_BOOTS:
            case Item.CHAIN_HELMET:
            case Item.CHAIN_CHESTPLATE:
            case Item.CHAIN_LEGGINGS:
            case Item.CHAIN_BOOTS:
                return this.materialItem.getId() == Item.IRON_INGOT;
            case Item.GOLD_SWORD:
            case Item.GOLD_PICKAXE:
            case Item.GOLD_SHOVEL:
            case Item.GOLD_AXE:
            case Item.GOLD_HOE:
            case Item.GOLD_HELMET:
            case Item.GOLD_CHESTPLATE:
            case Item.GOLD_LEGGINGS:
            case Item.GOLD_BOOTS:
                return this.materialItem.getId() == Item.GOLD_INGOT;
            case Item.DIAMOND_SWORD:
            case Item.DIAMOND_PICKAXE:
            case Item.DIAMOND_SHOVEL:
            case Item.DIAMOND_AXE:
            case Item.DIAMOND_HOE:
            case Item.DIAMOND_HELMET:
            case Item.DIAMOND_CHESTPLATE:
            case Item.DIAMOND_LEGGINGS:
            case Item.DIAMOND_BOOTS:
                return this.materialItem.getId() == Item.DIAMOND;
            case Item.NETHERITE_SWORD:
            case Item.NETHERITE_PICKAXE:
            case Item.NETHERITE_SHOVEL:
            case Item.NETHERITE_AXE:
            case Item.NETHERITE_HOE:
            case Item.NETHERITE_HELMET:
            case Item.NETHERITE_CHESTPLATE:
            case Item.NETHERITE_LEGGINGS:
            case Item.NETHERITE_BOOTS:
                return this.materialItem.getId() == Item.NETHERITE_INGOT;
            case Item.TURTLE_SHELL:
                return this.materialItem.getId() == Item.SCUTE;
            case Item.ELYTRA:
                return this.materialItem.getId() == Item.PHANTOM_MEMBRANE;
        }
        return false;
    }

    public Item getInputItem() {
        return this.inputItem;
    }

    public Item getMaterialItem() {
        return this.materialItem;
    }

    public Item getOutputItem() {
        return this.outputItem;
    }

    public int getCost() {
        return this.cost;
    }

    public static boolean checkForRepairItemPart(List<InventoryAction> actions) {
        for (InventoryAction action : actions) {
            if (action instanceof RepairItemAction) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean allowsServiceAction(cn.nukkit.inventory.transaction.action.InventoryAction action) {
        return action instanceof cn.nukkit.inventory.transaction.action.RepairItemAction;
    }
}
