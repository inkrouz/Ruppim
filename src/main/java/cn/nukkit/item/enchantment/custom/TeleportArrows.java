package cn.nukkit.item.enchantment.custom;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityLiving;
import cn.nukkit.entity.projectile.EntityProjectile;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.item.Item;
import cn.nukkit.item.enchantment.EnchantmentTeleport;
import cn.nukkit.level.Location;

import java.util.concurrent.ThreadLocalRandom;

/** Logic of the "Телепорт" enchantment. */
public final class TeleportArrows {

    private static final String TAG = "ruppimTeleport";

    private TeleportArrows() {
    }

    /** Marks a projectile that was shot or thrown with an enchanted weapon. */
    public static void mark(Entity projectile, Item weapon) {
        if (weapon.hasCustomEnchantment(EnchantmentTeleport.IDENTIFIER)) {
            projectile.namedTag.putBoolean(TAG, true);
        }
    }

    /** With a 50% chance the shooter and the living target swap places. */
    public static void onHit(EntityProjectile projectile, Entity target) {
        if (!projectile.namedTag.getBoolean(TAG)
                || !(projectile.shootingEntity instanceof Player shooter)
                || !(target instanceof EntityLiving)
                || target == shooter || !target.isAlive() || !shooter.isAlive() || !shooter.isOnline()
                || target.getLevel() != shooter.getLevel()
                || (target instanceof Player victim && !victim.isSurvival() && !victim.isAdventure())
                || ThreadLocalRandom.current().nextBoolean()) {
            return;
        }
        Location shooterPlace = shooter.getLocation();
        Location targetPlace = target.getLocation();
        if (shooter.teleport(new Location(targetPlace.x, targetPlace.y, targetPlace.z,
                shooterPlace.yaw, shooterPlace.pitch, targetPlace.level), PlayerTeleportEvent.TeleportCause.PLUGIN)) {
            target.teleport(new Location(shooterPlace.x, shooterPlace.y, shooterPlace.z,
                    targetPlace.yaw, targetPlace.pitch, shooterPlace.level), PlayerTeleportEvent.TeleportCause.PLUGIN);
        }
    }
}
