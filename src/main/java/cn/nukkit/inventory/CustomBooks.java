package cn.nukkit.inventory;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;

import java.util.ArrayList;
import java.util.List;

/**
 * Ruppim books with levels above vanilla. The client cannot use them in the anvil,
 * so they are applied by tapping the book and then the item.
 */
public final class CustomBooks {

    /** enchantment id and the book levels offered in the creative inventory */
    public static final int[][] LEVELS = {
            {Enchantment.ID_PROTECTION_ALL, 5},
            {Enchantment.ID_DURABILITY, 4, 5},
            {Enchantment.ID_DAMAGE_ALL, 6, 7},
            {Enchantment.ID_EFFICIENCY, 6, 7, 8, 9, 10},
            {Enchantment.ID_FORTUNE_DIGGING, 4, 5, 7},
    };

    private CustomBooks() {
    }

    private static boolean isTool(Item item) {
        return item.isPickaxe() || item.isShovel() || item.isAxe() || item.isHoe();
    }

    private static boolean fits(int id, Item item) {
        if (id == Enchantment.ID_PROTECTION_ALL) {
            return item.isArmor();
        }
        if (id == Enchantment.ID_DURABILITY) {
            return isTool(item) || item.isSword() || item.isArmor() || item.getMaxDurability() > 0;
        }
        if (id == Enchantment.ID_DAMAGE_ALL) {
            return item.isSword();
        }
        return isTool(item);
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
            if (!fits(enchantment.getId(), target)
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
