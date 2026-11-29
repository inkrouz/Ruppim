package cn.nukkit.item.enchantment.custom;

import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.nbt.tag.ListTag;
import cn.nukkit.nbt.tag.StringTag;

import java.util.List;

/**
 * Shows custom enchantments as lore lines (name only) and does not touch the item name.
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

        boolean book = item.getId() == Item.ENCHANTED_BOOK;
        for (Enchantment enchantment : customEnchantments) {
            lore.add(new StringTag("", MARK + "§r§7" + enchantment.getName()
                    + (enchantment.getLevel() > 1 ? " " + (enchantment.getLevel() <= 10
                    ? Enchantment.getLevelString(enchantment.getLevel()) : enchantment.getLevel()) : "")));
            // the description is shown on books only, tools show just the name
            String description = book ? enchantment.getDescription() : null;
            if (description != null && !description.isBlank()) {
                lore.add(new StringTag("", MARK + "§r§8" + description));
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
}
