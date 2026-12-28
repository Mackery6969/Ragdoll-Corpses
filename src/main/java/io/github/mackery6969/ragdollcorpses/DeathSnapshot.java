package io.github.mackery6969.ragdollcorpses;

import dev.leo.sableplayerragdoll.api.PlayerlessDespawnRule;
import dev.leo.sableplayerragdoll.api.PlayerlessRagdollSession;
import dev.leo.sableplayerragdoll.api.RagdollAPI;
import dev.leo.sableplayerragdoll.api.RagdollEquipmentScope;
import dev.leo.sableplayerragdoll.api.RagdollEquipmentSnapshot;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * What has to be read from the player before the death is processed.
 *
 * @param velocity    launch velocity in metres per second
 * @param accessories Curios and Accessories items, which are already gone when the corpse appears
 * @param ragdollId   the ragdoll the player was in when they died, if any
 */
record DeathSnapshot(ServerLevel level, Vec3 velocity, RagdollEquipmentSnapshot accessories, @Nullable UUID ragdollId) {
    private static final double TICKS_PER_SECOND = 20.0;
    private static final double MAX_SPEED = 40.0;
    private static final double HIT_PUSH = 4.0;

    static DeathSnapshot capture(ServerPlayer player, DamageSource source) {
        ServerLevel level = player.serverLevel();
        RagdollEquipmentSnapshot accessories = RagdollAPI.captureEquipment(player, RagdollEquipmentScope.OPTIONAL_MODS);
        Vec3 velocity = launchVelocity(player, source);
        // Sable Ragdolls removes an active ragdoll when its player dies. Detaching it first keeps the pose.
        PlayerlessRagdollSession active = RagdollAPI.isRagdolled(player)
                ? RagdollAPI.detachActive(player, PlayerlessDespawnRule.never())
                : null;
        return new DeathSnapshot(level, velocity, accessories, active == null ? null : active.id());
    }

    private static Vec3 launchVelocity(ServerPlayer player, DamageSource source) {
        Vec3 velocity = player.getKnownMovement().scale(TICKS_PER_SECOND);
        if (player.onGround() && velocity.y < 0.0) {
            // Don't fire the ragdoll into the ground after a deadly fall.
            velocity = velocity.with(Direction.Axis.Y, 0.0);
        }
        Vec3 origin = source.getSourcePosition();
        if (origin != null) {
            Vec3 away = player.position().subtract(origin).multiply(1.0, 0.0, 1.0);
            if (away.lengthSqr() > 1.0E-6) {
                velocity = velocity.add(away.normalize().scale(HIT_PUSH)).add(0.0, HIT_PUSH / 4.0, 0.0);
            }
        }
        double speed = velocity.length();
        return speed > MAX_SPEED ? velocity.scale(MAX_SPEED / speed) : velocity;
    }
}
