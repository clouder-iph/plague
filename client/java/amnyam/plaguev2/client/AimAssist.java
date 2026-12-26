package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.client.DeltaTracker;
import amnyam.plaguev2.module.impl.AimAssistModule;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/** Practice aim assist. Works only on mobs and server NPCs, never on real players. */
public final class AimAssist {

    private static long lastFrame;

    private static void hint(GuiGraphics g, AimAssistModule module, String text) {
        if (module.hint.isEnabled()) {
            HudDrag.text(g, "AimAssist: " + text,
                    g.guiWidth() / 2 - SystemFontRenderer.width("AimAssist: " + text, 8.5f, false) / 2,
                    g.guiHeight() / 2 + 18, 8.5f, 0xB0F0F3FA, false);
        }
    }

    private AimAssist() {
    }

    static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("plaguev2", "aim"), AimAssist::frame);
    }

    private static boolean isNpc(Minecraft client, LivingEntity entity) {
        if (entity instanceof ArmorStand) {
            return false;
        }
        if (!(entity instanceof Player)) {
            return true;
        }
        // Real players are listed in the tab list; Citizens NPCs use version 2 ids.
        return entity.getUUID().version() == 2
                || client.getConnection() != null
                && client.getConnection().getPlayerInfo(entity.getUUID()) == null;
    }

    private static void frame(GuiGraphics g, DeltaTracker delta) {
        long now = System.nanoTime();
        double dt = Math.min(0.05, (now - lastFrame) / 1.0e9);
        lastFrame = now;

        Minecraft client = Minecraft.getInstance();
        Module found = ModuleManager.getInstance().getModule("AimAssist");
        LocalPlayer player = client.player;
        if (!(found instanceof AimAssistModule module) || !module.isEnabled()
                || player == null || client.level == null || client.screen != null) {
            return;
        }
        if (module.onlyAttack.isEnabled() && GLFW.glfwGetMouseButton(client.getWindow().handle(),
                GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) {
            hint(g, module, "зажми ЛКМ");
            return;
        }
        if (module.onlyWeapon.isEnabled() && !player.getMainHandItem().is(ItemTags.SWORDS)
                && !player.getMainHandItem().is(ItemTags.AXES)) {
            hint(g, module, "возьми меч или топор");
            return;
        }

        float partial = delta.getGameTimeDeltaPartialTick(true);
        Vec3 eye = player.getEyePosition(partial);
        double bestAngle = module.fov.getValue() / 2.0;
        float yawError = 0.0f, pitchError = 0.0f;
        boolean has = false;
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity == player || !(entity instanceof LivingEntity living) || !living.isAlive()
                    || living.isInvisible() || player.distanceTo(entity) > module.range.getValue()
                    || living instanceof ArmorStand || !player.hasLineOfSight(entity)) {
                continue;
            }
            Vec3 base = entity.getPosition(partial);
            double height = entity.getBbHeight();
            double targetY = switch (module.point.getValue()) {
                case "Голова" -> base.y + height * 0.88;
                case "Ближайшая" -> Mth.clamp(eye.y, base.y + height * 0.2, base.y + height * 0.9);
                default -> base.y + height * 0.6;
            };
            double dx = base.x - eye.x, dy = targetY - eye.y, dz = base.z - eye.z;
            float yaw = Mth.wrapDegrees((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0)
                    - player.getYRot());
            float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)))
                    - player.getXRot();
            double angle = Math.hypot(yaw, pitch);
            if (angle < bestAngle) {
                bestAngle = angle;
                yawError = yaw;
                pitchError = pitch;
                has = true;
            }
        }
        if (!has) {
            hint(g, module, "нет NPC/мобов в радиусе и FOV");
            return;
        }
        // Same curve as the vanilla mouse slider, 1.0 at 76 percent.
        double s = module.sensitivity.getValue() / 100.0;
        double speed = Math.pow(s * 0.6 + 0.2, 3) / Math.pow(0.76 * 0.6 + 0.2, 3);
        double blend = 1.0 - Math.exp(-dt * speed * 60.0 / module.smooth.getValue());
        player.setYRot(player.getYRot() + (float) (yawError * blend));
        if (!module.horizontal.isEnabled()) {
            player.setXRot(Mth.clamp(player.getXRot() + (float) (pitchError * blend), -90.0f, 90.0f));
        }
    }
}