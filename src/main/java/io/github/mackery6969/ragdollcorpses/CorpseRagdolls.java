package io.github.mackery6969.ragdollcorpses;

import de.maxhenkel.corpse.Main;
import de.maxhenkel.corpse.entities.CorpseEntity;
import dev.leo.ragdollcorpse.corpse.CorpseDeathHandler;
import dev.leo.ragdollcorpse.corpse.CorpseSavedData;
import dev.leo.sableplayerragdoll.api.RagdollAPI;
import dev.leo.sableplayerragdoll.api.RagdollEquipmentScope;
import dev.leo.sableplayerragdoll.api.RagdollEquipmentSnapshot;
import dev.leo.sableplayerragdoll.api.RagdollInteractEvent;
import dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity;
import dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership;
import dev.leo.sableplayerragdoll.physics.RagdollRelationships;
import dev.ryanhcode.sable.Sable;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps every player corpse and its ragdoll together. Sable: Ragdoll Corpse creates the ragdoll, and Corpse
 * creates the corpse.
 *
 * <p>The corpse entity stays the only owner of the items. While its ragdoll is loaded, the corpse is
 * invisible and follows the torso. If there is no ragdoll or it goes missing, the corpse turns
 * back into a normal one, so the items can always be reached.
 */
public final class CorpseRagdolls {
    /** How long a ragdoll may be missing, for example while its chunk loads, before the corpse shows itself. */
    static final int MISSING_GRACE_TICKS = 100;
    private static final int REFRESH_INTERVAL = 10;
    private static final int ORPHAN_SCAN_INTERVAL = 100;
    private static final int ORPHAN_SCANS_BEFORE_REMOVAL = 3;
    /** The corpse's origin is at its bottom, half a torso below the ragdoll's centre. */
    private static final double TORSO_HALF_THICKNESS = 0.125;

    private static final Map<UUID, CorpseLink> LINKS = new HashMap<>();
    private static final Map<UUID, PendingDeath> DEATHS = new HashMap<>();
    private static final Map<UUID, Integer> ORPHAN_SCANS = new HashMap<>();

    private CorpseRagdolls() {
    }

    static void register(IEventBus bus) {
        // Must run after Sable: Ragdoll Corpse creates the ragdoll, and before the player loses the items.
        bus.addListener(EventPriority.LOW, CorpseRagdolls::onLivingDeath);
        bus.addListener(CorpseRagdolls::onEntityJoin);
        bus.addListener(CorpseRagdolls::onEntityLeave);
        bus.addListener(CorpseRagdolls::onEntityTick);
        bus.addListener(CorpseRagdolls::onLevelTick);
        bus.addListener(CorpseRagdolls::onServerTick);
        // Must run before Sable: Ragdoll Corpse opens its own screen.
        bus.addListener(EventPriority.HIGHEST, CorpseRagdolls::onRagdollInteract);
        bus.addListener(CorpseRagdolls::onServerStopped);
    }

    /** The ragdoll that currently belongs to this corpse, or null if it has none. */
    @Nullable
    public static UUID ragdollOf(CorpseEntity corpse) {
        CorpseLink link = LINKS.get(corpse.getUUID());
        return link == null ? null : link.ragdollId;
    }

    private static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID ragdollId = CorpseDeathHandler.peekPendingCorpse(player.getUUID());
        if (ragdollId != null) {
            DEATHS.put(player.getUUID(), new PendingDeath(ragdollId,
                    RagdollAPI.captureEquipment(player, RagdollEquipmentScope.OPTIONAL_MODS)));
        }
    }

    /**
     * Registers the dead player's ragdoll with Sable: Ragdoll Corpse without any items, so that its recovery
     * compass and cleanup keep working. Returns false if Corpse won't create a corpse for this death.
     */
    public static boolean registerEmptyRagdoll(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
            return false;
        }
        UUID ragdollId = CorpseDeathHandler.takePendingCorpse(player.getUUID());
        if (ragdollId == null) {
            return false;
        }
        CorpseSavedData.get(level).store(ragdollId, List.of(), List.of(), player.getGameProfile().getName(),
                player.getUUID(), player.blockPosition(), CorpseDeathHandler.takePendingEquipment(player.getUUID()));
        return true;
    }

    private static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof CorpseEntity corpse)) {
            return;
        }
        CorpseLink link = new CorpseLink(corpse);
        UUID saved = CorpseLink.savedRagdoll(corpse);
        PendingDeath death = corpse.getCorpseUUID().map(DEATHS::remove).orElse(null);
        if (saved != null) {
            link.ragdollId = saved;
        } else if (death != null) {
            link.attach(death.ragdollId());
            link.newAccessories = death.accessories();
        } else {
            if (CorpseLink.hasSavedLink(corpse)) {
                // Moved here from another dimension, where the ragdoll was removed.
                link.detach();
                show(corpse);
            }
            return;
        }
        LINKS.put(corpse.getUUID(), link);
        hide(corpse);
    }

    private static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof CorpseEntity corpse)) {
            return;
        }
        CorpseLink link = LINKS.get(corpse.getUUID());
        if (link == null || link.corpse != corpse) {
            return;
        }
        LINKS.remove(corpse.getUUID());
        Entity.RemovalReason reason = corpse.getRemovalReason();
        boolean gone = reason != null && (reason.shouldDestroy() || reason == Entity.RemovalReason.CHANGED_DIMENSION);
        if (gone && link.ragdollId != null) {
            removeRagdoll(level, link.ragdollId);
        }
    }

    private static void removeRagdoll(ServerLevel level, UUID ragdollId) {
        CorpseSavedData.get(level).releaseCorpseNow(ragdollId, level);
        RagdollAPI.remove(level, ragdollId);
    }

    private static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof CorpseEntity corpse) || corpse.isRemoved()) {
            return;
        }
        // The ragdoll has its own collision, so an invisible corpse must not stop players placing blocks.
        corpse.blocksBuilding = !corpse.isInvisible();
        if (corpse.level() instanceof ServerLevel level) {
            CorpseLink link = LINKS.get(corpse.getUUID());
            if (link != null) {
                tickLink(level, link);
            }
        }
    }

    private static void tickLink(ServerLevel level, CorpseLink link) {
        CorpseEntity corpse = link.corpse;
        RagdollPartBlockEntity torso = link.torso(level);
        if (torso == null) {
            if (++link.ticksWithoutRagdoll == MISSING_GRACE_TICKS) {
                show(corpse);
            }
            return;
        }
        link.ticksWithoutRagdoll = 0;

        Vec3 position = worldPosition(level, torso);
        if (isInVoid(level, position.y)) {
            removeRagdoll(level, link.ragdollId);
            corpse.setPos(position.x, level.getMinBuildHeight(), position.z);
            unlink(link);
            return;
        }
        hide(corpse);
        corpse.setPortalCooldown(); // The ragdoll can't follow the corpse through a portal.
        corpse.setDeltaMovement(Vec3.ZERO);
        corpse.setPos(position.x, position.y - TORSO_HALF_THICKNESS, position.z);

        if (link.newAccessories != null) {
            // Without items in its own inventory, Sable: Ragdoll Corpse undressed the ragdoll.
            applyEquipment(level, link, vanillaEquipment(corpse).merge(link.newAccessories));
            link.newAccessories = null;
        }
        if (corpse.tickCount % REFRESH_INTERVAL == 0) {
            refreshAppearance(level, link, torso);
        }
    }

    private static RagdollEquipmentSnapshot vanillaEquipment(CorpseEntity corpse) {
        Map<EquipmentSlot, ItemStack> items = new EnumMap<>(EquipmentSlot.class);
        List<ItemStack> equipment = corpse.getEquipment();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            items.put(slot, slot.ordinal() < equipment.size() ? equipment.get(slot.ordinal()) : ItemStack.EMPTY);
        }
        return new RagdollEquipmentSnapshot(items, Map.of(), Map.of());
    }

    private static RagdollEquipmentSnapshot currentEquipment(RagdollPartBlockEntity part) {
        Map<EquipmentSlot, ItemStack> items = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            items.put(slot, part.itemBySlot(slot));
        }
        return new RagdollEquipmentSnapshot(items,
                part.getCurioItems(), part.getCurioCosmeticItems(), part.getCurioRenderOptions(),
                part.getAccessoriesItems(), part.getAccessoriesCosmeticItems(), part.getAccessoriesRenderOptions());
    }

    /** Dresses the ragdoll in whatever part of the given equipment is still inside the corpse. */
    private static void applyEquipment(ServerLevel level, CorpseLink link, RagdollEquipmentSnapshot worn) {
        List<ItemStack> available = Main.SERVER_CONFIG.renderEquipment.get() ? link.corpse.getDeath().getAllItems() : List.of();
        link.knownItemCount = itemCount(link.corpse);
        RagdollAPI.applyEquipmentSnapshot(level, link.ragdollId, worn.filteredByAvailableItems(available));
    }

    private static int itemCount(CorpseEntity corpse) {
        return corpse.getDeath().getAllItems().stream().mapToInt(ItemStack::getCount).sum();
    }

    private static void refreshAppearance(ServerLevel level, CorpseLink link, RagdollPartBlockEntity torso) {
        boolean skeleton = link.corpse.isSkeleton();
        for (var member : RagdollRelationships.members(torso)) {
            if (member instanceof RagdollPartBlockEntity part && RagdollMarks.update(part, link.corpse.getUUID(), skeleton)) {
                level.sendBlockUpdated(part.getBlockPos(), part.getBlockState(), part.getBlockState(), 3);
            }
        }
        if (link.knownItemCount != itemCount(link.corpse)) {
            applyEquipment(level, link, currentEquipment(torso));
        }
    }

    private static void onRagdollInteract(RagdollInteractEvent event) {
        CorpseEntity corpse = corpseOf(event.level(), event.rootId());
        if (corpse == null) {
            return;
        }
        event.setCanceled(true);
        ServerPlayer player = event.player();
        // Both hands send an interaction, so the screen can already be open.
        if (player.isSpectator() || player.containerMenu != player.inventoryMenu) {
            return;
        }
        // Corpse only lets the screen open this close to the corpse. A ragdoll's limbs reach further than that.
        if (corpse.distanceTo(player) > player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE) + 1.5) {
            player.displayClientMessage(Component.translatable("message.ragdoll_corpses.too_far"), true);
            return;
        }
        corpse.interact(player, InteractionHand.MAIN_HAND);
    }

    @Nullable
    private static CorpseEntity corpseOf(ServerLevel level, UUID ragdollId) {
        for (CorpseLink link : LINKS.values()) {
            if (ragdollId.equals(link.ragdollId) && link.corpse.level() == level && !link.corpse.isRemoved()) {
                return link.corpse;
            }
        }
        return null;
    }

    /** Removes ragdolls whose corpse disappeared while the ragdoll was unloaded. */
    private static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % ORPHAN_SCAN_INTERVAL != 0) {
            return;
        }
        for (var block : RagdollBlockOwnership.loadedBlocks(level)) {
            if (!(block instanceof RagdollPartBlockEntity part) || part.bodyPart() != RagdollPartBlockEntity.BodyPart.TORSO) {
                continue;
            }
            UUID corpseId = RagdollMarks.corpseId(part);
            UUID ragdollId = part.ragdollIdentity().owner();
            if (corpseId == null || ragdollId == null) {
                continue;
            }
            boolean orphaned = level.getEntity(corpseId) == null
                    && level.areEntitiesLoaded(ChunkPos.asLong(BlockPos.containing(worldPosition(level, part))));
            if (!orphaned) {
                ORPHAN_SCANS.remove(ragdollId);
            } else if (ORPHAN_SCANS.merge(ragdollId, 1, Integer::sum) >= ORPHAN_SCANS_BEFORE_REMOVAL) {
                ORPHAN_SCANS.remove(ragdollId);
                removeRagdoll(level, ragdollId);
            }
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        // The corpse appears while the death is handled, so these deaths had none.
        DEATHS.clear();
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        LINKS.clear();
        DEATHS.clear();
        ORPHAN_SCANS.clear();
    }

    private static Vec3 worldPosition(ServerLevel level, RagdollPartBlockEntity part) {
        return Sable.HELPER.projectOutOfSubLevel(level, Vec3.atCenterOf(part.getBlockPos()));
    }

    private static boolean isInVoid(ServerLevel level, double y) {
        return y < level.getMinBuildHeight() && !Main.SERVER_CONFIG.fallIntoVoid.get();
    }

    private static void unlink(CorpseLink link) {
        link.detach();
        LINKS.remove(link.corpse.getUUID());
        show(link.corpse);
    }

    private static void hide(CorpseEntity corpse) {
        corpse.setInvisible(true);
        corpse.setNoGravity(true);
    }

    private static void show(CorpseEntity corpse) {
        corpse.setInvisible(false);
        corpse.setNoGravity(false);
    }

    /**
     * @param accessories Curios and Accessories items, which are already gone when the corpse appears
     */
    private record PendingDeath(UUID ragdollId, RagdollEquipmentSnapshot accessories) {
    }
}
