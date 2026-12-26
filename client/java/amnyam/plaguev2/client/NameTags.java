package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.client.DeltaTracker;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import amnyam.plaguev2.module.impl.NameTagsModule;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Name, health and distance above visible players. */
public final class NameTags {

    private static boolean enabled;
    private static boolean registered;

    private NameTags() {
    }

    public static void tick(Minecraft client, boolean value) {
        enabled = value;
    }

    /** Used by the mixin to hide the vanilla name while ours is shown. */
    public static boolean hidesVanilla() {
        return enabled && ModuleManager.getInstance().getModule("NameTags")
                instanceof NameTagsModule module && module.hideVanilla.isEnabled();
    }

    static void register() {
        if (registered) {
            return;
        }
        registered = true;
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("plaguev2", "nametags"), NameTags::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        Module found = ModuleManager.getInstance().getModule("NameTags");
        if (!enabled || !(found instanceof NameTagsModule module) || client.player == null
                || client.level == null || client.options.hideGui) {
            return;
        }
        float partial = delta.getGameTimeDeltaPartialTick(true);
        float scale = module.size.getValue().floatValue();
        for (Player player : client.level.players()) {
            if (player == client.player || player.isInvisible()
                    || client.player.distanceToSqr(player) > 128 * 128) {
                continue;
            }
            Vec3 head = player.getPosition(partial).add(0.0, player.getBbHeight() + 0.45, 0.0);
            double[] at = WorldOverlay.project(g, head, partial);
            if (at == null || at[0] < -100 || at[0] > g.guiWidth() + 100
                    || at[1] < -50 || at[1] > g.guiHeight() + 50) {
                continue;
            }
            boolean visible = client.player.hasLineOfSight(player);
            if (!visible && !module.throughWalls.isEnabled()) {
                continue;
            }
            String name = player.getName().getString();
            StringBuilder info = new StringBuilder();
            if (module.health.isEnabled()) {
                info.append(String.format(Locale.ROOT, "%.0f HP  ",
                        player.getHealth() + player.getAbsorptionAmount()));
            }
            if (module.distance.isEnabled()) {
                info.append(String.format(Locale.ROOT, "%.0fm", client.player.distanceTo(player)));
            }
            int nameWidth = SystemFontRenderer.width(name, 9.5f, true);
            int width = nameWidth + SystemFontRenderer.width(info.toString(), 9.0f, false) + 20;

            // Equipment is shown only for players you can actually see.
            List<ItemStack> items = new ArrayList<>();
            if (visible) {
                if (module.hands.isEnabled()) {
                    items.add(player.getMainHandItem());
                }
                if (module.armor.isEnabled()) {
                    items.add(player.getItemBySlot(EquipmentSlot.HEAD));
                    items.add(player.getItemBySlot(EquipmentSlot.CHEST));
                    items.add(player.getItemBySlot(EquipmentSlot.LEGS));
                    items.add(player.getItemBySlot(EquipmentSlot.FEET));
                }
                if (module.hands.isEnabled()) {
                    items.add(player.getOffhandItem());
                }
                items.removeIf(ItemStack::isEmpty);
            }

            Matrix3x2fStack pose = g.pose();
            pose.pushMatrix();
            pose.translate((float) at[0], (float) at[1]);
            pose.scale(scale, scale);
            int x = -width / 2;
            HudDrag.card(g, x, -15, width, 15, 1.0f);
            HudDrag.text(g, name, x + 6, -7, 9.5f, 0xFFF0F3FA, true);
            HudDrag.text(g, info.toString(), x + 13 + nameWidth, -7, 9.0f,
                    ThemeManager.accent(), false);

            int itemX = -items.size() * 9;
            for (ItemStack stack : items) {
                g.renderItem(stack, itemX + 1, -42);
                if (module.durability.isEnabled() && stack.isDamageableItem()) {
                    float left = 1.0f - stack.getDamageValue() / (float) stack.getMaxDamage();
                    String percent = Math.round(left * 100) + "%";
                    int color = left > 0.5f ? 0xFF43D6A0 : left > 0.2f ? 0xFFF2C94C : 0xFFEF4B4B;
                    HudDrag.text(g, percent,
                            itemX + 9 - SystemFontRenderer.width(percent, 7.0f, true) / 2,
                            -21, 7.0f, color, true);
                }
                itemX += 18;
            }
            pose.popMatrix();
        }
    }
}