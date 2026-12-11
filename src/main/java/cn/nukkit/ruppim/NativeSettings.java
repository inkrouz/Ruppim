package cn.nukkit.ruppim;

import cn.nukkit.utils.Config;
import cn.nukkit.utils.ConfigSection;
import lombok.extern.log4j.Log4j2;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Settings of the C++ core and of everything that works together with it: c++.yml in the server folder.
 * The file is created on the first start and read once (restart after changes).
 * Read lazily, so it is available whenever the first class asks for it.
 */
@Log4j2
public final class NativeSettings {

    private static final String DEFAULT_CONFIG = """
            # Настройки нативного ядра на C++ и связанных с ним оптимизаций.
            # Тяжёлые вычисления вынесены с основного потока (TPS) в C++, а лишнее не отправляется клиентам (FPS).
            # Если библиотеки для вашей системы нет, или здесь что-то выключено, то та же логика работает на Java.
            # После изменений перезапустите сервер.

            # Главный выключатель C++. false - всё считается на Java, как раньше.
            enabled: true
            # Свой путь к библиотеке (.so / .dll / .dylib). Пусто - использовать встроенную в ядро.
            library-path: ""
            # Писать в консоль при запуске, что работает на C++, а что на Java
            log-status: true

            # Какие части считаются на C++ (если enabled: true)
            modules:
              # поиск пути мобов (A*)
              pathfinding: true
              # форма пещеры древнего города при генерации мира
              cavern: true
              # расчёт слияния выпавших предметов
              item-merge: true

            # ИИ мобов
            mob-ai:
              # false - мобы ведут себя как в базовом ядре (без ИИ Ruppim)
              enabled: true
              # мобы думают, только когда игрок ближе этого радиуса (в блоках)
              active-range: 48
              # как часто моб ищет цель (в тиках, 20 тиков = 1 секунда). Больше - легче для TPS
              search-interval-ticks: 10
              # потоки для расчёта путей (1 хватает до нескольких сотен мобов)
              path-threads: 1
              # сколько новых расчётов пути можно начать за один тик на весь сервер
              path-snapshots-per-tick: 2
              # как часто один моб может пересчитывать путь (в тиках)
              path-interval-ticks: 20
              # предел узлов A* на один путь. Больше - умнее обход препятствий, но тяжелее
              path-max-nodes: 4000
              # true - карта блоков для пути читается прямо из чанков в потоке расчёта (главный поток не нагружается).
              # false - читается в главном потоке (быстрым способом). Включать, только если в логе ошибки снимка
              async-snapshot: true

            # Выпавшие предметы
            items:
              # Слияние стопок пачкой: раз в интервал все лежащие предметы мира разбираются за один проход на C++
              # (вместо поиска соседей у каждого предмета отдельно). Радиус слияния - item-merge-radius
              # из Optimization/config.yml
              batch-merge:
                enabled: true
                interval-ticks: 40
                # защита от лагов: больше предметов за раз в одном мире не разбирается
                max-items-per-world: 3000

            # Дальность прорисовки для FPS клиентов: дальние сущности не отправляются игроку вообще
            view-distance:
              # мобы (в блоках). 0 - выключено, показывать всех, как раньше. Минимум 16.
              mobs: 64
            """;

    private static volatile NativeSettings instance;

    public final boolean enabled;
    public final String libraryPath;
    public final boolean logStatus;
    public final boolean pathfinding;
    public final boolean cavern;
    public final boolean itemMerge;

    public final boolean mobAi;
    public final double mobActiveRange;
    public final int mobSearchInterval;
    public final int pathThreads;
    public final int pathSnapshotsPerTick;
    public final int pathInterval;
    public final int pathMaxNodes;
    public final boolean pathAsyncSnapshot;

    public final boolean batchMerge;
    public final int batchMergeInterval;
    public final int batchMergeMaxItems;

    public final int mobViewDistance;

    private NativeSettings(ConfigSection c) {
        this.enabled = c.getBoolean("enabled", true);
        this.libraryPath = c.getString("library-path", "").trim();
        this.logStatus = c.getBoolean("log-status", true);
        this.pathfinding = c.getBoolean("modules.pathfinding", true);
        this.cavern = c.getBoolean("modules.cavern", true);
        this.itemMerge = c.getBoolean("modules.item-merge", true);

        this.mobAi = c.getBoolean("mob-ai.enabled", true);
        this.mobActiveRange = clamp(c.getDouble("mob-ai.active-range", 48), 8, 128);
        this.mobSearchInterval = (int) clamp(c.getInt("mob-ai.search-interval-ticks", 10), 1, 100);
        this.pathThreads = (int) clamp(c.getInt("mob-ai.path-threads", 1), 1, 8);
        this.pathSnapshotsPerTick = (int) clamp(c.getInt("mob-ai.path-snapshots-per-tick", 2), 1, 32);
        this.pathInterval = (int) clamp(c.getInt("mob-ai.path-interval-ticks", 20), 5, 200);
        this.pathMaxNodes = (int) clamp(c.getInt("mob-ai.path-max-nodes", 4000), 100, 100000);
        this.pathAsyncSnapshot = c.getBoolean("mob-ai.async-snapshot", true);

        this.batchMerge = c.getBoolean("items.batch-merge.enabled", true);
        this.batchMergeInterval = (int) clamp(c.getInt("items.batch-merge.interval-ticks", 40), 10, 1200);
        this.batchMergeMaxItems = (int) clamp(c.getInt("items.batch-merge.max-items-per-world", 3000), 50, 100000);

        int mobs = c.getInt("view-distance.mobs", 64);
        this.mobViewDistance = mobs <= 0 ? 0 : Math.max(16, mobs);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /** @return the settings; when c++.yml cannot be read, the defaults are used */
    public static NativeSettings get() {
        NativeSettings settings = instance;
        if (settings == null) {
            synchronized (NativeSettings.class) {
                settings = instance;
                if (settings == null) {
                    instance = settings = load();
                }
            }
        }
        return settings;
    }

    private static NativeSettings load() {
        // the server folder (the same as Nukkit.DATA_PATH, which is not touched here to keep the class init light)
        File file = new File(System.getProperty("user.dir"), "c++.yml");
        try {
            if (!file.exists()) {
                Files.writeString(file.toPath(), DEFAULT_CONFIG, StandardCharsets.UTF_8);
            }
            return new NativeSettings(new Config(file, Config.YAML).getRootSection());
        } catch (IOException | RuntimeException e) {
            log.error("Could not read {}, the defaults are used", file, e);
            return new NativeSettings(new Config(Config.YAML).getRootSection());
        }
    }
}
