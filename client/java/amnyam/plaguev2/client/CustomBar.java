package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.CustomBarModule;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Frosted "iOS glass" hotbar, scoreboard and tab list in place of the vanilla ones. */
public final class CustomBar {

    private interface Part {
        boolean on(CustomBarModule module);

        void draw(GuiGraphics g, CustomBarModule module);
    }

    private CustomBar() {
    }

    static void register() {
        replace(VanillaHudElements.HOTBAR, m -> m.hotbar.isEnabled(), CustomBar::hotbar);
        replace(VanillaHudElements.SCOREBOARD, m -> m.scoreboard.isEnabled(), CustomBar::scoreboard);
        replace(VanillaHudElements.PLAYER_LIST, m -> m.tab.isEnabled(), CustomBar::tab);
    }

    private static void replace(net.minecraft.resources.Identifier id,
                                java.util.function.Predicate<CustomBarModule> wanted,
                                java.util.function.BiConsumer<GuiGraphics, CustomBarModule> drawer) {
        HudElementRegistry.replaceElement(id, original -> (HudElement) (GuiGraphics g, DeltaTracker delta) -> {
            Module found = ModuleManager.getInstance().getModule("CustomBar");
            if (found instanceof CustomBarModule module && module.isEnabled() && wanted.test(module)
                    && Minecraft.getInstance().player != null) {
                drawer.accept(g, module);
            } else {
                original.render(g, delta);
            }
        });
    }

    private static void glass(GuiGraphics g, int x, int y, int w, int h, CustomBarModule m) {
        int density = (int) (m.opacity.getValue() * 255);
        RenderUtils.rounded(g, x, y, w, h, 10, 0x38FFFFFF);
        RenderUtils.rounded(g, x + 1, y + 1, w - 2, h - 2, 9, (density << 24) | 0x1C1C24);
        RenderUtils.rounded(g, x + 1, y + 1, w - 2, h - 2, 9, 0x14FFFFFF);
        RenderUtils.rounded(g, x + 8, y + 1, w - 16, 1, 0, 0x50FFFFFF);
    }

    private static void hotbar(GuiGraphics g, CustomBarModule m) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (player.isSpectator()) {
            return;
        }
        int x = g.guiWidth() / 2 - 91, y = g.guiHeight() - 23;
        glass(g, x, y, 182, 22, m);
        RenderUtils.rounded(g, x + 1 + player.getInventory().getSelectedSlot() * 20, y + 1, 20, 20, 8,
                0x60FFFFFF);
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            g.renderItem(stack, x + 3 + i * 20, y + 3);
            g.renderItemDecorations(client.font, stack, x + 3 + i * 20, y + 3);
        }
        ItemStack off = player.getOffhandItem();
        if (!off.isEmpty()) {
            glass(g, x - 28, y, 22, 22, m);
            g.renderItem(off, x - 25, y + 3);
            g.renderItemDecorations(client.font, off, x - 25, y + 3);
        }
    }

    private static void scoreboard(GuiGraphics g, CustomBarModule m) {
        Minecraft client = Minecraft.getInstance();
        Scoreboard board = client.level.getScoreboard();
        Objective objective = board.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (objective == null) {
            return;
        }
        List<Component> lines = new ArrayList<>();
        board.listPlayerScores(objective).stream()
                .filter(entry -> !entry.isHidden())
                .sorted(Comparator.comparingInt(PlayerScoreEntry::value).reversed())
                .limit(15)
                .forEach(entry -> lines.add(PlayerTeam.formatNameForTeam(
                        board.getPlayersTeam(entry.owner()), entry.ownerName())));
        int width = client.font.width(objective.getDisplayName());
        for (Component line : lines) {
            width = Math.max(width, client.font.width(line));
        }
        width += 16;
        int height = 20 + lines.size() * 10;
        int x = g.guiWidth() - width - 4, y = (g.guiHeight() - height) / 2;
        glass(g, x, y, width, height, m);
        g.drawString(client.font, objective.getDisplayName(),
                x + (width - client.font.width(objective.getDisplayName())) / 2, y + 5, -1);
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(client.font, lines.get(i), x + 8, y + 18 + i * 10, -1);
        }
    }

    private static void tab(GuiGraphics g, CustomBarModule m) {
        Minecraft client = Minecraft.getInstance();
        if (!client.options.keyPlayerList.isDown()) {
            return;
        }
        List<Component> names = new ArrayList<>();
        List<PlayerInfo> players = new ArrayList<>(client.player.connection.getListedOnlinePlayers());
        players.sort(Comparator.comparing((PlayerInfo info) ->
                        info.getTeam() == null ? "" : info.getTeam().getName())
                .thenComparing(info -> info.getProfile().name()));
        int width = 80;
        for (PlayerInfo info : players.subList(0, Math.min(80, players.size()))) {
            Component name = info.getTabListDisplayName() != null ? info.getTabListDisplayName()
                    : PlayerTeam.formatNameForTeam(info.getTeam(),
                    Component.literal(info.getProfile().name()));
            names.add(name);
            width = Math.max(width, client.font.width(name) + 8);
        }
        if (names.isEmpty()) {
            return;
        }
        int columns = (names.size() + 19) / 20;
        int rows = (names.size() + columns - 1) / columns;
        int w = columns * width + 12, h = rows * 11 + 12;
        int x = (g.guiWidth() - w) / 2, y = 10;
        glass(g, x, y, w, h, m);
        for (int i = 0; i < names.size(); i++) {
            g.drawString(client.font, names.get(i), x + 8 + (i / rows) * width,
                    y + 7 + (i % rows) * 11, -1);
        }
    }
}