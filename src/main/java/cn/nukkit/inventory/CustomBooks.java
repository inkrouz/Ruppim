package cn.nukkit.inventory;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Books with vanilla enchantments of a level above the vanilla maximum (for example Protection 5).
 * They are applied in the anvil: {@link CustomAnvilRecipe} asks {@link #compute} for the result,
 * the output slot is filled by {@link AnvilInventory}.
 * The levels and the items they fit are registered by a plugin (RuppimEnchants), nothing is hardcoded here.
 */
public final class CustomBooks {

    /** @param levels book levels offered in the creative inventory */
    public record Rule(int id, int[] levels, Predicate<Item> fits) {
    }

    private static final Map<Integer, Rule> RULES = new LinkedHashMap<>();

    private CustomBooks() {
    }

    public static synchronized void register(int id, int[] levels, Predicate<Item> fits) {
        RULES.put(id, new Rule(id, levels, fits));
    }

    public static synchronized void clear() {
        RULES.clear();
    }

    public static synchronized Collection<Rule> rules() {
        return new ArrayList<>(RULES.values());
    }

    private static synchronized Rule rule(int id) {
        return RULES.get(id);
    }

    /**
     * @return the item with the book applied and the anvil cost in levels,
     * or null if this is not an over-level book or it does not fit the item
     */
    public static CustomAnvilRecipe.Result compute(Item target, Item book) {
        if (target == null || book == null || target.isNull() || target.getCount() != 1
                || book.getId() != Item.ENCHANTED_BOOK || target.getId() == Item.ENCHANTED_BOOK) {
            return null;
        }
        List<Enchantment> fromBook = new ArrayList<>();
        boolean overLevel = false;
        for (Enchantment enchantment : book.getEnchantments()) {
            if (enchantment.getId() == Enchantment.CUSTOM_ENCHANTMENT_ID) {
                return null;
            }
            overLevel |= enchantment.getLevel() > enchantment.getMaxLevel();
            fromBook.add(enchantment);
        }
        // ordinary vanilla books keep using the vanilla anvil
        if (!overLevel) {
            return null;
        }
        Item result = target.clone();
        int cost = 0;
        boolean changed = false;
        for (Enchantment enchantment : fromBook) {
            Rule rule = rule(enchantment.getId());
            int current = result.getEnchantmentLevel(enchantment.getId());
            if (rule == null || !rule.fits().test(target) || current >= enchantment.getLevel()) {
                continue;
            }
            boolean compatible = true;
            for (Enchantment present : result.getEnchantments()) {
                if (present.getId() != enchantment.getId() && present.getId() != Enchantment.CUSTOM_ENCHANTMENT_ID
                        && !enchantment.isCompatibleWith(present)) {
                    compatible = false;
                    break;
                }
            }
            if (!compatible) {
                continue;
            }
            result.addEnchantment(enchantment);
            int rarityFactor = switch (enchantment.getRarity()) {
                case COMMON -> 1;
                case UNCOMMON -> 2;
                case RARE -> 4;
                default -> 8;
            };
            // the enchantment comes from a book, so the factor is halved (like in vanilla)
            cost += Math.max(1, rarityFactor / 2) * (enchantment.getLevel() - current);
            changed = true;
        }
        if (!changed) {
            return null;
        }
        int baseCost = target.getRepairCost() + book.getRepairCost();
        result.setRepairCost(2 * Math.max(target.getRepairCost(), book.getRepairCost()) + 1);
        return new CustomAnvilRecipe.Result(result, baseCost + cost);
    }
}
