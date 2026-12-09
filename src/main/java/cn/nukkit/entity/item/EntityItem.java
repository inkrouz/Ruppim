package cn.nukkit.entity.item;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockLiquid;
import cn.nukkit.entity.Entity;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.entity.EntityDamageEvent.DamageCause;
import cn.nukkit.event.entity.ItemDespawnEvent;
import cn.nukkit.event.entity.ItemSpawnEvent;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.math.AxisAlignedBB;
import cn.nukkit.math.SimpleAxisAlignedBB;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.NBTIO;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.nbt.tag.ListTag;
import cn.nukkit.network.protocol.AddItemEntityPacket;
import cn.nukkit.network.protocol.DataPacket;
import cn.nukkit.network.protocol.EntityEventPacket;
import cn.nukkit.nativecore.RuppimNative;
import cn.nukkit.ruppim.Optimization;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * @author MagicDroidX
 */
public class EntityItem extends Entity {

    public static final int NETWORK_ID = 64;

    @Setter
    @Getter
    protected String owner;

    @Setter
    @Getter
    protected String thrower;

    @Getter
    protected Item item;

    @Setter
    @Getter
    protected int pickupDelay;

    protected boolean floatsInLava;

    /** ticks the item has been lying still on the ground in a row */
    private int restTicks;

    public EntityItem(FullChunk chunk, CompoundTag nbt) {
        super(chunk, nbt);
    }

    @Override
    public int getNetworkId() {
        return NETWORK_ID;
    }

    @Override
    public float getWidth() {
        return 0.25f;
    }

    @Override
    public float getLength() {
        return 0.25f;
    }

    @Override
    public float getHeight() {
        return 0.25f;
    }

    @Override
    public float getGravity() {
        return 0.04f;
    }

    @Override
    public float getDrag() {
        return 0.02f;
    }

    @Override
    protected float getBaseOffset() {
        return 0.125f;
    }

    @Override
    public boolean canCollide() {
        return false;
    }

    @Override
    protected void initEntity() {
        super.initEntity();

        this.setMaxHealth(5);
        this.setHealth(this.namedTag.getShort("Health"));

        if (this.namedTag.contains("Age")) {
            this.age = this.namedTag.getShort("Age");
        }

        if (this.namedTag.contains("PickupDelay")) {
            this.pickupDelay = this.namedTag.getShort("PickupDelay");
        }

        if (this.namedTag.contains("Owner")) {
            this.owner = this.namedTag.getString("Owner");
        }

        if (this.namedTag.contains("Thrower")) {
            this.thrower = this.namedTag.getString("Thrower");
        }

        if (!this.namedTag.contains("Item")) {
            this.close();
            return;
        }

        this.item = NBTIO.getItemHelper(this.namedTag.getCompound("Item"));


        if (item.isLavaResistant()) {
            this.fireProof = true;
            this.floatsInLava = true;
        }

        new ItemSpawnEvent(this).call();
    }

    @Override
    public boolean attack(EntityDamageEvent source) {
        DamageCause cause = source.getCause();
        if ((cause == DamageCause.VOID || cause == DamageCause.CONTACT || cause == DamageCause.FIRE_TICK
                || (cause == DamageCause.ENTITY_EXPLOSION || cause == DamageCause.BLOCK_EXPLOSION) && !this.isInsideOfWater()
                && (this.item == null || this.item.getId() != Item.NETHER_STAR)) && super.attack(source)) {
            if (this.item == null || this.isAlive()) {
                return true;
            }
            int id = this.item.getId();
            if (id != Item.SHULKER_BOX && id != Item.UNDYED_SHULKER_BOX) {
                return true;
            }
            CompoundTag nbt = this.item.getNamedTag();
            if (nbt == null) {
                return true;
            }
            ListTag<CompoundTag> items = nbt.getList("Items", CompoundTag.class);
            for (int i = 0; i < items.size(); i++) {
                CompoundTag itemTag = items.get(i);
                Item item = NBTIO.getItemHelper(itemTag);
                if (item.isNull()) {
                    continue;
                }
                this.level.dropItem(this, item);
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean onUpdate(int currentTick) {
        if (this.closed) {
            return false;
        }

        int tickDiff = currentTick - this.lastUpdate;

        if (tickDiff <= 0 && !this.justCreated) {
            return true;
        }

        this.lastUpdate = currentTick;

        if (!this.fireProof && this.isInsideOfFire()) {
            this.close();
            return true;
        }

        boolean hasUpdate = this.entityBaseTick(tickDiff);

        if (this.isAlive()) {
            //Entity[] e = null;

            if (this.pickupDelay > 0 && this.pickupDelay < 32767) {
                this.pickupDelay -= tickDiff;
                if (this.pickupDelay < 0) {
                    this.pickupDelay = 0;
                }
            }/* else {
                e = this.getLevel().getNearbyEntities(getBoundingBox().grow(1, 1, 1), this, false);
                for (Entity entity : e) {
                    if (entity.isPlayer) {
                        if (((Player) entity).pickupEntity(this, true)) {
                            if (this.timing != null) this.timing.stopTiming();
                            return true;
                        }
                    }
                }
            }*/

            if (this.age > 6000) {
                ItemDespawnEvent ev = new ItemDespawnEvent(this);
                if (!ev.call()) {
                    this.age = 0;
                } else {
                    this.close();
                    return true;
                }
            }

            if (this.age % 200 == 0 && this.onGround) {
                this.mergeNearby();
            }

            this.updateLiquidMovement();

            if (this.checkObstruction(this.x, this.y, this.z)) {
                hasUpdate = true;
            }

            double beforeX = this.x;
            double beforeY = this.y;
            double beforeZ = this.z;
            this.move(this.motionX, this.motionY, this.motionZ);

            double friction = 1 - this.getDrag();

            Block block = this.getLevel().getBlock(this.getFloorX(), (int) Math.floor(this.y - 1), this.getFloorZ());
            if ((this.onGround || block instanceof BlockLiquid)
                    && (Math.abs(this.motionX) > 0.00001 || Math.abs(this.motionZ) > 0.00001)) {
                double frictionFactor;
                if (block instanceof BlockLiquid) {
                    frictionFactor = 0.8;
                } else {
                    frictionFactor = block.getFrictionFactor();
                }
                friction *= frictionFactor;
            }

            this.motionX *= friction;
            this.motionY *= 1 - this.getDrag();
            this.motionZ *= friction;

            if (this.onGround) {
                this.motionY *= -0.5;
            }

            this.updateMovement();

            boolean still = this.onGround && Math.abs(this.x - beforeX) < 1.0E-5 && Math.abs(this.y - beforeY) < 1.0E-5
                    && Math.abs(this.z - beforeZ) < 1.0E-5;
            this.restTicks = still ? this.restTicks + 1 : 0;
            if (this.restTicks == 2) {
                // the item has just landed: join the stack lying next to it (a resting item is not ticked any more)
                this.mergeNearby();
            }
        }

        return hasUpdate || !this.onGround || Math.abs(this.motionX) > 0.00001 || Math.abs(this.motionY) > 0.00001 || Math.abs(this.motionZ) > 0.00001;
    }

    private boolean sameOrigin(EntityItem other) {
        return Objects.equals(this.owner, other.owner) && Objects.equals(this.thrower, other.thrower);
    }

    private boolean canMerge() {
        return !this.closed && this.isAlive() && this.item != null && this.pickupDelay <= 10;
    }

    /** Tells the clients that see this item its new amount. */
    private void sendCount() {
        EntityEventPacket packet = new EntityEventPacket();
        packet.eid = getId();
        packet.data = this.item.getCount();
        packet.event = EntityEventPacket.MERGE_ITEMS;
        Server.broadcastPacket(this.getViewers().values(), packet);
    }

    /**
     * Merges the resting items of a world in one pass. The plan (who gives how much to whom) is made by the
     * C++ core (RuppimNative.mergeItems); every move is checked again here before it is applied.
     *
     * @param maxItems at most this many items of the world are looked at
     * @return the number of stacks that disappeared
     */
    public static int mergeAll(Level level, int maxItems) {
        double radius = Optimization.itemMergeRadius();
        if (radius <= 0) {
            return 0;
        }
        List<EntityItem> items = new ArrayList<>();
        for (Entity entity : level.getEntities()) {
            if (entity instanceof EntityItem e && e.canMerge() && e.isOnGround() && e.item.getCount() > 0) {
                items.add(e);
                if (items.size() >= maxItems) {
                    break;
                }
            }
        }
        int n = items.size();
        if (n < 2) {
            return 0;
        }
        double[] pos = new double[n * 3];
        int[] key = new int[n];
        int[] group = new int[n];
        int[] count = new int[n];
        int[] max = new int[n];
        for (int i = 0; i < n; i++) {
            EntityItem e = items.get(i);
            Item item = e.item;
            pos[i * 3] = e.x;
            pos[i * 3 + 1] = e.y;
            pos[i * 3 + 2] = e.z;
            key[i] = 31 * (31 * item.getId() + item.getDamage()) + Arrays.hashCode(item.getCompoundTag());
            group[i] = Objects.hash(e.owner, e.thrower);
            count[i] = item.getCount();
            max[i] = item.getMaxStackSize();
        }
        int cap = Math.min(n * 4, 40000);
        int[] from = new int[cap];
        int[] to = new int[cap];
        int[] amount = new int[cap];
        int moves = RuppimNative.mergeItems(n, pos, key, group, count, max, radius, from, to, amount);

        Set<EntityItem> changed = new LinkedHashSet<>();
        int removed = 0;
        for (int m = 0; m < moves; m++) {
            EntityItem target = items.get(to[m]);
            EntityItem source = items.get(from[m]);
            // the plan was made from a snapshot: everything is checked once more
            if (target == source || !target.canMerge() || !source.canMerge() || !target.sameOrigin(source)
                    || !source.item.equals(target.item, true, true)) {
                continue;
            }
            int moved = Math.min(Math.min(amount[m], target.item.getMaxStackSize() - target.item.getCount()),
                    source.item.getCount());
            if (moved <= 0) {
                continue;
            }
            target.item.setCount(target.item.getCount() + moved);
            if (moved == source.item.getCount()) {
                source.item.setCount(0);
                source.close();
                changed.remove(source);
                removed++;
            } else {
                source.item.setCount(source.item.getCount() - moved);
                changed.add(source);
            }
            changed.add(target);
        }
        for (EntityItem e : changed) {
            if (!e.closed) {
                e.sendCount();
            }
        }
        return removed;
    }

    /** Pulls the same items lying next to this one into this stack (as far as the stack size allows). */
    private void mergeNearby() {
        double radius = Optimization.itemMergeRadius();
        if (radius <= 0 || !this.canMerge()) {
            return;
        }
        int max = this.item.getMaxStackSize();
        if (this.item.getCount() >= max) {
            return;
        }
        boolean changed = false;
        for (Entity entity : this.getLevel().getNearbyEntities(this.getBoundingBox().grow(radius, radius, radius), this, false)) {
            if (!(entity instanceof EntityItem other) || !other.canMerge() || !other.isOnGround() || !this.sameOrigin(other)) {
                continue;
            }
            if (!other.item.equals(this.item, true, true)) {
                continue;
            }
            int free = max - this.item.getCount();
            int moved = Math.min(free, other.item.getCount());
            if (moved <= 0) {
                break;
            }
            this.item.setCount(this.item.getCount() + moved);
            if (moved == other.item.getCount()) {
                other.item.setCount(0);
                other.close();
            } else {
                other.item.setCount(other.item.getCount() - moved);
                other.sendCount();
            }
            changed = true;
            if (this.item.getCount() >= max) {
                break;
            }
        }
        if (changed) {
            this.sendCount();
        }
    }

    /**
     * A new natural drop joins a stack that is already lying near the place instead of becoming a new entity.
     *
     * @param item the dropped item, its count is reduced by what was merged
     * @return true if the whole item was merged and nothing has to be spawned
     */
    public static boolean mergeDrop(Level level, Vector3 source, Item item) {
        double radius = Optimization.itemMergeRadius();
        if (radius <= 0 || item.getCount() <= 0) {
            return false;
        }
        AxisAlignedBB area = new SimpleAxisAlignedBB(source.x - radius, source.y - radius, source.z - radius,
                source.x + radius, source.y + radius, source.z + radius);
        int max = item.getMaxStackSize();
        for (Entity entity : level.getNearbyEntities(area)) {
            if (!(entity instanceof EntityItem target) || target.closed || !target.isAlive() || target.item == null
                    || target.owner != null || target.thrower != null || target.pickupDelay >= 32767) {
                continue;
            }
            if (!target.item.equals(item, true, true)) {
                continue;
            }
            int moved = Math.min(max - target.item.getCount(), item.getCount());
            if (moved <= 0) {
                continue;
            }
            target.item.setCount(target.item.getCount() + moved);
            item.setCount(item.getCount() - moved);
            target.sendCount();
            if (item.getCount() <= 0) {
                return true;
            }
        }
        return false;
    }

    /** Players only get the items near them (Optimization: item-view-distance), far ones cost them no FPS. */
    @Override
    public void spawnTo(Player player) {
        int view = Optimization.itemViewDistance();
        if (view > 0 && player.getLevel() == this.getLevel() && this.distanceSquared(player) > (double) view * view) {
            return;
        }
        super.spawnTo(player);
    }

    /** Shows and hides the items around the player; called for every player about once a second. */
    public static void updateViews(Player player) {
        int view = Optimization.itemViewDistance();
        Level level = player.getLevel();
        if (view <= 0 || level == null || !player.isConnected()) {
            return;
        }
        double near = (double) view * view;
        double far = (double) (view + 8) * (view + 8);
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
                    if (!(entity instanceof EntityItem) || entity.closed || !entity.isAlive()) {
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

    private void updateLiquidMovement() {
        Block block = level.getBlock((int) x, (int) boundingBox.getMaxY(), (int) z);
        if (block.isLiquidSource()) {
            //item is fully in liquid
            motionY -= getGravity() * -0.015;
            return;
        }

        Block floor = getLevelBlock();
        if (floor.isLiquidSource() || (floor = level.getBlock(floor, 1)).isLiquidSource()) {
            double height = floor.y + 1 - ((BlockLiquid) floor).getFluidHeightPercent() - 0.1111111;
            if (this.getEyeY() < height) {
                //item is going up in liquid, don't let it go back down too fast
                motionY = getGravity() - 0.06;
                return;
            }
        }

        //item is not in liquid
        motionY -= getGravity();
    }

    @Override
    public void saveNBT() {
        super.saveNBT();
        if (this.item != null) { // Yes, a item can be null... I don't know what causes this, but it can happen.
            this.namedTag.putCompound("Item", NBTIO.putItemHelper(this.item, -1, true));
            this.namedTag.putShort("Health", (int) this.getHealth());
            this.namedTag.putShort("Age", this.age);
            this.namedTag.putShort("PickupDelay", this.pickupDelay);
            if (this.owner != null) {
                this.namedTag.putString("Owner", this.owner);
            }

            if (this.thrower != null) {
                this.namedTag.putString("Thrower", this.thrower);
            }
        }
    }

    @Override
    public String getName() {
        return this.hasCustomName() ? this.getNameTag() : (this.item.hasCustomName() ? this.item.getCustomName() : this.item.getName());
    }

    @Override
    public boolean canCollideWith(Entity entity) {
        return false;
    }

    @Override
    public DataPacket createAddEntityPacket() {
        AddItemEntityPacket addEntity = new AddItemEntityPacket();
        addEntity.entityUniqueId = this.getId();
        addEntity.entityRuntimeId = this.getId();
        addEntity.x = (float) this.x;
        addEntity.y = (float) this.y + this.getBaseOffset();
        addEntity.z = (float) this.z;
        addEntity.speedX = (float) this.motionX;
        addEntity.speedY = (float) this.motionY;
        addEntity.speedZ = (float) this.motionZ;
        addEntity.metadata = this.dataProperties.clone();
        addEntity.item = this.item;
        return addEntity;
    }

    @Override
    public boolean entityBaseTick(int tickDiff) {
        this.collisionBlocks = null;
        this.justCreated = false;

        if (!this.isAlive()) {
            this.despawnFromAll();
            this.close();
            return false;
        }

        boolean hasUpdate = false;

        this.checkBlockCollision();

        if (this.y <= (level.getMinBlockY() - 16) && this.isAlive()) {
            this.attack(new EntityDamageEvent(this, DamageCause.VOID, 10));
            hasUpdate = true;
        }

        if (this.fireTicks > 0) {
            if (this.fireProof) {
                this.fireTicks -= tickDiff << 2;
                if (this.fireTicks < 0) {
                    this.fireTicks = 0;
                }
            } else {
                if ((this.fireTicks % 20) == 0 || tickDiff > 20) {
                    this.attack(new EntityDamageEvent(this, DamageCause.FIRE_TICK, 1));
                }
                this.fireTicks -= tickDiff;
            }
            if (this.fireTicks <= 0) {
                this.extinguish();
            } else if (!this.fireProof) {
                this.setDataFlag(DATA_FLAGS, DATA_FLAG_ONFIRE, true);
                hasUpdate = true;
            }
        }

        if (this.noDamageTicks > 0) {
            this.noDamageTicks -= tickDiff;
            if (this.noDamageTicks < 0) {
                this.noDamageTicks = 0;
            }
        }

        this.age += tickDiff;
        return hasUpdate;
    }
}
