// Ruppim native core: heavy calculations that run off the Java heap.
//  - cavern(): shape of the ancient city cave (ceiling, sculk, lava, walls) for one chunk
//  - findPath(): A* on a block snapshot for mob AI
//  - tick queue: ordered scheduler of block updates (redstone, pistons, water...) sorted by (tick, priority, id)
// The Java side (RuppimNative) has an identical fallback, so the server also runs without this library.
#include <jni.h>
#include <cstdint>
#include <cmath>
#include <vector>
#include <queue>
#include <algorithm>
#include <atomic>
#include "ruppim_items.hpp"
#include <set>
#include <unordered_map>
#include <mutex>
#include <limits>

namespace {

inline uint64_t mix(uint64_t z) {
    z += 0x9E3779B97F4A7C15ULL;
    z = (z ^ (z >> 30)) * 0xBF58476D1CE4E5B9ULL;
    z = (z ^ (z >> 27)) * 0x94D049BB133111EBULL;
    return z ^ (z >> 31);
}

inline uint64_t hash2(int64_t seed, int x, int z) {
    return mix(mix((uint64_t) seed ^ ((uint64_t) (uint32_t) x * 0x632BE59BD9B4E019ULL)) ^ (uint64_t) (uint32_t) z);
}

inline double lattice(int64_t seed, int x, int z) {
    return (double) (hash2(seed, x, z) >> 11) / 9007199254740992.0; // [0,1)
}

// value noise in [0,1) with the given cell size
double noise(int64_t seed, int x, int z, int cell) {
    int x0 = (int) std::floor((double) x / cell);
    int z0 = (int) std::floor((double) z / cell);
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

// A* node budget, set from c++.yml (mob-ai.path-max-nodes)
std::atomic<int> g_maxExpanded{4000};

// Ordered queue of scheduled block updates. Order is (time, priority, id): same tick -> lower priority value first,
// then the order in which the updates were scheduled. This keeps redstone contraptions deterministic.
struct TickQueue {
    struct Key {
        int64_t time;
        int32_t priority;
        int64_t id;
        bool operator<(const Key& o) const {
            if (time != o.time) return time < o.time;
            if (priority != o.priority) return priority < o.priority;
            return id < o.id;
        }
    };
    std::mutex lock;
    std::set<Key> ordered;
    std::unordered_map<int64_t, Key> byId;
};

} // namespace

extern "C" {

// boxes: x, z, sizeX, sizeZ, top  (5 ints per piece)
// ceil[256]: top air block of the cave in this column, or -32768 when the column is not dug
// decor[256]: 0 deepslate, 1 sculk, 2 sensor, 3 catalyst, 4 shrieker, 5 lava, 9 inside a building
// shell[256]: 1 = rock wall of the cave, to be turned into deepslate
JNIEXPORT void JNICALL Java_cn_nukkit_nativecore_RuppimNative_cavern0(
        JNIEnv* env, jclass, jlong seed, jint chunkX, jint chunkZ, jint floorY, jint margin,
        jintArray boxesArr, jintArray ceilArr, jbyteArray decorArr, jbyteArray shellArr) {
    jint n = env->GetArrayLength(boxesArr);
    std::vector<jint> boxes(n);
    env->GetIntArrayRegion(boxesArr, 0, n, boxes.data());
    jint ceilOut[256];
    jbyte decorOut[256];
    jbyte shellOut[256];

    for (int lx = 0; lx < 16; lx++) {
        for (int lz = 0; lz < 16; lz++) {
            int wx = (chunkX << 4) + lx;
            int wz = (chunkZ << 4) + lz;
            double pert = (noise(seed, wx, wz, 7) - 0.5) * 6.0;
            double bestEdge = 1e9;
            double realMin = 1e9;
            int top = floorY;
            for (int i = 0; i + 4 < n; i += 5) {
                int bx = boxes[i], bz = boxes[i + 1], sx = boxes[i + 2], sz = boxes[i + 3], bt = boxes[i + 4];
                int dx = std::max(0, std::max(bx - wx, wx - (bx + sx - 1)));
                int dz = std::max(0, std::max(bz - wz, wz - (bz + sz - 1)));
                double real = std::sqrt((double) (dx * dx + dz * dz));
                realMin = std::min(realMin, real);
                double d = real + pert;
                if (d < 0) d = 0;
                if (d <= margin) {
                    int c = bt - (int) (d * d / 9.0);
                    top = std::max(top, c);
                }
                bestEdge = std::min(bestEdge, d);
            }
            int idx = lx << 4 | lz;
            ceilOut[idx] = -32768;
            decorOut[idx] = 0;
            shellOut[idx] = 0;
            if (bestEdge <= margin) {
                int c = top;
                if (realMin > 0) {
                    c += (int) std::lround((noise(seed + 11, wx, wz, 5) - 0.5) * 4.0);
                    // stalactites: columns of rock hanging from the roof
                    if (realMin > 2 && noise(seed + 23, wx, wz, 3) > 0.83) {
                        c -= 3 + (int) (noise(seed + 29, wx, wz, 2) * 5.0);
                    }
                }
                if (c < floorY + 3) c = floorY + 3;
                ceilOut[idx] = c;
                if (realMin <= 0) {
                    decorOut[idx] = 9;
                } else {
                    double patch = noise(seed + 41, wx, wz, 10);
                    uint64_t r = hash2(seed + 47, wx, wz) % 1000;
                    if (patch > 0.55) {
                        if (r < 22) decorOut[idx] = 2;
                        else if (r < 28) decorOut[idx] = 3;
                        else if (r < 32) decorOut[idx] = 4;
                        else decorOut[idx] = 1;
                    } else if (realMin > 5 && noise(seed + 53, wx, wz, 14) > 0.78) {
                        decorOut[idx] = 5;
                    }
                }
            } else if (bestEdge <= margin + 3) {
                shellOut[idx] = 1;
            }
        }
    }
    env->SetIntArrayRegion(ceilArr, 0, 256, ceilOut);
    env->SetByteArrayRegion(decorArr, 0, 256, decorOut);
    env->SetByteArrayRegion(shellArr, 0, 256, shellOut);
}

// solid: w*h*d bytes, index (y*d + z)*w + x, 1 = blocked, 0 = free.
// A cell is standable when it and the (height-1) cells above it are free and the cell below is blocked.
// Writes x,y,z triples (grid coordinates, start excluded) into out, returns the number of triples or -1.
JNIEXPORT jint JNICALL Java_cn_nukkit_nativecore_RuppimNative_findPath0(
        JNIEnv* env, jclass, jbyteArray solidArr, jint w, jint h, jint d,
        jint sx, jint sy, jint sz, jint gx, jint gy, jint gz, jint height, jintArray outArr) {
    std::vector<jbyte> solid((size_t) w * h * d);
    env->GetByteArrayRegion(solidArr, 0, (jsize) solid.size(), solid.data());
    jint maxOut = env->GetArrayLength(outArr) / 3;

    auto at = [&](int x, int y, int z) -> int {
        if (x < 0 || y < 0 || z < 0 || x >= w || y >= h || z >= d) return 1;
        return solid[((size_t) y * d + z) * w + x];
    };
    auto standable = [&](int x, int y, int z) -> bool {
        for (int i = 0; i < height; i++) if (at(x, y + i, z)) return false;
        return at(x, y - 1, z) == 1;
    };
    if (sx < 0 || sx >= w || sz < 0 || sz >= d || gx < 0 || gx >= w || gz < 0 || gz >= d) return -1;

    const size_t total = (size_t) w * h * d;
    std::vector<float> g(total, 1e30f);
    std::vector<int> parent(total, -1);
    std::vector<char> closed(total, 0);
    auto id = [&](int x, int y, int z) { return (int) (((size_t) y * d + z) * w + x); };
    auto heur = [&](int x, int y, int z) {
        float dx = (float) std::abs(x - gx), dz = (float) std::abs(z - gz), dy = (float) std::abs(y - gy);
        return std::max(dx, dz) + 0.41f * std::min(dx, dz) + dy * 0.5f;
    };
    using Node = std::pair<float, int>;
    std::priority_queue<Node, std::vector<Node>, std::greater<Node>> open;
    int start = id(sx, sy, sz);
    g[start] = 0;
    open.push({heur(sx, sy, sz), start});

    int best = start;
    float bestH = heur(sx, sy, sz);
    int expanded = 0;
    int goal = -1;
    static const int DX[8] = {1, -1, 0, 0, 1, 1, -1, -1};
    static const int DZ[8] = {0, 0, 1, -1, 1, -1, 1, -1};

    while (!open.empty() && expanded < g_maxExpanded.load()) {
        int cur = open.top().second;
        open.pop();
        if (closed[cur]) continue;
        closed[cur] = 1;
        expanded++;
        int cx = cur % w;
        int cz = (cur / w) % d;
        int cy = cur / (w * d);
        float hc = heur(cx, cy, cz);
        if (hc < bestH) { bestH = hc; best = cur; }
        if (std::abs(cx - gx) <= 1 && std::abs(cz - gz) <= 1 && std::abs(cy - gy) <= 2) { goal = cur; break; }
        for (int k = 0; k < 8; k++) {
            int nx = cx + DX[k], nz = cz + DZ[k];
            if (k >= 4 && (at(cx + DX[k], cy, cz) || at(cx, cy, cz + DZ[k]))) continue; // no corner cutting
            for (int dy = 1; dy >= -3; dy--) {
                int ny = cy + dy;
                if (ny < 1 || ny >= h) continue;
                if (!standable(nx, ny, nz)) continue;
                if (dy == 1 && at(cx, cy + height, cz)) continue; // no room to jump
                int nid = id(nx, ny, nz);
                if (closed[nid]) break;
                float cost = g[cur] + (k >= 4 ? 1.41f : 1.0f) + (dy != 0 ? 0.5f : 0.0f);
                if (cost < g[nid]) {
                    g[nid] = cost;
                    parent[nid] = cur;
                    open.push({cost + heur(nx, ny, nz), nid});
                }
                break;
            }
        }
    }
    int endNode = goal >= 0 ? goal : best;
    if (endNode == start) return -1;
    std::vector<int> chain;
    for (int c = endNode; c != -1 && c != start; c = parent[c]) chain.push_back(c);
    std::reverse(chain.begin(), chain.end());
    int count = std::min((int) chain.size(), (int) maxOut);
    std::vector<jint> out((size_t) count * 3);
    for (int i = 0; i < count; i++) {
        int c = chain[i];
        out[i * 3] = c % w;
        out[i * 3 + 1] = c / (w * d);
        out[i * 3 + 2] = (c / w) % d;
    }
    env->SetIntArrayRegion(outArr, 0, count * 3, out.data());
    return count;
}

// Limits from c++.yml: maximal number of A* nodes per search
JNIEXPORT void JNICALL Java_cn_nukkit_nativecore_RuppimNative_setLimits0(JNIEnv*, jclass, jint maxExpanded) {
    g_maxExpanded.store(std::max(100, std::min(100000, (int) maxExpanded)));
}

// Plan for merging dropped item stacks, see ruppim_items.hpp. @return number of moves
JNIEXPORT jint JNICALL Java_cn_nukkit_nativecore_RuppimNative_mergeItems0(
        JNIEnv* env, jclass, jint n, jdoubleArray posArr, jintArray keyArr, jintArray groupArr,
        jintArray countArr, jintArray maxArr, jdouble radius,
        jintArray fromArr, jintArray toArr, jintArray amountArr) {
    if (n < 2) return 0;
    std::vector<jdouble> pos((size_t) n * 3);
    std::vector<jint> key(n), group(n), count(n), maxs(n);
    env->GetDoubleArrayRegion(posArr, 0, n * 3, pos.data());
    env->GetIntArrayRegion(keyArr, 0, n, key.data());
    env->GetIntArrayRegion(groupArr, 0, n, group.data());
    env->GetIntArrayRegion(countArr, 0, n, count.data());
    env->GetIntArrayRegion(maxArr, 0, n, maxs.data());
    jint cap = env->GetArrayLength(fromArr);
    std::vector<jint> from(cap), to(cap), amount(cap);
    int moves = ruppim::merge_items(n, pos.data(), key.data(), group.data(), count.data(), maxs.data(), radius,
                                    from.data(), to.data(), amount.data(), cap);
    env->SetIntArrayRegion(fromArr, 0, moves, from.data());
    env->SetIntArrayRegion(toArr, 0, moves, to.data());
    env->SetIntArrayRegion(amountArr, 0, moves, amount.data());
    return moves;
}

// ---------------------------------------------------------------- tick queue

JNIEXPORT jlong JNICALL Java_cn_nukkit_nativecore_RuppimNative_queueCreate0(JNIEnv*, jclass) {
    return (jlong) new TickQueue();
}

JNIEXPORT void JNICALL Java_cn_nukkit_nativecore_RuppimNative_queueDestroy0(JNIEnv*, jclass, jlong handle) {
    delete (TickQueue*) handle;
}

JNIEXPORT void JNICALL Java_cn_nukkit_nativecore_RuppimNative_queueAdd0(
        JNIEnv*, jclass, jlong handle, jlong id, jlong time, jint priority) {
    TickQueue* q = (TickQueue*) handle;
    std::lock_guard<std::mutex> guard(q->lock);
    auto found = q->byId.find(id);
    if (found != q->byId.end()) {
        q->ordered.erase(found->second);
        q->byId.erase(found);
    }
    TickQueue::Key key{time, priority, id};
    q->ordered.insert(key);
    q->byId[id] = key;
}

JNIEXPORT jboolean JNICALL Java_cn_nukkit_nativecore_RuppimNative_queueRemove0(JNIEnv*, jclass, jlong handle, jlong id) {
    TickQueue* q = (TickQueue*) handle;
    std::lock_guard<std::mutex> guard(q->lock);
    auto found = q->byId.find(id);
    if (found == q->byId.end()) return JNI_FALSE;
    q->ordered.erase(found->second);
    q->byId.erase(found);
    return JNI_TRUE;
}

// Time of the first entry, or Long.MAX_VALUE when the queue is empty
JNIEXPORT jlong JNICALL Java_cn_nukkit_nativecore_RuppimNative_queueNextTime0(JNIEnv*, jclass, jlong handle) {
    TickQueue* q = (TickQueue*) handle;
    std::lock_guard<std::mutex> guard(q->lock);
    if (q->ordered.empty()) return std::numeric_limits<jlong>::max();
    return q->ordered.begin()->time;
}

// Removes up to out.length entries with time <= upTo (in order) and writes their ids to out. Returns how many.
JNIEXPORT jint JNICALL Java_cn_nukkit_nativecore_RuppimNative_queuePop0(
        JNIEnv* env, jclass, jlong handle, jlong upTo, jlongArray outArr) {
    TickQueue* q = (TickQueue*) handle;
    jint max = env->GetArrayLength(outArr);
    std::vector<jlong> ids;
    {
        std::lock_guard<std::mutex> guard(q->lock);
        while (!q->ordered.empty() && (jint) ids.size() < max && q->ordered.begin()->time <= upTo) {
            auto first = q->ordered.begin();
            ids.push_back(first->id);
            q->byId.erase(first->id);
            q->ordered.erase(first);
        }
    }
    if (!ids.empty()) env->SetLongArrayRegion(outArr, 0, (jsize) ids.size(), ids.data());
    return (jint) ids.size();
}

JNIEXPORT jint JNICALL Java_cn_nukkit_nativecore_RuppimNative_queueSize0(JNIEnv*, jclass, jlong handle) {
    TickQueue* q = (TickQueue*) handle;
    std::lock_guard<std::mutex> guard(q->lock);
    return (jint) q->ordered.size();
}

} // extern "C"
