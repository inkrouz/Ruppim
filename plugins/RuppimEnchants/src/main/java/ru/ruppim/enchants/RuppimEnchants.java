package ru.ruppim.enchants;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.registry.Registries;

/** Custom enchantments of Ruppim as a plugin. */
public class RuppimEnchants extends PluginBase {

    private Enchantment[] enchantments;

    @Override
    public void onLoad() {
        this.enchantments = new Enchantment[]{
                new EnchantmentDrill(), new EnchantmentMagnet(), new EnchantmentAutoSmelt(), new EnchantmentPoison(),
                new EnchantmentTeleport(), new EnchantmentProtector(), new EnchantmentFarmer(),
                new EnchantmentVacuum(), new EnchantmentChance()};
        // registered while loading, before any item with these enchantments is read
        for (Enchantment enchantment : this.enchantments) {
            if (Registries.ENCHANTMENT.get(enchantment.getIdentifier()) == null) {
                Registries.ENCHANTMENT.registerCustom(enchantment, false);
            }
        }
    }

    @Override
    public void onEnable() {
        this.saveDefaultConfig();
        for (Enchantment enchantment : this.enchantments) {
            addBook(Enchantment.get(enchantment.getIdentifier().toString()));
        }
        for (int[] entry : CustomBooks.LEVELS) {
            for (int i = 1; i < entry.length; i++) {
                addBook(Enchantment.get(entry[0]).setLevel(entry[i], false));
            }
        }
        this.getServer().getPluginManager().registerEvents(new EnchantListener(this), this);
        this.getServer().getScheduler().scheduleRepeatingTask(this, new VacuumTask(
                Math.min(16, Math.max(1, this.getConfig().getDouble("vacuum.radius", 6))),
                this.getConfig().getBoolean("vacuum.pause-while-sneaking", true),
                this.getConfig().getStringList("vacuum.resources")), 10);
    }

    private static void addBook(Enchantment enchantment) {
        Item book = Item.get(Item.ENCHANTED_BOOK);
        book.addEnchantment(enchantment);
        Registries.CREATIVE_ITEM.register(book);
    }
}
