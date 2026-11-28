package cn.nukkit.level.structure;

/** Biome ids of the generator mapped to Java Edition biome names (used by the structure biome tags). */
final class StructureBiomes {

    private StructureBiomes() {
    }

    static String javaName(int id) {
        return switch (id) {
            case 0 -> "ocean";
            case 1 -> "plains";
            case 2 -> "desert";
            case 3 -> "windswept_hills";
            case 4 -> "forest";
            case 5 -> "taiga";
            case 6 -> "swamp";
            case 7 -> "river";
            case 8 -> "nether_wastes";
            case 9 -> "the_end";
            case 10 -> "frozen_ocean";
            case 11 -> "frozen_river";
            case 12 -> "snowy_plains";
            case 13 -> "snowy_slopes";
            case 14 -> "mushroom_fields";
            case 15 -> "mushroom_fields";
            case 16 -> "beach";
            case 17 -> "desert";
            case 18 -> "forest";
            case 19 -> "taiga";
            case 20 -> "windswept_hills";
            case 21 -> "jungle";
            case 22 -> "jungle";
            case 23 -> "sparse_jungle";
            case 24 -> "deep_ocean";
            case 25 -> "stony_shore";
            case 26 -> "snowy_beach";
            case 27 -> "birch_forest";
            case 28 -> "birch_forest";
            case 29 -> "dark_forest";
            case 30 -> "snowy_taiga";
            case 31 -> "snowy_taiga";
            case 32 -> "old_growth_pine_taiga";
            case 33 -> "old_growth_pine_taiga";
            case 34 -> "windswept_forest";
            case 35 -> "savanna";
            case 36 -> "savanna_plateau";
            case 37 -> "badlands";
            case 38 -> "wooded_badlands";
            case 39 -> "badlands";
            case 40 -> "warm_ocean";
            case 41 -> "warm_ocean";
            case 42 -> "lukewarm_ocean";
            case 43 -> "deep_lukewarm_ocean";
            case 44 -> "cold_ocean";
            case 45 -> "deep_cold_ocean";
            case 46 -> "frozen_ocean";
            case 47 -> "deep_frozen_ocean";
            case 48 -> "bamboo_jungle";
            case 49 -> "bamboo_jungle";
            case 129 -> "sunflower_plains";
            case 130 -> "desert";
            case 131 -> "windswept_gravelly_hills";
            case 132 -> "flower_forest";
            case 133 -> "taiga";
            case 134 -> "swamp";
            case 140 -> "ice_spikes";
            case 149 -> "jungle";
            case 151 -> "sparse_jungle";
            case 155 -> "old_growth_birch_forest";
            case 156 -> "old_growth_birch_forest";
            case 157 -> "dark_forest";
            case 158 -> "snowy_taiga";
            case 160 -> "old_growth_spruce_taiga";
            case 161 -> "old_growth_spruce_taiga";
            case 162 -> "windswept_gravelly_hills";
            case 163 -> "windswept_savanna";
            case 164 -> "windswept_savanna";
            case 165 -> "eroded_badlands";
            case 166 -> "wooded_badlands";
            case 167 -> "badlands";
            case 178 -> "soul_sand_valley";
            case 179 -> "crimson_forest";
            case 180 -> "warped_forest";
            case 181 -> "basalt_deltas";
            case 182 -> "jagged_peaks";
            case 183 -> "frozen_peaks";
            case 184 -> "snowy_slopes";
            case 185 -> "grove";
            case 186 -> "meadow";
            default -> "unknown";
        };
    }
}
