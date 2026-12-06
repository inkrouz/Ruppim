package cn.nukkit.settings;

import cn.nukkit.Difficulty;
import cn.nukkit.level.antixray.AntiXrayMode;
import cn.nukkit.level.antixray.ObfuscatedBlock;
import eu.okaeri.configs.OkaeriConfig;
import eu.okaeri.configs.annotation.Comment;
import eu.okaeri.configs.annotation.CustomKey;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@Accessors(fluent = true)
public class WorldSettings extends OkaeriConfig {

    @CustomKey("default-world-name")
    private String defaultWorldName = "world";

    @CustomKey("default-world-seed")
    private String defaultWorldSeed = "";

    @CustomKey("default-world-type")
    private String defaultWorldType = "default";

    @CustomKey("generator-settings")
    @Comment("Settings for selected world generator")
    private String generatorSettings = "";

    @CustomKey("load-all-worlds")
    private boolean loadAllWorlds;

    @CustomKey("view-distance")
    private int viewDistance = 8;

    @CustomKey("spawn-protection")
    private int spawnProtection = 10;

    private Difficulty difficulty = Difficulty.NORMAL;

    @CustomKey("allow-pvp")
    private boolean allowPvp = true;

    @CustomKey("enable-hardcore")
    private boolean enableHardcore = false;

    @CustomKey("enable-nether")
    private boolean enableNether = true;

    @CustomKey("enable-end")
    private boolean enableEnd = true;

    @CustomKey("drop-spawners")
    private boolean dropSpawners = false;

    @CustomKey("explosion-break-blocks")
    private boolean explosionBreakBlocks;

    @CustomKey("multi-nether-worlds")
    @Comment("Ability to have separate nether world for every other overworld")
    private List<String> multiNetherWorlds = new ArrayList<>();

    @CustomKey("portal-ticks")
    @Comment("Time in ticks before player will be teleported to another dimension in portal")
    private int portalTicks = 80;

    @CustomKey("do-not-tick-worlds")
    private List<String> doNotTickWorlds = new ArrayList<>();

    @CustomKey("do-world-gc")
    private boolean doWorldGc = true;

    @CustomKey("world-auto-compaction")
    private boolean worldAutoCompaction = true;

    @CustomKey("world-auto-compaction-ticks")
    private int worldAutoCompactionTicks = 36000;

    @CustomKey("light-updates")
    private boolean lightUpdates = true;

    @CustomKey("clear-chunk-tick-list")
    private boolean clearChunkTickList = true;

    @CustomKey("leveldb-cache-mb")
    private int leveldbCacheMb = 80;

    @Setter(value = AccessLevel.NONE)
    @CustomKey("chunk")
    @Comment("World chunks settings")
    private ChunkSettings chunk = new ChunkSettings();

    @Setter(value = AccessLevel.NONE)
    @CustomKey("auto-save")
    @Comment("World auto save settings")
    private AutoSaveSettings autoSave = new AutoSaveSettings();

    @CustomKey("anti-xray")
    @Comment("AntiXray settings")
    @Comment("Example:")
    @Comment("anti-xray:")
    @Comment("  world:")
    @Comment("      mode: LOW")
    @Comment("      pre-deobfuscate: false")
    @Setter(value = AccessLevel.NONE)
    private Map<String, AntiXraySettings> antiXray = new HashMap<>();

    @Setter(value = AccessLevel.NONE)
    @CustomKey("world-border")
    @Comment("Ограничение мира: квадрат с центром в 0 0. За границу выйти нельзя")
    private WorldBorderSettings worldBorder = new WorldBorderSettings();

    @Setter(value = AccessLevel.NONE)
    @Comment("Ванильные структуры (деревни, крепости и т.д.)")
    private StructureSettings structures = new StructureSettings();

    @Setter(value = AccessLevel.NONE)
    @CustomKey("natural-regeneration")
    @Comment("Естественная регенерация здоровья от сытости")
    private RegenerationSettings naturalRegeneration = new RegenerationSettings();

    @Getter
    @Setter
    public static class RegenerationSettings extends OkaeriConfig {

        @Comment({"Скорость регенерации. 1.0 = как в Java (1 HP за 4 сек при еде 18+, быстрее при насыщении),",
                "2.0 = вдвое быстрее. Расход еды на 1 HP не меняется, ускоряется только время"})
        private double speed = 2.0;
    }

    @Getter
    @Setter
    public static class WorldBorderSettings extends OkaeriConfig {

        @Comment("true - включить границу мира")
        private boolean enable = false;

        @CustomKey("size-x")
        @Comment("Полная ширина мира по X (3000 = от -1500 до 1500)")
        private int sizeX = 3000;

        @CustomKey("size-z")
        @Comment("Полная ширина мира по Z (3000 = от -1500 до 1500)")
        private int sizeZ = 3000;

        @Comment({"Граница всегда действует в основном мире, nether, the_end и в новых мирах, сгенерированных сервером.",
                "Сюда можно добавить ещё миры (имена папок). Остальные миры (лобби, арены, копии дуэлей) без границы"})
        private List<String> worlds = new ArrayList<>();

        @CustomKey("op-bypass")
        @Comment("Разрешить операторам выходить за границу")
        private boolean opBypass = false;

        private String message = "§cВы достигли границы мира!";
    }

    @Getter
    @Setter
    public static class StructureSettings extends OkaeriConfig {

        private boolean enable = true;

        @CustomKey("spawn-radius")
        @Comment("В этом радиусе (в блоках) от спавна мира структуры не строятся. 0 = без ограничения")
        private int spawnRadius = 200;

        @CustomKey("protect-player-builds")
        @Comment("Не ставить структуры в чанках, где есть сундуки/печи или постройки игроков")
        private boolean protectPlayerBuilds = true;
    }

    @Getter
    @Setter
    public static class ChunkSettings extends OkaeriConfig {

        @CustomKey("cache-chunks")
        private boolean cacheChunks = false;

        @CustomKey("async-chunks")
        private boolean asyncChunks = true;

        @CustomKey("compression-level")
        private int compressionLevel;

        @CustomKey("spawn-chunks-threshold")
        private int spawnChunksThreshold = 56;

        @CustomKey("sending-per-tick")
        private int sendingPerTick = 4;

        @CustomKey("ticking-per-tick")
        private int tickingPerTick = 40;

        @CustomKey("ticking-radius")
        private int tickingRadius = 3;

        @CustomKey("generation-queue-size")
        private int generationQueueSize = 8;

        @CustomKey("generation-population-queue-size")
        private int generationPopulationQueueSize = 8;
    }

    @Getter
    @Setter
    public static class AutoSaveSettings extends OkaeriConfig {

        @CustomKey("enable")
        private boolean enable = true;

        @CustomKey("per-ticks")
        @Comment("Save worlds per ticks")
        private int perTicks = 6000;

        @CustomKey("disabled-worlds")
        private List<String> disabledWorlds = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class AntiXraySettings extends OkaeriConfig {

        private AntiXrayMode mode = AntiXrayMode.LOW;

        @CustomKey("pre-deobfuscate")
        private boolean preDeobfuscate;

        @CustomKey("obfuscated-blocks")
        private List<ObfuscatedBlock> obfuscatedBlocks = new ArrayList<>();
    }
}
