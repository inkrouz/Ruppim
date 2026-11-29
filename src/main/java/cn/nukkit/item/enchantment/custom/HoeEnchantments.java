package cn.nukkit.item.enchantment.custom;

import cn.nukkit.block.*;

/** Crop checks for the "Защитник" and "Фермер" hoe enchantments. */
public final class HoeEnchantments {

    private HoeEnchantments() {
    }

    /** A crop that has not finished growing (stems are protected until fully grown). */
    public static boolean isUnripe(Block block) {
        if (block instanceof BlockTorchflowerCrop) {
            return true;
        }
        if (block instanceof BlockCrops) {
            return block.getDamage() < 7;
        }
        if (block instanceof BlockNetherWart) {
            return block.getDamage() < 3;
        }
        return block instanceof BlockCocoa && block.getDamage() / 4 < 2;
    }

    /** @return the freshly planted state for a ripe crop, or null if there is nothing to replant */
    public static Block replanted(Block block) {
        if (isUnripe(block) || block instanceof BlockStemMelon || block instanceof BlockStemPumpkin) {
            return null;
        }
        if (block instanceof BlockCrops || block instanceof BlockNetherWart) {
            return Block.get(block.getId(), 0);
        }
        if (block instanceof BlockCocoa) {
            // keep the side of the log the pod hangs on
            return Block.get(block.getId(), block.getDamage() % 4);
        }
        return null;
    }
}
