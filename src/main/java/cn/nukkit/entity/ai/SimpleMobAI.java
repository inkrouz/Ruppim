package cn.nukkit.entity.ai;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockLava;
import cn.nukkit.block.BlockWater;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityCreature;
import cn.nukkit.entity.mob.*;
import cn.nukkit.entity.passive.*;
import cn.nukkit.entity.projectile.EntityProjectile;
import cn.nukkit.event.entity.EntityDamageByEntityEvent;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.entity.EntityExplosionPrimeEvent;
import cn.nukkit.event.entity.ProjectileLaunchEvent;
import cn.nukkit.item.ItemID;
import cn.nukkit.level.Level;
import cn.nukkit.level.Explosion;
import cn.nukkit.level.GameRule;
import cn.nukkit.math.NukkitMath;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.network.protocol.EntityEventPacket;

import cn.nukkit.level.Sound;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.nativecore.RuppimNative;
import cn.nukkit.ruppim.NativeSettings;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Mob AI: wandering, fleeing, chasing, melee and ranged attacks.
 * Hostile mobs react to a new target after a short delay, wind up their blows, remember where they saw the
 * target and walk around obstacles with an A* path computed off the main thread (C++ when available).
 * The Warden hears vibrations instead of seeing: it listens, gets agitated, roars and only then attacks.
 * Vanilla behaviour on top of that:
 * - water: flowing water carries mobs (they no longer "walk on water"), falling water pulls them down,
 *   standing water makes them float and wade slowly
 * - undead burn in daylight, zombies hunt villagers and iron golems
 * - creepers avoid cats, skeletons avoid wolves, villagers run from zombies and illagers
 * - cows, sheep, pigs, chickens and rabbits follow a player holding their food; animals look at near players
 * Disable with -Druppim.mobai=false
 */
public class SimpleMobAI {

    private enum Move { GROUND, HOP, FLY, SWIM, STILL }

    private enum Temper { PASSIVE, NEUTRAL, HOSTILE, GUARD }

    private enum Attack { NONE, MELEE, SHOOT, FANGS, BEAM, EXPLODE }

    private record Profile(Move move, Temper temper, Attack attack, String projectile,
                           float damage, double speed, double range, int cooldown) {
    }

    private static final NativeSettings SETTINGS = NativeSettings.get();
    private static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("ruppim.mobai", "true")) && SETTINGS.mobAi;
    private static final double ACTIVE_RANGE_SQ = SETTINGS.mobActiveRange * SETTINGS.mobActiveRange;

    // Exact classes only, so plugin subclasses (NPCs, bosses) keep their own behaviour
    private static final Map<Class<?>, Profile> PROFILES = new HashMap<>();

    private static void add(Move move, Temper temper, Attack attack, String projectile,
                            float damage, double speed, double range, int cooldown, Class<?>... types) {
        Profile profile = new Profile(move, temper, attack, projectile, damage, speed, range, cooldown);
        for (Class<?> type : types) {
            PROFILES.put(type, profile);
        }
    }

    private static void melee(Temper temper, float damage, double speed, Class<?>... types) {
        add(Move.GROUND, temper, Attack.MELEE, null, damage, speed, 16, 20, types);
    }

    private static void peaceful(Move move, double speed, Class<?>... types) {
        add(move, Temper.PASSIVE, Attack.NONE, null, 0, speed, 0, 20, types);
    }

    static {
        melee(Temper.HOSTILE, 3, 0.17, EntityZombie.class, EntityHusk.class, EntityZombieVillager.class,
                EntityZombieVillagerV2.class, EntityDrowned.class);
        melee(Temper.HOSTILE, 3, 0.22, EntitySpider.class, EntityCaveSpider.class);
        melee(Temper.HOSTILE, 5, 0.2, EntityWitherSkeleton.class, EntityPiglin.class, EntityVindicator.class);
        melee(Temper.HOSTILE, 7, 0.2, EntityPiglinBrute.class, EntityHoglin.class, EntityZoglin.class);
        melee(Temper.HOSTILE, 9, 0.19, EntityRavager.class);
        melee(Temper.HOSTILE, 1, 0.2, EntitySilverfish.class, EntityEndermite.class);
        melee(Temper.HOSTILE, 4, 0.2, EntityCreaking.class);
        // the Warden is never hostile by itself: it gets angry through noise (see senseWarden)
        add(Move.GROUND, Temper.NEUTRAL, Attack.MELEE, null, 16, 0.21, 24, 22, EntityWarden.class);
        melee(Temper.NEUTRAL, 5, 0.22, EntityZombiePigman.class, EntityEnderman.class);
        melee(Temper.NEUTRAL, 3, 0.22, EntityWolf.class, EntityBee.class, EntityPolarBear.class,
                EntityPanda.class, EntityGoat.class);
        add(Move.GROUND, Temper.GUARD, Attack.MELEE, null, 10, 0.15, 16, 30, EntityIronGolem.class);
        add(Move.HOP, Temper.HOSTILE, Attack.MELEE, null, 2, 0.2, 16, 20, EntitySlime.class);
        add(Move.HOP, Temper.HOSTILE, Attack.MELEE, null, 4, 0.2, 16, 20, EntityMagmaCube.class);

        add(Move.GROUND, Temper.HOSTILE, Attack.SHOOT, "Arrow", 3, 0.16, 16, 40,
                EntitySkeleton.class, EntityStray.class, EntityPillager.class);
        add(Move.GROUND, Temper.HOSTILE, Attack.SHOOT, "ThrownPotion", 0, 0.16, 12, 60, EntityWitch.class);
        add(Move.GROUND, Temper.GUARD, Attack.SHOOT, "Snowball", 0, 0.14, 12, 25, EntitySnowGolem.class);
        add(Move.GROUND, Temper.HOSTILE, Attack.FANGS, null, 6, 0.15, 14, 80, EntityEvoker.class);
        add(Move.GROUND, Temper.HOSTILE, Attack.EXPLODE, null, 3, 0.17, 16, 30, EntityCreeper.class);
        add(Move.STILL, Temper.HOSTILE, Attack.SHOOT, "ShulkerBullet", 0, 0, 16, 60, EntityShulker.class);

        add(Move.FLY, Temper.HOSTILE, Attack.SHOOT, "SmallFireBall", 0, 0.14, 20, 50, EntityBlaze.class);
        add(Move.FLY, Temper.HOSTILE, Attack.SHOOT, "GhastFireBall", 0, 0.1, 40, 70, EntityGhast.class);
        add(Move.FLY, Temper.HOSTILE, Attack.SHOOT, "WitherSkull", 0, 0.18, 32, 40, EntityWither.class);
        add(Move.FLY, Temper.HOSTILE, Attack.MELEE, null, 5, 0.28, 32, 30, EntityPhantom.class);
        add(Move.FLY, Temper.HOSTILE, Attack.MELEE, null, 5, 0.22, 20, 20, EntityVex.class);
        peaceful(Move.FLY, 0.1, EntityBat.class, EntityParrot.class, EntityAllay.class);

        add(Move.SWIM, Temper.HOSTILE, Attack.BEAM, null, 5, 0.14, 15, 60, EntityGuardian.class);
        add(Move.SWIM, Temper.HOSTILE, Attack.BEAM, null, 8, 0.1, 15, 60, EntityElderGuardian.class);
        peaceful(Move.SWIM, 0.12, EntityCod.class, EntitySalmon.class, EntitySquid.class, EntityGlowSquid.class,
                EntityTropicalFish.class, EntityPufferfish.class, EntityDolphin.class, EntityTadpole.class);

        peaceful(Move.GROUND, 0.1, EntityCow.class, EntityPig.class, EntityChicken.class, EntitySheep.class,
                EntityMooshroom.class, EntityCamel.class, EntityCat.class, EntityDonkey.class, EntityFox.class,
                EntityHorse.class, EntityLlama.class, EntityMule.class, EntityOcelot.class, EntitySkeletonHorse.class,
                EntityStrider.class, EntityTurtle.class, EntityVillager.class, EntityVillagerV2.class,
                EntityWanderingTrader.class, EntityZombieHorse.class, EntityAxolotl.class);
        peaceful(Move.HOP, 0.14, EntityRabbit.class, EntityFrog.class);
    }

    // Land mobs that really swim: they move freely in all directions under water
    private static final java.util.Set<Class<?>> DIVERS = java.util.Set.of(EntityDrowned.class,
            EntityAxolotl.class, EntityTurtle.class, EntityFrog.class);

    private static final double WATER_WALK = 0.3;

    private static final Set<Class<?>> BURNS_IN_SUN = Set.of(EntityZombie.class, EntityZombieVillager.class,
            EntityZombieVillagerV2.class, EntitySkeleton.class, EntityPhantom.class);
    private static final Set<Class<?>> HUNTS_VILLAGERS = Set.of(EntityZombie.class, EntityZombieVillager.class,
            EntityZombieVillagerV2.class, EntityHusk.class, EntityDrowned.class);

    private record Avoid(double distance, Class<?>[] types) {
    }

    private static final Map<Class<?>, Avoid> AVOID = new HashMap<>();
    private static final Map<Class<?>, int[]> TEMPT = new HashMap<>();

    private static void avoid(double distance, Class<?> mob, Class<?>... from) {
        AVOID.put(mob, new Avoid(distance, from));
    }

    private static void tempt(int[] items, Class<?>... types) {
        for (Class<?> type : types) {
            TEMPT.put(type, items);
        }
    }

    static {
        avoid(6, EntityCreeper.class, EntityCat.class, EntityOcelot.class);
        avoid(6, EntitySkeleton.class, EntityWolf.class);
        avoid(6, EntityStray.class, EntityWolf.class);
        avoid(8, EntityVillager.class, EntityZombie.class, EntityZombieVillager.class, EntityHusk.class,
                EntityDrowned.class, EntityPillager.class, EntityVindicator.class, EntityEvoker.class, EntityVex.class,
                EntityRavager.class);
        avoid(8, EntityVillagerV2.class, EntityZombie.class, EntityZombieVillager.class, EntityHusk.class,
                EntityDrowned.class, EntityPillager.class, EntityVindicator.class, EntityEvoker.class, EntityVex.class,
                EntityRavager.class);
        avoid(7, EntityRabbit.class, EntityWolf.class);

        tempt(new int[]{ItemID.WHEAT}, EntityCow.class, EntitySheep.class, EntityMooshroom.class, EntityGoat.class);
        tempt(new int[]{ItemID.CARROT, ItemID.POTATO, ItemID.BEETROOT}, EntityPig.class);
        tempt(new int[]{ItemID.WHEAT_SEEDS, ItemID.BEETROOT_SEEDS, ItemID.MELON_SEEDS, ItemID.PUMPKIN_SEEDS},
                EntityChicken.class);
        tempt(new int[]{ItemID.CARROT}, EntityRabbit.class);
    }

    private final EntityCreature mob;
    private final Profile profile;

    private Entity target;
    private Entity aggressor;
    private int aggressorUntil;
    private boolean active;
    private int nextSearch;
    private int nextWander;
    private int fleeUntil;
    private int knockedUntil;
    private int nextAttack;
    private int fuse;
    private float lastHealth;
    private double dirX;
    private double dirY;
    private double dirZ;
    private boolean jump;

    // water current that carries the mob (blocks per tick)
    private double currentX;
    private double currentZ;
    private double flowY;

    // vanilla goals
    private Entity avoidFrom;
    private int avoidUntil;
    private Player tempter;
    private Player lookAt;
    private int nextBurn;

    // reaction, memory, obstacles
    private int reactUntil;
    private int windupAt;
    private int lastSeen;
    private boolean targetVisible;
    private int stuck;
    private double prevX;
    private double prevZ;
    private int strafe = 1;
    private int nextStrafe;

    // idle looking at the nearest player
    private Player lookAt;
    private int lookUntil;

    // pathfinding
    private record PathResult(int[] cells, int ox, int oy, int oz) {
    }

    private static final java.util.concurrent.atomic.AtomicInteger PATH_THREAD = new java.util.concurrent.atomic.AtomicInteger();
    private static final ExecutorService PATHS = Executors.newFixedThreadPool(SETTINGS.pathThreads, r -> {
        Thread thread = new Thread(r, "Ruppim-Paths-" + PATH_THREAD.incrementAndGet());
        thread.setDaemon(true);
        return thread;
    });
    private static int snapshotTick;
    private static int snapshotsLeft;

    private Future<PathResult> pending;
    private int[] path;
    private int pathIndex;
    private int pathAge;
    private int pathOx;
    private int pathOy;
    private int pathOz;
    private int nextPath;

    // Warden
    private final Map<Player, Double> anger = new HashMap<>();
    private final Map<Player, double[]> lastPos = new HashMap<>();
    private boolean roared;
    private int nextSound;
    private int sonicAt;
    private int nextSonic;

    public SimpleMobAI(EntityCreature mob) {
        this.mob = mob;
        this.profile = PROFILES.get(mob.getClass());
        this.lastHealth = mob.getHealth();
    }

    public static boolean supports(EntityCreature mob) {
        return ENABLED && PROFILES.containsKey(mob.getClass()) && !mob.isImmobile() && mob.riding == null
                && mob.getPassengers().isEmpty() && !mob.namedTag.getBoolean("NoAI");
    }

    public void tick(int now) {
        checkHurt(now);
        if (now >= nextSearch) {
            nextSearch = now + SETTINGS.mobSearchInterval;
            search(now);
        }
        if (!active) {
            return;
        }
        if (mob instanceof EntityWarden) {
            senseWarden(now);
        }
        burnInSun(now);
        if (profile.temper() == Temper.PASSIVE && mob.isOnFire() && now >= fleeUntil - 20) {
            fleeUntil = now + 40; // a burning animal runs around in panic
        }
        if (target != null && (!isValidTarget(target) || mob.distanceSquared(target) > square(profile.range() + 4))) {
            target = null;
        }

        boolean inWaterNow = mob.isInsideOfWater();
        boolean swimming = profile.move() == Move.SWIM;
        boolean flying = profile.move() == Move.FLY;
        double speed = profile.speed();

        boolean avoiding = avoidFrom != null && now < avoidUntil && !avoidFrom.closed && avoidFrom.isAlive()
                && profile.move() == Move.GROUND;
        if (avoiding) {
            speed = avoidStep();
        } else if (target != null) {
            speed = chase(now);
        } else {
            fuse = 0;
            windupAt = 0;
            path = null;
            if (!tempt(now)) {
                wander(now);
            }
            if (now < fleeUntil) {
                speed *= 2;
            }
        }
        if (mob.closed) {
            return; // creeper exploded
        }

        if (profile.move() == Move.GROUND && mob.onGround && !inWaterNow && (dirX != 0 || dirZ != 0) && !isSafeAhead(target != null)) {
            dirX = dirZ = 0;
            nextWander = 0;
        }

        boolean knocked = now < knockedUntil;
        boolean inWater = mob.isInsideOfWater();

        if (profile.move() == Move.STILL) {
            mob.updateMovement();
            return;
        }

        // Flowing water carries the mob, wading is slow. The mob's own steps used to overwrite the push of the
        // water every tick, so mobs stood on the water instead of being washed away.
        boolean drifts = profile.move() == Move.GROUND || profile.move() == Move.HOP || swimming;
        if (drifts) {
            updateCurrent(inWater);
        }
        double own = inWater && !swimming ? WATER_WALK : 1.0;

        if (!knocked) {
            mob.motionX = dirX * speed * own + currentX;
            mob.motionZ = dirZ * speed * own + currentZ;
        }

        if (flying) {
            if (!knocked) {
                mob.motionY = dirY * speed;
            }
            mob.resetFallDistance();
        } else if (inWater && (swimming || DIVERS.contains(mob.getClass()))) {
            if (!knocked) {
                mob.motionY = dirY * speed;
            }
            mob.resetFallDistance();
        } else {
            if (swimming) {
                // Out of water: only fall
                mob.motionX = 0;
                mob.motionZ = 0;
            }
            if (inWater) {
                wade();
            } else if (mob.onGround && (jump || profile.move() == Move.HOP && now % 20 == 0 && (dirX != 0 || dirZ != 0))) {
                mob.motionY = 0.42;
            } else {
                mob.motionY -= 0.08;
            }
            if (profile.move() == Move.HOP && mob.onGround && mob.motionY <= 0 && !knocked) {
                mob.motionX = 0;
                mob.motionZ = 0;
            }
        }
        jump = false;

        double wantedX = mob.motionX;
        double wantedZ = mob.motionZ;
        double oldX = mob.x;
        double oldY = mob.y;
        double oldZ = mob.z;
        mob.move(mob.motionX, mob.motionY, mob.motionZ);

        // Fish must not leave the water by themselves
        if (swimming && inWater && !mob.isInsideOfWater() && !knocked) {
            mob.move(oldX - mob.x, oldY - mob.y, oldZ - mob.z);
            dirY = -Math.abs(dirY);
            nextWander = 0;
        }

        if (Math.abs(mob.x - oldX) + 0.001 < Math.abs(wantedX) || Math.abs(mob.z - oldZ) + 0.001 < Math.abs(wantedZ)) {
            jump = true;
            if (flying) {
                dirY = 0.8;
            }
        }
        if (mob.onGround && mob.motionY < 0) {
            mob.motionY = 0;
        }
        if (knocked) {
            mob.motionX *= 0.6;
            mob.motionZ *= 0.6;
        }
        mob.updateMovement();
    }

    private void checkHurt(int now) {
        if (mob.getHealth() < lastHealth) {
            knockedUntil = now + 10;
            nextWander = 0;
            if (mob.getLastDamageCause() instanceof EntityDamageByEntityEvent event) {
                if (profile.temper() == Temper.PASSIVE) {
                    fleeUntil = now + 100;
                } else if (isValidTarget(event.getDamager())) {
                    aggressor = event.getDamager();
                    aggressorUntil = now + 400;
                    reactUntil = 0;
                    if (mob instanceof EntityWarden && aggressor instanceof Player player) {
                        anger.put(player, 150.0);
                    }
                    target = aggressor;
                    nextSearch = now + 10;
                }
            }
        }
        lastHealth = mob.getHealth();
    }

    private void search(int now) {
        active = false;
        Entity closest = null;
        double best = square(profile.range());
        double nearest = Double.MAX_VALUE;
        Player nearestPlayer = null;
        for (Player player : mob.level.getPlayers().values()) {
            double distance = mob.distanceSquared(player);
            if (distance <= ACTIVE_RANGE_SQ) {
                active = true;
            }
            if (distance < nearest && distance <= 64) {
                nearest = distance;
                nearestPlayer = player;
            }
            if (hostileNow() && distance <= best && isValidTarget(player) && canSee(player)) {
                best = distance;
                closest = player;
            }
        }
        if (active && HUNTS_VILLAGERS.contains(mob.getClass())) {
            for (Entity entity : mob.level.getNearbyEntities(mob.getBoundingBox().grow(profile.range(), 4, profile.range()), mob)) {
                if ((entity instanceof EntityVillager || entity instanceof EntityIronGolem)
                        && mob.distanceSquared(entity) <= best && isValidTarget(entity) && canSee(entity)) {
                    best = mob.distanceSquared(entity);
                    closest = entity;
                }
            }
        }
        if (active && profile.temper() == Temper.GUARD) {
            for (Entity entity : mob.level.getNearbyEntities(mob.getBoundingBox().grow(profile.range(), 4, profile.range()), mob)) {
                Profile other = PROFILES.get(entity.getClass());
                if (other != null && other.temper() == Temper.HOSTILE && other.attack() != Attack.EXPLODE
                        && mob.distanceSquared(entity) <= best && isValidTarget(entity) && canSee(entity)) {
                    best = mob.distanceSquared(entity);
                    closest = entity;
                }
            }
        }
        // from time to time the mob looks at the nearest player, like vanilla mobs do
        if (now >= lookUntil) {
            lookAt = null;
            if (nearestPlayer != null && ThreadLocalRandom.current().nextInt(4) == 0) {
                lookAt = nearestPlayer;
                lookUntil = now + ThreadLocalRandom.current().nextInt(40, 80);
            }
        }
        if (aggressor != null && now < aggressorUntil && isValidTarget(aggressor)) {
            closest = aggressor;
        } else {
            aggressor = null;
        }
        // keeps hunting the last seen target for a while, also when it hid behind something
        if (closest == null && target != null && hostileNow() && isValidTarget(target)
                && now - lastSeen < 100 && mob.distanceSquared(target) <= square(profile.range() + 4)) {
            closest = target;
        }
        // a new target is noticed with a short delay instead of an instant attack
        if (closest != null && target == null && closest != aggressor && hostileNow()) {
            reactUntil = now + ThreadLocalRandom.current().nextInt(8, 17);
        }
        target = closest;
        targetVisible = target != null && canSee(target);
        if (targetVisible) {
            lastSeen = now;
        }
        if (active) {
            senseSurroundings(now);
        }
    }

    /** Who to run from, who has food in the hand, who to look at. */
    private void senseSurroundings(int now) {
        Avoid avoid = AVOID.get(mob.getClass());
        if (avoid != null) {
            Entity nearest = null;
            double best = square(avoid.distance());
            for (Entity entity : mob.level.getNearbyEntities(
                    mob.getBoundingBox().grow(avoid.distance(), 3, avoid.distance()), mob)) {
                if (entity.closed || !entity.isAlive()) {
                    continue;
                }
                boolean match = false;
                for (Class<?> type : avoid.types()) {
                    if (type.isInstance(entity)) {
                        match = true;
                        break;
                    }
                }
                double distance = mob.distanceSquared(entity);
                if (match && distance < best) {
                    best = distance;
                    nearest = entity;
                }
            }
            if (nearest != null) {
                avoidFrom = nearest;
                avoidUntil = now + 30;
            } else if (now >= avoidUntil) {
                avoidFrom = null;
            }
        }

        tempter = null;
        lookAt = null;
        int[] foods = TEMPT.get(mob.getClass());
        double bestFood = square(10);
        double bestLook = square(6);
        for (Player player : mob.level.getPlayers().values()) {
            if (!player.spawned || player.closed || !player.isOnline() || player.isSpectator()) {
                continue;
            }
            double distance = mob.distanceSquared(player);
            if (foods != null && distance <= bestFood) {
                int held = player.getInventory().getItemInHand().getId();
                for (int food : foods) {
                    if (food == held) {
                        bestFood = distance;
                        tempter = player;
                        break;
                    }
                }
            }
            if (profile.temper() != Temper.HOSTILE && distance <= bestLook) {
                bestLook = distance;
                lookAt = player;
            }
        }
    }

    /** Undead burn in the sun (not in water, rain, shade or other dimensions). */
    private void burnInSun(int now) {
        if (now < nextBurn || !BURNS_IN_SUN.contains(mob.getClass())) {
            return;
        }
        nextBurn = now + 20;
        if (mob.isOnFire() || mob.level.getDimension() != Level.DIMENSION_OVERWORLD || mob.level.isRaining()
                || mob.isInsideOfWater()) {
            return;
        }
        int time = mob.level.getTime() % Level.TIME_FULL;
        boolean night = time >= Level.TIME_NIGHT && time < Level.TIME_SUNRISE;
        if (!night && mob.level.canBlockSeeSky(mob)) {
            mob.setOnFire(8);
        }
    }

    /** Runs away from the entity it is afraid of. @return speed */
    private double avoidStep() {
        double dx = mob.x - avoidFrom.x;
        double dz = mob.z - avoidFrom.z;
        double flat = Math.max(Math.hypot(dx, dz), 0.001);
        dirX = dx / flat;
        dirZ = dz / flat;
        dirY = 0;
        face(dirX, dirZ);
        if (fuse > 0) {
            fuse = 0;
            mob.setDataFlag(Entity.DATA_FLAGS, Entity.DATA_FLAG_IGNITED, false);
        }
        windupAt = 0;
        path = null;
        return profile.speed() * 1.35;
    }

    /** Follows a player who holds the food of this animal. @return true while it does */
    private boolean tempt(int now) {
        if (tempter == null || now < fleeUntil || tempter.closed || !tempter.isOnline()
                || tempter.level != mob.level) {
            return false;
        }
        double dx = tempter.x - mob.x;
        double dz = tempter.z - mob.z;
        double flat = Math.hypot(dx, dz);
        face(dx, dz);
        if (flat > 2.5) {
            dirX = dx / flat;
            dirZ = dz / flat;
        } else {
            dirX = dirZ = 0;
        }
        nextWander = now + 5; // goes back to wandering right after the food is gone
        return true;
    }

    // ---------------------------------------------------------------- water

    private boolean waterAt(double x, double y, double z) {
        Block block = mob.level.getBlock(NukkitMath.floorDouble(x), NukkitMath.floorDouble(y), NukkitMath.floorDouble(z));
        return block.isWater() || block.getLevelBlockAtLayer(1).isWater();
    }

    /** Push of the water around the mob: 0.014 blocks/tick^2 along the flow, 0.8 drag, like in vanilla. */
    private void updateCurrent(boolean inWater) {
        double fx = 0;
        double fy = 0;
        double fz = 0;
        if (inWater) {
            for (Block block : mob.getCollisionBlocks()) {
                BlockWater water = null;
                if (block instanceof BlockWater direct) {
                    water = direct;
                } else if (block.getLevelBlockAtLayer(1) instanceof BlockWater waterlogged) {
                    water = waterlogged;
                }
                if (water == null) {
                    continue;
                }
                Vector3 flow = water.getFlowVector();
                fx += flow.x;
                fy += flow.y;
                fz += flow.z;
            }
            double length = Math.sqrt(fx * fx + fy * fy + fz * fz);
            if (length > 0.0001) {
                fx /= length;
                fy /= length;
                fz /= length;
            } else {
                fx = fy = fz = 0;
            }
        }
        double drag = inWater ? 0.8 : 0.5;
        currentX = currentX * drag + fx * 0.014;
        currentZ = currentZ * drag + fz * 0.014;
        if (Math.abs(currentX) < 1e-4) {
            currentX = 0;
        }
        if (Math.abs(currentZ) < 1e-4) {
            currentZ = 0;
        }
        flowY = fy;
    }

    /**
     * Vertical movement of a land mob in water: it sinks slowly and swims up while its body is under water,
     * so it bobs at the surface. In falling water (flow pointing down) it is pulled down instead.
     */
    private void wade() {
        boolean waterfall = flowY < -0.5;
        double motionY = mob.motionY * 0.8 - 0.02 + flowY * 0.02;
        boolean body = waterAt(mob.x, mob.y + mob.getHeight() * 0.4, mob.z);
        if (!waterfall && body && ThreadLocalRandom.current().nextFloat() < 0.8f) {
            motionY += 0.04;
        }
        if (jump && !waterfall) {
            motionY += 0.04; // pushes towards the shore
        }
        mob.motionY = Math.max(-0.5, Math.min(0.3, motionY));
        mob.resetFallDistance();
    }

    /** Hostile by temper; spiders only attack unprovoked in the dark */
    private boolean hostileNow() {
        if (profile.temper() != Temper.HOSTILE) {
            return false;
        }
        return mob.getClass() != EntitySpider.class || mob.level.getFullLight(mob) < 12;
    }

    private boolean isValidTarget(Entity entity) {
        if (entity == null || entity == mob || entity.closed || !entity.isAlive() || entity.level != mob.level) {
            return false;
        }
        if (entity instanceof Player player) {
            return player.spawned && player.isOnline() && (player.isSurvival() || player.isAdventure())
                    && Server.getInstance().getDifficulty().getId() > 0;
        }
        return true;
    }

    private double chase(int now) {
        double dx = target.x - mob.x;
        double dz = target.z - mob.z;
        double dy = target.y + target.getHeight() / 2 - (mob.y + mob.getHeight() / 2);
        double flat = Math.max(Math.sqrt(dx * dx + dz * dz), 0.001);
        face(dx, dz);
        look(dx, dy, dz);

        boolean knockedNow = now < knockedUntil;
        double moved = Math.hypot(mob.x - prevX, mob.z - prevZ);
        prevX = mob.x;
        prevZ = mob.z;

        if (now < reactUntil) {
            dirX = dirZ = 0; // the mob has noticed the target but has not decided yet
            return profile.speed();
        }

        boolean ranged = profile.attack() == Attack.SHOOT || profile.attack() == Attack.FANGS
                || profile.attack() == Attack.BEAM;
        double reach = 1.1 + (mob.getWidth() + target.getWidth()) / 2;
        double stop = ranged ? profile.range() * 0.6 : reach * 0.8;

        if (flat > stop) {
            dirX = dx / flat;
            dirZ = dz / flat;
        } else {
            dirX = dirZ = 0;
        }

        if (profile.move() == Move.GROUND) {
            if (flat > stop + 0.5 && moved < 0.03 && !knockedNow) {
                stuck++;
            } else {
                stuck = Math.max(0, stuck - 2);
            }
            pollPath();
            if (stuck > 5 || (!targetVisible && flat > 3)) {
                requestPath(now);
            }
            if (targetVisible && stuck == 0 && flat < 5) {
                path = null;
            }
            if (flat > stop && followPath()) {
                // dirX, dirZ and jump are set by the path
                stuck = Math.min(stuck, 5);
            } else if (ranged && targetVisible) {
                // archers keep their distance and strafe
                if (flat < profile.range() * 0.3) {
                    dirX = -dx / flat;
                    dirZ = -dz / flat;
                } else if (flat <= profile.range() * 0.6) {
                    if (now >= nextStrafe) {
                        strafe = -strafe;
                        nextStrafe = now + ThreadLocalRandom.current().nextInt(30, 80);
                    }
                    dirX = -dz / flat * strafe * 0.6;
                    dirZ = dx / flat * strafe * 0.6;
                }
            }
        }

        if (mob instanceof EntityWarden && wardenSonic(now, flat, dx, dy, dz)) {
            return 0;
        }
        // Ranged fliers keep some height over the target
        double heightGoal = ranged && profile.move() == Move.FLY ? dy + 4 : dy;
        dirY = Math.max(-1, Math.min(1, heightGoal / 3));

        if (profile.attack() == Attack.EXPLODE) {
            if ((flat <= 3 && Math.abs(dy) < 3 || fuse > 0 && flat <= 7) && canSee(target)) {
                dirX = dirZ = 0;
                if (fuse == 0) {
                    mob.setDataFlag(Entity.DATA_FLAGS, Entity.DATA_FLAG_IGNITED, true);
                }
                if (++fuse >= profile.cooldown()) {
                    explode();
                }
            } else if (fuse > 0) {
                fuse = 0;
                mob.setDataFlag(Entity.DATA_FLAGS, Entity.DATA_FLAG_IGNITED, false);
            }
            return profile.speed();
        }

        if (now >= nextAttack) {
            if (windupAt > 0) {
                if (now >= windupAt) {
                    windupAt = 0;
                    nextAttack = now + profile.cooldown();
                    if (flat <= reach * 1.4 && Math.abs(dy) < 2.5) {
                        hurt(target, profile.damage());
                    }
                }
            } else if (!ranged && flat <= reach && Math.abs(dy) < 2) {
                windupAt = now + 5; // the blow lands a moment after the swing starts
                swing();
            } else if (ranged && mob.distanceSquared(target) <= square(profile.range()) && canSee(target)) {
                nextAttack = now + profile.cooldown();
                swing();
                if (profile.attack() == Attack.SHOOT) {
                    shoot(dx, dy, dz);
                } else {
                    if (profile.attack() == Attack.FANGS) {
                        Entity fangs = Entity.createEntity("EvocationFangs", target.getChunk(),
                                Entity.getDefaultNBT(target.getPosition()));
                        if (fangs != null) {
                            fangs.spawnToAll();
                        }
                    }
                    hurt(target, profile.damage());
                }
            }
        }
        return profile.speed();
    }

    private void pollPath() {
        if (pending == null || !pending.isDone()) {
            return;
        }
        try {
            PathResult result = pending.get();
            if (result != null) {
                path = result.cells();
                pathIndex = 0;
                pathAge = 0;
                pathOx = result.ox();
                pathOy = result.oy();
                pathOz = result.oz();
            }
        } catch (Exception ignored) {
            // no path
        }
        pending = null;
    }

    private void requestPath(int now) {
        if (pending != null || now < nextPath || target == null) {
            return;
        }
        if (snapshotTick != now) {
            snapshotTick = now;
            snapshotsLeft = SETTINGS.pathSnapshotsPerTick;
        }
        if (snapshotsLeft <= 0) {
            return;
        }
        snapshotsLeft--;
        nextPath = now + SETTINGS.pathInterval;

        final int w = 33;
        final int h = 16;
        final int d = 33;
        final int ox = mob.getFloorX() - 16;
        final int oy = mob.getFloorY() - 6;
        final int oz = mob.getFloorZ() - 16;
        // Chunks are taken on the main thread (cheap), the blocks are read from them by FastBlocks, without a Block
        // object per cell. With mob-ai.async-snapshot the reading itself also runs on the worker thread.
        final Level level = mob.level;
        final int minY = level.getMinBlockY();
        final int maxY = level.getMaxBlockY();
        final int chunkX = ox >> 4;
        final int chunkZ = oz >> 4;
        final int chunksW = ((ox + w - 1) >> 4) - chunkX + 1;
        final int chunksD = ((oz + d - 1) >> 4) - chunkZ + 1;
        final FullChunk[] grid = new FullChunk[chunksW * chunksD];
        for (int cz = 0; cz < chunksD; cz++) {
            for (int cx = 0; cx < chunksW; cx++) {
                grid[cz * chunksW + cx] = level.getChunkIfLoaded(chunkX + cx, chunkZ + cz);
            }
        }
        final byte[] ready = SETTINGS.pathAsyncSnapshot ? null
                : FastBlocks.snapshot(grid, chunkX, chunkZ, chunksW, ox, oy, oz, w, h, d, minY, maxY);
        if (!SETTINGS.pathAsyncSnapshot && ready == null) {
            return;
        }
        final int gx = Math.max(0, Math.min(w - 1, NukkitMath.floorDouble(target.x) - ox));
        final int gy = Math.max(1, Math.min(h - 2, NukkitMath.floorDouble(target.y) - oy));
        final int gz = Math.max(0, Math.min(d - 1, NukkitMath.floorDouble(target.z) - oz));
        final int height = Math.max(1, Math.min(3, (int) Math.ceil(mob.getHeight())));
        pending = PATHS.submit(() -> {
            byte[] solid = ready != null ? ready
                    : FastBlocks.snapshot(grid, chunkX, chunkZ, chunksW, ox, oy, oz, w, h, d, minY, maxY);
            if (solid == null) {
                return null;
            }
            int[] out = new int[3 * 48];
            int count = RuppimNative.findPath(solid, w, h, d, 16, 6, 16, gx, gy, gz, height, out);
            return count <= 0 ? null : new PathResult(Arrays.copyOf(out, count * 3), ox, oy, oz);
        });
    }

    /** Walks to the next cell of the path. @return false when there is no path to follow */
    private boolean followPath() {
        if (path == null) {
            return false;
        }
        if (++pathAge > 100) {
            path = null;
            return false;
        }
        double ddx;
        double ddz;
        double flat;
        double wy;
        do {
            if (pathIndex * 3 >= path.length) {
                path = null;
                return false;
            }
            double wx = pathOx + path[pathIndex * 3] + 0.5;
            wy = pathOy + path[pathIndex * 3 + 1];
            double wz = pathOz + path[pathIndex * 3 + 2] + 0.5;
            ddx = wx - mob.x;
            ddz = wz - mob.z;
            flat = Math.sqrt(ddx * ddx + ddz * ddz);
            if (flat < 0.45 && Math.abs(wy - mob.y) < 1.6) {
                pathIndex++;
                continue;
            }
            break;
        } while (true);
        dirX = ddx / Math.max(flat, 0.001);
        dirZ = ddz / Math.max(flat, 0.001);
        if (wy > mob.y + 0.5 && mob.onGround) {
            jump = true;
        }
        return true;
    }

    /** The Warden is blind: it listens. Quiet players are safe, noisy ones make it agitated and finally angry. */
    private void senseWarden(int now) {
        anger.keySet().removeIf(p -> !p.isOnline() || p.closed || p.level != mob.level);
        lastPos.keySet().removeIf(p -> !p.isOnline() || p.closed || p.level != mob.level);
        anger.replaceAll((p, value) -> Math.max(0, value - 0.12));

        boolean someoneNear = false;
        for (Player player : mob.level.getPlayers().values()) {
            if (!isValidTarget(player)) {
                continue;
            }
            double distance = mob.distance(player);
            double[] last = lastPos.put(player, new double[]{player.x, player.z});
            double moved = last == null ? 0 : Math.hypot(player.x - last[0], player.z - last[1]);
            if (distance > 24) {
                continue;
            }
            someoneNear = true;
            double gain = 0;
            if (moved > 0.1 && !player.isSneaking()) {
                gain += distance <= 8 ? 2.5 : distance <= 16 ? 1.2 : 0.4;
            }
            if (distance <= 6) {
                gain += 0.5; // smell
            }
            if (gain > 0) {
                anger.merge(player, gain, (a, b) -> Math.min(150, a + b));
            }
        }

        Player angriest = null;
        double most = 0;
        for (Map.Entry<Player, Double> entry : anger.entrySet()) {
            if (entry.getValue() > most && isValidTarget(entry.getKey())) {
                most = entry.getValue();
                angriest = entry.getKey();
            }
        }
        if (angriest != null && most >= 40) {
            if (!roared) {
                roared = true;
                reactUntil = now + 40; // the roar: it stands still
                mob.level.addSound(mob, Sound.MOB_WARDEN_ROAR);
                face(angriest.x - mob.x, angriest.z - mob.z);
            }
            aggressor = angriest;
            aggressorUntil = now + 60;
        } else if (angriest != null && most >= 8) {
            face(angriest.x - mob.x, angriest.z - mob.z);
            if (now >= nextSound) {
                mob.level.addSound(mob, most >= 20 ? Sound.MOB_WARDEN_AGITATED : Sound.MOB_WARDEN_LISTENING);
                nextSound = now + (most >= 20 ? 60 : 80);
            }
        } else if (someoneNear && now >= nextSound) {
            mob.level.addSound(mob, Sound.MOB_WARDEN_SNIFF);
            nextSound = now + ThreadLocalRandom.current().nextInt(100, 200);
        }
        if (most < 20 && now >= aggressorUntil) {
            roared = false;
        }
    }

    /** Sonic boom: charges for a moment, then hits from a distance. @return true while it is busy with it */
    private boolean wardenSonic(int now, double flat, double dx, double dy, double dz) {
        if (sonicAt > 0) {
            dirX = dirZ = 0;
            if (now >= sonicAt) {
                sonicAt = 0;
                nextSonic = now + 100;
                mob.level.addSound(mob, Sound.MOB_WARDEN_SONIC_BOOM);
                if (flat <= 17 && target != null && isValidTarget(target)) {
                    hurt(target, 10);
                    target.setMotion(new Vector3(dx / flat * 1.2, 0.4, dz / flat * 1.2));
                }
            }
            return true;
        }
        if (now >= nextSonic && targetVisible && flat > 3.5 && flat <= 15) {
            sonicAt = now + 34;
            mob.level.addSound(mob, Sound.MOB_WARDEN_SONIC_CHARGE);
            dirX = dirZ = 0;
            return true;
        }
        return false;
    }

    private void wander(int now) {
        if (now >= nextWander) {
            ThreadLocalRandom random = ThreadLocalRandom.current();
            boolean fleeing = now < fleeUntil;
            nextWander = now + (fleeing ? 20 : random.nextInt(40, 120));
            double[] shore = mob.isInsideOfWater() && profile.move() == Move.GROUND && !DIVERS.contains(mob.getClass())
                    ? findShore() : null;
            if (shore != null) {
                nextWander = now + 20;
                dirX = shore[0];
                dirZ = shore[1];
            } else if (fleeing || random.nextInt(3) == 0) {
                double angle = random.nextDouble() * Math.PI * 2;
                dirX = Math.cos(angle);
                dirZ = Math.sin(angle);
            } else {
                dirX = dirZ = 0;
            }
            dirY = random.nextDouble(-0.4, 0.4);
        }
        // Fliers stay near the ground while idle
        if (profile.move() == Move.FLY && now % 20 == 0) {
            int x = mob.getFloorX();
            int y = mob.getFloorY();
            int z = mob.getFloorZ();
            if (mob.level.getBlock(x, y - 6, z).canPassThrough()) {
                dirY = -0.4;
            }
        }
        if (dirX != 0 || dirZ != 0) {
            face(dirX, dirZ);
            mob.pitch += Math.max(-10, Math.min(10, -mob.pitch));
        } else if (lookAt != null && now < lookUntil && !lookAt.closed && lookAt.isOnline() && lookAt.level == mob.level) {
            look(lookAt.x - mob.x, lookAt.y + lookAt.getEyeHeight() - (mob.y + mob.getEyeHeight()), lookAt.z - mob.z);
        } else {
            mob.pitch += Math.max(-10, Math.min(10, -mob.pitch));
            mob.headYaw = turn(mob.headYaw, mob.yaw, 30);
        }
    }

    /** A land mob in water swims to the nearest bank. @return the unit direction or null when none is near */
    private double[] findShore() {
        double[] best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            for (int distance = 1; distance <= 10; distance++) {
                int x = NukkitMath.floorDouble(mob.x + cos * distance);
                int z = NukkitMath.floorDouble(mob.z + sin * distance);
                if (!mob.level.isChunkLoaded(x >> 4, z >> 4)) {
                    break;
                }
                boolean bank = false;
                for (int y = mob.getFloorY(); y <= mob.getFloorY() + 1 && !bank; y++) {
                    Block feet = mob.level.getBlock(x, y, z);
                    Block below = mob.level.getBlock(x, y - 1, z);
                    bank = !feet.isWater() && feet.canPassThrough() && below.isSolid() && !below.isWater();
                }
                if (bank) {
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = new double[]{cos, sin};
                    }
                    break;
                }
            }
        }
        return best;
    }

    private void shoot(double dx, double dy, double dz) {
        Vector3 aim = new Vector3(dx, dy, dz);
        double distance = aim.length();
        if (distance < 0.001) {
            return;
        }
        double power = "Arrow".equals(profile.projectile()) ? 1.6 : 1.0;
        // Small lift to compensate for gravity
        double lift = "Arrow".equals(profile.projectile()) || "Snowball".equals(profile.projectile())
                || "ThrownPotion".equals(profile.projectile()) ? distance * 0.015 : 0;
        Vector3 motion = aim.normalize().multiply(power).add(0, lift, 0);

        Vector3 start = new Vector3(mob.x + dx / distance * (mob.getWidth() / 2 + 0.4),
                mob.y + mob.getEyeHeight(), mob.z + dz / distance * (mob.getWidth() / 2 + 0.4));
        CompoundTag nbt = Entity.getDefaultNBT(start, motion, (float) motion.yRotFromDirection(), (float) motion.xRotFromDirection());
        if ("ThrownPotion".equals(profile.projectile())) {
            nbt.putShort("PotionId", 23); // harming
        }

        Entity projectile = Entity.createEntity(profile.projectile(), mob.chunk, nbt, mob);
        if (projectile instanceof cn.nukkit.entity.projectile.EntityArrow arrow) {
            // No free arrow farm
            arrow.setPickupMode(cn.nukkit.entity.projectile.EntityArrow.PICKUP_NONE);
        }
        if (projectile instanceof EntityProjectile entityProjectile) {
            if (!new ProjectileLaunchEvent(entityProjectile).call()) {
                projectile.close();
                return;
            }
        }
        if (projectile != null) {
            projectile.spawnToAll();
        }
    }

    private void explode() {
        EntityExplosionPrimeEvent event = new EntityExplosionPrimeEvent(mob, profile.damage());
        if (!event.call()) {
            fuse = 0;
            mob.setDataFlag(Entity.DATA_FLAGS, Entity.DATA_FLAG_IGNITED, false);
            return;
        }
        Explosion explosion = new Explosion(mob, event.getForce(), mob);
        if (event.isBlockBreaking() && mob.level.getGameRules().getBoolean(GameRule.MOB_GRIEFING)) {
            explosion.explodeA();
        }
        explosion.explodeB();
        mob.close();
    }

    private void swing() {
        EntityEventPacket packet = new EntityEventPacket();
        packet.eid = mob.getId();
        packet.event = EntityEventPacket.ARM_SWING;
        Server.broadcastPacket(mob.getViewers().values(), packet);
    }

    private void hurt(Entity victim, float damage) {
        int difficulty = Server.getInstance().getDifficulty().getId();
        if (victim instanceof Player) {
            damage *= difficulty == 1 ? 0.7f : difficulty == 3 ? 1.5f : 1f;
        }
        victim.attack(new EntityDamageByEntityEvent(mob, victim, EntityDamageEvent.DamageCause.ENTITY_ATTACK, damage));
    }

    private boolean canSee(Entity entity) {
        Level level = mob.level;
        double fromY = mob.y + mob.getEyeHeight();
        double dx = entity.x - mob.x;
        double dy = entity.y + entity.getEyeHeight() - fromY;
        double dz = entity.z - mob.z;
        int steps = (int) Math.ceil(Math.sqrt(dx * dx + dy * dy + dz * dz));
        int minY = level.getMinBlockY();
        int maxY = level.getMaxBlockY();
        FullChunk chunk = null;
        int chunkX = Integer.MIN_VALUE;
        int chunkZ = Integer.MIN_VALUE;
        for (int i = 1; i < steps; i++) {
            double t = (double) i / steps;
            int x = NukkitMath.floorDouble(mob.x + dx * t);
            int y = NukkitMath.floorDouble(fromY + dy * t);
            int z = NukkitMath.floorDouble(mob.z + dz * t);
            if (chunk == null || (x >> 4) != chunkX || (z >> 4) != chunkZ) {
                chunkX = x >> 4;
                chunkZ = z >> 4;
                chunk = level.getChunkIfLoaded(chunkX, chunkZ);
                if (chunk == null) {
                    return false; // not loaded
                }
            }
            if (y >= minY && y <= maxY && (FastBlocks.at(chunk, x, y, z) & FastBlocks.SOLID) != 0) {
                return false;
            }
        }
        return true;
    }

    private void face(double dx, double dz) {
        double wanted = Math.toDegrees(Math.atan2(-dx, dz));
        mob.yaw = turn(mob.yaw, wanted, 35); // the body turns gradually, the head a bit faster
        mob.headYaw = turn(mob.headYaw, wanted, 70);
    }

    private void look(double dx, double dy, double dz) {
        double flat = Math.max(Math.sqrt(dx * dx + dz * dz), 0.001);
        mob.headYaw = turn(mob.headYaw, Math.toDegrees(Math.atan2(-dx, dz)), 40);
        double pitch = Math.max(-40, Math.min(40, -Math.toDegrees(Math.atan2(dy, flat))));
        mob.pitch += Math.max(-15, Math.min(15, pitch - mob.pitch));
    }

    private static double turn(double from, double to, double step) {
        double delta = ((to - from) % 360 + 540) % 360 - 180;
        double result = (from + Math.max(-step, Math.min(step, delta))) % 360;
        return result < 0 ? result + 360 : result;
    }

    private static double square(double value) {
        return value * value;
    }

    private boolean isSafeAhead(boolean chasing) {
        int x = NukkitMath.floorDouble(mob.x + dirX * 0.8);
        int y = NukkitMath.floorDouble(mob.y);
        int z = NukkitMath.floorDouble(mob.z + dirZ * 0.8);
        if (!mob.level.isChunkLoaded(x >> 4, z >> 4)) {
            return false;
        }
        for (int down = 0; down <= (chasing ? 4 : 3); down++) {
            Block block = mob.level.getBlock(x, y - down, z);
            if (block instanceof BlockLava || block.getId() == Block.FIRE || block.getId() == Block.CACTUS) {
                return false;
            }
            if (block.isWater()) {
                // land mobs do not stroll into water by themselves, only when chasing
                return chasing || DIVERS.contains(mob.getClass());
            }
            if (!block.canPassThrough()) {
                return true;
            }
        }
        return false;
    }
}
