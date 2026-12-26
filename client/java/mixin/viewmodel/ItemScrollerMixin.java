package mixin.viewmodel;

import amnyam.plaguev2.client.ItemScroller;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
public class ItemScrollerMixin {

    @Shadow
    protected Slot hoveredSlot;

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true, require = 0)
    private void plague$wheel(double mouseX, double mouseY, double scrollX, double scrollY,
                              CallbackInfoReturnable<Boolean> cir) {
        if (ItemScroller.wheel((AbstractContainerScreen<?>) (Object) this, hoveredSlot, scrollY)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "render", at = @At("TAIL"), require = 0)
    private void plague$slide(CallbackInfo ci) {
        ItemScroller.slide((AbstractContainerScreen<?>) (Object) this, hoveredSlot);
    }
}