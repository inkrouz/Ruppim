package cn.nukkit.entity.ai;

import cn.nukkit.block.Block;
import cn.nukkit.block.BlockLava;
import cn.nukkit.level.format.FullChunk;
import it.unimi.dsi.fastutil.ints.Int2ByteMap;
import it.unimi.dsi.fastutil.ints.Int2ByteMaps;
import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;

/**
 * Fast read-only access to blocks for the mob AI. It reads the packed block id straight from the chunk and does
 * not create a Block object per cell (Level#getBlock does), the "solid / hazard" class of every block state is
 * computed once and cached. Chunk sections are read under their own read lock, so a snapshot can be built on a
 * worker thread.
 */
final class FastBlocks {
    static final int SOLID = 1;
    /** lava, fire, cactus: cannot be entered and is not a floor */
    static final int HAZARD = 2;

    private static final Int2ByteMap CACHE;

    static {
        Int2ByteOpenHashMap map = new Int2ByteOpenHashMap();
        map.defaultReturnValue((byte) -1);
        CACHE = Int2ByteMaps.synchronize(map);
    }

    private static volatile boolean failureLogged;

    private FastBlocks() {
    }

    /** @return SOLID / HAZARD bits of a packed block id (id << DATA_BITS | data) */
    static int classify(int fullId) {
        if (fullId < 0) {
            return SOLID; // state outside of the packed range: not walkable for the AI
        }
        byte known = CACHE.get(fullId);
        if (known >= 0) {
            return known;
        }
        int flags = 0;
        try {
            Block block = Block.get(fullId >>> Block.DATA_BITS, fullId & Block.DATA_MASK);
            if (block instanceof BlockLava || block.getId() == Block.FIRE || block.getId() == Block.CACTUS) {
                flags |= HAZARD;
            }
            if (block.isSolid()) {
                flags |= SOLID;
            }
        } catch (Throwable t) {
            return SOLID; // not cached, tried again next time
        }
        CACHE.put(fullId, (byte) flags);
        return flags;
    }

    /** Class of one block; x and z are world coordinates, the chunk must be the one that holds them. */
    static int at(FullChunk chunk, int x, int y, int z) {
        return classify(chunk.getFullBlock(x & 0xF, y, z & 0xF, 0));
    }

    /**
     * Collision map for the path search: 0 free, 1 solid, 2 hazard. Not loaded chunks count as solid.
     * Safe to call from a worker thread. @return null when the chunks changed under the read (nothing is lost,
     * the mob simply asks for a new path later)
     */
    static byte[] snapshot(FullChunk[] grid, int gridX, int gridZ, int gridW,
                           int ox, int oy, int oz, int w, int h, int d, int minY, int maxY) {
        try {
            byte[] solid = new byte[w * h * d];
            int lastFull = Integer.MIN_VALUE;
            int lastFlags = 0;
            for (int z = 0; z < d; z++) {
                int wz = oz + z;
                int row = ((wz >> 4) - gridZ) * gridW;
                for (int x = 0; x < w; x++) {
                    int wx = ox + x;
                    FullChunk chunk = grid[row + (wx >> 4) - gridX];
                    for (int y = 0; y < h; y++) {
                        int index = (y * d + z) * w + x;
                        if (chunk == null) {
                            solid[index] = 1;
                            continue;
                        }
                        int wy = oy + y;
                        if (wy < minY || wy > maxY) {
                            continue;
                        }
                        int full = chunk.getFullBlock(wx & 0xF, wy, wz & 0xF, 0);
                        int flags;
                        if (full == lastFull) {
                            flags = lastFlags;
                        } else {
                            flags = classify(full);
                            lastFull = full;
                            lastFlags = flags;
                        }
                        solid[index] = (byte) ((flags & HAZARD) != 0 ? 2 : (flags & SOLID) != 0 ? 1 : 0);
                    }
                }
            }
            return solid;
        } catch (Throwable t) {
            if (!failureLogged) {
                failureLogged = true;
                cn.nukkit.Server.getInstance().getLogger().warning(
                        "Ruppim: path snapshot failed (" + t + "). If this repeats, set mob-ai.async-snapshot: false in c++.yml");
            }
            return null;
        }
    }
}
