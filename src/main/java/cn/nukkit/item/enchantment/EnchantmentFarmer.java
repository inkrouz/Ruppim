package cn.nukkit.item.enchantment;

import cn.nukkit.item.Item;

/** Ruppim custom hoe enchantment "Фермер", see HoeEnchantments. */
public class EnchantmentFarmer extends Enchantment {

    public static final String IDENTIFIER = "ruppim:farmer";

    public EnchantmentFarmer() {
        super(IDENTIFIER, "Фермер", EnchantmentRarity.RARE, EnchantmentType.DIGGER);
    }

    @Override
    public boolean canEnchant(Item item) {
        return item.isHoe();
    }
}
