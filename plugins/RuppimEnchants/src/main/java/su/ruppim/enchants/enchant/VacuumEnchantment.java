package su.ruppim.enchants.enchant;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.EnchantmentType;
import su.ruppim.enchants.listener.VacuumTask;
import su.ruppim.enchants.util.Settings;

/** "Пылесос": only for shulker boxes, see VacuumTask. */
public class VacuumEnchantment extends RuppimEnchantment {

    public VacuumEnchantment(Settings settings) {
        super(Ids.VACUUM, "Пылесос", EnchantmentType.ALL, settings, 1, "RARE");
    }

    @Override
    public boolean canEnchant(Item item) {
        return VacuumTask.isShulker(item);
    }
}
