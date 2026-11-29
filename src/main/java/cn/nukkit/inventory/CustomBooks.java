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
 * Books with levels above vanilla. The client cannot use them in the anvil,
 * so they are applied by tapping the book and then the item.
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

    /** @return the item with the book applied, or null if this is not possible */
    public static Item apply(Item target, Item book) {
        CustomAnvilRecipe.Result custom = CustomAnvilRecipe.compute(target, book);
        if (custom != null) {
            return custom.item();
        }
        if (target.isNull() || target.getCount() != 1 || book.getId() != Item.ENCHANTED_BOOK
                || target.getId() == Item.ENCHANTED_BOOK) {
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
        // ordinary vanilla books keep using the anvil
        if (!overLevel) {
            return null;
        }
        Item result = target.clone();
        boolean changed = false;
        for (Enchantment enchantment : fromBook) {
            Rule rule = rule(enchantment.getId());
            if (rule == null || !rule.fits().test(target)
                    || result.getEnchantmentLevel(enchantment.getId()) >= enchantment.getLevel()) {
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
            if (compatible) {
                result.addEnchantment(enchantment);
                changed = true;
            }
        }
        return changed ? result : null;
    }
}
