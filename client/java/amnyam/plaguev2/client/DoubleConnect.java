package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.DoubleConnectModule;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.io.BufferedReader;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import net.minecraft.client.Screenshot;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;

/**
 * A tiny web page for a second player. Only movement, looking, attack, use and
 * hotbar slots can be sent; no chat and no commands. A new six digit code is
 * made every time, five wrong codes block the server.
 */
public final class DoubleConnect {

    private static final String PAGE = """
            <!doctype html><meta charset="utf-8"><title>DoubleConnect</title>
            <body style="font:15px sans-serif;background:#12141b;color:#eee;margin:12px">
            <p>Код: <input id="c" size="8"> <button id="b">Подключиться</button>
            <span id="s">не подключено</span></p>
            <img id="v" style="width:100%;max-width:1280px;background:#000;min-height:200px">
            <p>Клик по картинке берёт управление: WASD, пробел, Shift, Ctrl, 1-9, мышь. Esc отпускает.</p>
            <script>
            const keys={};let dx=0,dy=0,slot=0,on=false;
            const names=['KeyW','KeyS','KeyA','KeyD','Space','ShiftLeft','ControlLeft','M0','M2'];
            b.onclick=()=>{on=true;frame()};
            v.onclick=()=>v.requestPointerLock();
            onkeydown=e=>{if(document.pointerLockElement){e.preventDefault();keys[e.code]=1;
              if(e.code.startsWith('Digit'))slot=+e.code[5]}};
            onkeyup=e=>{keys[e.code]=0};
            onmousedown=e=>{if(document.pointerLockElement)keys['M'+e.button]=1};
            onmouseup=e=>{keys['M'+e.button]=0};
            onmousemove=e=>{if(document.pointerLockElement){dx+=e.movementX;dy+=e.movementY}};
            oncontextmenu=e=>e.preventDefault();
            function frame(){
              const i=new Image();
              i.onload=()=>{v.src=i.src;setTimeout(frame,40)};
              i.onerror=()=>{s.textContent='нет кадра (код?)';setTimeout(frame,1500)};
              i.src='/f?c='+encodeURIComponent(c.value)+'&t='+Date.now();
            }
            async function send(){
              if(on){
                const active=document.pointerLockElement;
                const bits=names.map(n=>active&&keys[n]?1:0).join('');
                const q=`/i?c=${c.value}&k=${bits}&x=${dx|0}&y=${dy|0}&h=${slot}`;dx=0;dy=0;slot=0;
                try{const r=await fetch(q);s.textContent=r.ok?'подключено':'отказ: неверный код'}
                catch(e){s.textContent='нет связи'}
              }
              setTimeout(send,60);
            }
            send();
            </script>
            """;

    private static volatile byte[] frame = new byte[0];
    private static volatile long wantedAt;
    private static volatile boolean capturing;
    private static volatile boolean allowControl = true;
    private static final ExecutorService WORKERS = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "plague-double-connect-worker");
        thread.setDaemon(true);
        return thread;
    });
    private static Process tunnel;
    private static long nextCapture;

    private static ServerSocket server;
    private static String code;
    private static int failures;
    private static volatile boolean[] keys = new boolean[9];
    private static volatile long lastInput;
    private static volatile int slot;
    private static double lookX, lookY;
    private static boolean attacked, used, holding;

    private DoubleConnect() {
    }

    static void register() {
        ClientTickEvents.START_CLIENT_TICK.register(DoubleConnect::tick);
    }

    private static void say(Minecraft client, String text) {
        client.player.displayClientMessage(Component.literal("[plague] DoubleConnect: " + text), false);
    }

    private static void tick(Minecraft client) {
        Module found = ModuleManager.getInstance().getModule("DoubleConnect");
        if (!(found instanceof DoubleConnectModule module) || !module.isEnabled()) {
            stop(client);
            return;
        }
        if (client.player == null) {
            return;
        }
        if (server == null) {
            start(client, module);
            return;
        }
        allowControl = module.control.isEnabled();
        if (module.publicLink.isEnabled() && tunnel == null) {
            openTunnel(client, module.port.getValue().intValue());
        } else if (!module.publicLink.isEnabled() && tunnel != null) {
            tunnel.destroy();
            tunnel = null;
        }
        capture(client, module);
        if (allowControl) {
            apply(client);
        } else {
            release(client);
        }
    }

    private static void start(Minecraft client, DoubleConnectModule module) {
        int port = module.port.getValue().intValue();
        try {
            server = new ServerSocket(port);
        } catch (Exception exception) {
            say(client, "порт " + port + " занят");
            module.setEnabled(false);
            return;
        }
        code = String.format("%06d", new SecureRandom().nextInt(1_000_000));
        failures = 0;
        ServerSocket running = server;
        Thread thread = new Thread(() -> serve(running), "plague-double-connect");
        thread.setDaemon(true);
        thread.start();
        say(client, "код " + code + ". Второй игрок открывает в браузере:");
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback()) {
                    continue;
                }
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address) {
                        say(client, "http://" + address.getHostAddress() + ":" + port
                                + "  (" + network.getDisplayName() + ")");
                    }
                }
            }
        } catch (Exception exception) {
            say(client, "не удалось узнать IP, посмотри ipconfig");
        }
    }

    private static void stop(Minecraft client) {
        if (server == null) {
            return;
        }
        try {
            server.close();
        } catch (Exception ignored) {
        }
        server = null;
        if (tunnel != null) {
            tunnel.destroy();
            tunnel = null;
        }
        frame = new byte[0];
        release(client);
    }

    private static void serve(ServerSocket running) {
        while (!running.isClosed()) {
            try {
                Socket accepted = running.accept();
                WORKERS.execute(() -> handle(accepted));
            } catch (Exception ignored) {
                // server closed
            }
        }
    }

    private static void handle(Socket accepted) {
        try (Socket socket = accepted) {
            socket.setSoTimeout(3000);
            BufferedReader in = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.US_ASCII));
            String request = in.readLine();
            if (request == null || !request.startsWith("GET ")) {
                return;
            }
            String path = request.split(" ")[1];
            String body = "";
            String status = "200 OK";
            String type = "text/html; charset=utf-8";
            byte[] image = null;
            if (path.equals("/")) {
                body = PAGE;
            } else if (path.startsWith("/f?")) {
                if (allowed(path.substring(3))) {
                    wantedAt = System.currentTimeMillis();
                    image = frame;
                    type = "image/jpeg";
                    if (image.length == 0) {
                        status = "503 Service Unavailable";
                    }
                } else {
                    status = "403 Forbidden";
                }
            } else if (path.startsWith("/i?")) {
                if (!input(path.substring(3))) {
                    status = "403 Forbidden";
                }
            } else {
                status = "404 Not Found";
            }
            byte[] bytes = image != null ? image : body.getBytes(StandardCharsets.UTF_8);
            OutputStream out = socket.getOutputStream();
            out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nCache-Control: no-store"
                    + "\r\nContent-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.write(bytes);
            out.flush();
        } catch (Exception ignored) {
            // closed socket or a broken request
        }
    }

    private static synchronized boolean allowed(String query) {
        if (failures >= 5) {
            return false;
        }
        for (String pair : query.split("&")) {
            if (pair.startsWith("c=")) {
                if (pair.substring(2).equals(code)) {
                    return true;
                }
                failures++;
            }
        }
        return false;
    }

    /** Grabs the screen while somebody watches and compresses it off the game thread. */
    private static void capture(Minecraft client, DoubleConnectModule module) {
        long now = System.currentTimeMillis();
        if (capturing || now - wantedAt > 3000L || now < nextCapture) {
            return;
        }
        nextCapture = now + (long) (1000.0 / module.fps.getValue());
        capturing = true;
        Screenshot.takeScreenshot(client.getMainRenderTarget(), shot -> {
            int step = Math.max(1, (shot.getWidth() + 959) / 960);
            int width = shot.getWidth() / step, height = shot.getHeight() / step;
            int[] pixels = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    pixels[y * width + x] = shot.getPixel(x * step, y * step);
                }
            }
            shot.close();
            WORKERS.execute(() -> {
                try {
                    BufferedImage picture =
                            new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                    picture.setRGB(0, 0, width, height, pixels, 0, width);
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    ImageIO.write(picture, "jpg", bytes);
                    frame = bytes.toByteArray();
                } catch (Exception exception) {
                    exception.printStackTrace();
                } finally {
                    capturing = false;
                }
            });
        });
    }

    /** Public address through the Pinggy service, using the ssh that ships with Windows. */
    private static void openTunnel(Minecraft client, int port) {
        try {
            tunnel = new ProcessBuilder("ssh", "-p", "443", "-T",
                    "-o", "StrictHostKeyChecking=accept-new",
                    "-o", "ServerAliveInterval=30",
                    "-R0:localhost:" + port, "free.pinggy.io")
                    .redirectErrorStream(true).start();
        } catch (Exception exception) {
            say(client, "не удалось запустить ssh (нужен клиент OpenSSH в Windows)");
            DoubleConnectModule module = (DoubleConnectModule) ModuleManager.getInstance()
                    .getModule("DoubleConnect");
            module.publicLink.setValue(false);
            return;
        }
        Process running = tunnel;
        WORKERS.execute(() -> {
            Pattern link = Pattern.compile("https://[A-Za-z0-9.-]+");
            try (BufferedReader in = new BufferedReader(new InputStreamReader(
                    running.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                boolean shown = false;
                while ((line = in.readLine()) != null) {
                    Matcher matcher = link.matcher(line);
                    if (!shown && matcher.find() && !matcher.group().contains("dashboard")) {
                        shown = true;
                        String url = matcher.group();
                        client.execute(() -> {
                            if (client.player != null) {
                                say(client, "ссылка для друга: " + url);
                            }
                        });
                    }
                }
            } catch (Exception ignored) {
                // tunnel closed
            }
        });
    }

    private static boolean input(String query) {
        if (failures >= 5) {
            return false;
        }
        String sent = "", bits = "";
        int x = 0, y = 0, hotbar = 0;
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length < 2) {
                continue;
            }
            switch (parts[0]) {
                case "c" -> sent = parts[1];
                case "k" -> bits = parts[1];
                case "x" -> x = Integer.parseInt(parts[1]);
                case "y" -> y = Integer.parseInt(parts[1]);
                case "h" -> hotbar = Integer.parseInt(parts[1]);
                default -> {
                }
            }
        }
        if (!sent.equals(code)) {
            failures++;
            return false;
        }
        boolean[] next = new boolean[9];
        for (int i = 0; i < Math.min(9, bits.length()); i++) {
            next[i] = bits.charAt(i) == '1';
        }
        synchronized (DoubleConnect.class) {
            keys = next;
            lookX += Math.max(-500, Math.min(500, x));
            lookY += Math.max(-500, Math.min(500, y));
            if (hotbar >= 1 && hotbar <= 9) {
                slot = hotbar;
            }
            lastInput = System.currentTimeMillis();
        }
        return true;
    }

    private static void release(Minecraft client) {
        if (!holding) {
            return;
        }
        holding = false;
        client.options.keyUp.setDown(false);
        client.options.keyDown.setDown(false);
        client.options.keyLeft.setDown(false);
        client.options.keyRight.setDown(false);
        client.options.keyJump.setDown(false);
        client.options.keyShift.setDown(false);
        client.options.keySprint.setDown(false);
    }

    private static void apply(Minecraft client) {
        LocalPlayer player = client.player;
        if (System.currentTimeMillis() - lastInput > 1000 || client.screen != null) {
            release(client);
            return;
        }
        boolean[] k;
        double x, y;
        int hotbar;
        synchronized (DoubleConnect.class) {
            k = keys;
            x = lookX;
            y = lookY;
            hotbar = slot;
            lookX = 0;
            lookY = 0;
            slot = 0;
        }
        holding = true;
        client.options.keyUp.setDown(k[0]);
        client.options.keyDown.setDown(k[1]);
        client.options.keyLeft.setDown(k[2]);
        client.options.keyRight.setDown(k[3]);
        client.options.keyJump.setDown(k[4]);
        client.options.keyShift.setDown(k[5]);
        client.options.keySprint.setDown(k[6]);
        player.setYRot(player.getYRot() + (float) x * 0.15f);
        player.setXRot(Mth.clamp(player.getXRot() + (float) y * 0.15f, -90.0f, 90.0f));
        if (hotbar > 0) {
            player.getInventory().setSelectedSlot(hotbar - 1);
        }
        HitResult hit = client.hitResult;
        if (k[7]) {
            if (!attacked && hit instanceof EntityHitResult entity) {
                client.gameMode.attack(player, entity.getEntity());
                player.swing(InteractionHand.MAIN_HAND);
            } else if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
                client.gameMode.continueDestroyBlock(block.getBlockPos(), block.getDirection());
                player.swing(InteractionHand.MAIN_HAND);
            }
        }
        if (k[8] && !used) {
            if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
                client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, block);
            }
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        }
        attacked = k[7];
        used = k[8];
    }
}