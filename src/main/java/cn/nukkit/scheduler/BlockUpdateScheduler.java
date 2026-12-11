package cn.nukkit.scheduler;

import cn.nukkit.block.Block;
import cn.nukkit.level.Level;
import cn.nukkit.level.util.BlockUpdateEntry;
import cn.nukkit.math.AxisAlignedBB;
import cn.nukkit.math.SimpleAxisAlignedBB;
import cn.nukkit.math.Vector3;
import cn.nukkit.nativecore.TickQueue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Scheduler of block updates (redstone, pistons, water, crops...).
 * <ul>
 *   <li>Order is deterministic: (tick, priority, order of scheduling), like in vanilla. The old version kept the
 *   updates of one tick in a hash set, so contraptions could behave differently from run to run.</li>
 *   <li>The ordered queue itself is C++ (TickQueue) when the native core is loaded.</li>
 *   <li>contains / cancel are O(1) instead of a walk through every scheduled tick.</li>
 *   <li>Lag safe: time is the game tick, a stall of the machine only delays everything evenly. After a stall the
 *   missed ticks are replayed in order, and one tick never runs more than MAX_PER_TICK updates - the rest moves to
 *   the next tick in the same order, so a lag spike cannot snowball.</li>
 * </ul>
 * Disable the per tick limit with -Druppim.maxblockupdates=0
 */
public class BlockUpdateScheduler {

    private static final int MAX_PER_TICK = Integer.getInteger("ruppim.maxblockupdates", 65536);

    private record Key(int x, int y, int z, int layer, int blockId) {
    }

    private final Level level;
    private long lastTick;
    private final TickQueue queue = new TickQueue();
    private final Map<Long, BlockUpdateEntry> byId = new HashMap<>();
    private final Map<Key, BlockUpdateEntry> index = new HashMap<>();

    // keys of the batch that is being performed right now
    private volatile Set<Key> pendingUpdates;

    public BlockUpdateScheduler(Level level, long currentTick) {
        this.level = level;
        this.lastTick = currentTick;
    }

    private static Key keyOf(Vector3 pos, Block block) {
        return new Key(pos.getFloorX(), pos.getFloorY(), pos.getFloorZ(), block.layer, block.getId());
    }

    public void tick(long currentTick) {
        // Runs once per game tick, more often only when ticks were skipped
        while (true) {
            long next = queue.nextTime();
            if (next > currentTick) {
                break;
            }
            perform(next);
        }
        lastTick = Math.max(lastTick, currentTick);
    }

    private void perform(long tick) {
        List<BlockUpdateEntry> batch = new ArrayList<>();
        long[] ids = new long[1024];
        int count;
        // new updates scheduled from here on land in the following tick
        lastTick = Math.max(lastTick, tick);
        while ((count = queue.pop(tick, ids)) > 0) {
            synchronized (this) {
                for (int i = 0; i < count; i++) {
                    BlockUpdateEntry entry = byId.remove(ids[i]);
                    if (entry != null) {
                        index.remove(keyOf(entry.pos, entry.block));
                        batch.add(entry);
                    }
                }
            }
        }
        if (batch.isEmpty()) {
            return;
        }

        int limit = MAX_PER_TICK > 0 ? Math.min(MAX_PER_TICK, batch.size()) : batch.size();
        try {
            Set<Key> keys = new HashSet<>(batch.size() * 2);
            for (BlockUpdateEntry entry : batch) {
                keys.add(keyOf(entry.pos, entry.block));
            }
            pendingUpdates = keys;
            for (int i = 0; i < limit; i++) {
                BlockUpdateEntry entry = batch.get(i);
                try {
                    if (level.isAreaLoaded(new SimpleAxisAlignedBB(entry.pos, entry.pos))) {
                        Block block = level.getBlock(entry.pos, entry.block.layer);
                        if (Block.equals(block, entry.block, false)) {
                            block.onUpdate(Level.BLOCK_UPDATE_SCHEDULED);
                        }
                    } else {
                        level.scheduleUpdate(entry.block, entry.pos, 0);
                    }
                } catch (Throwable t) {
                    // one broken block must not drop the rest of the tick
                    level.getServer().getLogger().logException(t instanceof Exception e ? e : new RuntimeException(t));
                }
            }
        } finally {
            pendingUpdates = null;
        }

        // over the limit: keep the order and run the rest in the next tick
        for (int i = limit; i < batch.size(); i++) {
            BlockUpdateEntry entry = batch.get(i);
            entry.delay = tick + 1;
            add(entry);
        }
    }

    public Set<BlockUpdateEntry> getPendingBlockUpdates(AxisAlignedBB boundingBox) {
        Set<BlockUpdateEntry> set = new HashSet<>();
        List<BlockUpdateEntry> all;
        synchronized (this) {
            all = new ArrayList<>(byId.values());
        }
        for (BlockUpdateEntry update : all) {
            Vector3 pos = update.pos;
            if (pos.getX() >= boundingBox.getMinX() && pos.getX() < boundingBox.getMaxX() &&
                    pos.getZ() >= boundingBox.getMinZ() && pos.getZ() < boundingBox.getMaxZ()) {
                set.add(update);
            }
        }
        return set;
    }

    public boolean isBlockTickPending(Vector3 pos, Block block) {
        Set<Key> tmp = pendingUpdates;
        if (tmp == null || tmp.isEmpty()) {
            return false;
        }
        return tmp.contains(keyOf(pos, block));
    }

    private long getMinTime(BlockUpdateEntry entry) {
        return Math.max(entry.delay, lastTick + 1);
    }

    public void add(BlockUpdateEntry entry) {
        Key key = keyOf(entry.pos, entry.block);
        synchronized (this) {
            if (index.containsKey(key)) {
                return; // already scheduled
            }
            index.put(key, entry);
            byId.put(entry.id, entry);
            queue.add(entry.id, getMinTime(entry), entry.priority);
        }
    }

    public boolean contains(BlockUpdateEntry entry) {
        synchronized (this) {
            return index.containsKey(keyOf(entry.pos, entry.block));
        }
    }

    public boolean remove(BlockUpdateEntry entry) {
        synchronized (this) {
            BlockUpdateEntry found = index.remove(keyOf(entry.pos, entry.block));
            if (found == null) {
                return false;
            }
            byId.remove(found.id);
            queue.remove(found.id);
            return true;
        }
    }

    @Deprecated
    public boolean remove(Vector3 pos) {
        synchronized (this) {
            for (BlockUpdateEntry entry : new ArrayList<>(byId.values())) {
                if (entry.pos.equals(pos)) {
                    index.remove(keyOf(entry.pos, entry.block));
                    byId.remove(entry.id);
                    queue.remove(entry.id);
                    return true;
                }
            }
        }
        return false;
    }
}
