package cn.nukkit.nativecore;

import cn.nukkit.ruppim.NativeSettings;
import lombok.extern.log4j.Log4j2;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.PriorityQueue;

/**
 * Heavy calculations (cave generation, pathfinding) done in C++ (native/ruppim_native.cpp).
 * If the library is missing for this platform, identical Java code runs instead.
 * Disable the native part with -Druppim.native=false
 */
@Log4j2
public final class RuppimNative {

    /** ceil value of a column that is not dug (heights can be negative, so -1 does not work) */
    public static final int NO_CAVE = -32768;

    private static final boolean AVAILABLE = load();

    private RuppimNative() {
    }

    public static boolean isAvailable() {
        return AVAILABLE;
    }

    /** A* node budget of the Java fallback (no initializer: it is set by load() while the class initialises) */
    private static volatile int maxNodes;

    private static boolean load() {
        NativeSettings settings = NativeSettings.get();
        maxNodes = settings.pathMaxNodes;
        if (!Boolean.parseBoolean(System.getProperty("ruppim.native", "true"))) {
            return false;
        }
        if (!settings.enabled) {
            log.info("Native core is disabled in c++.yml, the Java implementation is used");
            return false;
        }
        if (!settings.libraryPath.isEmpty()) {
            try {
                System.load(Path.of(settings.libraryPath).toAbsolutePath().toString());
                log.info("Native core loaded from {}", settings.libraryPath);
                applyLimits(settings);
                return true;
            } catch (Throwable t) {
                log.warn("Native core could not be loaded from {} ({}), using the bundled one", settings.libraryPath, t.toString());
            }
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String platform;
        String extension;
        if (os.contains("win")) {
            platform = "windows";
            extension = "dll";
        } else if (os.contains("mac")) {
            platform = "macos";
            extension = "dylib";
        } else {
            platform = "linux";
            extension = "so";
        }
        String cpu = arch.contains("aarch64") || arch.contains("arm64") ? "arm64" : "x86_64";
        String resource = "/native/ruppim-" + platform + "-" + cpu + "." + extension;
        try (InputStream in = RuppimNative.class.getResourceAsStream(resource)) {
            if (in == null) {
                log.info("Native core not bundled for {}-{}, using the Java implementation", platform, cpu);
                return false;
            }
            Path file = Files.createTempFile("ruppim-native", "." + extension);
            file.toFile().deleteOnExit();
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            System.load(file.toAbsolutePath().toString());
            log.info("Native core loaded ({}-{})", platform, cpu);
            applyLimits(settings);
            return true;
        } catch (Throwable t) {
            log.warn("Native core failed to load, using the Java implementation: {}", t.toString());
            return false;
        }
    }

    private static void applyLimits(NativeSettings settings) {
        try {
            setLimits0(settings.pathMaxNodes);
        } catch (UnsatisfiedLinkError e) {
            log.warn("The native core is older than the server: the settings of c++.yml are only partly applied");
        }
    }

    /** One line per part: where it runs now (c++.yml: log-status) */
    public static void logStatus() {
        NativeSettings settings = NativeSettings.get();
        if (!settings.logStatus) {
            return;
        }
        log.info("C++ core: {} | pathfinding={}, cavern={}, item-merge={} | batch-merge={}, mob-view-distance={}, mob-ai={}",
                AVAILABLE ? "loaded" : "Java fallback",
                nativeFor("pathfinding") ? "C++" : "Java", nativeFor("cavern") ? "C++" : "Java",
                nativeFor("item-merge") ? "C++" : "Java", settings.batchMerge ? "on" : "off",
                settings.mobViewDistance == 0 ? "off" : settings.mobViewDistance, settings.mobAi ? "on" : "off");
    }

    /** @return true when the part runs in C++ now (the library is loaded and the module is on in c++.yml) */
    public static boolean nativeFor(String module) {
        if (!AVAILABLE) {
            return false;
        }
        NativeSettings settings = NativeSettings.get();
        return switch (module) {
            case "pathfinding" -> settings.pathfinding;
            case "cavern" -> settings.cavern;
            case "item-merge" -> settings.itemMerge;
            default -> true;
        };
    }

    private static native void setLimits0(int maxExpanded);

    private static native int mergeItems0(int n, double[] pos, int[] key, int[] group, int[] count, int[] max,
                                          double radius, int[] outFrom, int[] outTo, int[] outAmount);

    private static native void cavern0(long seed, int chunkX, int chunkZ, int floorY, int margin,
                                       int[] boxes, int[] ceil, byte[] decor, byte[] shell);

    private static native int findPath0(byte[] solid, int w, int h, int d, int sx, int sy, int sz,
                                        int gx, int gy, int gz, int height, int[] out);

    // tick queue (ordered scheduler of block updates), see TickQueue
    static native long queueCreate0();

    static native void queueDestroy0(long handle);

    static native void queueAdd0(long handle, long id, long time, int priority);

    static native boolean queueRemove0(long handle, long id);

    static native long queueNextTime0(long handle);

    static native int queuePop0(long handle, long upTo, long[] out);

    static native int queueSize0(long handle);

    /**
     * Shape of the ancient city cave in one chunk.
     *
     * @param boxes x, z, sizeX, sizeZ, topY for every building piece
     * @param ceil  out, 256 entries (x << 4 | z): top air block of the cave, NO_CAVE = not dug
     * @param decor out, 256 entries: 0 deepslate, 1 sculk, 2 sensor, 3 catalyst, 4 shrieker, 5 lava, 9 inside a building
     * @param shell out, 256 entries: 1 = rock wall of the cave
     */
    public static void cavern(long seed, int chunkX, int chunkZ, int floorY, int margin,
                              int[] boxes, int[] ceil, byte[] decor, byte[] shell) {
        if (nativeFor("cavern")) {
            try {
                cavern0(seed, chunkX, chunkZ, floorY, margin, boxes, ceil, decor, shell);
                return;
            } catch (UnsatisfiedLinkError e) {
                log.warn("Native cavern() is missing, using Java");
            }
        }
        cavernJava(seed, chunkX, chunkZ, floorY, margin, boxes, ceil, decor, shell);
    }

    /**
     * A* over a block snapshot. solid[(y * d + z) * w + x] = 1 for blocked cells.
     *
     * @return number of x,y,z triples written to out (start excluded), or -1 when there is no way
     */
    public static int findPath(byte[] solid, int w, int h, int d, int sx, int sy, int sz,
                               int gx, int gy, int gz, int height, int[] out) {
        if (nativeFor("pathfinding")) {
            try {
                return findPath0(solid, w, h, d, sx, sy, sz, gx, gy, gz, height, out);
            } catch (UnsatisfiedLinkError e) {
                log.warn("Native findPath() is missing, using Java");
            }
        }
        return findPathJava(solid, w, h, d, sx, sy, sz, gx, gy, gz, height, out);
    }

    /**
     * Plan for merging dropped item stacks that lie next to each other (see EntityItem.mergeAll).
     * Items merge when kind and group are equal and every axis differs by at most radius.
     *
     * @param pos x, y, z of every item
     * @return number of moves written to outFrom / outTo / outAmount: items[from] gives amount to items[to]
     */
    public static int mergeItems(int n, double[] pos, int[] key, int[] group, int[] count, int[] max,
                                 double radius, int[] outFrom, int[] outTo, int[] outAmount) {
        if (n < 2) {
            return 0;
        }
        if (nativeFor("item-merge")) {
            try {
                return mergeItems0(n, pos, key, group, count, max, radius, outFrom, outTo, outAmount);
            } catch (UnsatisfiedLinkError e) {
                log.warn("Native mergeItems() is missing, using Java");
            }
        }
        return mergeItemsJava(n, pos, key, group, count, max, radius, outFrom, outTo, outAmount);
    }

    // ---------------------------------------------------------------- Java fallback (same algorithm)

    static int mergeItemsJava(int n, double[] pos, int[] key, int[] group, int[] countIn, int[] max,
                              double radius, int[] outFrom, int[] outTo, int[] outAmount) {
        int maxOut = outFrom.length;
        if (n < 2 || radius <= 0 || maxOut <= 0) {
            return 0;
        }
        int[] count = Arrays.copyOf(countIn, n);
        double cell = Math.max(radius, 0.5);
        HashMap<Long, ArrayList<Integer>> grid = new HashMap<>();
        for (int i = 0; i < n; i++) {
            if (count[i] > 0) {
                grid.computeIfAbsent(cellKey(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2], cell, 0, 0, 0),
                        k -> new ArrayList<>()).add(i);
            }
        }
        ArrayList<Integer> candidates = new ArrayList<>();
        int written = 0;
        for (int i = 0; i < n && written < maxOut; i++) {
            if (count[i] <= 0) {
                continue;
            }
            int free = max[i] - count[i];
            if (free <= 0) {
                continue;
            }
            candidates.clear();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        ArrayList<Integer> list = grid.get(cellKey(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2], cell, dx, dy, dz));
                        if (list == null) {
                            continue;
                        }
                        for (int j : list) {
                            if (j == i || count[j] <= 0 || key[j] != key[i] || group[j] != group[i] || max[j] != max[i]) {
                                continue;
                            }
                            if (Math.abs(pos[j * 3] - pos[i * 3]) > radius || Math.abs(pos[j * 3 + 1] - pos[i * 3 + 1]) > radius
                                    || Math.abs(pos[j * 3 + 2] - pos[i * 3 + 2]) > radius) {
                                continue;
                            }
                            candidates.add(j);
                        }
                    }
                }
            }
            candidates.sort(null);
            for (int j : candidates) {
                if (free <= 0 || written >= maxOut) {
                    break;
                }
                int moved = Math.min(free, count[j]);
                if (moved <= 0) {
                    continue;
                }
                outFrom[written] = j;
                outTo[written] = i;
                outAmount[written] = moved;
                written++;
                count[i] += moved;
                count[j] -= moved;
                free -= moved;
            }
        }
        return written;
    }

    private static long cellKey(double x, double y, double z, double cell, int dx, int dy, int dz) {
        long cx = (long) Math.floor(x / cell) + dx;
        long cy = (long) Math.floor(y / cell) + dy;
        long cz = (long) Math.floor(z / cell) + dz;
        return ((cx & 0x1FFFFFL) << 42) | ((cy & 0x1FFFFFL) << 21) | (cz & 0x1FFFFFL);
    }

    private static long mix(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static long hash2(long seed, int x, int z) {
        return mix(mix(seed ^ ((x & 0xFFFFFFFFL) * 0x632BE59BD9B4E019L)) ^ (z & 0xFFFFFFFFL));
    }

    private static double lattice(long seed, int x, int z) {
        return (hash2(seed, x, z) >>> 11) / 9007199254740992.0;
    }

    private static double noise(long seed, int x, int z, int cell) {
        int x0 = (int) Math.floor((double) x / cell);
        int z0 = (int) Math.floor((double) z / cell);
        double fx = (double) (x - x0 * cell) / cell;
        double fz = (double) (z - z0 * cell) / cell;
        double sx = fx * fx * (3 - 2 * fx);
        double sz = fz * fz * (3 - 2 * fz);
        double a = lattice(seed, x0, z0);
        double b = lattice(seed, x0 + 1, z0);
        double c = lattice(seed, x0, z0 + 1);
        double d = lattice(seed, x0 + 1, z0 + 1);
        double top = a + (b - a) * sx;
        double bottom = c + (d - c) * sx;
        return top + (bottom - top) * sz;
    }

    private static void cavernJava(long seed, int chunkX, int chunkZ, int floorY, int margin,
                                   int[] boxes, int[] ceil, byte[] decor, byte[] shell) {
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int wx = (chunkX << 4) + lx;
                int wz = (chunkZ << 4) + lz;
                double pert = (noise(seed, wx, wz, 7) - 0.5) * 6.0;
                double bestEdge = 1e9;
                double realMin = 1e9;
                int top = floorY;
                for (int i = 0; i + 4 < boxes.length; i += 5) {
                    int bx = boxes[i], bz = boxes[i + 1], sx = boxes[i + 2], sz = boxes[i + 3], bt = boxes[i + 4];
                    int dx = Math.max(0, Math.max(bx - wx, wx - (bx + sx - 1)));
                    int dz = Math.max(0, Math.max(bz - wz, wz - (bz + sz - 1)));
                    double real = Math.sqrt((double) (dx * dx + dz * dz));
                    realMin = Math.min(realMin, real);
                    double d = Math.max(0, real + pert);
                    if (d <= margin) {
                        top = Math.max(top, bt - (int) (d * d / 9.0));
                    }
                    bestEdge = Math.min(bestEdge, d);
                }
                int idx = lx << 4 | lz;
                ceil[idx] = NO_CAVE;
                decor[idx] = 0;
                shell[idx] = 0;
                if (bestEdge <= margin) {
                    int c = top;
                    if (realMin > 0) {
                        c += (int) Math.round((noise(seed + 11, wx, wz, 5) - 0.5) * 4.0);
                        if (realMin > 2 && noise(seed + 23, wx, wz, 3) > 0.83) {
                            c -= 3 + (int) (noise(seed + 29, wx, wz, 2) * 5.0);
                        }
                    }
                    c = Math.max(c, floorY + 3);
                    ceil[idx] = c;
                    if (realMin <= 0) {
                        decor[idx] = 9;
                    } else {
                        double patch = noise(seed + 41, wx, wz, 10);
                        long r = Long.remainderUnsigned(hash2(seed + 47, wx, wz), 1000);
                        if (patch > 0.55) {
                            decor[idx] = (byte) (r < 22 ? 2 : r < 28 ? 3 : r < 32 ? 4 : 1);
                        } else if (realMin > 5 && noise(seed + 53, wx, wz, 14) > 0.78) {
                            decor[idx] = 5;
                        }
                    }
                } else if (bestEdge <= margin + 3) {
                    shell[idx] = 1;
                }
            }
        }
    }

    private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1};
    private static final int[] DZ = {0, 0, 1, -1, 1, -1, 1, -1};

    private static int findPathJava(byte[] solid, int w, int h, int d, int sx, int sy, int sz,
                                    int gx, int gy, int gz, int height, int[] out) {
        if (sx < 0 || sx >= w || sz < 0 || sz >= d || gx < 0 || gx >= w || gz < 0 || gz >= d) {
            return -1;
        }
        int total = w * h * d;
        float[] g = new float[total];
        Arrays.fill(g, 1e30f);
        int[] parent = new int[total];
        Arrays.fill(parent, -1);
        boolean[] closed = new boolean[total];
        PriorityQueue<float[]> open = new PriorityQueue<>((a, b) -> Float.compare(a[0], b[0]));
        int start = (sy * d + sz) * w + sx;
        g[start] = 0;
        open.add(new float[]{heuristic(sx, sy, sz, gx, gy, gz), start});
        int best = start;
        float bestH = heuristic(sx, sy, sz, gx, gy, gz);
        int goal = -1;
        int expanded = 0;
        while (!open.isEmpty() && expanded < maxNodes) {
            int cur = (int) open.poll()[1];
            if (closed[cur]) {
                continue;
            }
            closed[cur] = true;
            expanded++;
            int cx = cur % w;
            int cz = (cur / w) % d;
            int cy = cur / (w * d);
            float hc = heuristic(cx, cy, cz, gx, gy, gz);
            if (hc < bestH) {
                bestH = hc;
                best = cur;
            }
            if (Math.abs(cx - gx) <= 1 && Math.abs(cz - gz) <= 1 && Math.abs(cy - gy) <= 2) {
                goal = cur;
                break;
            }
            for (int k = 0; k < 8; k++) {
                int nx = cx + DX[k];
                int nz = cz + DZ[k];
                if (k >= 4 && (blocked(solid, w, h, d, cx + DX[k], cy, cz) || blocked(solid, w, h, d, cx, cy, cz + DZ[k]))) {
                    continue;
                }
                for (int dy = 1; dy >= -3; dy--) {
                    int ny = cy + dy;
                    if (ny < 1 || ny >= h || !standable(solid, w, h, d, nx, ny, nz, height)) {
                        continue;
                    }
                    if (dy == 1 && blocked(solid, w, h, d, cx, cy + height, cz)) {
                        continue;
                    }
                    int nid = (ny * d + nz) * w + nx;
                    if (closed[nid]) {
                        break;
                    }
                    float cost = g[cur] + (k >= 4 ? 1.41f : 1.0f) + (dy != 0 ? 0.5f : 0.0f);
                    if (cost < g[nid]) {
                        g[nid] = cost;
                        parent[nid] = cur;
                        open.add(new float[]{cost + heuristic(nx, ny, nz, gx, gy, gz), nid});
                    }
                    break;
                }
            }
        }
        int end = goal >= 0 ? goal : best;
        if (end == start) {
            return -1;
        }
        int[] chain = new int[total > 4096 ? 4096 : total];
        int length = 0;
        for (int c = end; c != -1 && c != start && length < chain.length; c = parent[c]) {
            chain[length++] = c;
        }
        int count = Math.min(length, out.length / 3);
        for (int i = 0; i < count; i++) {
            int c = chain[length - 1 - i];
            out[i * 3] = c % w;
            out[i * 3 + 1] = c / (w * d);
            out[i * 3 + 2] = (c / w) % d;
        }
        return count;
    }

    private static float heuristic(int x, int y, int z, int gx, int gy, int gz) {
        float dx = Math.abs(x - gx);
        float dz = Math.abs(z - gz);
        float dy = Math.abs(y - gy);
        return Math.max(dx, dz) + 0.41f * Math.min(dx, dz) + dy * 0.5f;
    }

    private static boolean blocked(byte[] solid, int w, int h, int d, int x, int y, int z) {
        return x < 0 || y < 0 || z < 0 || x >= w || y >= h || z >= d || solid[(y * d + z) * w + x] != 0;
    }

    private static boolean standable(byte[] solid, int w, int h, int d, int x, int y, int z, int height) {
        for (int i = 0; i < height; i++) {
            if (blocked(solid, w, h, d, x, y + i, z)) {
                return false;
            }
        }
        return y >= 1 && solid[((y - 1) * d + z) * w + x] == 1;
    }
}
