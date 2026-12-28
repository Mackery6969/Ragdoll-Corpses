package io.github.mackery6969.ragdollcorpses.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import de.maxhenkel.corpse.entities.CorpseEntity;
import de.maxhenkel.corpse.gui.CorpseInventoryScreen;
import de.maxhenkel.corpse.gui.DeathHistoryScreen;
import io.github.mackery6969.ragdollcorpses.RagdollCorpses;
import java.util.ArrayDeque;
import java.util.Queue;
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
import org.slf4j.Logger;

/**
 * Plays through a death in a real client and saves screenshots, then closes the game. Only active in the
 * clientCheck run. The exit code is 1 if a step fails.
 */
@EventBusSubscriber(modid = RagdollCorpses.MODID, value = Dist.CLIENT)
public final class ClientCheck {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("ragdoll_corpses.clientCheck");
    private static final int TIMEOUT_TICKS = 20 * 60 * 5;

    private static final Queue<Step> STEPS = new ArrayDeque<>();
    private static int ticks;
    private static int waited;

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
        step(5, () -> true, () -> KeyMapping.click(InputConstants.getKey("key.keyboard.u")));
        step(20, () -> mc.screen instanceof DeathHistoryScreen, () -> screenshot(mc, "4-death-history"));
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
        if (++ticks > TIMEOUT_TICKS) {
            Screen screen = Minecraft.getInstance().screen;
            fail("Timed out with " + STEPS.size() + " steps left on screen " + screen, null);
        }
        if (++waited < step.delay || !step.ready.getAsBoolean()) {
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
        mc.createWorldOpenFlows().createFreshLevel("client-check-" + System.currentTimeMillis(), settings,
                new WorldOptions(0L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private static void equipAndKill(ServerPlayer player) {
        player.serverLevel().setDayTime(6000);
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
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
        player.teleportTo(player.serverLevel(), corpse.getX(), corpse.getY() + 0.2, corpse.getZ() + 2.0, 180.0F, 38.0F);
    }

    private static void ageCorpse(ServerPlayer player) {
        CorpseEntity corpse = corpse(player);
        CompoundTag tag = corpse.saveWithoutId(new CompoundTag());
        tag.putInt("Age", 20 * 60 * 60);
        corpse.load(tag);
    }

    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), message -> LOGGER.info(message.getString()));
    }

    private record Step(int delay, BooleanSupplier ready, Runnable action) {
    }
}
