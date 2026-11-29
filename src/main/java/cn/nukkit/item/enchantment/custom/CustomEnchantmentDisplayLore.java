package cn.nukkit.item.enchantment.custom;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.nbt.tag.ListTag;
import cn.nukkit.nbt.tag.StringTag;

import java.util.List;

/**
 * Shows custom enchantments as lore lines; enchanted books get the enchantment as their name.
 * Lines added by this class start with an invisible marker, so other lore stays intact.
 */
public final class CustomEnchantmentDisplayLore implements CustomEnchantmentDisplay {

    private static final String MARK = "§r§k§r";

    @Override
    public void apply(Item item, List<Enchantment> customEnchantments) {
        CompoundTag tag = !item.hasCompoundTag() ? new CompoundTag() : item.getNamedTag();
        CompoundTag display = tag.contains("display") && tag.get("display") instanceof CompoundTag
                ? tag.getCompound("display") : new CompoundTag();

        ListTag<StringTag> lore = new ListTag<>("Lore");
        if (display.contains("Lore")) {
            for (StringTag line : display.getList("Lore", StringTag.class).getAll()) {
                if (!line.data.startsWith(MARK)) {
                    lore.add(line);
                }
            }
        }

        // a book is called like its enchantment ("Бур"), its properties are written below the name
        boolean book = item.getId() == Item.ENCHANTED_BOOK;
        boolean first = true;
        for (Enchantment enchantment : customEnchantments) {
            if (book && first) {
                display.putString("Name", "§r§b" + title(enchantment));
            } else {
                lore.add(new StringTag("", MARK + "§r§7" + title(enchantment)));
            }
            first = false;
            // the properties are shown on books only, tools show just the name
            String description = book ? enchantment.getDescription() : null;
            if (description != null && !description.isBlank()) {
                for (String line : wrap(description)) {
                    lore.add(new StringTag("", MARK + "§r§7" + line));
                }
            }
        }

        if (lore.size() > 0) {
            display.putList("Lore", lore);
        } else {
            display.remove("Lore");
        }

        if (display.isEmpty()) {
            tag.remove("display");
        } else {
            tag.putCompound("display", display);
        }
        item.setNamedTag(tag);
    }

    private static String title(Enchantment enchantment) {
        int level = enchantment.getLevel();
        return enchantment.getName() + (level > 1
                ? " " + (level <= 10 ? Enchantment.getLevelString(level) : level) : "");
    }

    private static List<String> wrap(String text) {
        List<String> lines = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() > 0 && line.length() + word.length() > 32) {
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(line.length() > 0 ? " " : "").append(word);
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines;
    }
}
