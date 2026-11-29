package su.ruppim.enchants.enchant;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.EnchantmentRarity;
import cn.nukkit.item.enchantment.EnchantmentType;
import su.ruppim.enchants.util.ItemFilter;
import su.ruppim.enchants.util.Settings;

import java.util.Locale;
import java.util.function.Predicate;

/** A custom enchantment whose name, description, max level, rarity and items come from config.yml. */
public class RuppimEnchantment extends Enchantment {

    protected final Settings settings;
    private final int maxLevel;
    private final String description;
    private final Predicate<Item> items;

    public RuppimEnchantment(String identifier, String defaultName, EnchantmentType type, Settings settings,
                             int defaultMaxLevel, String defaultRarity) {
        super(identifier, settings.str("name", defaultName), rarity(settings.str("rarity", defaultRarity)), type);
        this.settings = settings;
        this.maxLevel = Math.max(1, settings.integer("max-level", defaultMaxLevel));
        this.description = settings.str("description", "");
        this.items = ItemFilter.parse(settings.list("items"));
    }

    private static EnchantmentRarity rarity(String name) {
        try {
            return EnchantmentRarity.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            return EnchantmentRarity.RARE;
        }
    }

    @Override
    public int getMaxLevel() {
        return this.maxLevel;
    }

    @Override
    public String getDescription() {
        return this.description.isEmpty() ? null : this.description;
    }

    @Override
    public boolean canEnchant(Item item) {
        return this.items.test(item);
    }
}
