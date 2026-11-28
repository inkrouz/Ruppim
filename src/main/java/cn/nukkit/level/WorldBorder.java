package cn.nukkit.level;

import cn.nukkit.Player;
import cn.nukkit.settings.WorldSettings;

/**
 * Ruppim world border: a square centred on 0 0, configured in settings.yml (world.world-border).
 */
public final class WorldBorder {

    private WorldBorder() {
    }

    private static WorldSettings.WorldBorderSettings settings(Level level) {
        return level.getServer().getSettings().world().worldBorder();
    }

    public static boolean isActive(Level level) {
        WorldSettings.WorldBorderSettings s = settings(level);
        return s.enable() && s.sizeX() > 4 && s.sizeZ() > 4
                && (s.worlds().isEmpty() || s.worlds().contains(level.getFolderName()));
    }

    public static boolean contains(Level level, double x, double z) {
        if (!isActive(level)) {
            return true;
        }
        WorldSettings.WorldBorderSettings s = settings(level);
        return Math.abs(x) < s.sizeX() / 2.0 && Math.abs(z) < s.sizeZ() / 2.0;
    }

    public static boolean containsBlock(Level level, int x, int z) {
        return contains(level, x + 0.5, z + 0.5);
    }

    public static boolean isBypassing(Player player) {
        return settings(player.getLevel()).opBypass() && player.isOp();
    }

    public static double clampX(Level level, double x, double margin) {
        double limit = Math.max(0, settings(level).sizeX() / 2.0 - margin);
        return Math.max(-limit, Math.min(limit, x));
    }

    public static double clampZ(Level level, double z, double margin) {
        double limit = Math.max(0, settings(level).sizeZ() / 2.0 - margin);
        return Math.max(-limit, Math.min(limit, z));
    }

    public static String message(Level level) {
        return settings(level).message();
    }
}
