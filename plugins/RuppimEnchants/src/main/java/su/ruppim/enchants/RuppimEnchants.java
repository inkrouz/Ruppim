package su.ruppim.enchants;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.registry.Registries;
import su.ruppim.enchants.enchant.*;
import su.ruppim.enchants.listener.BlockListener;
import su.ruppim.enchants.listener.ProjectileListener;

import java.util.List;

/**
 * Ruppim custom enchantments, moved out of the core into a plugin.
 */
public class RuppimEnchants extends PluginBase {

    @Override
    public void onLoad() {
        List<Enchantment> all = List.of(
                new EnchantmentDrill(), new EnchantmentMagnet(), new EnchantmentAutoSmelt(),
                new EnchantmentPoison(), new EnchantmentTeleport(), new EnchantmentProtector(),
                new EnchantmentFarmer());
        for (Enchantment enchantment : all) {
            try {
                Registries.ENCHANTMENT.registerCustom(enchantment, false);
                Item book = Item.get(Item.ENCHANTED_BOOK);
                book.addEnchantment(Enchantment.get(enchantment.getIdentifier().toString()));
                Registries.CREATIVE_ITEM.register(book);
            } catch (Exception e) {
                getLogger().error("Failed to register the enchantment " + enchantment.getIdentifier(), e);
            }
        }
    }

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(new BlockListener(this), this);
        getServer().getPluginManager().registerEvents(new ProjectileListener(), this);
        getLogger().info("RuppimEnchants enabled");
    }
}
