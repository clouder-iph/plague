package amnyam.plaguev2.client;

import net.fabricmc.loader.api.FabricLoader;
import amnyam.plaguev2.mixin.client.MinecraftUserAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/** Local offline-profile nickname store and session switcher. */
public final class NicknameManager {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir()
            .resolve("plaguev2-nickname.txt");
    private static String nickname = "";
    private static boolean loaded;

    private NicknameManager() { }

    public static String getNickname() {
        load();
        return nickname;
    }

    public static void setNickname(String value) {
        load();
        String cleaned = value == null ? "" : value.trim().replaceAll("[^A-Za-z0-9_]", "");
        nickname = cleaned.length() > 16 ? cleaned.substring(0, 16) : cleaned;
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, nickname, StandardCharsets.UTF_8);
        } catch (IOException ignored) { }
    }

    public static boolean applyOfflineProfile(String value) {
        String cleaned = value == null ? "" : value.trim().replaceAll("[^A-Za-z0-9_]", "");
        if (cleaned.isBlank()) return false;
        if (cleaned.length() > 16) cleaned = cleaned.substring(0, 16);
        setNickname(cleaned);
        Minecraft client = Minecraft.getInstance();
        if (client.level != null) return false;
        UUID offlineId = UUID.nameUUIDFromBytes(
                ("OfflinePlayer:" + cleaned).getBytes(StandardCharsets.UTF_8));
        User user = new User(cleaned, offlineId, "", Optional.empty(), Optional.empty());
        ((MinecraftUserAccessor) client).plaguev2$setUser(user);
        return true;
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (Files.exists(FILE)) {
                String value = Files.readString(FILE, StandardCharsets.UTF_8).trim();
                nickname = value.replaceAll("[^A-Za-z0-9_]", "");
                if (nickname.length() > 16) nickname = nickname.substring(0, 16);
            }
        } catch (IOException ignored) { }
    }
}
