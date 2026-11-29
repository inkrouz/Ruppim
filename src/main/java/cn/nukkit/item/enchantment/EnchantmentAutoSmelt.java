package cn.nukkit.item.enchantment;

import cn.nukkit.item.Item;

/**
 * Ruppim custom enchantment "Автопереплавка".
 */
public class EnchantmentAutoSmelt extends Enchantment {

    public static final String IDENTIFIER = "ruppim:auto_smelt";

    public EnchantmentAutoSmelt() {
        super(IDENTIFIER, "Автопереплавка", EnchantmentRarity.RARE, EnchantmentType.DIGGER);
    }

    @Override
    public boolean canEnchant(Item item) {
        return item.isPickaxe();
    }
}
