package su.ruppim.enchants.util;

import cn.nukkit.item.Item;
import cn.nukkit.item.ItemBow;
import cn.nukkit.item.ItemCrossbow;
import cn.nukkit.item.ItemTrident;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/** Turns the "items" list of the config into a predicate. */
public final class ItemFilter {

    private ItemFilter() {
    }

    public static Predicate<Item> parse(List<String> tokens) {
        if (tokens == null || tokens.isEmpty()) {
            return item -> false;
        }
        Predicate<Item> result = item -> false;
        for (String raw : tokens) {
            String token = raw.trim().toLowerCase(Locale.ROOT);
            result = result.or(single(token));
        }
        return result;
    }

    private static Predicate<Item> single(String token) {
        return switch (token) {
            case "all", "*" -> item -> !item.isNull();
            case "pickaxe" -> Item::isPickaxe;
            case "shovel" -> Item::isShovel;
            case "axe" -> Item::isAxe;
            case "hoe" -> Item::isHoe;
            case "sword" -> Item::isSword;
            case "tool" -> item -> item.isPickaxe() || item.isShovel() || item.isAxe() || item.isHoe();
            case "shears" -> Item::isShears;
            case "bow" -> item -> item instanceof ItemBow;
            case "crossbow" -> item -> item instanceof ItemCrossbow;
            case "trident" -> item -> item instanceof ItemTrident;
            case "armor" -> Item::isArmor;
            case "helmet" -> Item::isHelmet;
            case "chestplate" -> Item::isChestplate;
            case "leggings" -> Item::isLeggings;
            case "boots" -> Item::isBoots;
            case "durable" -> item -> item.getMaxDurability() > 0;
            default -> {
                String id = token.contains(":") ? token : "minecraft:" + token;
                yield item -> item.getNamespaceId().equals(id);
            }
        };
    }
}
