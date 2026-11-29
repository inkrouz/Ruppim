package cn.nukkit.utils;

import cn.nukkit.Nukkit;
import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.blockentity.BlockEntity;
import cn.nukkit.blockentity.BlockEntityContainer;
import cn.nukkit.command.CommandSender;
import cn.nukkit.entity.item.EntityItem;
import cn.nukkit.inventory.Inventory;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import lombok.extern.log4j.Log4j2;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ruppim: items banned with /itemban. A banned item cannot be held, dropped, picked up or obtained in any way.
 * The data is kept in ruppim-itembans.json (owners + banned keys).
 */
@Log4j2
public final class ItemBan {

    private static final File FILE = new File(Nukkit.DATA_PATH, "ruppim-itembans.json");
    private static final Set<String> BANNED = ConcurrentHashMap.newKeySet();
    private static final Set<String> OWNERS = ConcurrentHashMap.newKeySet();
    private static volatile boolean any;

    static {
        load();
    }

    private ItemBan() {
    }

    private static void load() {
        try {
            String prop = System.getProperty("ruppim.owner");
            if (prop != null) {
                for (String s : prop.split("[,;]")) {
                    if (!s.isBlank()) {
                        OWNERS.add(s.trim().toLowerCase(Locale.ROOT));
                    }
                }
            }
            if (!FILE.exists()) {
                return;
            }
            JsonObject root = JsonParser.parseString(Files.readString(FILE.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.has("owners")) {
                root.getAsJsonArray("owners").forEach(e -> OWNERS.add(e.getAsString().toLowerCase(Locale.ROOT)));
            }
            if (root.has("banned")) {
                root.getAsJsonArray("banned").forEach(e -> BANNED.add(e.getAsString()));
            }
            any = !BANNED.isEmpty();
        } catch (Exception e) {
            log.warn("Could not read {}: {}", FILE.getName(), e.getMessage());
        }
    }

    private static synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            JsonArray owners = new JsonArray();
            OWNERS.forEach(owners::add);
            JsonArray banned = new JsonArray();
            BANNED.forEach(banned::add);
            root.add("owners", owners);
            root.add("banned", banned);
            Gson gson = new GsonBuilder().setPrettyPrinting().create();
            Files.writeString(FILE.toPath(), gson.toJson(root), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("Could not save {}: {}", FILE.getName(), e.getMessage());
        }
        any = !BANNED.isEmpty();
    }

    public static String keyOf(Item item) {
        String id = item.getNamespaceId();
        return item.hasMeta() && item.getDamage() != 0 ? id + ":" + item.getDamage() : id;
    }

    public static boolean isBanned(Item item) {
        if (!any || item == null || item.getId() == 0 || item.getCount() <= 0) {
            return false;
        }
        String id = item.getNamespaceId();
        return BANNED.contains(id) || (item.hasMeta() && item.getDamage() != 0 && BANNED.contains(id + ":" + item.getDamage()));
    }

    public static List<String> list() {
        List<String> result = new ArrayList<>(BANNED);
        Collections.sort(result);
        return result;
    }

    public static boolean ban(Item item) {
        boolean added = BANNED.add(keyOf(item));
        save();
        if (added) {
            sweepAll();
        }
        return added;
    }

    public static boolean unban(String key) {
        boolean removed = BANNED.remove(key);
        save();
        return removed;
    }

    public static boolean isOwner(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            return true;
        }
        if (OWNERS.isEmpty()) {
            // nobody is configured yet: operators may use it (set owners with /itemban owner add <name>)
            return player.isOp();
        }
        return OWNERS.contains(player.getName().toLowerCase(Locale.ROOT));
    }

    public static boolean ownersConfigured() {
        return !OWNERS.isEmpty();
    }

    public static boolean addOwner(String name) {
        boolean added = OWNERS.add(name.toLowerCase(Locale.ROOT));
        save();
        return added;
    }

    public static boolean removeOwner(String name) {
        boolean removed = OWNERS.remove(name.toLowerCase(Locale.ROOT));
        save();
        return removed;
    }

    public static Set<String> owners() {
        return OWNERS;
    }

    /** Removes banned items from one inventory. */
    public static void sweep(Inventory inventory) {
        if (!any || inventory == null) {
            return;
        }
        for (Map.Entry<Integer, Item> entry : new java.util.HashMap<>(inventory.getContents()).entrySet()) {
            if (isBanned(entry.getValue())) {
                inventory.clear(entry.getKey());
            }
        }
    }

    public static void sweepPlayer(Player player) {
        if (!any) {
            return;
        }
        sweep(player.getInventory());
        sweep(player.getOffhandInventory());
        if (player.getCursorInventory() != null) {
            sweep(player.getCursorInventory());
        }
    }

    /** Players, chests and dropped items of every loaded level. */
    public static void sweepAll() {
        Server server = Server.getInstance();
        if (server == null) {
            return;
        }
        for (Player player : server.getOnlinePlayers().values()) {
            sweepPlayer(player);
        }
        for (Level level : server.getLevels().values()) {
            for (var chunk : level.getChunks().values()) {
                for (BlockEntity entity : chunk.getBlockEntities().values()) {
                    if (entity instanceof BlockEntityContainer container) {
                        sweep(container.getInventory());
                    }
                }
            }
            for (var entity : level.getEntities()) {
                if (entity instanceof EntityItem item && isBanned(item.getItem())) {
                    item.close();
                }
            }
        }
    }
}
