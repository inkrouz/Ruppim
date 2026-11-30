package cn.nukkit.level.structure;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.block.BlockID;
import cn.nukkit.blockentity.BlockEntity;
import cn.nukkit.entity.Entity;
import cn.nukkit.inventory.InventoryHolder;
import cn.nukkit.level.Level;
import cn.nukkit.level.biome.Biome;
import cn.nukkit.level.format.generic.BaseFullChunk;
import cn.nukkit.level.generator.Generator;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.settings.WorldSettings;
import com.google.gson.Gson;
import lombok.extern.log4j.Log4j2;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static cn.nukkit.level.structure.VanillaStructureData.num;

/**
 * Places vanilla structures chunk by chunk around players, both in new and in already generated chunks.
 * Runs on the main thread. Processed chunks are remembered in the world folder.
 */
@Log4j2
public final class StructureManager {

    private static final int INTERVAL = 5;
    private static final int CHUNKS_PER_RUN = 3;

    private static final class State {
        Set<Long> done = new HashSet<>();
        /** chunks that already existed before structures were enabled keep player builds */
        Map<String, Integer> heights = new HashMap<>();
    }

    private static final class Plan {
        final String key;
        final String structure;
        final List<StructureAssembler.Piece> pieces;
        final boolean oceanFloor;
        int x1 = Integer.MAX_VALUE, z1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, z2 = Integer.MIN_VALUE;

        Plan(String key, String structure, List<StructureAssembler.Piece> pieces, boolean oceanFloor) {
            this.key = key;
            this.structure = structure;
            this.pieces = pieces;
            this.oceanFloor = oceanFloor;
            for (StructureAssembler.Piece p : pieces) {
                x1 = Math.min(x1, p.x);
                z1 = Math.min(z1, p.z);
                x2 = Math.max(x2, p.x + p.sizeX() - 1);
                z2 = Math.max(z2, p.z + p.sizeZ() - 1);
            }
        }

        boolean touches(int chunkX, int chunkZ) {
            int margin = this.structure.equals("ancient_city") ? CAVERN_MARGIN + 8 : 0;
            return x1 - margin <= (chunkX << 4) + 15 && x2 + margin >= chunkX << 4
                    && z1 - margin <= (chunkZ << 4) + 15 && z2 + margin >= chunkZ << 4;
        }
    }

    private static final Optional<Plan> NO_PLAN = Optional.empty();

    private final Level level;
    private final Path file;
    private final State state;
    private final Map<String, Optional<Plan>> plans = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Optional<Plan>> eldest) {
            return size() > 4000;
        }
    };
    private boolean dirty;
    private int ticks;

    public StructureManager(Level level) {
        this.level = level;
        this.file = Path.of(level.getServer().getDataPath(), "worlds", level.getFolderName(), "ruppim_structures.json.gz");
        this.state = this.load();
    }

    private State load() {
        if (Files.exists(this.file)) {
            try (var in = new GZIPInputStream(Files.newInputStream(this.file))) {
                var type = new com.google.gson.reflect.TypeToken<State>() {
                }.getType();
                State loaded = new Gson().fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8), type);
                if (loaded != null) {
                    return loaded;
                }
            } catch (Exception e) {
                log.error("Failed to read {}", this.file, e);
            }
        }
        return new State();
    }

    public void save() {
        if (!this.dirty) {
            return;
        }
        try {
            Path tmp = this.file.resolveSibling(this.file.getFileName() + ".tmp");
            try (var out = new GZIPOutputStream(Files.newOutputStream(tmp))) {
                out.write(new Gson().toJson(this.state).getBytes(StandardCharsets.UTF_8));
            }
            Files.move(tmp, this.file, StandardCopyOption.REPLACE_EXISTING);
            this.dirty = false;
        } catch (IOException e) {
            log.error("Failed to save {}", this.file, e);
        }
    }

    public void tick() {
        WorldSettings.StructureSettings settings = this.level.getServer().getSettings().world().structures();
        if (!settings.enable() || ++this.ticks % INTERVAL != 0 || this.level.getPlayers().isEmpty()) {
            return;
        }
        Generator generator = this.level.getGenerator();
        if (generator == null) {
            return;
        }
        String name = generator.getName();
        if (!name.equals("normal") && !name.equals("nether")) {
            return;
        }
        VanillaStructureData data = VanillaStructureData.get();
        if (data == null) {
            return;
        }
        int processed = 0;
        int radius = Math.max(2, Math.min(8, this.level.getServer().getSettings().world().viewDistance()));
        for (int ring = 0; ring <= radius && processed < CHUNKS_PER_RUN; ring++) {
            for (Player player : new ArrayList<>(this.level.getPlayers().values())) {
                int px = player.getChunkX();
                int pz = player.getChunkZ();
                for (int dx = -ring; dx <= ring && processed < CHUNKS_PER_RUN; dx++) {
                    for (int dz = -ring; dz <= ring && processed < CHUNKS_PER_RUN; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != ring
                                || this.state.done.contains(Level.chunkHash(px + dx, pz + dz))) {
                            continue;
                        }
                        try {
                            if (this.process(data, settings, px + dx, pz + dz)) {
                                processed++;
                            }
                        } catch (Exception e) {
                            log.error("Failed to place structures in chunk {} {}", px + dx, pz + dz, e);
                            this.state.done.add(Level.chunkHash(px + dx, pz + dz));
                        }
                    }
                }
            }
        }
        if (this.ticks % 1200 == 0) {
            this.save();
        }
    }

    private BaseFullChunk readyChunk(int x, int z) {
        BaseFullChunk chunk = this.level.getChunkIfLoaded(x, z);
        return chunk != null && chunk.isGenerated() && chunk.isPopulated() ? chunk : null;
    }

    /** @return true if the chunk has been handled */
    private boolean process(VanillaStructureData data, WorldSettings.StructureSettings settings, int cx, int cz) {
        BaseFullChunk chunk = this.level.getChunkIfLoaded(cx, cz);
        if (chunk == null || !chunk.isGenerated() || !chunk.isPopulated()) {
            return false;
        }
        // neighbours must be decorated already, otherwise their trees could overwrite the structure
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (this.readyChunk(cx + dx, cz + dz) == null) {
                    // wait: the players' chunk loading generates it
                    return false;
                }
            }
        }

        List<Plan> found = new ArrayList<>();
        for (Map.Entry<String, VanillaStructureData.StructureSet> entry : data.sets.entrySet()) {
            VanillaStructureData.StructureSet set = entry.getValue();
            if (set.spacing <= 1 || MANUAL_ONLY.contains(entry.getKey())) {
                continue;
            }
            int reach = switch (entry.getKey()) {
                case "villages", "ancient_cities", "trial_chambers", "nether_complexes", "pillager_outposts", "trail_ruins" -> 8;
                default -> 3;
            };
            if (entry.getKey().equals("ancient_cities")) {
                reach = 9;
            }
            for (int rx = Math.floorDiv(cx - reach, set.spacing); rx <= Math.floorDiv(cx + reach, set.spacing); rx++) {
                for (int rz = Math.floorDiv(cz - reach, set.spacing); rz <= Math.floorDiv(cz + reach, set.spacing); rz++) {
                    Random random = new Random(this.level.getSeed() + rx * 341873128712L + rz * 132897987541L + set.salt);
                    int bound = Math.max(1, set.spacing - set.separation);
                    int startX = rx * set.spacing + random.nextInt(bound);
                    int startZ = rz * set.spacing + random.nextInt(bound);
                    if (Math.abs(startX - cx) > reach || Math.abs(startZ - cz) > reach) {
                        continue;
                    }
                    String key = entry.getKey() + ":" + startX + ":" + startZ;
                    Optional<Plan> plan = this.plans.get(key);
                    if (plan == null) {
                        plan = random.nextDouble() < set.frequency
                                ? this.createPlan(data, set, key, startX, startZ, random) : NO_PLAN;
                        if (plan == null) {
                            // the biome of the start chunk is not known yet, try again later
                            return false;
                        }
                        this.plans.put(key, plan);
                    }
                    if (plan.isPresent() && plan.get().touches(cx, cz)) {
                        found.add(plan.get());
                    }
                }
            }
        }

        // 1. measure every height this chunk needs before anything is placed
        for (Plan plan : found) {
            for (int i = 0; i < plan.pieces.size(); i++) {
                StructureAssembler.Piece piece = plan.pieces.get(i);
                boolean here = this.intersects(piece, cx, cz);
                StructureAssembler.Anchor anchor = piece.anchor;
                if (anchor == null || (!here && !(anchor.x >> 4 == cx && anchor.z >> 4 == cz))) {
                    continue;
                }
                String key = plan.key + ":" + anchor.x + ":" + anchor.z;
                if (this.state.heights.containsKey(key)) {
                    continue;
                }
                BaseFullChunk anchorChunk = this.level.getChunk(anchor.x >> 4, anchor.z >> 4, false);
                if (anchorChunk == null || !anchorChunk.isPopulated()) {
                    if (this.level.isPopulationIdle()) {
                        this.level.populateChunk(anchor.x >> 4, anchor.z >> 4);
                    }
                    return false;
                }
                this.state.heights.put(key, this.surface(anchorChunk, anchor.x & 15, anchor.z & 15, plan.oceanFloor));
                this.dirty = true;
            }
        }

        this.state.done.add(Level.chunkHash(cx, cz));
        this.dirty = true;
        if (found.isEmpty() || (settings.protectPlayerBuilds() && this.hasPlayerBuilds(chunk))) {
            return true;
        }

        int[] ground = null;
        boolean changed = false;
        for (Plan plan : found) {
            if (plan.structure.equals("ancient_city")) {
                changed |= this.carveCavern(chunk, plan);
            }
            for (StructureAssembler.Piece piece : plan.pieces) {
                if (!this.intersects(piece, cx, cz)) {
                    continue;
                }
                if (piece.terrain && ground == null) {
                    ground = new int[256];
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) {
                            ground[x << 4 | z] = this.surface(chunk, x, z, plan.oceanFloor);
                        }
                    }
                }
                int base = piece.y;
                if (piece.anchor != null) {
                    base += this.state.heights.get(plan.key + ":" + piece.anchor.x + ":" + piece.anchor.z);
                }
                this.place(data, chunk, piece, base, ground);
                changed = true;
            }
        }

        if (changed) {
            chunk.setChanged();
            for (Player viewer : this.level.getChunkPlayers(cx, cz).values()) {
                if (viewer.getLoaderId() > 0) {
                    this.level.requestChunk(cx, cz, viewer);
                }
            }
        }
        return true;
    }

    private static final int CAVERN_MARGIN = 12;

    /**
     * Vanilla ancient cities stand in a huge deep dark cave. The generator has no such cave, so it is dug here
     * before the pieces are placed. The shape is computed in C++ (see RuppimNative): ragged walls, a roof with
     * stalactites, a deepslate floor with sculk patches (sensors, catalysts, shriekers) and small lava pools.
     */
    private boolean carveCavern(BaseFullChunk chunk, Plan plan) {
        // street level: the height most pieces stand on
        Map<Integer, Integer> levels = new HashMap<>();
        for (StructureAssembler.Piece piece : plan.pieces) {
            levels.merge(piece.y, 1, Integer::sum);
        }
        int floor = Collections.max(levels.entrySet(), Map.Entry.comparingByValue()).getKey();
        int[] boxes = new int[plan.pieces.size() * 5];
        for (int i = 0; i < plan.pieces.size(); i++) {
            StructureAssembler.Piece piece = plan.pieces.get(i);
            boxes[i * 5] = piece.x;
            boxes[i * 5 + 1] = piece.z;
            boxes[i * 5 + 2] = piece.sizeX();
            boxes[i * 5 + 3] = piece.sizeZ();
            boxes[i * 5 + 4] = Math.max(piece.y + piece.template.s[1] + 3, floor + 18);
        }
        int[] ceil = new int[256];
        byte[] decor = new byte[256];
        byte[] shell = new byte[256];
        long seed = this.level.getSeed() ^ 0x5CA1AB1EL;
        cn.nukkit.nativecore.RuppimNative.cavern(seed, chunk.getX(), chunk.getZ(), floor, CAVERN_MARGIN,
                boxes, ceil, decor, shell);

        int minY = this.level.getMinBlockY();
        int maxY = this.level.getMaxBlockY();
        boolean changed = false;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int idx = x << 4 | z;
                int top = Math.min(ceil[idx], maxY - 3);
                if (ceil[idx] != cn.nukkit.nativecore.RuppimNative.NO_CAVE) {
                    // dig the air
                    for (int y = floor; y <= top; y++) {
                        int id = chunk.getBlockId(x, y, z, 0);
                        if (id != BlockID.AIR && id != BlockID.BEDROCK) {
                            BlockEntity old = chunk.getTile(x, y, z);
                            if (old != null) {
                                old.close();
                            }
                            chunk.setFullBlockId(x, y, z, 0, 0);
                            chunk.setFullBlockId(x, y, z, 1, 0);
                            changed = true;
                        }
                    }
                    // the roof and the floor are deepslate
                    for (int y = top + 1; y <= top + 2 && y < maxY; y++) {
                        if (this.isRock(chunk.getBlockId(x, y, z, 0))) {
                            chunk.setBlock(x, y, z, BlockID.DEEPSLATE);
                            changed = true;
                        }
                    }
                    byte kind = decor[idx];
                    if (kind == 9 || floor - 2 <= minY) {
                        continue; // inside a building: the piece brings its own floor
                    }
                    int ground = floor - 1;
                    switch (kind) {
                        case 1, 2, 3, 4 -> chunk.setBlock(x, ground, z, BlockID.SCULK);
                        case 5 -> {
                            chunk.setBlock(x, ground, z, BlockID.STILL_LAVA);
                            chunk.setBlock(x, ground - 1, z, BlockID.DEEPSLATE);
                        }
                        default -> chunk.setBlock(x, ground, z, BlockID.DEEPSLATE);
                    }
                    switch (kind) {
                        case 2 -> chunk.setBlock(x, floor, z, BlockID.SCULK_SENSOR);
                        case 3 -> chunk.setBlock(x, floor, z, BlockID.SCULK_CATALYST);
                        case 4 -> chunk.setBlock(x, floor, z, BlockID.SCULK_SHRIEKER);
                        default -> {
                        }
                    }
                    changed = true;
                } else if (shell[idx] != 0) {
                    // rock around the cave turns into deepslate as well
                    for (int y = floor - 2; y <= floor + 22 && y < maxY; y++) {
                        if (y > minY && this.isRock(chunk.getBlockId(x, y, z, 0))) {
                            chunk.setBlock(x, y, z, BlockID.DEEPSLATE);
                            changed = true;
                        }
                    }
                }
            }
        }
        return changed;
    }

    private boolean isRock(int id) {
        return id == BlockID.STONE || id == BlockID.DIRT || id == BlockID.GRAVEL || id == BlockID.TUFF
                || id == BlockID.GRASS_BLOCK || id == BlockID.SAND || id == BlockID.SANDSTONE;
    }

    // ---------------- /load structure ----------------

    /** free space around the rooms of the trial chambers */
    private static final int ROOM_MARGIN = 3;

    private boolean loading;

    /**
     * Builds a structure around the given point. The layout is new every time (the centre piece is the start
     * of the layout, everything around it is rearranged), and the space is cleared first so nothing is
     * buried in stone. The work is spread over ticks, one chunk at a time.
     *
     * @return false if another structure is still being built or this one cannot be built
     */
    public boolean load(String name, int x, int y, int z, java.util.function.Consumer<String> report) {
        VanillaStructureData data = VanillaStructureData.get();
        if (this.loading || data == null) {
            return false;
        }
        VanillaStructureData.Structure structure = data.structures.get(name);
        if (structure == null) {
            return false;
        }
        boolean city = name.equals("ancient_city");
        Random random = new Random(java.util.concurrent.ThreadLocalRandom.current().nextLong());

        List<StructureAssembler.Piece> pieces = new ArrayList<>();
        // a very unlucky layout can be tiny, so the largest of a few tries is taken
        for (int attempt = 0; attempt < 6; attempt++) {
            List<StructureAssembler.Piece> candidate =
                    StructureAssembler.jigsaw(data, structure, x, z, 0, false, random);
            if (candidate.size() > pieces.size()) {
                pieces = candidate;
            }
            if (pieces.size() >= 50) {
                break;
            }
        }
        if (pieces.isEmpty()) {
            return false;
        }

        // the floor goes right under the feet: the streets of the city, or the entrance room of the chambers
        int floor = city ? streetLevel(pieces) : pieces.get(0).y;
        int shift = y - 1 - floor;
        int lowest = pieces.stream().mapToInt(p -> p.y).min().orElse(0);
        int highest = pieces.stream().mapToInt(p -> p.y + p.template.s[1]).max().orElse(0);
        shift = Math.min(shift, this.level.getMaxBlockY() - 24 - highest);
        shift = Math.max(shift, this.level.getMinBlockY() + 2 - lowest);
        for (StructureAssembler.Piece piece : pieces) {
            piece.y += shift;
            piece.flatY += shift;
        }

        Plan plan = new Plan("manual", name, pieces, false);
        int margin = city ? CAVERN_MARGIN : ROOM_MARGIN;
        Deque<long[]> chunks = new ArrayDeque<>();
        for (int cx = (plan.x1 - margin) >> 4; cx <= (plan.x2 + margin) >> 4; cx++) {
            for (int cz = (plan.z1 - margin) >> 4; cz <= (plan.z2 + margin) >> 4; cz++) {
                chunks.add(new long[]{cx, cz});
            }
        }
        // nearest first
        List<long[]> sorted = new ArrayList<>(chunks);
        sorted.sort(Comparator.comparingDouble(c -> Math.hypot(c[0] - (x >> 4), c[1] - (z >> 4))));
        chunks = new ArrayDeque<>(sorted);

        this.loading = true;
        this.scheduleLoad(data, plan, chunks, chunks.size(), report);
        return true;
    }

    private static int streetLevel(List<StructureAssembler.Piece> pieces) {
        Map<Integer, Integer> levels = new HashMap<>();
        for (StructureAssembler.Piece piece : pieces) {
            levels.merge(piece.y, 1, Integer::sum);
        }
        return Collections.max(levels.entrySet(), Map.Entry.comparingByValue()).getKey();
    }

    private void scheduleLoad(VanillaStructureData data, Plan plan, Deque<long[]> chunks, int total,
                              java.util.function.Consumer<String> report) {
        this.level.getServer().getScheduler().scheduleRepeatingTask(cn.nukkit.plugin.InternalPlugin.INSTANCE,
                new cn.nukkit.scheduler.Task() {
                    private int waiting;
                    private int skipped;

                    @Override
                    public void onRun(int currentTick) {
                        if (StructureManager.this.level.getProvider() == null) {
                            this.cancel();
                            return;
                        }
                        long[] next = chunks.peek();
                        if (next == null) {
                            StructureManager.this.loading = false;
                            StructureManager.this.save();
                            this.cancel();
                            report.accept(this.skipped == 0 ? "§aСтруктура построена"
                                    : "§eСтруктура построена, не загрузилось чанков: " + this.skipped);
                            return;
                        }
                        try {
                            if (StructureManager.this.loadChunkPart(data, plan, (int) next[0], (int) next[1])) {
                                chunks.poll();
                                this.waiting = 0;
                                int done = total - chunks.size();
                                if (done % 25 == 0) {
                                    report.accept("§7Строю: " + done + "/" + total);
                                }
                            } else if (++this.waiting > 200) {
                                chunks.poll();
                                this.waiting = 0;
                                this.skipped++;
                            }
                        } catch (Exception e) {
                            log.error("Failed to build {} in chunk {} {}", plan.structure, next[0], next[1], e);
                            chunks.poll();
                            this.skipped++;
                        }
                    }
                }, 2);
    }

    private boolean loadChunkPart(VanillaStructureData data, Plan plan, int cx, int cz) {
        // the chunk and its neighbours must be fully generated, or trees and ores would overwrite the build
        boolean ready = true;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                this.level.loadChunk(cx + dx, cz + dz, false);
                if (this.readyChunk(cx + dx, cz + dz) == null) {
                    this.level.populateChunk(cx + dx, cz + dz);
                    ready = false;
                }
            }
        }
        if (!ready) {
            return false;
        }
        BaseFullChunk chunk = this.readyChunk(cx, cz);

        // 1. clear the space, 2. build
        if (plan.structure.equals("ancient_city")) {
            this.carveCavern(chunk, plan);
        } else {
            this.carveRooms(chunk, plan);
        }
        for (StructureAssembler.Piece piece : plan.pieces) {
            if (this.intersects(piece, cx, cz)) {
                this.place(data, chunk, piece, piece.y, null);
            }
        }
        // natural structures must not be added on top later
        this.state.done.add(Level.chunkHash(cx, cz));
        this.dirty = true;
        chunk.setChanged();
        for (Player viewer : this.level.getChunkPlayers(cx, cz).values()) {
            if (viewer.getLoaderId() > 0) {
                this.level.requestChunk(cx, cz, viewer);
            }
        }
        return true;
    }

    /** Air in and around every piece of the trial chambers. */
    private void carveRooms(BaseFullChunk chunk, Plan plan) {
        for (StructureAssembler.Piece piece : plan.pieces) {
            int x1 = Math.max(0, piece.x - ROOM_MARGIN - (chunk.getX() << 4));
            int x2 = Math.min(15, piece.x + piece.sizeX() - 1 + ROOM_MARGIN - (chunk.getX() << 4));
            int z1 = Math.max(0, piece.z - ROOM_MARGIN - (chunk.getZ() << 4));
            int z2 = Math.min(15, piece.z + piece.sizeZ() - 1 + ROOM_MARGIN - (chunk.getZ() << 4));
            int top = Math.min(this.level.getMaxBlockY() - 1, piece.y + piece.template.s[1] + ROOM_MARGIN);
            for (int x = x1; x <= x2; x++) {
                for (int z = z1; z <= z2; z++) {
                    for (int y = Math.max(this.level.getMinBlockY() + 1, piece.y + 1); y <= top; y++) {
                        int id = chunk.getBlockId(x, y, z, 0);
                        if (id != BlockID.AIR && id != BlockID.BEDROCK) {
                            BlockEntity old = chunk.getTile(x, y, z);
                            if (old != null) {
                                old.close();
                            }
                            chunk.setFullBlockId(x, y, z, 0, 0);
                            chunk.setFullBlockId(x, y, z, 1, 0);
                        }
                    }
                }
            }
        }
    }

    private boolean intersects(StructureAssembler.Piece p, int cx, int cz) {
        return p.x <= (cx << 4) + 15 && p.x + p.sizeX() - 1 >= cx << 4
                && p.z <= (cz << 4) + 15 && p.z + p.sizeZ() - 1 >= cz << 4;
    }

    private Optional<Plan> createPlan(VanillaStructureData data, VanillaStructureData.StructureSet set,
                                      String key, int startChunkX, int startChunkZ, Random random) {
        int x = (startChunkX << 4) + 8;
        int z = (startChunkZ << 4) + 8;
        BaseFullChunk saved = this.level.getChunkIfLoaded(startChunkX, startChunkZ);
        int biomeId = this.biomeAt(saved, x, z);
        if (biomeId < 0) {
            this.level.populateChunk(startChunkX, startChunkZ);
            return null;
        }
        String name = this.pickStructure(data, set, biomeId, random);
        if (name == null) {
            return NO_PLAN;
        }
        VanillaStructureData.Structure structure = data.structures.get(name);
        List<StructureAssembler.Piece> pieces = new ArrayList<>();
        boolean oceanFloor = false;

        if (structure.type.equals("jigsaw")) {
            int y = this.startHeight(structure, random);
            // surface structures and trail ruins follow the terrain
            pieces = StructureAssembler.jigsaw(data, structure, x, z, y, structure.surface, random);
        } else if (name.equals("igloo")) {
            pieces.add(StructureAssembler.single(data, "igloo/top", x, z, 0, true, random));
        } else if (name.startsWith("shipwreck")) {
            oceanFloor = !name.endsWith("beached");
            pieces.add(StructureAssembler.single(data, this.pickTemplate(data, "shipwreck/", "", random), x, z, 0, true, random));
        } else if (name.startsWith("ocean_ruin")) {
            oceanFloor = true;
            String template = name.endsWith("warm")
                    ? this.pickTemplate(data, "underwater_ruin/", "warm", random)
                    : this.pickTemplate(data, "underwater_ruin/", "brick", random);
            pieces.add(StructureAssembler.single(data, template, x, z, 0, true, random));
        } else if (name.startsWith("ruined_portal")) {
            oceanFloor = name.endsWith("ocean");
            String template = random.nextInt(20) == 0
                    ? "ruined_portal/giant_portal_" + (1 + random.nextInt(3))
                    : "ruined_portal/portal_" + (1 + random.nextInt(10));
            boolean nether = name.endsWith("nether");
            pieces.add(StructureAssembler.single(data, template, x, z, nether ? 34 : -2, !nether, random));
        } else if (name.equals("nether_fossil")) {
            pieces.add(StructureAssembler.single(data,
                    "nether_fossils/fossil_" + (1 + random.nextInt(14)), x, z, 33 + random.nextInt(30), false, random));
        }
        pieces.removeIf(p -> p.template == null);
        if (pieces.isEmpty()) {
            return NO_PLAN;
        }
        Plan plan = new Plan(key, name, pieces, oceanFloor);
        // the whole structure (and the cave of an ancient city) must stay out of the spawn area
        int margin = name.equals("ancient_city") ? CAVERN_MARGIN + 4 : 0;
        return this.isNearSpawn(plan.x1 - margin, plan.z1 - margin, plan.x2 + margin, plan.z2 + margin, 0)
                ? NO_PLAN : Optional.of(plan);
    }

    private boolean isNearSpawn(int x1, int z1, int x2, int z2, int extra) {
        int radius = this.level.getServer().getSettings().world().structures().spawnRadius();
        if (radius <= 0) {
            return false;
        }
        cn.nukkit.level.Position spawn = this.level.getSpawnLocation();
        double dx = Math.max(0, Math.max(x1 - spawn.x, spawn.x - x2));
        double dz = Math.max(0, Math.max(z1 - spawn.z, spawn.z - z2));
        return Math.hypot(dx, dz) < radius + extra;
    }

    private int biomeAt(BaseFullChunk saved, int x, int z) {
        if (saved != null && saved.isGenerated()) {
            return saved.getBiomeId(8, 8);
        }
        if (this.level.getGenerator() instanceof cn.nukkit.level.generator.Normal normal) {
            return normal.pickBiome(x, z).getId();
        }
        if (this.level.getGenerator() instanceof cn.nukkit.level.generator.Nether nether) {
            return nether.pickBiome(x, z).biome.getId();
        }
        return -1;
    }

    private String pickStructure(VanillaStructureData data, VanillaStructureData.StructureSet set,
                                 int biomeId, Random random) {
        String biome = StructureBiomes.javaName(biomeId);
        // the generator has no deep dark biome: ancient cities appear deep under some land biomes instead
        if (set.list.stream().anyMatch(e -> "ancient_city".equals(e[0]))) {
            boolean land = this.level.getGenerator().getName().equals("normal")
                    && !biome.equals("unknown") && !biome.contains("ocean") && !biome.contains("river");
            return land && random.nextInt(100) < 35 ? "ancient_city" : null;
        }
        List<Object[]> valid = new ArrayList<>();
        int total = 0;
        for (Object[] entry : set.list) {
            VanillaStructureData.Structure structure = data.structures.get((String) entry[0]);
            if (structure != null && structure.biomes.contains(biome)) {
                valid.add(entry);
                total += num(entry[1]);
            }
        }
        if (total == 0) {
            return null;
        }
        int pick = random.nextInt(total);
        for (Object[] entry : valid) {
            pick -= num(entry[1]);
            if (pick < 0) {
                return (String) entry[0];
            }
        }
        return null;
    }

    /** Never generated by the world itself, only placed with /load structure. */
    private static final Set<String> MANUAL_ONLY = Set.of("ancient_cities", "trial_chambers");

    private boolean isManualOnly(VanillaStructureData.StructureSet set) {
        return set.list.stream().anyMatch(e -> "ancient_city".equals(e[0]) || "trial_chambers".equals(e[0]));
    }

    /** Names accepted by /locate structure. A short name also matches its variants. */
    public static final List<String> NAMES = List.of("village", "village_plains", "village_desert", "village_savanna",
            "village_taiga", "village_snowy", "pillager_outpost", "bastion_remnant",
            "trail_ruins", "abandoned_camp", "igloo", "shipwreck", "ocean_ruin",
            "ruined_portal", "nether_fossil");

    /** @return position of the nearest structure start (y is unused), or null */
    public cn.nukkit.math.BlockVector3 locate(String wanted, int fromX, int fromZ) {
        VanillaStructureData data = VanillaStructureData.get();
        Generator generator = this.level.getGenerator();
        if (data == null || generator == null
                || !this.level.getServer().getSettings().world().structures().enable()
                || !(generator.getName().equals("normal") || generator.getName().equals("nether"))) {
            return null;
        }
        cn.nukkit.math.BlockVector3 best = null;
        double bestDistance = Double.MAX_VALUE;
        for (VanillaStructureData.StructureSet set : data.sets.values()) {
            if (set.spacing <= 1 || isManualOnly(set)
                    || set.list.stream().noneMatch(e -> matches((String) e[0], wanted))) {
                continue;
            }
            int centerX = Math.floorDiv(fromX >> 4, set.spacing);
            int centerZ = Math.floorDiv(fromZ >> 4, set.spacing);
            int lastRing = 40;
            for (int ring = 0; ring <= lastRing; ring++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    for (int dz = -ring; dz <= ring; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                            continue;
                        }
                        int rx = centerX + dx;
                        int rz = centerZ + dz;
                        Random random = new Random(this.level.getSeed() + rx * 341873128712L + rz * 132897987541L + set.salt);
                        int bound = Math.max(1, set.spacing - set.separation);
                        int startX = rx * set.spacing + random.nextInt(bound);
                        int startZ = rz * set.spacing + random.nextInt(bound);
                        if (random.nextDouble() >= set.frequency) {
                            continue;
                        }
                        int x = (startX << 4) + 8;
                        int z = (startZ << 4) + 8;
                        double distance = Math.hypot(x - fromX, z - fromZ);
                        // large structures reach about 120 blocks from their start
                        if (distance >= bestDistance || !cn.nukkit.level.WorldBorder.contains(this.level, x, z)
                                || this.isNearSpawn(x, z, x, z, set.spacing > 20 ? 120 : 20)) {
                            continue;
                        }
                        String name = this.pickStructure(data, set,
                                this.biomeAt(this.level.getChunkIfLoaded(startX, startZ), x, z), random);
                        if (name != null && matches(name, wanted)) {
                            best = new cn.nukkit.math.BlockVector3(x, 0, z);
                            bestDistance = distance;
                            // a closer one can only be in the next two rings
                            lastRing = Math.min(lastRing, ring + 2);
                        }
                    }
                }
            }
        }
        return best;
    }

    private static boolean matches(String structure, String wanted) {
        return structure.equals(wanted) || structure.startsWith(wanted + "_");
    }

    private String pickTemplate(VanillaStructureData data, String prefix, String contains, Random random) {
        List<String> names = data.templates.keySet().stream()
                .filter(n -> n.startsWith(prefix) && n.substring(prefix.length()).contains(contains))
                .sorted().toList();
        return names.get(random.nextInt(names.size()));
    }

    private int startHeight(VanillaStructureData.Structure structure, Random random) {
        var height = structure.height;
        if (height == null) {
            return 0;
        }
        if (height.has("absolute")) {
            return height.get("absolute").getAsInt();
        }
        if (height.has("min_inclusive") && height.has("max_inclusive")) {
            var min = height.getAsJsonObject("min_inclusive");
            var max = height.getAsJsonObject("max_inclusive");
            if (min.has("absolute") && max.has("absolute")) {
                int from = min.get("absolute").getAsInt();
                return from + random.nextInt(Math.max(1, max.get("absolute").getAsInt() - from + 1));
            }
        }
        return 0;
    }

    /** Highest natural ground block of the column. */
    private int surface(BaseFullChunk chunk, int x, int z, boolean oceanFloor) {
        for (int y = 255; y > this.level.getMinBlockY(); y--) {
            int id = chunk.getBlockId(x, y, z, 0);
            switch (id) {
                case BlockID.GRASS, BlockID.DIRT, BlockID.STONE, BlockID.SAND, BlockID.GRAVEL, BlockID.SANDSTONE,
                     BlockID.SNOW_BLOCK, BlockID.ICE, BlockID.PACKED_ICE, BlockID.PODZOL, BlockID.MYCELIUM,
                     BlockID.CLAY_BLOCK, BlockID.TERRACOTTA, BlockID.STAINED_TERRACOTTA, BlockID.RED_SANDSTONE,
                     BlockID.GRASS_PATH, BlockID.NETHERRACK, BlockID.BEDROCK -> {
                    return y;
                }
                case BlockID.WATER, BlockID.STILL_WATER -> {
                    if (!oceanFloor) {
                        return y;
                    }
                }
                default -> {
                }
            }
        }
        return 63;
    }

    /** Chunks with containers or typical player blocks are left untouched. */
    private boolean hasPlayerBuilds(BaseFullChunk chunk) {
        if (!chunk.getBlockEntities().isEmpty()) {
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (blockEntity instanceof InventoryHolder) {
                    return true;
                }
            }
        }
        int found = 0;
        for (int y = 55; y < 130; y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    switch (chunk.getBlockId(x, y, z, 0)) {
                        case BlockID.PLANKS, BlockID.GLASS, BlockID.GLASS_PANE, BlockID.CRAFTING_TABLE,
                             BlockID.FURNACE, BlockID.TORCH, BlockID.BRICKS_BLOCK, BlockID.COBBLESTONE,
                             BlockID.CONCRETE, BlockID.WOOL, BlockID.OAK_FENCE, BlockID.LADDER -> {
                            if (++found >= 6) {
                                return true;
                            }
                        }
                        default -> {
                        }
                    }
                }
            }
        }
        return false;
    }

    private void place(VanillaStructureData data, BaseFullChunk chunk, StructureAssembler.Piece piece,
                       int base, int[] ground) {
        VanillaStructureData.Template template = piece.template;
        int minY = this.level.getMinBlockY();
        int maxY = this.level.getMaxBlockY();
        int chunkMinX = chunk.getX() << 4;
        int chunkMinZ = chunk.getZ() << 4;
        int[] blocks = template.b;

        for (int i = 0; i < blocks.length; i += 4) {
            int[] pos = StructureAssembler.rotatePos(blocks[i], blocks[i + 2], piece.rotation, template.s[0], template.s[2]);
            int x = piece.x + pos[0] - chunkMinX;
            int z = piece.z + pos[1] - chunkMinZ;
            if (x < 0 || x > 15 || z < 0 || z > 15) {
                continue;
            }
            int id = blocks[i + 3];
            if (data.isAir(id) && (piece.keepTerrainAir || piece.terrain)) {
                continue;
            }
            int y = (piece.terrain ? ground[x << 4 | z] : base) + blocks[i + 1];
            if (y <= minY || y >= maxY) {
                continue;
            }
            int fullId = data.fullId(id, piece.rotation);
            if (fullId < 0) {
                continue;
            }
            BlockEntity old = chunk.getTile(x, y, z);
            if (old != null) {
                old.close();
            }
            chunk.setFullBlockId(x, y, z, 0, fullId);
            chunk.setFullBlockId(x, y, z, 1, data.isWaterlogged(id) ? BlockID.STILL_WATER << cn.nukkit.block.Block.DATA_BITS : 0);
        }

        for (Object[] loot : template.l) {
            this.placeLoot(data, chunk, piece, base, ground, loot);
        }
        for (Object[] entity : template.e) {
            this.spawnEntity(chunk, piece, base, ground, (List<?>) entity[0], (String) entity[1]);
        }
    }

    private Vector3 worldPos(StructureAssembler.Piece piece, int lx, int ly, int lz, BaseFullChunk chunk,
                             int base, int[] ground) {
        int[] pos = StructureAssembler.rotatePos(lx, lz, piece.rotation, piece.template.s[0], piece.template.s[2]);
        int x = piece.x + pos[0];
        int z = piece.z + pos[1];
        if (x >> 4 != chunk.getX() || z >> 4 != chunk.getZ()) {
            return null;
        }
        int y = (piece.terrain ? ground[(x & 15) << 4 | (z & 15)] : base) + ly;
        return y > this.level.getMinBlockY() && y < this.level.getMaxBlockY() ? new Vector3(x, y, z) : null;
    }

    private void placeLoot(VanillaStructureData data, BaseFullChunk chunk, StructureAssembler.Piece piece,
                           int base, int[] ground, Object[] loot) {
        Vector3 pos = this.worldPos(piece, num(loot[0]), num(loot[1]), num(loot[2]), chunk, base, ground);
        if (pos == null) {
            return;
        }
        String table = (String) loot[3];
        if (table.startsWith("bed:")) {
            if (chunk.getTile(pos.getFloorX() & 15, pos.getFloorY(), pos.getFloorZ() & 15) == null) {
                BlockEntity.createBlockEntity(BlockEntity.BED, chunk, BlockEntity.getDefaultCompound(pos, BlockEntity.BED)
                        .putByte("color", Integer.parseInt(table.substring(4))));
            }
            return;
        }
        int id = chunk.getBlockId(pos.getFloorX() & 15, pos.getFloorY(), pos.getFloorZ() & 15, 0);
        String type = switch (id) {
            case BlockID.CHEST, BlockID.TRAPPED_CHEST -> BlockEntity.CHEST;
            case BlockID.BARREL -> BlockEntity.BARREL;
            case BlockID.DISPENSER -> BlockEntity.DISPENSER;
            default -> null;
        };
        if (type == null || chunk.getTile(pos.getFloorX() & 15, pos.getFloorY(), pos.getFloorZ() & 15) != null) {
            return;
        }
        CompoundTag nbt = BlockEntity.getDefaultCompound(pos, type);
        if (BlockEntity.createBlockEntity(type, chunk, nbt) instanceof InventoryHolder holder) {
            long seed = this.level.getSeed() ^ Level.blockHash(pos.getFloorX(), pos.getFloorY(), pos.getFloorZ(), this.level.getDimensionData());
            StructureLoot.fill(data, table, holder.getInventory(), new Random(seed));
        }
    }

    private void spawnEntity(BaseFullChunk chunk, StructureAssembler.Piece piece, int base, int[] ground,
                             List<?> local, String id) {
        String type = switch (id) {
            case "minecraft:villager" -> "VillagerV2";
            case "minecraft:zombie_villager" -> "ZombieVillagerV2";
            case "minecraft:iron_golem" -> "IronGolem";
            case "minecraft:cat" -> "Cat";
            case "minecraft:horse" -> "Horse";
            case "minecraft:cow" -> "Cow";
            case "minecraft:sheep" -> "Sheep";
            case "minecraft:pig" -> "Pig";
            case "minecraft:camel" -> "Camel";
            case "minecraft:allay" -> "Allay";
            case "minecraft:piglin" -> "Piglin";
            case "minecraft:piglin_brute" -> "PiglinBrute";
            case "minecraft:hoglin" -> "Hoglin";
            default -> null;
        };
        if (type == null) {
            return;
        }
        Vector3 pos = this.worldPos(piece, num(local.get(0)), num(local.get(1)), num(local.get(2)), chunk, base, ground);
        if (pos == null) {
            return;
        }
        Entity entity = Entity.createEntity(type, chunk,
                Entity.getDefaultNBT(pos.add(0.5, 0, 0.5)));
        if (entity != null) {
            entity.spawnToAll();
        }
    }
}
