package su.ruppim.potions;

import cn.nukkit.entity.Entity;
import cn.nukkit.entity.custom.CustomEntity;
import cn.nukkit.entity.custom.EntityDefinition;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.nbt.tag.CompoundTag;

/** Stub that only registers the entity type inventoryui:inventoryui. It is never created in the world. */
public class InvEntity extends Entity implements CustomEntity {

    public static final EntityDefinition DEF = EntityDefinition.builder()
            .identifier(EntityMenu.ID)
            .spawnEgg(false)
            .implementation(InvEntity.class)
            .build();

    public InvEntity(FullChunk chunk, CompoundTag nbt) {
        super(chunk, nbt);
    }

    @Override
    public EntityDefinition getEntityDefinition() {
        return DEF;
    }

    @Override
    public int getNetworkId() {
        return DEF.getRuntimeId();
    }
}
