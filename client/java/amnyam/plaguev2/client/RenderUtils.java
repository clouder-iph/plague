package amnyam.plaguev2.client;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import org.joml.Matrix3x2fStack;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class RenderUtils {

    private static final int MAX_CACHE = 160;

    private static final AtomicInteger TEXTURE_COUNTER =
            new AtomicInteger();

    private static final Map<ShapeKey, CachedShape> CACHE =
            new LinkedHashMap<>(64, 0.75f, true);

    private RenderUtils() {
    }

    // ------------------------------------------------------------
    // Pixel scale
    // ------------------------------------------------------------

    /**
     * Number of real screen pixels that one GUI unit covers right now
     * (Minecraft GUI scale multiplied by the current pose scale).
     * Textures are generated at exactly this resolution, so they are
     * shown 1:1 without any blurry or jagged resampling.
     */
    public static float pixelScale(GuiGraphics graphics) {
        float gui = (float) Minecraft.getInstance()
                .getWindow()
                .getGuiScale();

        float pose = Math.abs(graphics.pose().m00());

        float raw = gui * pose;

        if (!(raw > 0.0f)) {
            raw = 1.0f;
        }

        raw = Math.max(1.0f, Math.min(8.0f, raw));

        return Math.round(raw * 50.0f) / 50.0f;
    }

    // ------------------------------------------------------------
    // Rounded rectangle
    // ------------------------------------------------------------

    public static void rounded(
            GuiGraphics graphics,
            int x,
            int y,
            int width,
            int height,
            int radius,
            int color
    ) {
        if (graphics == null || width <= 0 || height <= 0) {
            return;
        }

        if (((color >>> 24) & 255) == 0) {
            return;
        }

        int safeRadius = Math.max(
                0,
                Math.min(radius, Math.min(width, height) / 2)
        );

        if (safeRadius == 0) {
            graphics.fill(
                    x,
                    y,
                    x + width,
                    y + height,
                    color
            );

            return;
        }

        ShapeKey key = new ShapeKey(
                width,
                height,
                safeRadius,
                Math.round(pixelScale(graphics) * 50.0f)
        );

        CachedShape shape = CACHE.get(key);

        if (shape == null) {
            shape = createShape(key);

            CACHE.put(key, shape);

            trimCache();
        }

        Matrix3x2fStack pose = graphics.pose();

        pose.pushMatrix();

        try {
            float[] origin = snapToPixels(graphics, x, y);
            pose.translate(origin[0], origin[1]);
            pose.scale(1.0f / shape.scale, 1.0f / shape.scale);

            graphics.blit(
                    RenderPipelines.GUI_TEXTURED,
                    shape.identifier,
                    0,
                    0,
                    0.0F,
                    0.0F,
                    shape.pixelWidth,
                    shape.pixelHeight,
                    shape.pixelWidth,
                    shape.pixelHeight,
                    shape.pixelWidth,
                    shape.pixelHeight,
                    color
            );

        } finally {
            pose.popMatrix();
        }
    }

    // ------------------------------------------------------------
    // Pixel snapping
    // ------------------------------------------------------------

    /**
     * Converts a position (in the current pose's local GUI units) so that it
     * lands exactly on a whole screen pixel. Textures drawn on fractional
     * pixels lose rows and columns, which is what made letters and rounded
     * shapes look "bitten" at non-integer scales.
     */
    public static float[] snapToPixels(GuiGraphics graphics, float x, float y) {
        Matrix3x2fStack pose = graphics.pose();
        float gui = (float) Minecraft.getInstance().getWindow().getGuiScale();

        float sx = (pose.m00() * x + pose.m10() * y + pose.m20()) * gui;
        float sy = (pose.m01() * x + pose.m11() * y + pose.m21()) * gui;

        float dx = Math.round(sx) - sx;
        float dy = Math.round(sy) - sy;

        float sxScale = gui * pose.m00();
        float syScale = gui * pose.m11();

        if (Math.abs(sxScale) > 1.0e-4f && Math.abs(syScale) > 1.0e-4f
                && Math.abs(pose.m10()) < 1.0e-4f
                && Math.abs(pose.m01()) < 1.0e-4f) {
            return new float[] {x + dx / sxScale, y + dy / syScale};
        }

        return new float[] {x, y};
    }

    // ------------------------------------------------------------
    // Smooth heart
    // ------------------------------------------------------------

    private record HeartKey(int size, int scale) {
    }

    private static final Map<HeartKey, CachedShape> HEARTS =
            new LinkedHashMap<>(16, 0.75f, true);

    /** Anti-aliased heart, tinted with {@code color}; size is its width in GUI units. */
    public static void heart(
            GuiGraphics graphics,
            int x,
            int y,
            int size,
            int color
    ) {
        if (graphics == null || size <= 0 || ((color >>> 24) & 255) == 0) {
            return;
        }

        HeartKey key = new HeartKey(
                size,
                Math.round(pixelScale(graphics) * 50.0f)
        );

        CachedShape shape = HEARTS.get(key);

        if (shape == null) {
            shape = createHeart(key);
            HEARTS.put(key, shape);
        }

        Matrix3x2fStack pose = graphics.pose();

        pose.pushMatrix();

        try {
            float[] origin = snapToPixels(graphics, x, y);
            pose.translate(origin[0], origin[1]);
            pose.scale(1.0f / shape.scale, 1.0f / shape.scale);

            graphics.blit(
                    RenderPipelines.GUI_TEXTURED,
                    shape.identifier,
                    0,
                    0,
                    0.0F,
                    0.0F,
                    shape.pixelWidth,
                    shape.pixelHeight,
                    shape.pixelWidth,
                    shape.pixelHeight,
                    shape.pixelWidth,
                    shape.pixelHeight,
                    color
            );

        } finally {
            pose.popMatrix();
        }
    }

    private static CachedShape createHeart(HeartKey key) {
        float scale = key.scale() / 50.0f;

        int pixelWidth = Math.max(2, Math.round(key.size() * scale));
        int pixelHeight = Math.max(2, Math.round(key.size() * 0.92f * scale));

        BufferedImage image = new BufferedImage(
                pixelWidth,
                pixelHeight,
                BufferedImage.TYPE_INT_ARGB
        );

        Graphics2D graphics = image.createGraphics();

        try {
            graphics.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );
            graphics.setRenderingHint(
                    RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY
            );
            graphics.setRenderingHint(
                    RenderingHints.KEY_STROKE_CONTROL,
                    RenderingHints.VALUE_STROKE_PURE
            );

            float w = pixelWidth;
            float h = pixelHeight;

            Path2D.Float path = new Path2D.Float();
            path.moveTo(w * 0.5f, h * 0.97f);
            path.curveTo(w * 0.10f, h * 0.66f, 0.0f, h * 0.44f, 0.0f, h * 0.29f);
            path.curveTo(0.0f, h * 0.11f, w * 0.14f, 0.0f, w * 0.28f, 0.0f);
            path.curveTo(w * 0.40f, 0.0f, w * 0.47f, h * 0.07f, w * 0.5f, h * 0.17f);
            path.curveTo(w * 0.53f, h * 0.07f, w * 0.60f, 0.0f, w * 0.72f, 0.0f);
            path.curveTo(w * 0.86f, 0.0f, w, h * 0.11f, w, h * 0.29f);
            path.curveTo(w, h * 0.44f, w * 0.90f, h * 0.66f, w * 0.5f, h * 0.97f);
            path.closePath();

            graphics.setColor(Color.WHITE);
            graphics.fill(path);

        } finally {
            graphics.dispose();
        }

        NativeImage nativeImage = new NativeImage(
                NativeImage.Format.RGBA,
                pixelWidth,
                pixelHeight,
                false
        );

        try {
            for (int py = 0; py < pixelHeight; py++) {
                for (int px = 0; px < pixelWidth; px++) {
                    nativeImage.setPixel(px, py, image.getRGB(px, py));
                }
            }

        } catch (RuntimeException exception) {
            nativeImage.close();
            image.flush();
            throw exception;
        }

        image.flush();

        int id = TEXTURE_COUNTER.getAndIncrement();

        DynamicTexture texture = new DynamicTexture(
                () -> "Plague Heart " + id,
                nativeImage
        );

        Identifier identifier = Identifier.fromNamespaceAndPath(
                "plaguev2",
                "rounded/heart_" + id
        );

        try {
            Minecraft.getInstance()
                    .getTextureManager()
                    .register(identifier, texture);

        } catch (RuntimeException exception) {
            texture.close();
            throw exception;
        }

        return new CachedShape(identifier, pixelWidth, pixelHeight, scale);
    }

    // ------------------------------------------------------------
    // Shadow
    // ------------------------------------------------------------

    public static void shadow(
            GuiGraphics graphics,
            int x,
            int y,
            int width,
            int height,
            int radius,
            int color
    ) {
        rounded(
                graphics,
                x,
                y,
                width,
                height,
                radius,
                color
        );
    }

    // ------------------------------------------------------------
    // Texture creation
    // ------------------------------------------------------------

    private static CachedShape createShape(ShapeKey key) {
        float scale = key.scale() / 50.0f;

        int highWidth = Math.max(
                1,
                Math.round(key.width() * scale)
        );

        int highHeight = Math.max(
                1,
                Math.round(key.height() * scale)
        );

        int arc = Math.max(
                0,
                Math.round(key.radius() * 2.0f * scale)
        );

        BufferedImage image = new BufferedImage(
                highWidth,
                highHeight,
                BufferedImage.TYPE_INT_ARGB
        );

        Graphics2D graphics = image.createGraphics();

        try {
            graphics.setComposite(AlphaComposite.Clear);

            graphics.fillRect(
                    0,
                    0,
                    highWidth,
                    highHeight
            );

            graphics.setComposite(AlphaComposite.SrcOver);

            graphics.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            graphics.setRenderingHint(
                    RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY
            );

            graphics.setRenderingHint(
                    RenderingHints.KEY_STROKE_CONTROL,
                    RenderingHints.VALUE_STROKE_PURE
            );

            graphics.setColor(Color.WHITE);

            graphics.fillRoundRect(
                    0,
                    0,
                    highWidth,
                    highHeight,
                    arc,
                    arc
            );

        } finally {
            graphics.dispose();
        }

        NativeImage nativeImage = new NativeImage(
                NativeImage.Format.RGBA,
                highWidth,
                highHeight,
                false
        );

        try {
            for (int py = 0; py < highHeight; py++) {
                for (int px = 0; px < highWidth; px++) {
                    nativeImage.setPixel(
                            px,
                            py,
                            image.getRGB(px, py)
                    );
                }
            }

        } catch (RuntimeException exception) {
            nativeImage.close();
            image.flush();
            throw exception;
        }

        image.flush();

        int id = TEXTURE_COUNTER.getAndIncrement();

        DynamicTexture texture = new DynamicTexture(
                () -> "Plague Rounded Shape " + id,
                nativeImage
        );

        Identifier identifier =
                Identifier.fromNamespaceAndPath(
                        "plaguev2",
                        "rounded/shape_" + id
                );

        try {
            Minecraft.getInstance()
                    .getTextureManager()
                    .register(identifier, texture);

        } catch (RuntimeException exception) {
            texture.close();
            throw exception;
        }

        return new CachedShape(
                identifier,
                highWidth,
                highHeight,
                scale
        );
    }

    // ------------------------------------------------------------
    // Cache management
    // ------------------------------------------------------------

    private static void trimCache() {
        while (CACHE.size() > MAX_CACHE) {
            Iterator<Map.Entry<ShapeKey, CachedShape>> iterator =
                    CACHE.entrySet().iterator();

            if (!iterator.hasNext()) {
                return;
            }

            Map.Entry<ShapeKey, CachedShape> oldest =
                    iterator.next();

            Identifier identifier =
                    oldest.getValue().identifier;

            iterator.remove();

            Minecraft.getInstance()
                    .getTextureManager()
                    .release(identifier);
        }
    }

    public static void clearCache() {
        for (CachedShape shape : CACHE.values()) {
            Minecraft.getInstance()
                    .getTextureManager()
                    .release(shape.identifier);
        }

        CACHE.clear();

        for (CachedShape shape : HEARTS.values()) {
            Minecraft.getInstance()
                    .getTextureManager()
                    .release(shape.identifier);
        }

        HEARTS.clear();
    }

    // ------------------------------------------------------------
    // Internal data
    // ------------------------------------------------------------

    private record ShapeKey(
            int width,
            int height,
            int radius,
            int scale
    ) {
    }

    private static final class CachedShape {

        private final Identifier identifier;
        private final int pixelWidth;
        private final int pixelHeight;
        private final float scale;

        private CachedShape(
                Identifier identifier,
                int pixelWidth,
                int pixelHeight,
                float scale
        ) {
            this.identifier = identifier;
            this.pixelWidth = pixelWidth;
            this.pixelHeight = pixelHeight;
            this.scale = scale;
        }
    }
}