package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;

/** World to screen projection for HUD based overlays. */
final class WorldOverlay {

    private WorldOverlay() {
    }

    /** GUI coordinates of a world point, or null when it is behind the camera. */
    static double[] project(GuiGraphics g, Vec3 point, float partial) {
        Minecraft client = Minecraft.getInstance();
        Entity camera = client.getCameraEntity();
        if (camera == null || !client.options.getCameraType().isFirstPerson()
                || point.subtract(camera.getEyePosition(partial))
                .dot(camera.getViewVector(partial)) <= 0.1) {
            return null;
        }
        Vec3 ndc = client.gameRenderer.projectPointToScreen(point);
        return new double[] {(ndc.x + 1.0) * 0.5 * g.guiWidth(),
                (1.0 - ndc.y) * 0.5 * g.guiHeight()};
    }
}