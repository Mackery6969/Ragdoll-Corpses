package io.github.mackery6969.ragdollcorpses.mixin;

import dev.leo.ragdollcorpse.corpse.CorpseDropHandler;
import io.github.mackery6969.ragdollcorpses.CorpseRagdolls;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Corpse and Sable: Ragdoll Corpse both collect the dropped items, and whichever runs first gets them.
 * This leaves them to Corpse, which has the inventory screen and the death history.
 */
@Mixin(CorpseDropHandler.class)
public abstract class CorpseDropHandlerMixin {
    @Inject(method = "onLivingDrops", at = @At("HEAD"), cancellable = true)
    private static void ragdollCorpses$leaveItemsToCorpse(LivingDropsEvent event, CallbackInfo ci) {
        if (event.getEntity() instanceof ServerPlayer player && CorpseRagdolls.registerEmptyRagdoll(player)) {
            ci.cancel();
        }
    }
}
