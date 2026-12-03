package cn.nukkit.inventory;

import cn.nukkit.inventory.transaction.RepairItemTransaction;
import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;

/**
 * Ruppim: the ordinary anvil recipes (repair with a material, joining two items, enchanted books up to the vanilla
 * maximum) computed on the server for the custom anvil menu. The rules and prices follow
 * {@link RepairItemTransaction}. Renaming is not covered.
 */
public final class VanillaAnvilRecipe {

    private VanillaAnvilRecipe() {
    }

    /** @return the result, or null if these items cannot be combined */
    public static CustomAnvilRecipe.Result compute(Item target, Item material) {
        if (target == null || material == null || target.isNull() || material.isNull() || target.getCount() != 1) {
            return null;
        }
        Item result = target.clone();
        int max = target.getMaxDurability();
        int cost = 0;
        int used = 1;

        if (max != -1 && RepairItemTransaction.matchRepairItem(target.getId(), material.getId())) {
            int damage = target.getDamage();
            int step = Math.min(damage, max / 4);
            for (; step > 0 && cost < material.getCount(); cost++) {
                damage -= step;
                step = Math.min(damage, max / 4);
            }
            if (cost == 0) {
                return null;
            }
            used = cost;
            result.setDamage(damage);
        } else {
            boolean book = material.getId() == Item.ENCHANTED_BOOK && material.hasEnchantments();
            boolean same = target.getId() == material.getId()
                    && target.getNamespaceId().equals(material.getNamespaceId());
            if (!book && (max == -1 || !same || material.getCount() != 1)) {
                return null;
            }
            // custom and over-level enchantments belong to the custom recipes, they must not be lost or cut here
            for (Enchantment enchantment : material.getEnchantments()) {
                if (enchantment.getId() == Enchantment.CUSTOM_ENCHANTMENT_ID
                        || enchantment.getLevel() > enchantment.getMaxLevel()) {
                    return null;
                }
            }
            if (!book) {
                int damage = Math.max(0, target.getDamage() + material.getDamage() - max - max * 12 / 100 + 1);
                if (damage < target.getDamage()) {
                    result.setDamage(damage);
                    cost += 2;
                }
            }
            for (Enchantment added : material.getEnchantments()) {
                int current = result.getEnchantmentLevel(added.getId());
                boolean fits = added.canEnchant(target) || target.getId() == Item.ENCHANTED_BOOK;
                for (Enchantment present : result.getEnchantments()) {
                    if (present.getId() != added.getId() && present.getId() != Enchantment.CUSTOM_ENCHANTMENT_ID
                            && !added.isCompatibleWith(present)) {
                        fits = false;
                        cost++;
                    }
                }
                if (!fits) {
                    continue;
                }
                int level = current == added.getLevel() ? current + 1 : Math.max(current, added.getLevel());
                // never lower a level that is already above the vanilla maximum
                level = Math.max(current, Math.min(level, added.getMaxLevel()));
                if (level <= current) {
                    continue;
                }
                result.addEnchantment(Enchantment.get(added.getId()).setLevel(level, false));
                int rarity = switch (added.getRarity()) {
                    case COMMON -> 1;
                    case UNCOMMON -> 2;
                    case RARE -> 4;
                    default -> 8;
                };
                cost += (book ? Math.max(1, rarity / 2) : rarity) * (level - current);
            }
            // nothing was repaired or added: penalties alone are not a result
            if (result.equals(target, true, true)) {
                return null;
            }
        }

        int base = target.getRepairCost() + material.getRepairCost();
        result.setRepairCost(2 * Math.max(target.getRepairCost(), material.getRepairCost()) + 1);
        return new CustomAnvilRecipe.Result(result, base + cost, used);
    }
}
