package io.github.mackery6969.ragdollcorpses;

import de.maxhenkel.corpse.entities.CorpseEntity;
import dev.leo.sableplayerragdoll.api.RagdollEquipmentSnapshot;
import dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity;
import dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership;
import dev.leo.sableplayerragdoll.physics.RagdollRelationships;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/** Runtime state for one corpse. Only the ragdoll's id and dimension are saved, on the corpse itself. */
final class CorpseLink {
    private static final String KEY = RagdollCorpses.MODID;
    private static final String RAGDOLL = "Ragdoll";
    private static final String DIMENSION = "Dimension";
    private static final int SEARCH_INTERVAL = 10;

    final CorpseEntity corpse;
    @Nullable
    UUID ragdollId;
    /** Set from the death until the ragdoll has been dressed. */
    @Nullable
    RagdollEquipmentSnapshot newAccessories;
    int ticksWithoutRagdoll;
    int knownItemCount = -1;
    @Nullable
    private RagdollPartBlockEntity torso;

    CorpseLink(CorpseEntity corpse) {
        this.corpse = corpse;
    }

    @Nullable
    static UUID savedRagdoll(CorpseEntity corpse) {
        CompoundTag tag = corpse.getPersistentData().getCompound(KEY);
        boolean sameDimension = tag.getString(DIMENSION).equals(corpse.level().dimension().location().toString());
        return sameDimension && tag.hasUUID(RAGDOLL) ? tag.getUUID(RAGDOLL) : null;
    }

    static boolean hasSavedLink(CorpseEntity corpse) {
        return corpse.getPersistentData().contains(KEY);
    }

    void attach(UUID ragdoll) {
        ragdollId = ragdoll;
        CompoundTag tag = new CompoundTag();
        tag.putUUID(RAGDOLL, ragdoll);
        tag.putString(DIMENSION, corpse.level().dimension().location().toString());
        corpse.getPersistentData().put(KEY, tag);
    }

    void detach() {
        ragdollId = null;
        torso = null;
        corpse.getPersistentData().remove(KEY);
    }

    @Nullable
    RagdollPartBlockEntity torso(ServerLevel level) {
        if (torso != null && RagdollRelationships.live(torso, level)) {
            return torso;
        }
        torso = null;
        // Finding a part walks every loaded ragdoll, so don't do it each tick while this one is unloaded.
        if (ragdollId != null && ticksWithoutRagdoll % SEARCH_INTERVAL == 0
                && RagdollBlockOwnership.findLimb(level, ragdollId) instanceof RagdollPartBlockEntity found) {
            torso = found;
        }
        return torso;
    }
}
