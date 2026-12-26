package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.client.DeltaTracker;
import amnyam.plaguev2.module.impl.MediaModule;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.ChatScreen;
import org.joml.Matrix3x2fStack;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;

/**
 * Current track from Windows media controls (Spotify app, or Spotify / VK in
 * Edge) and synced lyrics from lrclib.net. A small PowerShell helper reports
 * the track once a second while the module is enabled.
 */
public final class MediaPlayer {

    private static final String SCRIPT = """
            [Console]::OutputEncoding = [Text.Encoding]::UTF8
            try {
              Add-Type -AssemblyName System.Runtime.WindowsRuntime
              $asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
              function Await($op, $type) { $task = $asTask.MakeGenericMethod($type).Invoke($null, @($op)); $task.Wait(3000) | Out-Null; $task.Result }
              $null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager,Windows.Media.Control,ContentType=WindowsRuntime]
              $null = [Windows.Storage.Streams.IRandomAccessStreamWithContentType,Windows.Storage.Streams,ContentType=WindowsRuntime]
              $null = [Windows.Storage.Streams.IInputStream,Windows.Storage.Streams,ContentType=WindowsRuntime]
              $mgr = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
            } catch { [Console]::WriteLine('ERR ' + $_.Exception.Message); exit }
            $stdin = New-Object IO.StreamReader([Console]::OpenStandardInput())
            $pending = $stdin.ReadLineAsync()
            $lastKey = ''
            $version = 0
            while ($true) {
              try {
                $best = $null
                foreach ($s in $mgr.GetSessions()) {
                  if ($s.SourceAppUserModelId -match 'Spotify|Edge') {
                    if ($s.GetPlaybackInfo().PlaybackStatus -eq 'Playing') { $best = $s; break }
                    if (-not $best) { $best = $s }
                  }
                }
                if ($pending.IsCompleted) {
                  $cmd = $pending.Result
                  if ($cmd -eq $null) { exit }
                  if ($best) {
                    if ($cmd -eq 'toggle') { $null = Await ($best.TryTogglePlayPauseAsync()) ([bool]) }
                    if ($cmd -eq 'next') { $null = Await ($best.TrySkipNextAsync()) ([bool]) }
                    if ($cmd -eq 'prev') { $null = Await ($best.TrySkipPreviousAsync()) ([bool]) }
                  }
                  $pending = $stdin.ReadLineAsync()
                }
                if ($best) {
                  $p = Await ($best.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
                  $key = $p.Title + '|' + $p.Artist
                  if ($key -ne $lastKey -and $p.Thumbnail) {
                    try {
                      $ras = Await ($p.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
                      $method = [System.IO.WindowsRuntimeStreamExtensions].GetMethod('AsStreamForRead', [Type[]]@([Windows.Storage.Streams.IInputStream]))
                      $source = $method.Invoke($null, @($ras))
                      $out = [IO.File]::Create('__COVER__')
                      $source.CopyTo($out)
                      $out.Close()
                      $version++
                      $lastKey = $key
                    } catch { }
                  }
                  $t = $best.GetTimelineProperties()
                  $playing = $best.GetPlaybackInfo().PlaybackStatus -eq 'Playing'
                  $pos = $t.Position.TotalSeconds
                  if ($playing) { $pos += ([DateTimeOffset]::Now - $t.LastUpdatedTime).TotalSeconds }
                  $inv = [Globalization.CultureInfo]::InvariantCulture
                  [Console]::WriteLine(($p.Title, $p.Artist, $pos.ToString($inv), $t.EndTime.TotalSeconds.ToString($inv), [int]$playing, $version) -join "`t")
                } else { [Console]::WriteLine('') }
              } catch { [Console]::WriteLine('ERR ' + $_.Exception.Message) }
              Start-Sleep -Milliseconds 400
            }
            """;

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static Process process;
    private static volatile String error = "";
    private static volatile int coverVersion;
    private static int loadedCover;
    private static boolean hasCover;
    private static boolean mouseWasDown;
    private static Double shownLine;
    private static long lineChanged;
    private static final Identifier COVER =
            Identifier.fromNamespaceAndPath("plaguev2", "media_cover");
    private static volatile String title = "";
    private static volatile String artist = "";
    private static volatile double position;
    private static volatile double length;
    private static volatile boolean playing;
    private static volatile long updated;
    private static volatile TreeMap<Double, String> lyrics = new TreeMap<>();

    private MediaPlayer() {
    }

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(MediaPlayer::tick);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("plaguev2", "media"), MediaPlayer::render);
        Runtime.getRuntime().addShutdownHook(new Thread(MediaPlayer::stop));
    }

    private static MediaModule module() {
        Module found = ModuleManager.getInstance().getModule("MediaPlayer");
        return found instanceof MediaModule module && module.isEnabled() ? module : null;
    }

    private static void tick(Minecraft client) {
        if (module() == null) {
            stop();
        } else if (process == null) {
            start();
        }
    }

    private static void start() {
        try {
            Path script = FabricLoader.getInstance().getConfigDir().resolve("plaguev2_media.ps1");
            Files.writeString(script, "\uFEFF" + SCRIPT.replace("__COVER__",
                    coverFile().toString().replace("'", "''")), StandardCharsets.UTF_8);
            process = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-File", script.toString())
                    .redirectErrorStream(true).start();
            Process running = process;
            Thread reader = new Thread(() -> read(running), "plague-media");
            reader.setDaemon(true);
            reader.start();
        } catch (Exception exception) {
            exception.printStackTrace();
        }
    }

    private static void stop() {
        if (process != null) {
            process.destroy();
            process = null;
        }
    }

    private static void read(Process running) {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                running.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length != 6) {
                    if (line.startsWith("ERR ")) {
                        error = line.substring(4);
                    }
                    title = "";
                    continue;
                }
                boolean changed = !parts[0].equals(title) || !parts[1].equals(artist);
                title = parts[0];
                artist = parts[1];
                position = Double.parseDouble(parts[2]);
                length = Double.parseDouble(parts[3]);
                playing = parts[4].equals("1");
                updated = System.currentTimeMillis();
                error = "";
                coverVersion = Integer.parseInt(parts[5].trim());
                if (changed) {
                    loadLyrics(title, artist);
                }
            }
        } catch (Exception exception) {
            exception.printStackTrace();
        }
    }

    private static void loadLyrics(String name, String by) {
        lyrics = new TreeMap<>();
        if (name.isEmpty()) {
            return;
        }
        String url = "https://lrclib.net/api/search?track_name="
                + URLEncoder.encode(name, StandardCharsets.UTF_8)
                + "&artist_name=" + URLEncoder.encode(by, StandardCharsets.UTF_8);
        HTTP.sendAsync(HttpRequest.newBuilder(URI.create(url))
                        .header("User-Agent", "Plaguev2").build(),
                HttpResponse.BodyHandlers.ofString()).thenAccept(response -> {
            if (!name.equals(title) || response.statusCode() != 200) {
                return;
            }
            JsonArray results = JsonParser.parseString(response.body()).getAsJsonArray();
            for (JsonElement element : results) {
                JsonObject object = element.getAsJsonObject();
                if (!object.has("syncedLyrics") || object.get("syncedLyrics").isJsonNull()) {
                    continue;
                }
                TreeMap<Double, String> map = new TreeMap<>();
                for (String row : object.get("syncedLyrics").getAsString().split("\n")) {
                    int end = row.indexOf(']');
                    int colon = row.indexOf(':');
                    if (row.startsWith("[") && colon > 0 && end > colon) {
                        map.put(Integer.parseInt(row.substring(1, colon)) * 60
                                        + Double.parseDouble(row.substring(colon + 1, end)),
                                row.substring(end + 1).trim());
                    }
                }
                lyrics = map;
                return;
            }
        });
    }

    private static Path coverFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("plaguev2_cover.img");
    }

    private static void command(String text) {
        if (process == null) {
            return;
        }
        try {
            process.getOutputStream().write((text + "\n").getBytes(StandardCharsets.UTF_8));
            process.getOutputStream().flush();
        } catch (Exception exception) {
            exception.printStackTrace();
        }
    }

    private static BufferedImage art;
    private static int artPixels;

    /** Album art made at exactly the on-screen size, with smooth round corners. */
    private static void loadCover(GuiGraphics g, float size) {
        boolean changed = loadedCover != coverVersion;
        if (changed) {
            loadedCover = coverVersion;
            try {
                art = ImageIO.read(coverFile().toFile());
            } catch (Exception exception) {
                art = null;
            }
        }
        int pixels = Math.max(16, Math.round(size * RenderUtils.pixelScale(g)));
        if (art == null) {
            hasCover = false;
            return;
        }
        if (!changed && hasCover && pixels == artPixels) {
            return;
        }
        // Halve step by step first: one big downscale looks jagged.
        BufferedImage source = art;
        while (source.getWidth() / 2 >= pixels && source.getHeight() / 2 >= pixels) {
            source = resize(source, source.getWidth() / 2, source.getHeight() / 2);
        }
        BufferedImage out = new BufferedImage(pixels, pixels, BufferedImage.TYPE_INT_ARGB);
        Graphics2D draw = out.createGraphics();
        draw.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        draw.fill(new RoundRectangle2D.Float(0, 0, pixels, pixels, pixels / 4f, pixels / 4f));
        draw.setComposite(java.awt.AlphaComposite.SrcIn);
        draw.drawImage(resize(source, pixels, pixels), 0, 0, null);
        draw.dispose();
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, pixels, pixels, false);
        for (int y = 0; y < pixels; y++) {
            for (int x = 0; x < pixels; x++) {
                image.setPixel(x, y, out.getRGB(x, y));
            }
        }
        Minecraft.getInstance().getTextureManager().register(COVER,
                new DynamicTexture(() -> "Plague Cover", image));
        artPixels = pixels;
        hasCover = true;
    }

    private static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D draw = out.createGraphics();
        draw.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        draw.drawImage(source, 0, 0, width, height, null);
        draw.dispose();
        return out;
    }

    private static String clock(double seconds) {
        int s = (int) Math.max(0, seconds);
        return String.format("%d:%02d", s / 60, s % 60);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        MediaModule m = module();
        Minecraft client = Minecraft.getInstance();
        if (m == null || client.options.hideGui || title.isEmpty() && error.isEmpty()
                && !(client.screen instanceof ChatScreen)) {
            return;
        }
        boolean text = m.lyrics.isEnabled();
        int width = 210;
        int height = text ? 136 : 86;
        float scale = m.scale.getValue().floatValue();
        int[] at = HudDrag.place("media", g, width, 48, m.x, m.y, m.scale,
                g.guiWidth() - width - 8, g.guiHeight() / 3);
        int x = at[0], y = at[1];
        double now = position + (playing ? (System.currentTimeMillis() - updated) / 1000.0 : 0.0);
        if (length > 0) {
            now = Math.min(now, length);
        }

        boolean down = HudDrag.leftDown(client);
        if (down && !mouseWasDown) {
            double mx = HudDrag.mouseX(client) / scale - x;
            double my = HudDrag.mouseY(client) / scale - y;
            if (my >= 62 && my <= 82) {
                if (mx >= 60 && mx < 90) {
                    command("prev");
                } else if (mx >= 90 && mx < 120) {
                    command("toggle");
                } else if (mx >= 120 && mx < 150) {
                    command("next");
                }
            }
        }
        mouseWasDown = down;

        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale, scale);
            loadCover(g, 36.0f);
            HudDrag.card(g, x, y, width, height, 1.0f);
            if (hasCover) {
                pose.pushMatrix();
                float[] origin = RenderUtils.snapToPixels(g, x + 8, y + 8);
                pose.translate(origin[0], origin[1]);
                pose.scale(36.0f / artPixels, 36.0f / artPixels);
                g.blit(RenderPipelines.GUI_TEXTURED, COVER, 0, 0, 0.0f, 0.0f,
                        artPixels, artPixels, artPixels, artPixels, artPixels, artPixels);
                pose.popMatrix();
            } else {
                RenderUtils.rounded(g, x + 8, y + 8, 36, 36, 9, ThemeManager.accent());
                VectorIcons.draw(g, VectorIcons.Kind.PLAY, x + 18, y + 18, 16, 0xFF10131C);
            }
            String head = !error.isEmpty() ? "Ошибка плеера"
                    : title.isEmpty() ? "Ничего не играет" : title;
            HudDrag.text(g, HudDrag.fit(head, width - 60, 11.0f), x + 51, y + 19, 11.0f,
                    0xFFF0F3FA, true);
            HudDrag.text(g, HudDrag.fit(error.isEmpty() ? artist : error, width - 60, 9.0f),
                    x + 51, y + 33, 9.0f, 0xFFB4BBCB, false);

            // progress row: time, bar, time
            String from = clock(now), to = clock(length);
            HudDrag.text(g, from, x + 8, y + 55, 8.0f, 0xFFB4BBCB, false);
            HudDrag.text(g, to, x + width - 8 - SystemFontRenderer.width(to, 8.0f, false), y + 55,
                    8.0f, 0xFFB4BBCB, false);
            RenderUtils.rounded(g, x + 34, y + 53, width - 68, 4, 2, 0x30FFFFFF);
            if (length > 0) {
                RenderUtils.rounded(g, x + 34, y + 53,
                        Math.max(4, (int) ((width - 68) * now / length)), 4, 2, ThemeManager.accent());
            }
            // buttons, centred on the card
            VectorIcons.draw(g, VectorIcons.Kind.PREV, x + 69, y + 66, 12, 0xFFF0F3FA);
            RenderUtils.rounded(g, x + 95, y + 62, 20, 20, 10, 0x30FFFFFF);
            VectorIcons.draw(g, playing ? VectorIcons.Kind.PAUSE : VectorIcons.Kind.PLAY,
                    x + 99, y + 66, 12, 0xFFF0F3FA);
            VectorIcons.draw(g, VectorIcons.Kind.NEXT, x + 129, y + 66, 12, 0xFFF0F3FA);
            if (text) {
                lyrics(g, pose, x, y + 85, width, now);
            }
        } finally {
            pose.popMatrix();
        }
    }

    /** Three lines that glide up smoothly when the next one starts. */
    private static void lyrics(GuiGraphics g, Matrix3x2fStack pose, int x, int y, int width,
                               double now) {
        TreeMap<Double, String> map = lyrics;
        if (map.isEmpty()) {
            HudDrag.text(g, "Текст не найден", x + width / 2 - 36, y + 24, 10.0f, 0x80F0F3FA, false);
            return;
        }
        Double current = map.floorKey(now);
        double key = current == null ? -1.0 : current;
        if (shownLine == null || shownLine != key) {
            shownLine = key;
            lineChanged = System.currentTimeMillis();
        }
        double t = Math.min(1.0, (System.currentTimeMillis() - lineChanged) / 350.0);
        float eased = (float) (1.0 - Math.pow(1.0 - t, 3));

        java.util.List<Double> keys = new java.util.ArrayList<>();
        Double walk = current;
        for (int i = 0; i < 2; i++) {
            walk = walk == null ? null : map.lowerKey(walk);
            keys.add(0, walk);
        }
        keys.add(current);
        keys.add(current == null ? map.firstKey() : map.higherKey(current));

        g.enableScissor(x + 4, y + 2, x + width - 4, y + 49);
        pose.pushMatrix();
        pose.translate(0.0f, (1.0f - eased) * 15.0f);
        for (int i = 0; i < keys.size(); i++) {
            if (keys.get(i) == null) {
                continue;
            }
            // rows: 0 leaving, 1 previous, 2 current, 3 next
            float strength = i == 2 ? 0.5f + 0.5f * eased
                    : i == 1 ? 1.0f - 0.5f * eased : i == 0 ? 0.5f * (1.0f - eased) : 0.5f * eased;
            int alpha = Math.max(8, Math.round(255 * strength));
            String line = HudDrag.fit(map.get(keys.get(i)), width - 16, 10.0f);
            HudDrag.text(g, line,
                    x + (width - SystemFontRenderer.width(line, 10.0f, i == 2)) / 2,
                    y - 5 + i * 15, 10.0f, (alpha << 24) | 0x00F0F3FA, i == 2);
        }
        pose.popMatrix();
        g.disableScissor();
    }
}