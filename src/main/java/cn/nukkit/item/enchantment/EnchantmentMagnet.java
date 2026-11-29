package cn.nukkit.item.enchantment;

import cn.nukkit.item.Item;

/**
 * Ruppim custom enchantment "Магнит".
 */
public class EnchantmentMagnet extends Enchantment {

    public static final String IDENTIFIER = "ruppim:magnet";

    public EnchantmentMagnet() {
        super(IDENTIFIER, "Магнит", EnchantmentRarity.RARE, EnchantmentType.DIGGER);
    }

    @Override
    public boolean canEnchant(Item item) {
        return item.isPickaxe() || item.isShovel() || item.isAxe() || item.isHoe() || item.isShears();
    }
}
