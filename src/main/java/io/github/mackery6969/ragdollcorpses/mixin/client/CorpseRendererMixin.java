package io.github.mackery6969.ragdollcorpses.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import de.maxhenkel.corpse.entities.CorpseEntity;
import de.maxhenkel.corpse.entities.CorpseRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Corpse draws its body even when the entity is invisible, which would show it next to the ragdoll. */
@Mixin(CorpseRenderer.class)
public abstract class CorpseRendererMixin {
    @Inject(
            method = "render(Lde/maxhenkel/corpse/entities/CorpseEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), cancellable = true)
    private void ragdollCorpses$skipHiddenCorpse(CorpseEntity corpse, float yaw, float partialTicks, PoseStack poseStack,
                                                 MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (corpse.isInvisible()) {
            ci.cancel();
        }
    }
}
