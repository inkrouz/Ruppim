package ru.ruppim.enchants;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentRarity;
import cn.nukkit.item.enchantment.EnchantmentType;

/** "Пылесос": a shulker box in the inventory collects valuable drops around the player. */
public class EnchantmentVacuum extends Enchantment {

    public static final String IDENTIFIER = "ruppim:vacuum";

    public EnchantmentVacuum() {
        super(IDENTIFIER, "Пылесос", EnchantmentRarity.RARE, EnchantmentType.ALL);
    }

    @Override
    public boolean canEnchant(Item item) {
        return VacuumTask.isShulker(item);
    }
}
