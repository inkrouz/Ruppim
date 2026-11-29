package su.ruppim.enchants.enchant;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.EnchantmentType;
import su.ruppim.enchants.util.Settings;

/** "Шанс": any item with durability, see ChanceListener. */
public class ChanceEnchantment extends RuppimEnchantment {

    public ChanceEnchantment(Settings settings) {
        super(Ids.CHANCE, "Шанс", EnchantmentType.ALL, settings, 1, "RARE");
    }

    @Override
    public boolean canEnchant(Item item) {
        return item.getMaxDurability() > 0;
    }
}
