package io.github.mackery6969.ragdollcorpses.gametest;

import com.mojang.logging.LogUtils;
import de.maxhenkel.corpse.entities.CorpseEntity;
import de.maxhenkel.corpse.gui.CorpseInventoryScreen;
import de.maxhenkel.corpse.gui.DeathHistoryScreen;
import dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity;
import dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership;
import io.github.mackery6969.ragdollcorpses.CorpseRagdolls;
import io.github.mackery6969.ragdollcorpses.RagdollCorpses;
import io.github.mackery6969.ragdollcorpses.RagdollMarks;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

/**
 * Plays through a death in a real client and saves screenshots, then closes the game. Only active in the
 * clientCheck run. The exit code is 1 if a step fails.
 */
@EventBusSubscriber(modid = RagdollCorpses.MODID, value = Dist.CLIENT)
public final class ClientCheck {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("ragdoll_corpses.clientCheck");
    private static final int STEP_TIMEOUT_TICKS = 20 * 60;

    private static final Queue<Step> STEPS = new ArrayDeque<>();
    private static int waited;
    private static String worldId;

    static {
        Minecraft mc = Minecraft.getInstance();
        step(40, () -> mc.getOverlay() == null, () -> createWorld(mc));
        step(100, () -> mc.player != null && mc.screen == null, () -> onServer(mc, ClientCheck::equipAndKill));
        step(60, () -> mc.player.isDeadOrDying(), () -> {
            mc.player.respawn();
            mc.setScreen(null);
        });
        step(20, () -> !mc.player.isDeadOrDying(), () -> onServer(mc, ClientCheck::lookAtCorpse));
        step(40, () -> true, () -> screenshot(mc, "1-ragdoll"));
        step(5, () -> true, () -> KeyMapping.click(mc.options.keyUse.getKey()));
        step(20, () -> mc.screen instanceof CorpseInventoryScreen, () -> screenshot(mc, "2-corpse-screen"));
        step(5, () -> true, () -> mc.player.closeContainer());
        step(5, () -> mc.screen == null, () -> onServer(mc, ClientCheck::ageCorpse));
        step(60, () -> true, () -> screenshot(mc, "3-skeleton"));
        step(5, () -> true, () -> {
            mc.level.disconnect();
            mc.disconnect(new TitleScreen());
        });
        step(20, () -> mc.screen instanceof TitleScreen, () -> mc.createWorldOpenFlows().openWorld(worldId, () -> fail("The world did not open", null)));
        step(160, () -> mc.player != null && mc.screen == null, () -> onServer(mc, ClientCheck::checkReloadedCorpse));
        step(5, () -> true, () -> screenshot(mc, "4-after-reload"));
        step(5, () -> true, () -> KeyMapping.click(mc.options.keyUse.getKey()));
        step(20, () -> mc.screen instanceof CorpseInventoryScreen, () -> mc.player.closeContainer());
        step(5, () -> true, () -> mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), GLFW.GLFW_KEY_U, 0, GLFW.GLFW_PRESS, 0));
        step(20, () -> mc.screen instanceof DeathHistoryScreen, () -> screenshot(mc, "5-death-history"));
        step(20, () -> true, () -> {
            LOGGER.info("Client check passed");
            mc.stop();
        });
    }

    private ClientCheck() {
    }

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED || STEPS.isEmpty()) {
            return;
        }
        Step step = STEPS.element();
        if (++waited > STEP_TIMEOUT_TICKS) {
            Screen screen = Minecraft.getInstance().screen;
            fail("Timed out with " + STEPS.size() + " steps left on screen " + screen, null);
        }
        if (waited < step.delay || !step.ready.getAsBoolean()) {
            return;
        }
        STEPS.remove();
        waited = 0;
        LOGGER.info("Client check: {} steps left", STEPS.size());
        try {
            step.action.run();
        } catch (RuntimeException e) {
            fail("A step failed", e);
        }
    }

    private static void step(int delay, BooleanSupplier ready, Runnable action) {
        STEPS.add(new Step(delay, ready, action));
    }

    private static void fail(String message, RuntimeException cause) {
        LOGGER.error("Client check failed: {}", message, cause);
        Runtime.getRuntime().halt(1);
    }

    private static void onServer(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                action.accept(server.getPlayerList().getPlayer(mc.player.getUUID()));
            } catch (RuntimeException e) {
                fail("A step failed on the server", e);
            }
        });
    }

    private static void createWorld(Minecraft mc) {
        mc.options.pauseOnLostFocus = false;
        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_SPAWN_RADIUS).set(0, null);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
        LevelSettings settings = new LevelSettings("client-check", GameType.SURVIVAL, false, Difficulty.PEACEFUL,
                true, rules, WorldDataConfiguration.DEFAULT);
        worldId = "client-check-" + System.currentTimeMillis();
        mc.createWorldOpenFlows().createFreshLevel(worldId, settings,
                new WorldOptions(0L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private static void equipAndKill(ServerPlayer player) {
        player.serverLevel().setDayTime(6000);
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
        player.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
    }

    private static CorpseEntity corpse(ServerPlayer player) {
        return player.serverLevel().getEntitiesOfClass(CorpseEntity.class, AABB.ofSize(player.position(), 64, 64, 64))
                .stream().findFirst().orElseThrow();
    }

    private static void lookAtCorpse(ServerPlayer player) {
        CorpseEntity corpse = corpse(player);
        player.teleportTo(player.serverLevel(), corpse.getX() + 1.8, corpse.getY() + 0.1, corpse.getZ(), 90.0F, 42.0F);
    }

    private static void ageCorpse(ServerPlayer player) {
        CorpseEntity corpse = corpse(player);
        CompoundTag tag = corpse.saveWithoutId(new CompoundTag());
        tag.putInt("Age", 20 * 60 * 60);
        corpse.load(tag);
    }

    private static void checkReloadedCorpse(ServerPlayer player) {
        CorpseEntity corpse = corpse(player);
        UUID ragdoll = CorpseRagdolls.ragdollOf(corpse);
        List<RagdollPartBlockEntity> parts = RagdollBlockOwnership.loadedBlocks(player.serverLevel()).stream()
                .filter(RagdollPartBlockEntity.class::isInstance).map(RagdollPartBlockEntity.class::cast)
                .filter(part -> part.ragdollIdentity().owner().equals(ragdoll)).toList();
        int items = corpse.getDeath().getAllItems().stream().mapToInt(ItemStack::getCount).sum();
        if (parts.size() != 6 || !parts.stream().allMatch(RagdollMarks::isSkeleton) || !corpse.isInvisible() || items != 7) {
            throw new IllegalStateException("After reopening the world: ragdoll " + ragdoll + ", " + parts.size() + " parts, "
                    + items + " items, hidden " + corpse.isInvisible());
        }
    }

    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), message -> LOGGER.info(message.getString()));
    }

    private record Step(int delay, BooleanSupplier ready, Runnable action) {
    }
}
