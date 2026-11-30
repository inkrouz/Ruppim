package cn.nukkit.item;

import cn.nukkit.nbt.tag.StringTag;

import java.util.ArrayList;
import java.util.List;

/**
 * Ruppim: every pair of potion kinds has its own icon for the mixed potion (15 kinds, 105 pairs).
 * A mixed potion with more (or other) kinds keeps the common mixed icon.
 */
public final class MixIcons {

    /** The kinds in the order of the icon table (the ids as MixedPotion stores them). */
    public static final String[] KINDS = {
            "swiftness", "slowness", "strength", "healing", "harming", "leaping", "regeneration",
            "fire_resistance", "water_breathing", "invisibility", "nightvision", "weakness", "poison",
            "turtle_master", "slow_falling"
    };

    private MixIcons() {
    }

    public static String identifier(int a, int b) {
        return PotionVariants.PREFIX + "mix_" + a + "_" + b;
    }

    public static String iconKey(int a, int b) {
        return "ruppim_mix_" + a + "_" + b;
    }

    /** @return the icon key for a mix variant identifier "ruppim:potion_mix_a_b" */
    public static String iconKeyOf(String identifier) {
        return "ruppim_" + identifier.substring(PotionVariants.PREFIX.length());
    }

    public static boolean isMixIdentifier(String identifier) {
        return identifier.startsWith(PotionVariants.PREFIX + "mix_");
    }

    /** @return {a, b} with a &lt; b if the mixed potion has exactly two known kinds, otherwise null */
    public static int[] pairOf(Item item) {
        if (!MixedPotion.isMixed(item) || !item.getNamedTag().contains(MixedPotion.KINDS)) {
            return null;
        }
        List<Integer> found = new ArrayList<>();
        for (StringTag tag : item.getNamedTag().getList(MixedPotion.KINDS, StringTag.class).getAll()) {
            int index = indexOf(tag.data);
            if (index < 0) {
                return null;
            }
            if (!found.contains(index)) {
                found.add(index);
            }
        }
        if (found.size() != 2) {
            return null;
        }
        int a = Math.min(found.get(0), found.get(1));
        int b = Math.max(found.get(0), found.get(1));
        return new int[]{a, b};
    }

    private static int indexOf(String kind) {
        for (int i = 0; i < KINDS.length; i++) {
            if (KINDS[i].equals(kind)) {
                return i;
            }
        }
        return -1;
    }
}
