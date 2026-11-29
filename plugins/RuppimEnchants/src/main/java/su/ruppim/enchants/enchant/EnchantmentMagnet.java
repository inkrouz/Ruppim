package su.ruppim.enchants.enchant;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentRarity;
import cn.nukkit.item.enchantment.EnchantmentType;

/** Custom enchantment "Магнит". */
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
