package su.ruppim.enchants.listener;

import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerItemBreakEvent;
import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.Enchantment;
import cn.nukkit.item.enchantment.custom.CustomEnchantmentDisplayLore;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.nbt.tag.ListTag;
import su.ruppim.enchants.enchant.Ids;

import java.util.Arrays;

/** "Шанс": the broken item comes back fully repaired, the enchantment itself is used up. */
public class ChanceListener implements Listener {

    @EventHandler
    public void onItemBreak(PlayerItemBreakEvent event) {
        Item broken = event.getItem();
        if (!broken.hasCompoundTag() || !broken.hasCustomEnchantment(Ids.CHANCE)) {
            return;
        }
        Item restored = broken.clone();
        restored.setDamage(0);
        CompoundTag tag = restored.getNamedTag();
        ListTag<CompoundTag> kept = new ListTag<>("custom_ench");
        for (CompoundTag entry : tag.getList("custom_ench", CompoundTag.class).getAll()) {
            if (!entry.getString("id").equals(Ids.CHANCE)) {
                kept.add(entry);
            }
        }
        if (kept.size() > 0) {
            tag.putList("custom_ench", kept);
        } else {
            tag.remove("custom_ench");
        }
        restored.setNamedTag(tag);
        new CustomEnchantmentDisplayLore().apply(restored, Arrays.stream(restored.getEnchantments())
                .filter(e -> e.getId() == Enchantment.CUSTOM_ENCHANTMENT_ID).toList());
        event.setReplacement(restored);
        event.getPlayer().sendMessage("§aШанс спас ваш предмет! Чар «Шанс» израсходован.");
    }
}
