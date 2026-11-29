package cn.nukkit.level.structure;

import cn.nukkit.inventory.Inventory;
import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.*;

/**
 * Minimal evaluator of the vanilla chest loot tables.
 */
final class StructureLoot {

    private StructureLoot() {
    }

    static void fill(VanillaStructureData data, String table, Inventory inventory, Random random) {
        fillTable(data, table, inventory, random);
        StructureLootOverrides.apply(table, inventory, random);
    }

    private static void fillTable(VanillaStructureData data, String table, Inventory inventory, Random random) {
        JsonObject root = data.loot.get(table);
        if (root == null || !root.has("pools")) {
            return;
        }
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < inventory.getSize(); i++) {
            slots.add(i);
        }
        Collections.shuffle(slots, random);
        int used = 0;

        for (JsonElement element : root.getAsJsonArray("pools")) {
            JsonObject pool = element.getAsJsonObject();
            if (!passes(pool, random)) {
                continue;
            }
            int rolls = number(pool.get("rolls"), random, 1);
            List<JsonObject> entries = new ArrayList<>();
            int total = 0;
            for (JsonElement entry : pool.getAsJsonArray("entries")) {
                entries.add(entry.getAsJsonObject());
                total += weight(entry.getAsJsonObject());
            }
            for (int roll = 0; roll < rolls && total > 0 && used < slots.size(); roll++) {
                int pick = random.nextInt(total);
                for (JsonObject entry : entries) {
                    pick -= weight(entry);
                    if (pick < 0) {
                        Item item = create(entry, random);
                        if (item != null) {
                            inventory.setItem(slots.get(used++), item);
                        }
                        break;
                    }
                }
            }
        }
    }

    private static boolean passes(JsonObject object, Random random) {
        if (object.has("condition")) {
            JsonObject condition = object.getAsJsonObject("condition");
            if (condition.has("chance") && condition.get("chance").isJsonPrimitive()) {
                return random.nextDouble() < condition.get("chance").getAsDouble();
            }
        }
        return true;
    }

    private static int weight(JsonObject entry) {
        return entry.has("weight") ? entry.get("weight").getAsInt() : 1;
    }

    private static Item create(JsonObject entry, Random random) {
        if (!entry.get("type").getAsString().endsWith(":item") || !entry.has("name")) {
            return null;
        }
        Item item = Item.fromString(entry.get("name").getAsString());
        if (item == null || item.isNull()) {
            return null;
        }
        List<JsonObject> modifiers = new ArrayList<>();
        for (String key : new String[]{"modifier", "functions"}) {
            if (entry.has(key)) {
                JsonElement value = entry.get(key);
                if (value.isJsonArray()) {
                    value.getAsJsonArray().forEach(m -> modifiers.add(m.getAsJsonObject()));
                } else {
                    modifiers.add(value.getAsJsonObject());
                }
            }
        }
        boolean enchant = false;
        for (JsonObject modifier : modifiers) {
            String type = modifier.has("type") ? modifier.get("type").getAsString()
                    : modifier.has("function") ? modifier.get("function").getAsString() : "";
            if (type.endsWith("set_count")) {
                item.setCount(Math.max(1, Math.min(item.getMaxStackSize(), number(modifier.get("count"), random, 1))));
            } else if (type.contains("enchant")) {
                enchant = true;
            }
        }
        if (enchant) {
            enchant(item, random);
        }
        return item;
    }

    private static void enchant(Item item, Random random) {
        boolean book = item.getId() == Item.BOOK;
        if (book) {
            item = Item.get(Item.ENCHANTED_BOOK);
        }
        List<Enchantment> options = new ArrayList<>();
        for (Enchantment e : Enchantment.getRegisteredEnchantments()) {
            if (e.getId() >= 0 && e.getId() != cn.nukkit.item.enchantment.EnchantmentID.CUSTOM_ENCHANTMENT_ID
                    && (book || e.canEnchant(item))) {
                options.add(e);
            }
        }
        if (!options.isEmpty() && !book) {
            Enchantment chosen = Enchantment.get(options.get(random.nextInt(options.size())).getId());
            item.addEnchantment(chosen.setLevel(1 + random.nextInt(chosen.getMaxLevel())));
        }
    }

    private static int number(JsonElement value, Random random, int fallback) {
        if (value == null) {
            return fallback;
        }
        if (value.isJsonPrimitive()) {
            return (int) Math.round(value.getAsDouble());
        }
        JsonObject object = value.getAsJsonObject();
        if (object.has("min") && object.has("max")) {
            int min = (int) object.get("min").getAsDouble();
            int max = (int) object.get("max").getAsDouble();
            return min + random.nextInt(Math.max(1, max - min + 1));
        }
        return fallback;
    }
}
