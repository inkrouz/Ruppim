package su.ruppim.potions;

import cn.nukkit.Player;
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
 * The window size is chosen by the InventoryUIResourcePack from the prefix in the entity name.
 */
final class EntityMenu {

    static final String ID = "inventoryui:inventoryui";

    private EntityMenu() {
    }

    /** Call in onLoad, before players join. Returns false if the core refused to register the type. */
    static boolean register() {
        try {
            EntityManager.get().registerDefinition(InvEntity.DEF);
            try {
                Registries.ENTITY.buildNetworkIdentifiersCache();
            } catch (Throwable ignored) {
                // the cache is rebuilt by the core on start anyway
            }
            return ready();
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean ready() {
        return Registries.ENTITY.getCustomEntityDefinition(ID) != null;
    }

    /** Sends the entity to this player only and makes him ride it. Returns the entity id. */
    static long spawn(Player player, int slots, String title) {
        long eid = Entity.entityCount++;
        int rows = Math.min(6, (slots + 8) / 9);

        EntityMetadata metadata = new EntityMetadata()
                .putLong(Entity.DATA_FLAGS, 1L << Entity.DATA_FLAG_INVISIBLE)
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
        add.type = InvEntity.DEF.getRuntimeId();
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
        return eid;
    }

    static void remove(Player player, long eid) {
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
