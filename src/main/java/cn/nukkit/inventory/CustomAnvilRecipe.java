package cn.nukkit.inventory;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.nbt.tag.ListTag;

/**
 * Ruppim: server-side anvil logic for custom enchantments (for example "Бур").
 * The vanilla client knows nothing about custom enchantments, so the result is computed here
 * and sent to the anvil output slot by {@link AnvilInventory}.
 */
public final class CustomAnvilRecipe {

    /** @param materialUsed how many items of the second slot the recipe uses up */
    public record Result(Item item, int cost, int materialUsed) {
        public Result(Item item, int cost) {
            this(item, cost, 1);
        }
    }

    private CustomAnvilRecipe() {
    }

    /**
     * @return result of combining an item with an enchanted book that holds custom enchantments
     * or vanilla enchantments above the vanilla maximum, or null
     */
    public static Result compute(Item target, Item material) {
        if (target == null || material == null || target.isNull() || material.isNull()) {
            return null;
        }
        Result mixed = cn.nukkit.item.MixedPotion.compute(target, material);
        if (mixed != null) {
            return mixed;
        }
        if (material.getId() != Item.ENCHANTED_BOOK || !material.hasCompoundTag() || target.getCount() != 1) {
            return null;
        }
        CompoundTag materialTag = material.getNamedTag();
        // every book made by Item#addEnchantment carries an empty "custom_ench" list, so only a filled one counts
        ListTag<CompoundTag> materialList = materialTag.getList("custom_ench", CompoundTag.class);
        if (materialList.size() == 0) {
            // vanilla enchantments above the vanilla maximum (RuppimEnchants book-levels)
            return CustomBooks.compute(target, material);
        }
        // a book that also holds vanilla enchantments is handled by the vanilla path
        if (materialTag.contains("ench") && materialTag.getList("ench", CompoundTag.class).size() > 0) {
            return null;
        }

        Item result = target.clone();
        int cost = 0;
        boolean changed = false;
        boolean targetIsBook = target.getId() == Item.ENCHANTED_BOOK;

        for (CompoundTag entry : materialList.getAll()) {
            String id = entry.getString("id");
            int bookLevel = entry.getShort("lvl");
            Enchantment enchantment = Enchantment.get(id);
            if (enchantment == null || bookLevel <= 0) {
                continue;
            }
            if (!targetIsBook && !enchantment.canEnchant(target)) {
                continue;
            }

            boolean compatible = true;
            for (Enchantment present : result.getEnchantments()) {
                if (!present.getIdentifier().toString().equals(enchantment.getIdentifier().toString())
                        && !enchantment.isCompatibleWith(present)) {
                    compatible = false;
                    break;
                }
            }
            if (!compatible) {
                continue;
            }

            int current = result.getCustomEnchantmentLevel(id);
            int newLevel = current == bookLevel ? bookLevel + 1 : Math.max(current, bookLevel);
            newLevel = Math.min(newLevel, enchantment.getMaxLevel());
            if (newLevel <= current) {
                continue;
            }

            CompoundTag tag = result.hasCompoundTag() ? result.getNamedTag() : new CompoundTag();
            ListTag<CompoundTag> filtered = new ListTag<>("custom_ench");
            for (CompoundTag existing : tag.getList("custom_ench", CompoundTag.class).getAll()) {
                if (!existing.getString("id").equals(id)) {
                    filtered.add(existing);
                }
            }
            tag.putList("custom_ench", filtered);
            result.setNamedTag(tag);
            result.addEnchantment(enchantment.setLevel(newLevel));

            int rarityFactor = switch (enchantment.getRarity()) {
                case COMMON -> 1;
                case UNCOMMON -> 2;
                case RARE -> 4;
                default -> 8;
            };
            // the enchantment comes from a book, so the factor is halved (like in vanilla)
            cost += Math.max(1, rarityFactor / 2) * (newLevel - current);
            changed = true;
        }

        if (!changed) {
            return null;
        }

        int baseCost = target.getRepairCost() + material.getRepairCost();
        result.setRepairCost(2 * Math.max(target.getRepairCost(), material.getRepairCost()) + 1);
        return new Result(result, baseCost + cost);
    }

    /**
     * Why {@link #compute} gives nothing for these items, in words for the player. Null if there is nothing to explain
     * (an empty slot) or the pair does have a result.
     */
    public static String explain(Item target, Item material) {
        if (target == null || material == null || target.isNull() || material.isNull()) {
            return null;
        }
        if (compute(target.clone(), material.clone()) != null) {
            return null;
        }
        if (target instanceof cn.nukkit.item.ItemPotion && material instanceof cn.nukkit.item.ItemPotion) {
            return target.getCount() != material.getCount()
                    ? "Зелий в обоих слотах должно быть поровну" : "Эти зелья нельзя смешать";
        }
        if (material.getId() != Item.ENCHANTED_BOOK || !material.hasCompoundTag()) {
            return "Слева предмет, справа книга, материал или такой же предмет";
        }
        if (target.getCount() != 1) {
            return "Предмет должен быть один, а не стопка";
        }
        CompoundTag materialTag = material.getNamedTag();
        ListTag<CompoundTag> list = materialTag.getList("custom_ench", CompoundTag.class);
        if (list.size() == 0) {
            return "Эта книга ничего не улучшает у этого предмета";
        }
        if (materialTag.contains("ench") && materialTag.getList("ench", CompoundTag.class).size() > 0) {
            return "Книга с обычными и кастомными чарами не поддерживается";
        }
        boolean targetIsBook = target.getId() == Item.ENCHANTED_BOOK;
        String reason = "Чары не подходят";
        for (CompoundTag entry : list.getAll()) {
            String id = entry.getString("id");
            Enchantment enchantment = Enchantment.get(id);
            if (enchantment == null) {
                return "Чары " + id + " не зарегистрированы на сервере";
            }
            if (!targetIsBook && !enchantment.canEnchant(target)) {
                return "Эти чары нельзя наложить на " + target.getName();
            }
            for (Enchantment present : target.getEnchantments()) {
                if (!present.getIdentifier().toString().equals(enchantment.getIdentifier().toString())
                        && !enchantment.isCompatibleWith(present)) {
                    return "Чары несовместимы с уже имеющимися на предмете";
                }
            }
            reason = "На предмете уже есть такие чары такого же или более высокого уровня";
        }
        return reason;
    }
}
