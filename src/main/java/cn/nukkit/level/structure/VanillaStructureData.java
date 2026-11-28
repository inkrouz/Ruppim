package cn.nukkit.level.structure;

import cn.nukkit.level.GlobalBlockPalette;
import cn.nukkit.level.format.leveldb.BlockStateMapping;
import cn.nukkit.level.format.leveldb.NukkitLegacyMapper;
import cn.nukkit.utils.Hash;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import lombok.extern.log4j.Log4j2;
import org.cloudburstmc.nbt.NbtMap;
import org.cloudburstmc.nbt.NbtMapBuilder;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Vanilla structures converted from Java Edition by tools/convert_structures.py.
 */
@Log4j2
public final class VanillaStructureData {

    private static final String RESOURCE = "structures/vanilla_structures.json.gz";
    private static VanillaStructureData instance;
    private static boolean failed;

    /** [bedrock palette index for rotation 0..3, waterlogged] */
    int[][] palette;
    Map<String, Template> templates;
    Map<String, Pool> pools;
    Map<String, Structure> structures;
    Map<String, StructureSet> sets;
    Map<String, JsonObject> loot;

    private transient int[][] fullIds;
    private transient boolean[] air;

    static final class Template {
        int[] s;
        /** flat list of x, y, z, state */
        int[] b;
        List<Object[]> j;
        List<Object[]> l;
        List<Object[]> e;
    }

    static final class Pool {
        String f;
        /** [template ("" = empty), weight, projection, legacy] */
        List<Object[]> e;
    }

    static final class Structure {
        String type;
        List<String> biomes;
        String pool;
        int size;
        int max;
        String anchor;
        boolean surface;
        JsonObject height;
    }

    static final class StructureSet {
        int spacing;
        int separation;
        long salt;
        double frequency;
        List<Object[]> list;
    }

    static synchronized VanillaStructureData get() {
        if (instance == null && !failed) {
            try (InputStream stream = VanillaStructureData.class.getClassLoader().getResourceAsStream(RESOURCE);
                 Reader reader = new InputStreamReader(new GZIPInputStream(stream), StandardCharsets.UTF_8)) {
                VanillaStructureData data = new Gson().fromJson(reader, VanillaStructureData.class);
                data.resolveBlocks();
                instance = data;
            } catch (Exception e) {
                failed = true;
                log.error("Failed to load vanilla structures", e);
            }
        }
        return instance;
    }

    private void resolveBlocks() {
        List<NbtMap> states = NukkitLegacyMapper.loadBlockPalette();
        BlockStateMapping mapping = BlockStateMapping.get();
        this.fullIds = new int[this.palette.length][4];
        this.air = new boolean[this.palette.length];
        for (int i = 0; i < this.palette.length; i++) {
            for (int r = 0; r < 4; r++) {
                NbtMap state = states.get(this.palette[i][r]);
                NbtMapBuilder builder = NbtMapBuilder.from(state);
                builder.remove("network_id");
                builder.remove("name_hash");
                builder.remove("block_id");
                this.fullIds[i][r] = mapping.getLegacyMapper().hashIdToFullId(Hash.hashBlock(builder.build()));
                if (r == 0) {
                    this.air[i] = state.getString("name").equals("minecraft:air");
                }
            }
        }
    }

    int fullId(int state, int rotation) {
        return this.fullIds[state][rotation];
    }

    boolean isAir(int state) {
        return this.air[state];
    }

    boolean isWaterlogged(int state) {
        return this.palette[state][4] != 0;
    }

    static int num(Object o) {
        return ((Number) o).intValue();
    }
}
