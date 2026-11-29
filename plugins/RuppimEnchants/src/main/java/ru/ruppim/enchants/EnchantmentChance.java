package ru.ruppim.enchants;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentRarity;
import cn.nukkit.item.enchantment.EnchantmentType;

/** "Шанс": a breaking item is restored once, the enchantment is consumed. */
public class EnchantmentChance extends Enchantment {

    public static final String IDENTIFIER = "ruppim:chance";

    public EnchantmentChance() {
        super(IDENTIFIER, "Шанс", EnchantmentRarity.RARE, EnchantmentType.ALL);
    }

    @Override
    public boolean canEnchant(Item item) {
        return item.getMaxDurability() > 0;
    }
}
