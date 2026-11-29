package cn.nukkit.item.enchantment;

import cn.nukkit.item.Item;

/** Ruppim custom hoe enchantment "Защитник", see HoeEnchantments. */
public class EnchantmentProtector extends Enchantment {

    public static final String IDENTIFIER = "ruppim:protector";

    public EnchantmentProtector() {
        super(IDENTIFIER, "Защитник", EnchantmentRarity.RARE, EnchantmentType.DIGGER);
    }

    @Override
    public boolean canEnchant(Item item) {
        return item.isHoe();
    }
}
