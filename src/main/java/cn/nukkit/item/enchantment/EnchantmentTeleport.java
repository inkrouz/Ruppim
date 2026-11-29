package cn.nukkit.item.enchantment;

import cn.nukkit.item.Item;

/**
 * Ruppim custom enchantment "Телепорт".
 */
public class EnchantmentTeleport extends Enchantment {

    public static final String IDENTIFIER = "ruppim:teleport";

    public EnchantmentTeleport() {
        super(IDENTIFIER, "Телепорт", EnchantmentRarity.RARE, EnchantmentType.ALL);
    }

    @Override
    public boolean canEnchant(Item item) {
        return item instanceof cn.nukkit.item.ItemBow || item instanceof cn.nukkit.item.ItemCrossbow || item instanceof cn.nukkit.item.ItemTrident;
    }
}
