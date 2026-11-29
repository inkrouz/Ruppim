package su.ruppim.enchants.listener;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityLiving;
import cn.nukkit.entity.projectile.EntityProjectile;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.entity.EntityDamageByChildEntityEvent;
import cn.nukkit.event.entity.EntityShootBowEvent;
import cn.nukkit.event.entity.ProjectileLaunchEvent;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.item.Item;
import cn.nukkit.level.Location;
import su.ruppim.enchants.RuppimEnchants;
import su.ruppim.enchants.enchant.Ids;
import su.ruppim.enchants.util.Cooldowns;
import su.ruppim.enchants.util.Settings;

import java.util.concurrent.ThreadLocalRandom;

/** "Телепорт": with a configurable chance the shooter and the living target swap places. */
public class ProjectileListener implements Listener {

    private static final String TAG = "ruppimTeleport";

    private final RuppimEnchants plugin;

    public ProjectileListener(RuppimEnchants plugin) {
        this.plugin = plugin;
    }

    private void mark(Entity projectile, Item weapon) {
        if (this.plugin.isEnabled("teleport") && weapon != null && weapon.hasCompoundTag()
                && weapon.hasCustomEnchantment(Ids.TELEPORT)) {
            projectile.namedTag.putBoolean(TAG, true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        this.mark(event.getProjectile(), event.getBow());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        EntityProjectile projectile = event.getEntity();
        if (projectile.shootingEntity instanceof Player player) {
            this.mark(projectile, player.getInventory().getItemInHand());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByChildEntityEvent event) {
        if (!(event.getChild() instanceof EntityProjectile projectile) || !projectile.namedTag.getBoolean(TAG)) {
            return;
        }
        Entity target = event.getEntity();
        if (!(projectile.shootingEntity instanceof Player shooter)
                || !(target instanceof EntityLiving)
                || target == shooter || !target.isAlive() || !shooter.isAlive() || !shooter.isOnline()
                || target.getLevel() != shooter.getLevel()
                || (target instanceof Player victim && !victim.isSurvival() && !victim.isAdventure())) {
            return;
        }
        Settings settings = this.plugin.custom("teleport");
        if (ThreadLocalRandom.current().nextInt(100) >= settings.integer("chance-percent", 50)
                || !Cooldowns.tryUse("teleport", shooter.getUniqueId(), settings.lng("cooldown-ms", 0))) {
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
