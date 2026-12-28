package io.github.mackery6969.ragdollcorpses;

import dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Data this mod keeps on each ragdoll body part. It lives in the block entity's persistent data, so it
 * is saved with the ragdoll and reaches clients in the part's normal update packet.
 */
public final class RagdollMarks {
    private static final String KEY = RagdollCorpses.MODID;
    private static final String CORPSE = "Corpse";
    private static final String SKELETON = "Skeleton";

    private RagdollMarks() {
    }

    public static boolean isSkeleton(RagdollPartBlockEntity part) {
        return part.getPersistentData().getCompound(KEY).getBoolean(SKELETON);
    }

    @Nullable
    public static UUID corpseId(RagdollPartBlockEntity part) {
        CompoundTag tag = part.getPersistentData().getCompound(KEY);
        return tag.hasUUID(CORPSE) ? tag.getUUID(CORPSE) : null;
    }

    /** Returns true if the part changed and has to be sent to clients again. */
    static boolean update(RagdollPartBlockEntity part, UUID corpse, boolean skeleton) {
        if (corpse.equals(corpseId(part)) && isSkeleton(part) == skeleton) {
            return false;
        }
        CompoundTag tag = new CompoundTag();
        tag.putUUID(CORPSE, corpse);
        tag.putBoolean(SKELETON, skeleton);
        part.getPersistentData().put(KEY, tag);
        part.setChanged();
        return true;
    }
}
