package io.github.mackery6969.ragdollcorpses;

import com.mojang.authlib.GameProfile;
import de.maxhenkel.corpse.Main;
import de.maxhenkel.corpse.entities.CorpseEntity;
import dev.leo.sableplayerragdoll.api.PlayerlessDespawnRule;
import dev.leo.sableplayerragdoll.api.PlayerlessRagdollSession;
import dev.leo.sableplayerragdoll.api.RagdollAPI;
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
import net.minecraft.Util;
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
 * Keeps every player corpse and its ragdoll together.
 *
 * <p>The corpse entity stays the only owner of the items. While its ragdoll is loaded, the corpse is
 * invisible and follows the torso. If the ragdoll can't be created or goes missing, the corpse turns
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
    private static final Map<UUID, DeathSnapshot> DEATHS = new HashMap<>();
    private static final Map<UUID, Integer> ORPHAN_SCANS = new HashMap<>();

    private CorpseRagdolls() {
    }

    static void register(IEventBus bus) {
        // Must run before Sable Ragdolls and Corpse handle the death.
        bus.addListener(EventPriority.HIGHEST, CorpseRagdolls::onLivingDeath);
        bus.addListener(CorpseRagdolls::onEntityJoin);
        bus.addListener(CorpseRagdolls::onEntityLeave);
        bus.addListener(CorpseRagdolls::onEntityTick);
        bus.addListener(CorpseRagdolls::onLevelTick);
        bus.addListener(CorpseRagdolls::onServerTick);
        bus.addListener(CorpseRagdolls::onRagdollInteract);
        bus.addListener(CorpseRagdolls::onServerStopped);
    }

    /** The ragdoll that currently belongs to this corpse, or null if it has none. */
    @Nullable
    public static UUID ragdollOf(CorpseEntity corpse) {
        CorpseLink link = LINKS.get(corpse.getUUID());
        return link == null ? null : link.ragdollId;
    }

    private static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            DEATHS.put(player.getUUID(), DeathSnapshot.capture(player, event.getSource()));
        }
    }

    private static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof CorpseEntity corpse)) {
            return;
        }
        CorpseLink link = new CorpseLink(corpse);
        UUID saved = CorpseLink.savedRagdoll(corpse);
        if (saved != null) {
            link.ragdollId = saved;
        } else {
            boolean cameFromOtherDimension = CorpseLink.hasSavedLink(corpse);
            DeathSnapshot death = corpse.getCorpseUUID().map(DEATHS::remove).orElse(null);
            if (death == null && !cameFromOtherDimension) {
                return; // Summoned, or older than this mod: leave it to Corpse.
            }
            link.death = death;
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
            RagdollAPI.remove(level, link.ragdollId);
        }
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
        if (link.ragdollId == null && !createRagdoll(level, link)) {
            unlink(link);
            return;
        }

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
            RagdollAPI.remove(level, link.ragdollId);
            corpse.setPos(position.x, level.getMinBuildHeight(), position.z);
            unlink(link);
            return;
        }
        hide(corpse);
        corpse.setDeltaMovement(Vec3.ZERO);
        corpse.setPos(position.x, position.y - TORSO_HALF_THICKNESS, position.z);

        if (corpse.tickCount % REFRESH_INTERVAL == 0) {
            refreshAppearance(level, link, torso);
        }
    }

    private static boolean createRagdoll(ServerLevel level, CorpseLink link) {
        CorpseEntity corpse = link.corpse;
        DeathSnapshot death = link.death;
        link.death = null;
        UUID ragdoll = death == null ? null : death.ragdollId();
        if (ragdoll == null) {
            if (isInVoid(level, corpse.getY() - 1.0)) {
                return false;
            }
            Vec3 velocity = death == null ? Vec3.ZERO : death.velocity();
            PlayerlessRagdollSession session = RagdollAPI.spawnPlayerless(
                    level, corpse.position(), corpse.getYRot(), profile(level, corpse), velocity, PlayerlessDespawnRule.never());
            if (session == null) {
                RagdollCorpses.LOGGER.warn("No ragdoll could be created for the corpse of {}, keeping the normal corpse", corpse.getCorpseName());
                return false;
            }
            ragdoll = session.id();
        }
        link.attach(ragdoll);
        RagdollAPI.setCorpse(level, ragdoll, true);
        RagdollEquipmentSnapshot worn = vanillaEquipment(corpse);
        if (death != null) {
            worn = worn.merge(death.accessories());
        }
        applyEquipment(level, link, worn);
        return true;
    }

    private static GameProfile profile(ServerLevel level, CorpseEntity corpse) {
        UUID id = corpse.getCorpseUUID().orElse(Util.NIL_UUID);
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
        // The online player's profile has the skin textures, so clients don't have to look them up.
        return player != null ? player.getGameProfile() : new GameProfile(id, corpse.getCorpseName());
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
                RagdollAPI.remove(level, ragdollId);
            }
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        // The corpse appears while the death is handled. Anything left here had no corpse: keepInventory
        // is on, or another mod cancelled the death.
        for (DeathSnapshot death : DEATHS.values()) {
            if (death.ragdollId() != null) {
                RagdollAPI.remove(death.level(), death.ragdollId());
            }
        }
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
}
