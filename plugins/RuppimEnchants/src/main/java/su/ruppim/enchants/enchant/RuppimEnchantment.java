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

    private static final java.util.Map<String, String> DEFAULTS = java.util.Map.ofEntries(
            java.util.Map.entry(Ids.DRILL, "Копает широкую область на 2 блока вглубь"),
            java.util.Map.entry(Ids.LUMBERJACK, "Срубает всё дерево целиком за один удар"),
            java.util.Map.entry(Ids.LAVAWALKER, "Превращает лаву под ногами в обсидиан"),
            java.util.Map.entry(Ids.MAGNET, "Добытые предметы сразу попадают в инвентарь"),
            java.util.Map.entry(Ids.AUTO_SMELT, "Руда сразу выпадает переплавленной"),
            java.util.Map.entry(Ids.POISON, "Шанс наложить на цель иссушение"),
            java.util.Map.entry(Ids.TELEPORT, "Шанс поменяться местами с целью при попадании"),
            java.util.Map.entry(Ids.PROTECTOR, "Не даёт сломать невыросшие культуры"),
            java.util.Map.entry(Ids.FARMER, "Пересаживает культуру после сбора"),
            java.util.Map.entry(Ids.VACUUM, "Шалкер в инвентаре собирает с земли ценные вещи"),
            java.util.Map.entry(Ids.CHANCE, "При поломке предмет восстанавливается, а этот чар пропадает"),
            java.util.Map.entry(Ids.TRASH, "Присядь и нажми ПКМ: выбери, что не должно выпадать"));

    protected final Settings settings;
    private final int maxLevel;
    private final String description;
    private final Predicate<Item> items;

    public RuppimEnchantment(String identifier, String defaultName, EnchantmentType type, Settings settings,
                             int defaultMaxLevel, String defaultRarity) {
        super(identifier, settings.str("name", defaultName), rarity(settings.str("rarity", defaultRarity)), type);
        this.settings = settings;
        this.maxLevel = Math.max(1, settings.integer("max-level", defaultMaxLevel));
        String configured = settings.str("description", "");
        this.description = configured.isEmpty() ? DEFAULTS.getOrDefault(identifier, "") : configured;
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
