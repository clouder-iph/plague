package amnyam.plaguev2.client;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import org.joml.Matrix3x2fStack;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Smooth vector icons. Every icon is drawn with Java2D at the real screen
 * resolution, cached as a white texture and tinted when drawn, so it stays
 * sharp at any GUI scale (unlike hand placed pixels).
 */
public final class VectorIcons {

    public enum Kind {
        SHIELD,
        RUNNER,
        EYE,
        SPARKLE,
        GRID,
        PIN,
        SPEED,
        SERVER,
        PLAY,
        PAUSE,
        PREV,
        NEXT,
        USER, MONITOR, WIFI, CLOCK, GLOBE, GAUGE, BELL, TOGGLE, FOLDER, FLASK, BOLT,
        HEART, SWORDS, CUBE, LOGO
    }

    private record Key(Kind kind, int size, int scale) {
    }

    private record Cached(Identifier identifier, int pixels, float scale) {
    }

    private static final Map<Key, Cached> CACHE =
            new LinkedHashMap<>(32, 0.75f, true);

    private static final AtomicInteger COUNTER = new AtomicInteger();

    private VectorIcons() {
    }

    /** Draws a square icon of {@code size} GUI units tinted with {@code color}. */
    public static void draw(
            GuiGraphics graphics,
            Kind kind,
            int x,
            int y,
            int size,
            int color
    ) {
        if (graphics == null || size <= 0 || ((color >>> 24) & 255) == 0) {
            return;
        }

        Key key = new Key(
                kind,
                size,
                Math.round(RenderUtils.pixelScale(graphics) * 50.0f)
        );

        Cached cached = CACHE.get(key);

        if (cached == null) {
            cached = create(key);
            CACHE.put(key, cached);
        }

        Matrix3x2fStack pose = graphics.pose();

        pose.pushMatrix();

        try {
            float[] origin = RenderUtils.snapToPixels(graphics, x, y);
            pose.translate(origin[0], origin[1]);
            pose.scale(1.0f / cached.scale, 1.0f / cached.scale);

            graphics.blit(
                    RenderPipelines.GUI_TEXTURED,
                    cached.identifier,
                    0,
                    0,
                    0.0F,
                    0.0F,
                    cached.pixels,
                    cached.pixels,
                    cached.pixels,
                    cached.pixels,
                    cached.pixels,
                    cached.pixels,
                    color
            );

        } finally {
            pose.popMatrix();
        }
    }

    public static void clearCache() {
        for (Cached cached : CACHE.values()) {
            Minecraft.getInstance()
                    .getTextureManager()
                    .release(cached.identifier);
        }

        CACHE.clear();
    }

    // ------------------------------------------------------------
    // Texture creation
    // ------------------------------------------------------------

    private static Cached create(Key key) {
        float scale = key.scale() / 50.0f;
        int pixels = Math.max(8, Math.round(key.size() * scale));

        BufferedImage image = new BufferedImage(
                pixels,
                pixels,
                BufferedImage.TYPE_INT_ARGB
        );

        Graphics2D g = image.createGraphics();

        try {
            g.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );
            g.setRenderingHint(
                    RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY
            );
            g.setRenderingHint(
                    RenderingHints.KEY_STROKE_CONTROL,
                    RenderingHints.VALUE_STROKE_PURE
            );

            g.setColor(Color.WHITE);
            paint(g, key.kind(), pixels);

        } finally {
            g.dispose();
        }

        NativeImage nativeImage = new NativeImage(
                NativeImage.Format.RGBA,
                pixels,
                pixels,
                false
        );

        try {
            for (int py = 0; py < pixels; py++) {
                for (int px = 0; px < pixels; px++) {
                    nativeImage.setPixel(px, py, image.getRGB(px, py));
                }
            }

        } catch (RuntimeException exception) {
            nativeImage.close();
            image.flush();
            throw exception;
        }

        image.flush();

        int id = COUNTER.getAndIncrement();

        DynamicTexture texture = new DynamicTexture(
                () -> "Plague Icon " + id,
                nativeImage
        );

        Identifier identifier = Identifier.fromNamespaceAndPath(
                "plaguev2",
                "icons/icon_" + id
        );

        try {
            Minecraft.getInstance()
                    .getTextureManager()
                    .register(identifier, texture);

        } catch (RuntimeException exception) {
            texture.close();
            throw exception;
        }

        return new Cached(identifier, pixels, scale);
    }

    // ------------------------------------------------------------
    // Shapes (unit square scaled by s)
    // ------------------------------------------------------------

    private static void paint(Graphics2D g, Kind kind, int pixels) {
        float s = pixels;

        switch (kind) {
            case SHIELD -> {
                Path2D.Float p = new Path2D.Float();
                p.moveTo(0.50f * s, 0.04f * s);
                p.curveTo(0.36f * s, 0.15f * s, 0.20f * s, 0.19f * s, 0.08f * s, 0.19f * s);
                p.lineTo(0.08f * s, 0.50f * s);
                p.curveTo(0.08f * s, 0.74f * s, 0.28f * s, 0.90f * s, 0.50f * s, 0.98f * s);
                p.curveTo(0.72f * s, 0.90f * s, 0.92f * s, 0.74f * s, 0.92f * s, 0.50f * s);
                p.lineTo(0.92f * s, 0.19f * s);
                p.curveTo(0.80f * s, 0.19f * s, 0.64f * s, 0.15f * s, 0.50f * s, 0.04f * s);
                p.closePath();
                g.fill(p);
            }

            case RUNNER -> {
                g.fill(new Ellipse2D.Float(0.58f * s, 0.03f * s, 0.21f * s, 0.21f * s));

                g.setStroke(new BasicStroke(0.11f * s,
                        BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

                line(g, s, 0.60f, 0.33f, 0.47f, 0.58f);          // torso

                Path2D.Float frontArm = new Path2D.Float();
                frontArm.moveTo(0.57f * s, 0.38f * s);
                frontArm.lineTo(0.78f * s, 0.40f * s);
                frontArm.lineTo(0.88f * s, 0.30f * s);
                g.draw(frontArm);

                Path2D.Float backArm = new Path2D.Float();
                backArm.moveTo(0.55f * s, 0.39f * s);
                backArm.lineTo(0.34f * s, 0.38f * s);
                backArm.lineTo(0.22f * s, 0.50f * s);
                g.draw(backArm);

                Path2D.Float frontLeg = new Path2D.Float();
                frontLeg.moveTo(0.47f * s, 0.58f * s);
                frontLeg.lineTo(0.70f * s, 0.70f * s);
                frontLeg.lineTo(0.66f * s, 0.94f * s);
                g.draw(frontLeg);

                Path2D.Float backLeg = new Path2D.Float();
                backLeg.moveTo(0.47f * s, 0.58f * s);
                backLeg.lineTo(0.30f * s, 0.76f * s);
                backLeg.lineTo(0.10f * s, 0.80f * s);
                g.draw(backLeg);
            }

            case EYE -> {
                Path2D.Float almond = new Path2D.Float();
                almond.moveTo(0.02f * s, 0.50f * s);
                almond.quadTo(0.50f * s, -0.12f * s, 0.98f * s, 0.50f * s);
                almond.quadTo(0.50f * s, 1.12f * s, 0.02f * s, 0.50f * s);
                almond.closePath();
                g.fill(almond);

                g.setComposite(AlphaComposite.Clear);
                g.fill(new Ellipse2D.Float(0.29f * s, 0.29f * s, 0.42f * s, 0.42f * s));

                g.setComposite(AlphaComposite.SrcOver);
                g.fill(new Ellipse2D.Float(0.41f * s, 0.41f * s, 0.18f * s, 0.18f * s));
            }

            case SPARKLE -> {
                star(g, s, 0.44f, 0.56f, 0.42f);
                star(g, s, 0.81f, 0.19f, 0.17f);
            }

            case PIN -> {
                Path2D.Float p = new Path2D.Float();
                p.moveTo(0.50f * s, 0.98f * s);
                p.curveTo(0.22f * s, 0.64f * s, 0.16f * s, 0.50f * s, 0.16f * s, 0.36f * s);
                p.curveTo(0.16f * s, 0.16f * s, 0.32f * s, 0.02f * s, 0.50f * s, 0.02f * s);
                p.curveTo(0.68f * s, 0.02f * s, 0.84f * s, 0.16f * s, 0.84f * s, 0.36f * s);
                p.curveTo(0.84f * s, 0.50f * s, 0.78f * s, 0.64f * s, 0.50f * s, 0.98f * s);
                p.closePath();
                g.fill(p);

                g.setComposite(AlphaComposite.Clear);
                g.fill(new Ellipse2D.Float(0.36f * s, 0.22f * s, 0.28f * s, 0.28f * s));
            }

            case SPEED -> {
                g.setStroke(new BasicStroke(0.13f * s,
                        BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Arc2D.Float(0.09f * s, 0.09f * s, 0.82f * s, 0.82f * s,
                        205, -230, Arc2D.OPEN));
                line(g, s, 0.50f, 0.58f, 0.72f, 0.30f);
                g.fill(new Ellipse2D.Float(0.39f * s, 0.47f * s, 0.22f * s, 0.22f * s));
            }

            case SERVER -> {
                float arc = 0.14f * s;
                g.fill(new RoundRectangle2D.Float(0.06f * s, 0.10f * s, 0.88f * s, 0.34f * s, arc, arc));
                g.fill(new RoundRectangle2D.Float(0.06f * s, 0.56f * s, 0.88f * s, 0.34f * s, arc, arc));

                g.setComposite(AlphaComposite.Clear);
                g.fill(new Ellipse2D.Float(0.17f * s, 0.21f * s, 0.12f * s, 0.12f * s));
                g.fill(new Ellipse2D.Float(0.17f * s, 0.67f * s, 0.12f * s, 0.12f * s));
            }

            case PLAY -> g.fill(triangle(s, 0.24f, 0.86f));

            case PAUSE -> {
                g.fill(new RoundRectangle2D.Float(0.22f * s, 0.14f * s, 0.2f * s, 0.72f * s,
                        0.12f * s, 0.12f * s));
                g.fill(new RoundRectangle2D.Float(0.58f * s, 0.14f * s, 0.2f * s, 0.72f * s,
                        0.12f * s, 0.12f * s));
            }

            case PREV -> {
                g.fill(triangle(s, 0.86f, 0.3f));
                g.fill(new RoundRectangle2D.Float(0.12f * s, 0.16f * s, 0.14f * s, 0.68f * s,
                        0.1f * s, 0.1f * s));
            }

            case NEXT -> {
                g.fill(triangle(s, 0.14f, 0.7f));
                g.fill(new RoundRectangle2D.Float(0.74f * s, 0.16f * s, 0.14f * s, 0.68f * s,
                        0.1f * s, 0.1f * s));
            }

            case USER -> {
                g.fill(new Ellipse2D.Float(0.3f * s, 0.08f * s, 0.4f * s, 0.4f * s));
                g.fill(new RoundRectangle2D.Float(0.14f * s, 0.56f * s, 0.72f * s, 0.36f * s,
                        0.34f * s, 0.34f * s));
            }
            case MONITOR -> {
                g.fill(new RoundRectangle2D.Float(0.08f * s, 0.14f * s, 0.84f * s, 0.56f * s,
                        0.14f * s, 0.14f * s));
                g.fill(new RoundRectangle2D.Float(0.3f * s, 0.76f * s, 0.4f * s, 0.1f * s,
                        0.08f * s, 0.08f * s));
            }
            case WIFI -> {
                stroke(g, s, 0.12f);
                // Both arcs and the dot share the centre (0.5, 0.78).
                g.draw(new Arc2D.Float(-0.1f * s, 0.18f * s, 1.2f * s, 1.2f * s, 50, 80, Arc2D.OPEN));
                g.draw(new Arc2D.Float(0.16f * s, 0.44f * s, 0.68f * s, 0.68f * s, 50, 80, Arc2D.OPEN));
                g.fill(new Ellipse2D.Float(0.41f * s, 0.69f * s, 0.18f * s, 0.18f * s));
            }
            case LOGO -> {
                stroke(g, s, 0.2f);
                g.draw(new Ellipse2D.Float(0.2f * s, 0.2f * s, 0.6f * s, 0.6f * s));
            }
            case CLOCK -> {
                g.fill(new Ellipse2D.Float(0.06f * s, 0.06f * s, 0.88f * s, 0.88f * s));
                g.setComposite(AlphaComposite.Clear);
                stroke(g, s, 0.1f);
                line(g, s, 0.5f, 0.26f, 0.5f, 0.52f);
                line(g, s, 0.5f, 0.52f, 0.68f, 0.6f);
            }
            case GLOBE -> {
                stroke(g, s, 0.09f);
                g.draw(new Ellipse2D.Float(0.08f * s, 0.08f * s, 0.84f * s, 0.84f * s));
                g.draw(new Ellipse2D.Float(0.3f * s, 0.08f * s, 0.4f * s, 0.84f * s));
                line(g, s, 0.1f, 0.5f, 0.9f, 0.5f);
            }
            case GAUGE -> {
                g.fill(new Arc2D.Float(0.04f * s, 0.18f * s, 0.92f * s, 0.92f * s, 0, 180, Arc2D.CHORD));
                g.setComposite(AlphaComposite.Clear);
                stroke(g, s, 0.11f);
                line(g, s, 0.5f, 0.62f, 0.7f, 0.36f);
            }
            case BELL -> {
                g.fill(new Arc2D.Float(0.22f * s, 0.1f * s, 0.56f * s, 0.6f * s, 0, 180, Arc2D.PIE));
                g.fill(new RoundRectangle2D.Float(0.22f * s, 0.36f * s, 0.56f * s, 0.34f * s, 0, 0));
                g.fill(new RoundRectangle2D.Float(0.1f * s, 0.66f * s, 0.8f * s, 0.12f * s,
                        0.1f * s, 0.1f * s));
                g.fill(new Ellipse2D.Float(0.4f * s, 0.78f * s, 0.2f * s, 0.16f * s));
            }
            case TOGGLE -> {
                g.fill(new RoundRectangle2D.Float(0.02f * s, 0.24f * s, 0.96f * s, 0.52f * s,
                        0.52f * s, 0.52f * s));
                g.setComposite(AlphaComposite.Clear);
                g.fill(new Ellipse2D.Float(0.56f * s, 0.34f * s, 0.32f * s, 0.32f * s));
            }
            case FOLDER -> {
                g.fill(new RoundRectangle2D.Float(0.08f * s, 0.16f * s, 0.4f * s, 0.3f * s,
                        0.12f * s, 0.12f * s));
                g.fill(new RoundRectangle2D.Float(0.08f * s, 0.28f * s, 0.84f * s, 0.56f * s,
                        0.14f * s, 0.14f * s));
            }
            case FLASK -> {
                stroke(g, s, 0.1f);
                line(g, s, 0.3f, 0.1f, 0.7f, 0.1f);
                line(g, s, 0.4f, 0.1f, 0.4f, 0.4f);
                line(g, s, 0.6f, 0.1f, 0.6f, 0.4f);
                line(g, s, 0.4f, 0.4f, 0.16f, 0.84f);
                line(g, s, 0.6f, 0.4f, 0.84f, 0.84f);
                line(g, s, 0.18f, 0.86f, 0.82f, 0.86f);
                Path2D.Float liquid = new Path2D.Float();
                liquid.moveTo(0.34f * s, 0.6f * s);
                liquid.lineTo(0.66f * s, 0.6f * s);
                liquid.lineTo(0.78f * s, 0.82f * s);
                liquid.lineTo(0.22f * s, 0.82f * s);
                g.fill(liquid);
            }
            case BOLT -> {
                Path2D.Float bolt = new Path2D.Float();
                bolt.moveTo(0.58f * s, 0.04f * s);
                bolt.lineTo(0.18f * s, 0.58f * s);
                bolt.lineTo(0.46f * s, 0.58f * s);
                bolt.lineTo(0.4f * s, 0.96f * s);
                bolt.lineTo(0.82f * s, 0.4f * s);
                bolt.lineTo(0.54f * s, 0.4f * s);
                bolt.closePath();
                g.fill(bolt);
            }
            case HEART -> {
                g.fill(new Ellipse2D.Float(0.08f * s, 0.14f * s, 0.46f * s, 0.46f * s));
                g.fill(new Ellipse2D.Float(0.46f * s, 0.14f * s, 0.46f * s, 0.46f * s));
                Path2D.Float tip = new Path2D.Float();
                tip.moveTo(0.11f * s, 0.46f * s);
                tip.lineTo(0.5f * s, 0.9f * s);
                tip.lineTo(0.89f * s, 0.46f * s);
                tip.lineTo(0.5f * s, 0.3f * s);
                g.fill(tip);
            }
            case SWORDS -> {
                stroke(g, s, 0.11f);
                line(g, s, 0.14f, 0.86f, 0.84f, 0.16f);
                line(g, s, 0.2f, 0.56f, 0.44f, 0.8f);
                line(g, s, 0.56f, 0.12f, 0.9f, 0.1f);
                line(g, s, 0.9f, 0.1f, 0.88f, 0.44f);
            }
            case CUBE -> {
                stroke(g, s, 0.09f);
                Path2D.Float cube = new Path2D.Float();
                cube.moveTo(0.5f * s, 0.06f * s);
                cube.lineTo(0.9f * s, 0.28f * s);
                cube.lineTo(0.9f * s, 0.72f * s);
                cube.lineTo(0.5f * s, 0.94f * s);
                cube.lineTo(0.1f * s, 0.72f * s);
                cube.lineTo(0.1f * s, 0.28f * s);
                cube.closePath();
                g.draw(cube);
                line(g, s, 0.1f, 0.28f, 0.5f, 0.5f);
                line(g, s, 0.9f, 0.28f, 0.5f, 0.5f);
                line(g, s, 0.5f, 0.5f, 0.5f, 0.94f);
            }

            case GRID -> {
                float size = 0.40f * s;
                float arc = 0.16f * s;
                g.fill(new RoundRectangle2D.Float(0.06f * s, 0.06f * s, size, size, arc, arc));
                g.fill(new RoundRectangle2D.Float(0.54f * s, 0.06f * s, size, size, arc, arc));
                g.fill(new RoundRectangle2D.Float(0.06f * s, 0.54f * s, size, size, arc, arc));
                g.fill(new RoundRectangle2D.Float(0.54f * s, 0.54f * s, size, size, arc, arc));
            }
        }
    }

    private static Path2D.Float triangle(float s, float base, float tip) {
        Path2D.Float p = new Path2D.Float();
        p.moveTo(base * s, 0.16f * s);
        p.lineTo(tip * s, 0.5f * s);
        p.lineTo(base * s, 0.84f * s);
        p.closePath();
        return p;
    }

    private static void stroke(Graphics2D g, float s, float width) {
        g.setStroke(new BasicStroke(width * s, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    }

    private static void line(Graphics2D g, float s,
                             float x0, float y0, float x1, float y1) {
        Path2D.Float path = new Path2D.Float();
        path.moveTo(x0 * s, y0 * s);
        path.lineTo(x1 * s, y1 * s);
        g.draw(path);
    }

    private static void star(Graphics2D g, float s, float cx, float cy, float r) {
        float pinch = 0.14f;
        float x = cx * s;
        float y = cy * s;
        float radius = r * s;

        Path2D.Float p = new Path2D.Float();
        p.moveTo(x, y - radius);
        p.quadTo(x + radius * pinch, y - radius * pinch, x + radius, y);
        p.quadTo(x + radius * pinch, y + radius * pinch, x, y + radius);
        p.quadTo(x - radius * pinch, y + radius * pinch, x - radius, y);
        p.quadTo(x - radius * pinch, y - radius * pinch, x, y - radius);
        p.closePath();
        g.fill(p);
    }
}