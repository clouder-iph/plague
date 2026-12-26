package amnyam.plaguev2.mixin.viewmodel;

import amnyam.plaguev2.client.NameTags;

import net.minecraft.client.renderer.entity.LivingEntityRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
public class NameTagHideMixin {

    @Inject(method = "shouldShowName", at = @At("HEAD"), cancellable = true)
    private void plague$hide(CallbackInfoReturnable<Boolean> cir) {
        if (NameTags.hidesVanilla()) {
            cir.setReturnValue(false);
        }
    }
}