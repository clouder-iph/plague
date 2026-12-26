package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AutoSandV2Module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mends the shovel: it goes to the off hand, the three cheapest experience
 * stacks are bought through /ah search and thrown under the feet.
 */
public final class ShovelRepair {

    private enum Step { IDLE, SEARCH, PICK, CONFIRM, CLOSE, THROW, RETURN }

    private static Step step = Step.IDLE;
    private static int wait;
    private static int cooldown;
    private static int shovelSlot;
    private static int bought;
    private static int tries;
    private static int bottlesBefore;

    private ShovelRepair() {
    }

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(ShovelRepair::tick);
    }

    static boolean busy() {
        return step != Step.IDLE;
    }

    private static void say(String text) {
        Minecraft.getInstance().player.displayClientMessage(
                Component.literal("[plague] Лопата: " + text), false);
    }

    private static int bottles(LocalPlayer player) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(Items.EXPERIENCE_BOTTLE)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** Swaps a hotbar slot with the off hand. */
    private static void swapOffhand(Minecraft client, int hotbar) {
        client.gameMode.handleInventoryMouseClick(client.player.inventoryMenu.containerId,
                36 + hotbar, 40, ClickType.SWAP, client.player);
    }

    private static void next(Step value, int delay) {
        step = value;
        wait = delay;
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        Module found = ModuleManager.getInstance().getModule("AutoSandV2");
        if (player == null || client.gameMode == null
                || !(found instanceof AutoSandV2Module module)) {
            step = Step.IDLE;
            return;
        }
        if (cooldown > 0) {
            cooldown--;
        }
        if (step == Step.IDLE) {
            if (cooldown > 0 || !module.isEnabled() || !module.repair.isEnabled()
                    || client.screen != null || GlassSeller.busy()) {
                return;
            }
            for (int i = 0; i < 9; i++) {
                ItemStack stack = player.getInventory().getItem(i);
                if (stack.is(ItemTags.SHOVELS) && stack.isDamageableItem()
                        && (stack.getMaxDamage() - stack.getDamageValue()) * 100.0
                        / stack.getMaxDamage() <= module.repairAt.getValue()) {
                    shovelSlot = i;
                    bought = 0;
                    tries = 0;
                    swapOffhand(client, i);
                    next(Step.SEARCH, 10);
                    say("прочность мала, покупаю опыт");
                    return;
                }
            }
            return;
        }
        if (!module.isEnabled() || !module.repair.isEnabled()) {
            next(Step.RETURN, 0);
        }
        player.setDeltaMovement(player.getDeltaMovement().scale(0.5));
        if (wait > 0) {
            wait--;
            return;
        }
        boolean open = player.containerMenu != player.inventoryMenu && client.screen != null;
        switch (step) {
            case SEARCH -> {
                if (bought >= 3 || tries >= 6) {
                    next(Step.THROW, 5);
                    return;
                }
                tries++;
                bottlesBefore = bottles(player);
                player.connection.sendCommand("ah search Опыт");
                next(Step.PICK, 30);
            }
            case PICK -> {
                if (!open) {
                    next(Step.SEARCH, 40);
                    return;
                }
                Slot best = cheapest(client, player, module.repairMax.getValue().longValue() * 1000L);
                if (best == null) {
                    say("нет лотов опыта дешевле лимита");
                    tries = 6;
                    next(Step.CLOSE, 0);
                    return;
                }
                client.gameMode.handleInventoryMouseClick(player.containerMenu.containerId,
                        best.index, 0, ClickType.PICKUP, player);
                next(Step.CONFIRM, 20);
            }
            case CONFIRM -> {
                if (open) {
                    AbstractContainerMenu menu = player.containerMenu;
                    for (Slot slot : menu.slots) {
                        if (slot.container == player.getInventory()) {
                            continue;
                        }
                        ItemStack stack = slot.getItem();
                        String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
                        if (name.contains("подтвер") || name.contains("купить")
                                || stack.is(Items.LIME_STAINED_GLASS_PANE)) {
                            client.gameMode.handleInventoryMouseClick(menu.containerId,
                                    slot.index, 0, ClickType.PICKUP, player);
                            break;
                        }
                    }
                }
                next(Step.CLOSE, 20);
            }
            case CLOSE -> {
                if (player.containerMenu != player.inventoryMenu) {
                    player.closeContainer();
                }
                if (bottles(player) > bottlesBefore) {
                    bought++;
                }
                next(Step.SEARCH, 20);
            }
            case THROW -> throwBottles(client, player);
            case RETURN -> {
                if (player.containerMenu != player.inventoryMenu) {
                    player.closeContainer();
                    wait = 5;
                    return;
                }
                if (player.getOffhandItem().is(ItemTags.SHOVELS)) {
                    swapOffhand(client, shovelSlot);
                }
                // Wait five minutes if nothing could be bought.
                cooldown = bought == 0 ? 6000 : 400;
                step = Step.IDLE;
            }
            default -> step = Step.IDLE;
        }
    }

    private static void throwBottles(Minecraft client, LocalPlayer player) {
        ItemStack shovel = player.getOffhandItem();
        if (bottles(player) == 0 || !shovel.is(ItemTags.SHOVELS) || shovel.getDamageValue() == 0) {
            next(Step.RETURN, 10);
            return;
        }
        // Experience orbs only reach a player close to the ground.
        BlockPos feet = player.blockPosition();
        boolean low = false;
        for (int dy = 1; dy <= 3; dy++) {
            low |= !client.level.getBlockState(feet.below(dy)).isAir();
        }
        if (!low) {
            player.setDeltaMovement(0.0, -0.4, 0.0);
            return;
        }
        int hand = -1;
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(Items.EXPERIENCE_BOTTLE)) {
                hand = i;
                break;
            }
        }
        if (hand < 0) {
            for (int i = 9; i < 36; i++) {
                if (player.getInventory().getItem(i).is(Items.EXPERIENCE_BOTTLE)) {
                    client.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId,
                            i, player.getInventory().getSelectedSlot(), ClickType.SWAP, player);
                    break;
                }
            }
            wait = 8;
            return;
        }
        player.getInventory().setSelectedSlot(hand);
        player.setXRot(90.0f);
        client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        player.swing(InteractionHand.MAIN_HAND);
        wait = 4;
    }

    /** Cheapest experience lot; full stacks are preferred. */
    private static Slot cheapest(Minecraft client, LocalPlayer player, long limit) {
        Item.TooltipContext context = Item.TooltipContext.of(client.level);
        Slot best = null;
        double bestValue = Double.MAX_VALUE;
        for (Slot slot : player.containerMenu.slots) {
            ItemStack stack = slot.getItem();
            if (slot.container == player.getInventory() || !stack.is(Items.EXPERIENCE_BOTTLE)) {
                continue;
            }
            List<String> lines = new ArrayList<>();
            for (Component line : stack.getTooltipLines(context, (Player) player, TooltipFlag.NORMAL)) {
                lines.add(AhHelper.clean(line.getString()));
            }
            long price = AhHelper.findPrice(lines);
            if (price <= 0 || price > limit) {
                continue;
            }
            double value = price / (double) stack.getCount() + (stack.getCount() < 64 ? 1.0e12 : 0.0);
            if (value < bestValue) {
                bestValue = value;
                best = slot;
            }
        }
        return best;
    }
}