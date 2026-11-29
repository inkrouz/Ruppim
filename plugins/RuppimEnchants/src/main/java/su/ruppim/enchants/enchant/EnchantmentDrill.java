package su.ruppim.enchants.enchant;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentRarity;
import cn.nukkit.item.enchantment.EnchantmentType;

/** Custom enchantment "Бур". */
public class EnchantmentDrill extends Enchantment {

    public static final String IDENTIFIER = "ruppim:drill";

    public EnchantmentDrill() {
        super(IDENTIFIER, "Бур", EnchantmentRarity.RARE, EnchantmentType.DIGGER);
    }

    @Override
    public int getMaxLevel() {
        return 1;
    }

    @Override
    public boolean canEnchant(Item item) {
        return item.isPickaxe() || item.isShovel();
    }
}
