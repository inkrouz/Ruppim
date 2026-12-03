package cn.nukkit.item;

import cn.nukkit.entity.effect.Effect;
import cn.nukkit.entity.effect.PotionType;
import cn.nukkit.inventory.CustomAnvilRecipe;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.nbt.tag.ListTag;
import cn.nukkit.nbt.tag.StringTag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ruppim: mixing of two drinkable potions in the anvil. The result is the "Смешанное зелье" that keeps
 * all effects of both potions. The Turtle Master potion cannot be mixed with Healing or Regeneration.
 */
public final class MixedPotion {

    public static final String EFFECTS = "ruppim_mix";
    public static final String KINDS = "ruppim_mix_kinds";
    public static final int MAX_EFFECTS = 5;
    public static final int COST = 5;

    private MixedPotion() {
    }

    public static boolean isMixed(Item item) {
        return item instanceof ItemPotion && item.getDamage() == PotionVariants.MIXED_AUX
                && item.hasCompoundTag() && item.getNamedTag().contains(EFFECTS);
    }

    /** @return the effects of a mixed potion (empty for other items) */
    public static List<Effect> effectsOf(Item item) {
        List<Effect> result = new ArrayList<>();
        if (!isMixed(item)) {
            return result;
        }
        for (CompoundTag tag : item.getNamedTag().getList(EFFECTS, CompoundTag.class).getAll()) {
            Effect effect = Effect.get(tag.getInt("id"));
            if (effect != null) {
                effect.setAmplifier(tag.getInt("amp"));
                effect.setDuration(tag.getInt("dur"));
                result.add(effect);
            }
        }
        return result;
    }

    private static List<Effect> sourceEffects(Item item) {
        if (isMixed(item)) {
            return effectsOf(item);
        }
        PotionType type = PotionType.get(item.getDamage());
        return type == null ? List.of() : type.getEffects(false);
    }

    private static Set<String> kindsOf(Item item) {
        Set<String> kinds = new LinkedHashSet<>();
        if (isMixed(item)) {
            for (StringTag tag : item.getNamedTag().getList(KINDS, StringTag.class).getAll()) {
                kinds.add(tag.data);
            }
            return kinds;
        }
        PotionType type = PotionType.get(item.getDamage());
        if (type != null) {
            kinds.add(type.stringId().replace("minecraft:", "").replace("long_", "").replace("strong_", ""));
        }
        return kinds;
    }

    private static boolean mixable(Item item) {
        return item instanceof ItemPotion && item.getCount() > 0 && !sourceEffects(item).isEmpty();
    }

    /** @return anvil result of mixing two potions, or null if they cannot be mixed */
    public static CustomAnvilRecipe.Result compute(Item first, Item second) {
        if (first == null || second == null || !mixable(first) || !mixable(second)
                || first.getCount() != second.getCount()) {
            return null;
        }
        Set<String> kinds = kindsOf(first);
        kinds.addAll(kindsOf(second));
        if (kinds.contains("turtle_master") && (kinds.contains("healing") || kinds.contains("regeneration"))) {
            return null;
        }

        Map<Integer, Effect> merged = new LinkedHashMap<>();
        for (Item source : new Item[]{first, second}) {
            for (Effect effect : sourceEffects(source)) {
                Effect present = merged.get(effect.getId());
                if (present == null) {
                    merged.put(effect.getId(), effect.clone());
                } else {
                    present.setAmplifier(Math.max(present.getAmplifier(), effect.getAmplifier()));
                    present.setDuration(Math.max(present.getDuration(), effect.getDuration()));
                }
            }
        }
        if (merged.size() > MAX_EFFECTS) {
            return null;
        }

        ItemPotion result = new ItemPotion(PotionVariants.MIXED_AUX, first.getCount());
        CompoundTag tag = new CompoundTag();
        ListTag<CompoundTag> list = new ListTag<>(EFFECTS);
        List<String> lore = new ArrayList<>();
        for (Effect effect : merged.values()) {
            list.add(new CompoundTag()
                    .putInt("id", effect.getId())
                    .putInt("amp", effect.getAmplifier())
                    .putInt("dur", effect.getDuration()));
            String name = PotionVariants.effectName(effect.getId());
            if (name == null) {
                name = effect.getName();
            }
            boolean instant = effect.getId() == 6 || effect.getId() == 7;
            lore.add("§r§9" + name + PotionVariants.roman(effect.getAmplifier() + 1)
                    + (instant ? "" : " (" + PotionVariants.time(effect.getDuration()) + ")"));
        }
        tag.putList(list);
        ListTag<StringTag> kindList = new ListTag<>(KINDS);
        for (String kind : kinds) {
            kindList.add(new StringTag("", kind));
        }
        tag.putList(kindList);
        result.setNamedTag(tag);
        result.setCustomName("§r§dСмешанное зелье");
        result.setLore(lore.toArray(new String[0]));
        return new CustomAnvilRecipe.Result(result, COST, second.getCount());
    }
}
