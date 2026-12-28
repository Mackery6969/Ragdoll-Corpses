package io.github.mackery6969.ragdollcorpses.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity;
import dev.leo.sableplayerragdoll.entity.RagdollDollEntity;
import dev.leo.sableplayerragdoll.neoforge.client.RagdollPartBlockEntityRenderer;
import io.github.mackery6969.ragdollcorpses.RagdollMarks;
import io.github.mackery6969.ragdollcorpses.client.SkeletonRagdollModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.resources.PlayerSkin;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Draws the ragdoll of an old corpse as a skeleton. */
@Mixin(RagdollPartBlockEntityRenderer.class)
public abstract class RagdollPartRendererMixin {
    @Unique
    private final PlayerModel<RagdollDollEntity> ragdollCorpses$skeletonModel = SkeletonRagdollModel.create();

    @Inject(method = "skin", at = @At("HEAD"), cancellable = true)
    private void ragdollCorpses$useSkeletonTexture(RagdollPartBlockEntity part, CallbackInfoReturnable<PlayerSkin> cir) {
        if (RagdollMarks.isSkeleton(part)) {
            cir.setReturnValue(SkeletonRagdollModel.SKIN);
        }
    }

    // The skeleton skin is a "wide" one, so the renderer always reads the default model for it.
    @ModifyExpressionValue(
            method = "render(Ldev/leo/sableplayerragdoll/block/entity/RagdollPartBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
                    target = "Ldev/leo/sableplayerragdoll/neoforge/client/RagdollPartBlockEntityRenderer;defaultModel:Lnet/minecraft/client/model/PlayerModel;"))
    private PlayerModel<RagdollDollEntity> ragdollCorpses$useSkeletonModel(
            PlayerModel<RagdollDollEntity> original, @Local(argsOnly = true) RagdollPartBlockEntity part) {
        return RagdollMarks.isSkeleton(part) ? ragdollCorpses$skeletonModel : original;
    }
}
