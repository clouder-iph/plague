package amnyam.plaguev2.client;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import org.joml.Matrix3x2fStack;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Rectangle;
import java.awt.font.GlyphVector;
import java.awt.image.BufferedImage;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public final class SystemFontRenderer {

    private static final String FONT_FAMILY = findFontFamily();

    private static final float DEFAULT_SIZE = 15.0f;

    private static final int TEXT_PADDING_X = 2;

    private static final int TEXT_PADDING_Y = 1;

    private static final int MAX_CACHE_SIZE = 640;

    private static final AtomicLong TEXTURE_COUNTER =
            new AtomicLong();

    private static final BufferedImage METRICS_IMAGE =
            new BufferedImage(
                    1,
                    1,
                    BufferedImage.TYPE_INT_ARGB
            );

    private static final Graphics2D METRICS_GRAPHICS =
            METRICS_IMAGE.createGraphics();

    private static final Map<TextKey, CachedText> CACHE =
            new LinkedHashMap<>(128, 0.75f, true);

    static {
        configureGraphics(METRICS_GRAPHICS);
    }

    private SystemFontRenderer() {
    }

    // ------------------------------------------------------------
    // Font selection
    // ------------------------------------------------------------

    private static String findFontFamily() {
        try {
            Set<String> available = new HashSet<>(
                    Arrays.asList(
                            GraphicsEnvironment
                                    .getLocalGraphicsEnvironment()
                                    .getAvailableFontFamilyNames()
                    )
            );

            if (available.contains("Segoe UI")) {
                return "Segoe UI";
            }

            if (available.contains("Arial")) {
                return "Arial";
            }

            if (available.contains("Tahoma")) {
                return "Tahoma";
            }

        } catch (RuntimeException ignored) {
        }

        return Font.DIALOG;
    }

    private static Font getFont(
            float size,
            boolean bold
    ) {
        return new Font(
                FONT_FAMILY,
                bold ? Font.BOLD : Font.PLAIN,
                16
        ).deriveFont(
                Math.max(5.0f, Math.min(256.0f, size))
        );
    }

    private static void configureGraphics(Graphics2D graphics) {
        graphics.setRenderingHint(
                RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON
        );

        graphics.setRenderingHint(
                RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON
        );

        graphics.setRenderingHint(
                RenderingHints.KEY_FRACTIONALMETRICS,
                RenderingHints.VALUE_FRACTIONALMETRICS_ON
        );

        graphics.setRenderingHint(
                RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY
        );

        graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC
        );
    }

    // ------------------------------------------------------------
    // Measurements (in GUI units)
    // ------------------------------------------------------------

    public static int width(String text) {
        return width(text, DEFAULT_SIZE, false);
    }

    public static int width(
            String text,
            float size
    ) {
        return width(text, size, false);
    }

    public static int width(
            String text,
            float size,
            boolean bold
    ) {
        if (text == null || text.isEmpty()) {
            return 0;
        }

        FontMetrics metrics =
                METRICS_GRAPHICS.getFontMetrics(
                        getFont(size, bold)
                );

        return metrics.stringWidth(text);
    }

    public static int height(String text) {
        return height(text, DEFAULT_SIZE, false);
    }

    public static int height(
            String text,
            float size
    ) {
        return height(text, size, false);
    }

    public static int height(
            String text,
            float size,
            boolean bold
    ) {
        return METRICS_GRAPHICS
                .getFontMetrics(getFont(size, bold))
                .getHeight();
    }

    // ------------------------------------------------------------
    // Color conversion
    // ------------------------------------------------------------

    private static int toAbgr(int argb) {
        return (argb & 0xFF00FF00)
                | ((argb & 0x00FF0000) >>> 16)
                | ((argb & 0x000000FF) << 16);
    }

    // ------------------------------------------------------------
    // Texture cache
    // ------------------------------------------------------------

    private static CachedText getCachedText(
            String text,
            float size,
            int color,
            boolean bold,
            float scale
    ) {
        int scaleKey = Math.round(scale * 50.0f);

        TextKey key = new TextKey(
                text,
                Math.round(size * 10.0f),
                color,
                bold,
                scaleKey
        );

        CachedText cached = CACHE.get(key);

        if (cached != null) {
            return cached;
        }

        cached = createTexture(
                text,
                key.size() / 10.0f,
                color,
                bold,
                scaleKey / 50.0f
        );

        CACHE.put(key, cached);

        trimCache();

        return cached;
    }

    // ------------------------------------------------------------
    // Texture creation (rendered at real screen resolution)
    // ------------------------------------------------------------

    private static CachedText createTexture(
            String text,
            float size,
            int color,
            boolean bold,
            float scale
    ) {
        Font font = getFont(
                size * scale,
                bold
        );

        BufferedImage metricsImage = new BufferedImage(
                1,
                1,
                BufferedImage.TYPE_INT_ARGB
        );

        Graphics2D metricsGraphics =
                metricsImage.createGraphics();

        GlyphVector glyphVector;

        Rectangle bounds;

        int ascent;
        int descent;
        int capHeight;

        try {
            configureGraphics(metricsGraphics);

            metricsGraphics.setFont(font);

            glyphVector = font.createGlyphVector(
                    metricsGraphics.getFontRenderContext(),
                    text
            );

            bounds = glyphVector.getPixelBounds(
                    metricsGraphics.getFontRenderContext(),
                    0.0f,
                    0.0f
            );

            // Line metrics, not the ink of this string: all words share a baseline.
            java.awt.FontMetrics metrics = metricsGraphics.getFontMetrics(font);
            ascent = Math.max(metrics.getAscent(), -bounds.y);
            descent = Math.max(metrics.getDescent(), bounds.y + bounds.height);
            capHeight = -font.createGlyphVector(metricsGraphics.getFontRenderContext(), "H")
                    .getPixelBounds(metricsGraphics.getFontRenderContext(), 0.0f, 0.0f).y;

        } finally {
            metricsGraphics.dispose();
            metricsImage.flush();
        }

        int paddingX = Math.max(
                1,
                Math.round(TEXT_PADDING_X * scale)
        );

        int paddingY = Math.max(
                1,
                Math.round(TEXT_PADDING_Y * scale)
        );

        // Anti-aliased edges reach past getPixelBounds(); without this margin
        // the first and last pixel rows/columns of glyphs were cut off.
        int extra = Math.max(1, Math.round(2.0f * scale));

        paddingX += extra;
        paddingY += extra;

        int imageWidth = Math.max(
                1,
                bounds.width + paddingX * 2
        );

        int imageHeight = Math.max(
                1,
                ascent + descent + paddingY * 2
        );

        BufferedImage image = new BufferedImage(
                imageWidth,
                imageHeight,
                BufferedImage.TYPE_INT_ARGB
        );

        Graphics2D graphics = image.createGraphics();

        try {
            configureGraphics(graphics);

            graphics.setFont(font);

            graphics.setColor(
                    new java.awt.Color(color, true)
            );

            float drawX = paddingX - bounds.x;

            float drawY = paddingY + ascent;

            graphics.drawGlyphVector(
                    glyphVector,
                    drawX,
                    drawY
            );

        } finally {
            graphics.dispose();
        }

        NativeImage nativeImage = new NativeImage(
                NativeImage.Format.RGBA,
                imageWidth,
                imageHeight,
                false
        );

        try {
            for (int y = 0; y < imageHeight; y++) {
                for (int x = 0; x < imageWidth; x++) {
                    int argb = image.getRGB(x, y);

                    nativeImage.setPixel(
                            x,
                            y,
                            toAbgr(argb)
                    );
                }
            }

        } catch (RuntimeException exception) {
            nativeImage.close();
            image.flush();
            throw exception;
        }

        image.flush();

        Identifier identifier =
                Identifier.fromNamespaceAndPath(
                        "plague",
                        "font/text_" + TEXTURE_COUNTER.getAndIncrement()
                );

        DynamicTexture texture = new DynamicTexture(
                () -> "Plague System Font",
                nativeImage
        );

        try {
            Minecraft.getInstance()
                    .getTextureManager()
                    .register(identifier, texture);

        } catch (RuntimeException exception) {
            texture.close();
            throw exception;
        }

        return new CachedText(
                identifier,
                imageWidth,
                imageHeight,
                paddingX,
                extra + ascent - capHeight,
                scale
        );
    }

    // ------------------------------------------------------------
    // Cache management
    // ------------------------------------------------------------

    private static void trimCache() {
        Minecraft client = Minecraft.getInstance();

        while (CACHE.size() > MAX_CACHE_SIZE) {
            Iterator<Map.Entry<TextKey, CachedText>> iterator =
                    CACHE.entrySet().iterator();

            if (!iterator.hasNext()) {
                return;
            }

            CachedText removed = iterator.next().getValue();

            iterator.remove();

            client.getTextureManager().release(
                    removed.identifier
            );
        }
    }

    public static void clearCache() {
        Minecraft client = Minecraft.getInstance();

        for (CachedText cached : CACHE.values()) {
            client.getTextureManager().release(
                    cached.identifier
            );
        }

        CACHE.clear();
    }

    // ------------------------------------------------------------
    // Basic drawing
    // ------------------------------------------------------------

    public static void draw(
            GuiGraphics graphics,
            String text,
            int x,
            int y,
            int color
    ) {
        draw(
                graphics,
                text,
                x,
                y,
                DEFAULT_SIZE,
                color,
                false
        );
    }

    public static void draw(
            GuiGraphics graphics,
            String text,
            int x,
            int y,
            float size,
            int color
    ) {
        draw(
                graphics,
                text,
                x,
                y,
                size,
                color,
                false
        );
    }

    public static void draw(
            GuiGraphics graphics,
            String text,
            int x,
            int y,
            float size,
            int color,
            boolean bold
    ) {
        if (graphics == null
                || text == null
                || text.isEmpty()
                || (color >>> 24) == 0) {
            return;
        }

        CachedText cached = getCachedText(
                text,
                size,
                color,
                bold,
                RenderUtils.pixelScale(graphics)
        );

        Matrix3x2fStack pose = graphics.pose();

        pose.pushMatrix();

        try {
            float[] origin = RenderUtils.snapToPixels(
                    graphics,
                    x - cached.paddingX / cached.scale,
                    y - cached.extra / cached.scale
            );

            pose.translate(origin[0], origin[1]);

            pose.scale(
                    1.0f / cached.scale,
                    1.0f / cached.scale
            );

            graphics.blit(
                    RenderPipelines.GUI_TEXTURED,
                    cached.identifier,
                    0,
                    0,
                    0.0f,
                    0.0f,
                    cached.width,
                    cached.height,
                    cached.width,
                    cached.height,
                    cached.width,
                    cached.height
            );

        } finally {
            pose.popMatrix();
        }
    }

    // ------------------------------------------------------------
    // Bold
    // ------------------------------------------------------------

    public static void drawBold(
            GuiGraphics graphics,
            String text,
            int x,
            int y,
            int color
    ) {
        draw(
                graphics,
                text,
                x,
                y,
                DEFAULT_SIZE,
                color,
                true
        );
    }

    public static void drawBold(
            GuiGraphics graphics,
            String text,
            int x,
            int y,
            float size,
            int color
    ) {
        draw(
                graphics,
                text,
                x,
                y,
                size,
                color,
                true
        );
    }

    // ------------------------------------------------------------
    // Centered
    // ------------------------------------------------------------

    public static void drawCentered(
            GuiGraphics graphics,
            String text,
            int centerX,
            int y,
            int color
    ) {
        draw(
                graphics,
                text,
                centerX - width(text) / 2,
                y,
                color
        );
    }

    public static void drawCentered(
            GuiGraphics graphics,
            String text,
            int centerX,
            int y,
            float size,
            int color
    ) {
        draw(
                graphics,
                text,
                centerX - width(text, size) / 2,
                y,
                size,
                color
        );
    }

    // ------------------------------------------------------------
    // Right aligned
    // ------------------------------------------------------------

    public static void drawRight(
            GuiGraphics graphics,
            String text,
            int rightX,
            int y,
            int color
    ) {
        draw(
                graphics,
                text,
                rightX - width(text),
                y,
                color
        );
    }

    public static void drawRight(
            GuiGraphics graphics,
            String text,
            int rightX,
            int y,
            float size,
            int color
    ) {
        draw(
                graphics,
                text,
                rightX - width(text, size),
                y,
                size,
                color
        );
    }

    // ------------------------------------------------------------
    // Internal data
    // ------------------------------------------------------------

    private record TextKey(
            String text,
            int size,
            int color,
            boolean bold,
            int scale
    ) {
    }

    private static final class CachedText {

        private final Identifier identifier;

        private final int width;
        private final int height;

        private final int paddingX;

        private final int extra;

        private final float scale;

        private CachedText(
                Identifier identifier,
                int width,
                int height,
                int paddingX,
                int extra,
                float scale
        ) {
            this.identifier = identifier;
            this.width = width;
            this.height = height;
            this.paddingX = paddingX;
            this.extra = extra;
            this.scale = scale;
        }
    }
}