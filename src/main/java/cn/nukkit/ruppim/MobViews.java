package cn.nukkit.ruppim;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityCreature;
import cn.nukkit.entity.EntityHuman;
import cn.nukkit.level.Level;
import cn.nukkit.level.format.FullChunk;

/**
 * Mobs far from a player are not sent to him: his client does not draw and animate them (FPS) and the server
 * does not send their movement (network). Configured in c++.yml: view-distance.mobs.
 */
public final class MobViews {

    private MobViews() {
    }

    /** Only ordinary mobs are limited: players, NPC "humans", mounted and ridden mobs always stay visible. */
    private static boolean limited(Entity entity) {
        return entity instanceof EntityCreature && !(entity instanceof EntityHuman) && !(entity instanceof Player)
                && !entity.closed && entity.isAlive() && entity.riding == null && entity.getPassengers().isEmpty();
    }

    /** @return true if the mob must not be shown to the player now */
    public static boolean hidden(Entity mob, Player player) {
        int view = NativeSettings.get().mobViewDistance;
        return view > 0 && limited(mob) && player.getLevel() == mob.getLevel()
                && mob.distanceSquared(player) > (double) view * view;
    }

    /** Shows and hides the mobs around the player; called for every player about once a second. */
    public static void update(Player player) {
        int view = NativeSettings.get().mobViewDistance;
        Level level = player.getLevel();
        if (view <= 0 || level == null || !player.isConnected()) {
            return;
        }
        double near = (double) view * view;
        double far = (double) (view + 8) * (view + 8); // a margin, so that a mob on the border does not flicker
        int cx = player.getFloorX() >> 4;
        int cz = player.getFloorZ() >> 4;
        int radius = ((view + 8) >> 4) + 1;
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                FullChunk chunk = level.getChunkIfLoaded(x, z);
                if (chunk == null) {
                    continue;
                }
                for (Entity entity : chunk.getEntities().values()) {
                    if (!limited(entity)) {
                        continue;
                    }
                    double distance = entity.distanceSquared(player);
                    boolean spawned = entity.hasSpawned.containsKey(player.getLoaderId());
                    if (spawned && distance > far) {
                        entity.despawnFrom(player);
                    } else if (!spawned && distance <= near) {
                        entity.spawnTo(player);
                    }
                }
            }
        }
    }
}
