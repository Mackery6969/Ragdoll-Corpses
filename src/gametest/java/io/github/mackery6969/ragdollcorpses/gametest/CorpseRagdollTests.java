package io.github.mackery6969.ragdollcorpses.gametest;

import com.mojang.authlib.GameProfile;
import de.maxhenkel.corpse.corelib.death.Death;
import de.maxhenkel.corpse.corelib.death.DeathManager;
import de.maxhenkel.corpse.entities.CorpseEntity;
import de.maxhenkel.corpse.gui.CorpseInventoryContainer;
import dev.leo.ragdollcorpse.corpse.CorpseSavedData;
import dev.leo.sableplayerragdoll.api.RagdollAPI;
import dev.leo.sableplayerragdoll.api.RagdollInteractEvent;
import dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity;
import dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership;
import dev.leo.sableplayerragdoll.physics.RagdollOwnedBlock;
import dev.ryanhcode.sable.Sable;
import io.github.mackery6969.ragdollcorpses.CorpseRagdolls;
import io.github.mackery6969.ragdollcorpses.RagdollCorpses;
import io.github.mackery6969.ragdollcorpses.RagdollMarks;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(RagdollCorpses.MODID)
@PrefixGameTestTemplate(false)
public final class CorpseRagdollTests {
    private static final int SETTLE_TICKS = 60;

    @GameTest(template = "floor", timeoutTicks = 200)
    public static void deathLeavesRagdollWithItems(GameTestHelper helper) {
        ServerPlayer player = killPlayer(helper);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            CorpseEntity corpse = corpseOf(helper, player);
            helper.assertTrue(player.getInventory().isEmpty(), "player should have lost the items");
            helper.assertTrue(count(corpse) == 6, "corpse should hold 6 items but holds " + count(corpse));
            Death history = DeathManager.getDeath(helper.getLevel(), player.getUUID(), corpse.getDeath().getId());
            helper.assertTrue(history != null && history.getAllItems().stream().mapToInt(ItemStack::getCount).sum() == 6,
                    "the death history should list the 6 items");
            var otherInventory = CorpseSavedData.get(helper.getLevel()).getContainer(CorpseRagdolls.ragdollOf(corpse));
            helper.assertTrue(otherInventory != null && otherInventory.isEmpty(), "Ragdoll Corpse should know the ragdoll but hold no items");
            helper.assertTrue(corpse.isInvisible() && !corpse.isPickable(), "corpse should be hidden behind its ragdoll");
            List<RagdollPartBlockEntity> parts = parts(helper, corpse);
            helper.assertTrue(parts.size() == 6, "expected 6 body parts, found " + parts.size());
            helper.assertTrue(parts.stream().allMatch(RagdollPartBlockEntity::isCorpse), "parts should be marked as a corpse");
            helper.assertTrue(parts.stream().allMatch(part -> part.itemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET)),
                    "ragdoll should wear the helmet");
            double distance = torsoPosition(helper, parts).distanceTo(corpse.position());
            helper.assertTrue(distance < 1.0, "corpse should follow the torso but is " + distance + " blocks away");
            helper.assertTrue(helper.getBounds().inflate(1.0).contains(corpse.position()), "ragdoll left the test area: " + corpse.position());
            helper.succeed();
        });
    }

    @GameTest(template = "floor", timeoutTicks = 200)
    public static void clickingRagdollOpensCorpse(GameTestHelper helper) {
        ServerPlayer player = killPlayer(helper);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            CorpseEntity corpse = corpseOf(helper, player);
            ServerPlayer looter = joinPlayer(helper);
            looter.moveTo(corpse.position());
            UUID ragdoll = CorpseRagdolls.ragdollOf(corpse);
            RagdollInteractEvent event = NeoForge.EVENT_BUS.post(
                    new RagdollInteractEvent(looter, ragdoll, ragdoll, corpse.blockPosition(), helper.getLevel()));
            helper.assertTrue(event.isCanceled(), "click should have been handled");
            helper.assertTrue(looter.containerMenu instanceof CorpseInventoryContainer,
                    "expected the corpse screen, got " + looter.containerMenu.getClass().getName());
            ((CorpseInventoryContainer) looter.containerMenu).transferItems();
            helper.assertTrue(looter.getInventory().countItem(Items.DIAMOND) == 5, "looter should have the diamonds");
            helper.assertTrue(count(corpse) == 0, "corpse should be empty");
            looter.closeContainer();
            helper.runAfterDelay(20, () -> {
                helper.assertTrue(parts(helper, corpse).stream().allMatch(part -> part.itemBySlot(EquipmentSlot.HEAD).isEmpty()),
                        "a looted helmet should disappear from the ragdoll");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "floor", timeoutTicks = 200)
    public static void oldRagdollBecomesSkeleton(GameTestHelper helper) {
        ServerPlayer player = killPlayer(helper);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            CorpseEntity corpse = corpseOf(helper, player);
            helper.assertTrue(parts(helper, corpse).stream().noneMatch(RagdollMarks::isSkeleton), "a fresh ragdoll is not a skeleton");
            CompoundTag tag = corpse.saveWithoutId(new CompoundTag());
            tag.putInt("Age", 20 * 60 * 60);
            corpse.load(tag);
            helper.runAfterDelay(20, () -> {
                List<RagdollPartBlockEntity> parts = parts(helper, corpse);
                helper.assertTrue(parts.size() == 6 && parts.stream().allMatch(RagdollMarks::isSkeleton), "every part should be a skeleton");
                CompoundTag sent = parts.getFirst().getUpdateTag(helper.getLevel().registryAccess());
                RagdollPartBlockEntity client = new RagdollPartBlockEntity(parts.getFirst().getBlockPos(), parts.getFirst().getBlockState());
                client.loadWithComponents(sent, helper.getLevel().registryAccess());
                helper.assertTrue(RagdollMarks.isSkeleton(client), "the skeleton state should reach clients");
                helper.assertTrue(count(corpse) == 6, "items should survive");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "floor", timeoutTicks = 300)
    public static void removedCorpseTakesRagdollWithIt(GameTestHelper helper) {
        ServerPlayer player = killPlayer(helper);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            CorpseEntity corpse = corpseOf(helper, player);
            UUID ragdoll = CorpseRagdolls.ragdollOf(corpse);
            corpse.getDeath().getMainInventory().clear();
            corpse.discard();
            helper.succeedWhen(() -> helper.assertTrue(parts(helper, ragdoll).isEmpty(), "ragdoll should be gone"));
        });
    }

    @GameTest(template = "floor", timeoutTicks = 400)
    public static void lostRagdollGivesBackNormalCorpse(GameTestHelper helper) {
        ServerPlayer player = killPlayer(helper);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            CorpseEntity corpse = corpseOf(helper, player);
            helper.assertTrue(RagdollAPI.remove(helper.getLevel(), CorpseRagdolls.ragdollOf(corpse)), "ragdoll should be removable");
            helper.succeedWhen(() -> {
                helper.assertTrue(!corpse.isInvisible() && corpse.isPickable() && !corpse.isNoGravity(), "corpse should be back to normal");
                helper.assertTrue(corpse.isAlive() && count(corpse) == 6, "items should survive");
            });
        });
    }

    @GameTest(template = "floor", timeoutTicks = 300)
    public static void dyingWhileRagdolledKeepsThatRagdoll(GameTestHelper helper) {
        ServerPlayer player = spawnPlayer(helper);
        RagdollAPI.launch(player, new Vec3(0.0, 2.0, 0.0));
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertTrue(RagdollAPI.isRagdolled(player), "player should be ragdolled");
            UUID active = RagdollBlockOwnership.ownerForPlayer(helper.getLevel(), player.getUUID());
            player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
            helper.runAfterDelay(SETTLE_TICKS, () -> {
                CorpseEntity corpse = corpseOf(helper, player);
                helper.assertTrue(active.equals(CorpseRagdolls.ragdollOf(corpse)), "the corpse should use the player's ragdoll");
                helper.assertTrue(parts(helper, corpse).size() == 6, "ragdoll should be complete");
                helper.assertTrue(corpse.isInvisible(), "corpse should be hidden");
                helper.succeed();
            });
        });
    }

    // Unlike the vanilla mock player, this one accepts the packets of other mods and is in survival mode.
    private static ServerPlayer joinPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(id, "t" + id.toString().substring(0, 8)), false);
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = new ServerPlayer(server, helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static ServerPlayer spawnPlayer(GameTestHelper helper) {
        ServerPlayer player = joinPlayer(helper);
        Vec3 position = helper.absoluteVec(new Vec3(4.5, 1.0, 4.5));
        player.moveTo(position.x, position.y, position.z, 0.0F, 0.0F);
        player.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        return player;
    }

    private static ServerPlayer killPlayer(GameTestHelper helper) {
        ServerPlayer player = spawnPlayer(helper);
        player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
        return player;
    }

    private static CorpseEntity corpseOf(GameTestHelper helper, ServerPlayer player) {
        List<CorpseEntity> corpses = helper.getLevel().getEntitiesOfClass(CorpseEntity.class, helper.getBounds().inflate(2.0));
        helper.assertTrue(corpses.size() == 1, "expected one corpse, found " + corpses.size());
        helper.assertTrue(corpses.getFirst().getCorpseUUID().orElseThrow().equals(player.getUUID()), "corpse of someone else");
        return corpses.getFirst();
    }

    private static int count(CorpseEntity corpse) {
        return corpse.getDeath().getAllItems().stream().mapToInt(ItemStack::getCount).sum();
    }

    private static List<RagdollPartBlockEntity> parts(GameTestHelper helper, CorpseEntity corpse) {
        return parts(helper, CorpseRagdolls.ragdollOf(corpse));
    }

    private static List<RagdollPartBlockEntity> parts(GameTestHelper helper, UUID ragdoll) {
        return RagdollBlockOwnership.loadedBlocks(helper.getLevel()).stream()
                .filter(RagdollPartBlockEntity.class::isInstance).map(RagdollPartBlockEntity.class::cast)
                .filter(part -> ragdoll.equals(((RagdollOwnedBlock) part).ragdollIdentity().owner()))
                .toList();
    }

    private static Vec3 torsoPosition(GameTestHelper helper, List<RagdollPartBlockEntity> parts) {
        RagdollPartBlockEntity torso = parts.stream()
                .filter(part -> part.bodyPart() == RagdollPartBlockEntity.BodyPart.TORSO).findFirst().orElseThrow();
        return Sable.HELPER.projectOutOfSubLevel(helper.getLevel(), Vec3.atCenterOf(torso.getBlockPos()));
    }
}
