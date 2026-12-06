package cn.nukkit.ruppim;

import cn.nukkit.Player;
import cn.nukkit.Server;
import cn.nukkit.entity.Attribute;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.custom.EntityManager;
import cn.nukkit.entity.data.EntityMetadata;
import cn.nukkit.network.protocol.AddEntityPacket;
import cn.nukkit.network.protocol.RemoveEntityPacket;
import cn.nukkit.network.protocol.SetEntityLinkPacket;
import cn.nukkit.network.protocol.types.EntityLink;
import cn.nukkit.network.protocol.types.PropertySyncData;
import cn.nukkit.registry.Registries;

/**
 * A window without a block: the player gets an invisible entity with a container, nothing is placed in the world.
 * The size of the window is chosen by the InventoryUIResourcePack (tedo0627) from the prefix in the entity name.
 * Other plugins can use it too: {@link #ready()}, {@link #spawn(Player, int, String)}, {@link #remove(Player, long)}.
 */
public final class MenuCarrier {

    public static final String ID = "inventoryui:inventoryui";

    private MenuCarrier() {
    }

    /**
     * Registers the entity type. Must run before the network identifiers are built (the server start) and before
     * players join. Needs enable-experiment-mode. Does nothing if the type is already registered.
     *
     * @return false if the core did not take the type
     */
    public static boolean register() {
        try {
            if (!ready()) {
                EntityManager.get().registerDefinition(MenuCarrierEntity.DEF);
            }
            return ready();
        } catch (Throwable t) {
            Server.getInstance().getLogger().warning("MenuCarrier: the entity " + ID + " could not be registered: " + t);
            return false;
        }
    }

    public static boolean ready() {
        return Registries.ENTITY.getCustomEntityDefinition(ID) != null;
    }

    /** Sends a new carrier to this player only and makes him ride it. Returns the entity id. */
    public static long spawn(Player player, int slots, String title) {
        long eid = Entity.entityCount++;
        spawn(player, eid, slots, title);
        return eid;
    }

    /** The same with an entity id chosen by the caller. */
    public static void spawn(Player player, long eid, int slots, String title) {
        int rows = Math.min(6, (slots + 8) / 9);

        EntityMetadata metadata = new EntityMetadata()
                .putLong(Entity.DATA_FLAGS, (1L << Entity.DATA_FLAG_INVISIBLE) | (1L << Entity.DATA_FLAG_IMMOBILE)
                        | (1L << Entity.DATA_FLAG_SILENT))
                // no interaction button ("ride" / "sit") when the player aims at the carrier
                .putString(Entity.DATA_INTERACTIVE_TAG, "")
                // first digit = rows (1-6), second = 0 (no scroll)
                .putString(Entity.DATA_NAMETAG, "§" + rows + "§0§r§r§r§r§r§r§r§r§r" + title)
                .putFloat(Entity.DATA_BOUNDING_BOX_WIDTH, 0f)
                .putFloat(Entity.DATA_BOUNDING_BOX_HEIGHT, 0f)
                .putByte(Entity.DATA_CONTAINER_TYPE, 0)
                .putInt(Entity.DATA_CONTAINER_BASE_SIZE, slots);

        AddEntityPacket add = new AddEntityPacket();
        add.entityUniqueId = eid;
        add.entityRuntimeId = eid;
        add.id = ID;
        add.type = Registries.ENTITY.getCustomEntityDefinition(ID).getRuntimeId();
        add.x = (float) player.x;
        add.y = (float) player.y;
        add.z = (float) player.z;
        add.metadata = metadata;
        add.attributes = new Attribute[0];
        add.links = new EntityLink[0];
        add.properties = new PropertySyncData(new int[0], new float[0]);
        player.dataPacket(add);

        SetEntityLinkPacket link = new SetEntityLinkPacket();
        link.vehicleUniqueId = player.getId();
        link.riderUniqueId = eid;
        link.type = SetEntityLinkPacket.TYPE_RIDE;
        link.immediate = 1;
        link.riderInitiated = true;
        player.dataPacket(link);
    }

    public static void remove(Player player, long eid) {
        SetEntityLinkPacket link = new SetEntityLinkPacket();
        link.vehicleUniqueId = player.getId();
        link.riderUniqueId = eid;
        link.type = SetEntityLinkPacket.TYPE_REMOVE;
        link.immediate = 1;
        player.dataPacket(link);

        RemoveEntityPacket remove = new RemoveEntityPacket();
        remove.eid = eid;
        player.dataPacket(remove);
    }
}
