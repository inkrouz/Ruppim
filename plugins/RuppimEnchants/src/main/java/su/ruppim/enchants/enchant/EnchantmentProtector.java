package su.ruppim.enchants.enchant;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentRarity;
import cn.nukkit.item.enchantment.EnchantmentType;

/** Custom enchantment "Защитник". */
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
