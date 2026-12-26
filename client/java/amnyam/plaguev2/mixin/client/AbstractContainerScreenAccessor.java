package amnyam.plaguev2.mixin.client;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {

    @Accessor("leftPos")
    int plaguev2$getLeftPos();

    @Accessor("topPos")
    int plaguev2$getTopPos();

    @Accessor("hoveredSlot")
    Slot plaguev2$getHoveredSlot();
}