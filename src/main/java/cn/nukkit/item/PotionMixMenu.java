package cn.nukkit.item;

import cn.nukkit.Player;
import cn.nukkit.form.element.ElementButton;
import cn.nukkit.form.response.FormResponseSimple;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.inventory.CustomAnvilRecipe;
import cn.nukkit.level.Sound;
import cn.nukkit.math.Vector3;

import java.util.ArrayList;
import java.util.List;

/**
 * Ruppim: the vanilla client does not let two potions be combined in the anvil window, so tapping an anvil
 * with a drinkable potion in the hand opens this menu.
 */
public final class PotionMixMenu {

    private PotionMixMenu() {
    }

    private static Item one(Item item) {
        Item copy = item.clone();
        copy.setCount(1);
        return copy;
    }

    /** @return false if there is nothing to mix, the anvil then opens as usual */
    public static boolean open(Player player, Vector3 anvil) {
        int handSlot = player.getInventory().getHeldItemIndex();
        Item first = player.getInventory().getItem(handSlot);
        if (!(first instanceof ItemPotion)) {
            return false;
        }

        List<Integer> slots = new ArrayList<>();
        List<Item> seconds = new ArrayList<>();
        FormWindowSimple form = new FormWindowSimple("Смешивание зелий",
                "§7В руке: §f" + describe(first) + "\n§7Выберите второе зелье. Стоимость: "
                        + MixedPotion.COST + " ур.");
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            Item second = player.getInventory().getItem(slot);
            if (!(second instanceof ItemPotion) || (slot == handSlot && second.getCount() < 2)
                    || MixedPotion.compute(one(first), one(second)) == null) {
                continue;
            }
            slots.add(slot);
            seconds.add(second.clone());
            form.addButton(new ElementButton(describe(second)));
        }
        if (slots.isEmpty()) {
            player.sendMessage("§eНет второго подходящего зелья (смешиваются только питьевые зелья с эффектами)");
            return false;
        }

        Item firstSnapshot = first.clone();
        form.addHandler((who, formId) -> {
            if (who != player || form.wasClosed() || !(form.getResponse() instanceof FormResponseSimple response)) {
                return;
            }
            int index = response.getClickedButtonId();
            if (index >= 0 && index < slots.size()) {
                mix(player, anvil, handSlot, firstSnapshot, slots.get(index), seconds.get(index));
            }
        });
        player.showFormWindow(form);
        return true;
    }

    private static String describe(Item item) {
        if (MixedPotion.isMixed(item)) {
            return "Смешанное зелье (" + String.join(", ", item.getLore()).replaceAll("§.", "") + ")";
        }
        String[] lines = PotionVariants.displayName("minecraft:potion", item.getDamage()).replaceAll("§.", "").split("\n");
        return lines.length > 1 ? lines[0] + " — " + lines[1].trim() : lines[0];
    }

    /** Everything is checked again: the inventory may have changed while the menu was open. */
    private static void mix(Player player, Vector3 anvil, int firstSlot, Item firstSnapshot,
                            int secondSlot, Item secondSnapshot) {
        if (!player.isOnline() || !player.isAlive() || player.distanceSquared(anvil) > 64) {
            return;
        }
        Item first = player.getInventory().getItem(firstSlot);
        Item second = player.getInventory().getItem(secondSlot);
        if (!first.equalsExact(firstSnapshot) || !second.equalsExact(secondSnapshot)
                || (firstSlot == secondSlot && first.getCount() < 2)) {
            player.sendMessage("§cИнвентарь изменился, попробуйте ещё раз");
            return;
        }
        CustomAnvilRecipe.Result result = MixedPotion.compute(one(first), one(second));
        if (result == null) {
            return;
        }
        if (!player.isCreative()) {
            if (player.getExperienceLevel() < MixedPotion.COST) {
                player.sendMessage("§cНужно уровней опыта: " + MixedPotion.COST);
                return;
            }
            player.setExperience(player.getExperience(), player.getExperienceLevel() - MixedPotion.COST);
        }

        if (firstSlot == secondSlot) {
            first.setCount(first.getCount() - 2);
            player.getInventory().setItem(firstSlot, first);
        } else {
            first.setCount(first.getCount() - 1);
            player.getInventory().setItem(firstSlot, first);
            second.setCount(second.getCount() - 1);
            player.getInventory().setItem(secondSlot, second);
        }
        // two potions give one mixed potion and one empty bottle
        for (Item rest : player.getInventory().addItem(result.item(), Item.get(Item.GLASS_BOTTLE))) {
            player.getLevel().dropItem(player, rest);
        }
        player.getLevel().addSound(player, Sound.RANDOM_ANVIL_USE, 1, 1, player);
    }
}
