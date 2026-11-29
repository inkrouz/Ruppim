package su.ruppim.enchants.enchant;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentRarity;
import cn.nukkit.item.enchantment.EnchantmentType;

/** Custom enchantment "Автопереплавка". */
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
