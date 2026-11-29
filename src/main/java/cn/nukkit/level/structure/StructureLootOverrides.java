package cn.nukkit.level.structure;

import cn.nukkit.inventory.Inventory;
import cn.nukkit.item.Item;
import lombok.extern.log4j.Log4j2;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Extra loot for vanilla structures, set with the startup parameter {@code -Druppimprotestis}
 * (alias {@code -Druppim.protestis}, or the environment variable {@code RUPPIM_PROTESTIS}).
 * <p>
 * Format: {@code structure=item@chance[xcount]}, entries separated by a comma or a semicolon.
 * <ul>
 *   <li>structure: loot table name, for example {@code ancient_city}, {@code mansion}, {@code trial_chambers/reward_rare}</li>
 *   <li>item: id or namespace, for example {@code minecraft:diamond}</li>
 *   <li>chance: 0..100 percent for every chest (default 100)</li>
 *   <li>count: {@code x3} or {@code x1-3} (default 1)</li>
 * </ul>
 * Example: {@code -Druppimprotestis=ancient_city=minecraft:diamond@50x1-3,desert_pyramid=minecraft:totem_of_undying@100}
 */
@Log4j2
final class StructureLootOverrides {

    private record Entry(String structure, String itemId, double chance, int min, int max) {
    }

    private static final List<Entry> ENTRIES = parse(read());

    private StructureLootOverrides() {
    }

    private static String read() {
        String value = System.getProperty("ruppimprotestis");
        if (value == null) {
            value = System.getProperty("ruppim.protestis");
        }
        if (value == null) {
            value = System.getenv("RUPPIM_PROTESTIS");
        }
        return value == null ? "" : value.trim();
    }

    private static String normalize(String name) {
        String result = name.trim().toLowerCase(Locale.ROOT);
        if (result.startsWith("minecraft:")) {
            result = result.substring(10);
        }
        if (result.startsWith("chests/")) {
            result = result.substring(7);
        }
        return result;
    }

    private static List<Entry> parse(String spec) {
        List<Entry> result = new ArrayList<>();
        if (spec.isEmpty()) {
            return result;
        }
        for (String part : spec.split("[,;]")) {
            part = part.trim();
            if (part.isEmpty()) {
                continue;
            }
            try {
                int eq = part.indexOf('=');
                if (eq <= 0) {
                    throw new IllegalArgumentException("expected structure=item@chance");
                }
                String structure = normalize(part.substring(0, eq));
                String rest = part.substring(eq + 1).trim();
                int min = 1;
                int max = 1;
                int x = rest.lastIndexOf('x');
                if (x > 0 && x + 1 < rest.length() && Character.isDigit(rest.charAt(x + 1))) {
                    String[] range = rest.substring(x + 1).split("-");
                    min = Integer.parseInt(range[0]);
                    max = range.length > 1 ? Integer.parseInt(range[1]) : min;
                    rest = rest.substring(0, x);
                }
                double chance = 100;
                int at = rest.lastIndexOf('@');
                if (at > 0) {
                    chance = Double.parseDouble(rest.substring(at + 1).replace("%", "").trim());
                    rest = rest.substring(0, at);
                }
                String itemId = rest.trim();
                Item probe = Item.fromString(itemId);
                if (probe == null || probe.isNull()) {
                    throw new IllegalArgumentException("unknown item " + itemId);
                }
                chance = Math.max(0, Math.min(100, chance));
                min = Math.max(1, min);
                max = Math.max(min, max);
                result.add(new Entry(structure, itemId, chance, min, max));
            } catch (Exception e) {
                log.warn("ruppimprotestis: skipped \"{}\": {}", part, e.getMessage());
            }
        }
        if (!result.isEmpty()) {
            log.info("ruppimprotestis: {} extra structure loot rule(s) loaded", result.size());
        }
        return result;
    }

    static void apply(String table, Inventory inventory, Random random) {
        if (ENTRIES.isEmpty()) {
            return;
        }
        String name = normalize(table);
        for (Entry entry : ENTRIES) {
            if (!name.contains(entry.structure()) || random.nextDouble() * 100 >= entry.chance()) {
                continue;
            }
            List<Integer> free = new ArrayList<>();
            for (int i = 0; i < inventory.getSize(); i++) {
                if (inventory.getItem(i).isNull()) {
                    free.add(i);
                }
            }
            if (free.isEmpty()) {
                continue;
            }
            Item item = Item.fromString(entry.itemId());
            item.setCount(Math.min(item.getMaxStackSize(), entry.min() + random.nextInt(entry.max() - entry.min() + 1)));
            inventory.setItem(free.get(random.nextInt(free.size())), item);
        }
    }
}
