// Pure C++ core (no JNI) of the dropped-item merge, so it can be tested on its own.
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <unordered_map>
#include <vector>

namespace ruppim {

// Greedy merge of dropped item stacks that lie close to each other.
//   pos    - x, y, z of every item (3 doubles per item)
//   key    - item kind (id, damage, nbt); only equal kinds merge
//   group  - owner / thrower; only equal groups merge
//   count  - current stack size, maxs - maximal stack size
// Items i and j are neighbours when every axis differs by at most `radius`.
// Writes the moves "items[from] gives `amount` to items[to]" in the order they have to be applied
// and returns how many were written (at most maxOut).
inline int merge_items(int n, const double* pos, const int* key, const int* group, const int* countIn,
                       const int* maxs, double radius, int* outFrom, int* outTo, int* outAmount, int maxOut) {
    if (n < 2 || radius <= 0 || maxOut <= 0) return 0;
    std::vector<int> count(countIn, countIn + n);
    const double cell = std::max(radius, 0.5);
    auto cellOf = [&](double v) { return (int64_t) std::floor(v / cell); };
    auto pack = [](int64_t x, int64_t y, int64_t z) -> uint64_t {
        return ((uint64_t) (x & 0x1FFFFF) << 42) | ((uint64_t) (y & 0x1FFFFF) << 21) | (uint64_t) (z & 0x1FFFFF);
    };
    std::unordered_map<uint64_t, std::vector<int>> grid;
    grid.reserve((size_t) n * 2);
    for (int i = 0; i < n; i++) {
        if (count[i] <= 0) continue;
        grid[pack(cellOf(pos[i * 3]), cellOf(pos[i * 3 + 1]), cellOf(pos[i * 3 + 2]))].push_back(i);
    }

    std::vector<int> cand;
    int written = 0;
    for (int i = 0; i < n && written < maxOut; i++) {
        if (count[i] <= 0) continue;
        int freeSpace = maxs[i] - count[i];
        if (freeSpace <= 0) continue;
        const int64_t cx = cellOf(pos[i * 3]), cy = cellOf(pos[i * 3 + 1]), cz = cellOf(pos[i * 3 + 2]);
        cand.clear();
        for (int64_t dx = -1; dx <= 1; dx++)
            for (int64_t dy = -1; dy <= 1; dy++)
                for (int64_t dz = -1; dz <= 1; dz++) {
                    auto it = grid.find(pack(cx + dx, cy + dy, cz + dz));
                    if (it == grid.end()) continue;
                    for (int j : it->second) {
                        if (j == i || count[j] <= 0 || key[j] != key[i] || group[j] != group[i] || maxs[j] != maxs[i]) continue;
                        if (std::fabs(pos[j * 3] - pos[i * 3]) > radius || std::fabs(pos[j * 3 + 1] - pos[i * 3 + 1]) > radius
                            || std::fabs(pos[j * 3 + 2] - pos[i * 3 + 2]) > radius) continue;
                        cand.push_back(j);
                    }
                }
        std::sort(cand.begin(), cand.end());
        for (int j : cand) {
            if (freeSpace <= 0 || written >= maxOut) break;
            int moved = std::min(freeSpace, count[j]);
            if (moved <= 0) continue;
            outFrom[written] = j;
            outTo[written] = i;
            outAmount[written] = moved;
            written++;
            count[i] += moved;
            count[j] -= moved;
            freeSpace -= moved;
        }
    }
    return written;
}

} // namespace ruppim
