package cn.nukkit.ruppim;

import cn.nukkit.Server;
import cn.nukkit.utils.Config;
import cn.nukkit.utils.ConfigSection;
import lombok.extern.log4j.Log4j2;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Server optimisations of Ruppim. Configured in Optimization/config.yml (restart after changes). */
@Log4j2
public final class Optimization {

    private static final String DEFAULT_CONFIG = """
            # Оптимизация ядра. После изменений перезапустите сервер.

            # --- Малая физика ---
            # false - листва не опадает (деревья не лысеют после рубки брёвен), true - как в ванильной игре
            leaf-decay: false

            # --- Предметы на земле ---
            # Радиус (в блоках), в котором одинаковые предметы сливаются в одну стопку (предмет, который упал
            # рядом с другим, вливается в него, пока в стопке есть место). 0 - выключить слияние.
            item-merge-radius: 1.5
            # Новый выпавший предмет (из блока, моба, воронки) сразу вливается в лежащую рядом стопку,
            # если в ней есть место, и не создаёт лишнюю сущность
            item-merge-on-drop: true
            # Игрок видит предметы только в этом радиусе (в блоках). Дальние предметы не отправляются клиенту
            # и не грузят ему FPS. 0 - показывать все, как раньше. Минимум 16.
            item-view-distance: 32
            """;

    /** leaves decay when no log is near (vanilla behaviour) */
    private static boolean leafDecay = false;
    private static double itemMergeRadius = 1.5;
    private static boolean itemMergeOnDrop = true;
    private static int itemViewDistance = 32;

    private Optimization() {
    }

    public static void load(Server server) {
        File file = new File(server.getDataPath() + "Optimization", "config.yml");
        try {
            if (!file.exists()) {
                Files.createDirectories(file.getParentFile().toPath());
                Files.writeString(file.toPath(), DEFAULT_CONFIG, StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            log.error("Could not create {}", file, e);
            return;
        }
        ConfigSection config = new Config(file, Config.YAML).getRootSection();
        leafDecay = config.getBoolean("leaf-decay", false);
        itemMergeRadius = Math.max(0, Math.min(8, config.getDouble("item-merge-radius", 1.5)));
        itemMergeOnDrop = config.getBoolean("item-merge-on-drop", true);
        int view = config.getInt("item-view-distance", 32);
        itemViewDistance = view <= 0 ? 0 : Math.max(16, view);
        log.info("Optimization: leaf-decay={}, item-merge-radius={}, merge-on-drop={}, item-view-distance={}",
                leafDecay, itemMergeRadius, itemMergeOnDrop, itemViewDistance);
    }

    public static boolean leafDecay() {
        return leafDecay;
    }

    public static double itemMergeRadius() {
        return itemMergeRadius;
    }

    public static boolean itemMergeOnDrop() {
        return itemMergeOnDrop && itemMergeRadius > 0;
    }

    /** @return the radius (blocks) in which players see dropped items, 0 = unlimited */
    public static int itemViewDistance() {
        return itemViewDistance;
    }
}
