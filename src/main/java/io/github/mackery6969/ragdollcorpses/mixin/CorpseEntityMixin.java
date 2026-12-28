package io.github.mackery6969.ragdollcorpses.mixin;

import de.maxhenkel.corpse.entities.CorpseEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets clicks pass through a hidden corpse to the ragdoll around it. */
@Mixin(CorpseEntity.class)
public abstract class CorpseEntityMixin {
    @Inject(method = "isPickable", at = @At("HEAD"), cancellable = true)
    private void ragdollCorpses$ignoreHiddenCorpse(CallbackInfoReturnable<Boolean> cir) {
        if (((CorpseEntity) (Object) this).isInvisible()) {
            cir.setReturnValue(false);
        }
    }
}
