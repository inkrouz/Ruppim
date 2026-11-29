package su.ruppim.potions;

import cn.nukkit.Player;
import cn.nukkit.form.element.ElementButton;
import cn.nukkit.form.response.FormResponseSimple;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.inventory.CustomAnvilRecipe;
import cn.nukkit.item.Item;
import cn.nukkit.item.ItemPotion;
import cn.nukkit.item.MixedPotion;
import cn.nukkit.item.PotionVariants;
import cn.nukkit.level.Sound;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * A menu that works like an anvil: two input slots, a preview of the result and the combine button.
 * Nothing is ever moved out of the inventory while the menu is open, so closing it cannot lose or copy items.
 */
final class PotionAnvil {

    /** an inventory slot chosen for an input, with the stack as it looked then */
    private record Input(int slot, Item item) {
    }

    private final int cost;

    PotionAnvil(int cost) {
        this.cost = cost;
    }

    void open(Player player) {
        this.show(player, null, null);
    }

    private static Item copy(Item item, int count) {
        Item result = item.clone();
        result.setCount(count);
        return result;
    }

    private static boolean unchanged(Player player, Input input) {
        return input == null || player.getInventory().getItem(input.slot()).equalsExact(input.item());
    }

    private static String describe(Item item) {
        if (MixedPotion.isMixed(item)) {
            return "Смешанное зелье: " + String.join(", ", item.getLore()).replaceAll("§.", "");
        }
        String[] lines = PotionVariants.displayName("minecraft:potion", item.getDamage())
                .replaceAll("§.", "").split("\n");
        return lines.length > 1 ? lines[0] + " — " + lines[1].trim() : lines[0];
    }

    private static CustomAnvilRecipe.Result mix(Input first, Input second, int amount) {
        return MixedPotion.compute(copy(first.item(), amount), copy(second.item(), amount));
    }

    /** how many pairs can be combined at once */
    private static int pairs(Input first, Input second) {
        return first.slot() == second.slot()
                ? first.item().getCount() / 2
                : Math.min(first.item().getCount(), second.item().getCount());
    }

    private void form(Player player, FormWindowSimple form, IntConsumer onClick) {
        form.addHandler((who, formId) -> {
            if (who == player && player.isOnline() && player.isAlive() && !form.wasClosed()
                    && form.getResponse() instanceof FormResponseSimple response) {
                onClick.accept(response.getClickedButtonId());
            }
        });
        player.showFormWindow(form);
    }

    private void show(Player player, Input first, Input second) {
        CustomAnvilRecipe.Result preview = first != null && second != null && pairs(first, second) > 0
                ? mix(first, second, 1) : null;

        String result;
        if (first == null || second == null) {
            result = "§7Положите два питьевых зелья";
        } else if (preview == null) {
            result = "§cЭти зелья нельзя совместить";
        } else {
            result = "§a" + describe(preview.item()) + (this.cost > 0 ? "\n§7Стоимость: " + this.cost + " ур." : "");
        }

        FormWindowSimple form = new FormWindowSimple("§lНаковальня зелий",
                "§f[1] " + (first == null ? "§8пусто" : "§e" + describe(first.item()) + " x" + first.item().getCount())
                        + "\n§f          +\n§f[2] "
                        + (second == null ? "§8пусто" : "§e" + describe(second.item()) + " x" + second.item().getCount())
                        + "\n§f          =\n" + result);
        form.addButton(new ElementButton("Слот 1: выбрать зелье"));
        form.addButton(new ElementButton("Слот 2: выбрать зелье"));
        int all = preview == null ? 0 : pairs(first, second);
        if (preview != null) {
            form.addButton(new ElementButton("§2§lСовместить 1"));
            if (all > 1) {
                form.addButton(new ElementButton("§2§lСовместить всё (" + all + ")"));
            }
        }
        this.form(player, form, button -> {
            if (button == 0) {
                this.choose(player, first, second, true);
            } else if (button == 1) {
                this.choose(player, first, second, false);
            } else if (preview != null && (button == 2 || (button == 3 && all > 1))) {
                this.combine(player, first, second, button == 2 ? 1 : all);
            }
        });
    }

    private void choose(Player player, Input first, Input second, boolean forFirst) {
        FormWindowSimple form = new FormWindowSimple(forFirst ? "Слот 1" : "Слот 2", "Выберите зелье из инвентаря");
        List<Input> options = new ArrayList<>();
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            Item item = player.getInventory().getItem(slot);
            // only drinkable potions with effects can be mixed
            if (item instanceof ItemPotion && MixedPotion.compute(copy(item, 1), copy(item, 1)) != null) {
                options.add(new Input(slot, item.clone()));
                form.addButton(new ElementButton(describe(item) + " x" + item.getCount()));
            }
        }
        if (options.isEmpty()) {
            player.sendMessage("§eВ инвентаре нет питьевых зелий с эффектами");
            return;
        }
        form.addButton(new ElementButton("§8Назад"));
        this.form(player, form, button -> {
            Input picked = button >= 0 && button < options.size() ? options.get(button) : null;
            Input newFirst = forFirst && picked != null ? picked : first;
            Input newSecond = !forFirst && picked != null ? picked : second;
            // a stack that changed meanwhile has to be chosen again
            this.show(player, unchanged(player, newFirst) ? newFirst : null,
                    unchanged(player, newSecond) ? newSecond : null);
        });
    }

    private void combine(Player player, Input first, Input second, int amount) {
        if (!unchanged(player, first) || !unchanged(player, second) || amount < 1 || amount > pairs(first, second)) {
            player.sendMessage("§cИнвентарь изменился, выберите зелья заново");
            return;
        }
        CustomAnvilRecipe.Result result = mix(first, second, amount);
        if (result == null) {
            return;
        }
        if (this.cost > 0 && !player.isCreative()) {
            if (player.getExperienceLevel() < this.cost) {
                player.sendMessage("§cНужно уровней опыта: " + this.cost);
                return;
            }
            player.setExperience(player.getExperience(), player.getExperienceLevel() - this.cost);
        }

        if (first.slot() == second.slot()) {
            player.getInventory().setItem(first.slot(), copy(first.item(), first.item().getCount() - 2 * amount));
        } else {
            player.getInventory().setItem(first.slot(), copy(first.item(), first.item().getCount() - amount));
            player.getInventory().setItem(second.slot(), copy(second.item(), second.item().getCount() - amount));
        }
        // every pair gives one mixed potion and one empty bottle
        for (Item rest : player.getInventory().addItem(result.item(), copy(Item.get(Item.GLASS_BOTTLE), amount))) {
            player.getLevel().dropItem(player, rest);
        }
        player.getLevel().addSound(player, Sound.RANDOM_ANVIL_USE, 1, 1, player);
        player.sendMessage("§aЗелья совмещены: " + amount);
    }
}
