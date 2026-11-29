package su.ruppim.enchants.util;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Per player cooldowns of the enchantments. */
public final class Cooldowns {

    private static final Map<String, Long> LAST = new ConcurrentHashMap<>();

    private Cooldowns() {
    }

    /** @return true and starts the cooldown if the player may use the enchantment now */
    public static boolean tryUse(String enchant, UUID player, long cooldownMillis) {
        if (cooldownMillis <= 0) {
            return true;
        }
        long now = System.currentTimeMillis();
        String key = enchant + player;
        Long last = LAST.get(key);
        if (last != null && now - last < cooldownMillis) {
            return false;
        }
        LAST.put(key, now);
        return true;
    }

    public static void forget(UUID player) {
        LAST.keySet().removeIf(key -> key.endsWith(player.toString()));
    }
}
