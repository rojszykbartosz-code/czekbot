package pl.giftbot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.gui.hud.ClientBossBar;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import pl.giftbot.mixin.BossBarHudAccessor;

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.lwjgl.glfw.GLFW;

public class GiftBotMod implements ClientModInitializer {

    private enum State { IDLE, WAIT_GUI, WAIT_CLAIM, AFTER_CLAIM, MOVE, USE }

    public static KeyBinding openKey;
    public static KeyBinding toggleKey;
    public static KeyBinding runKey;

    private boolean forceRun = false;
    private State state = State.IDLE;
    private int wait = 0;
    private int timer = 0;
    private int cool = 0;
    private int firstSyncId = -1;
    private final Set<UUID> handled = new HashSet<>();
    private boolean primed = false;
    private final boolean[] snap = new boolean[36];

    @Override
    public void onInitializeClient() {
        Cfg.load();
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.giftbot.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, "category.giftbot"));
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.giftbot.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "category.giftbot"));
        runKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.giftbot.run", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "category.giftbot"));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) {
            state = State.IDLE;
            primed = false;
            handled.clear();
            return;
        }
        if (!primed) {
            // paski obecne przy wejsciu na serwer nie uruchamiaja bota
            handled.addAll(((BossBarHudAccessor) mc.inGameHud.getBossBarHud()).giftbot$getBossBars().keySet());
            primed = true;
        }
        while (openKey.wasPressed()) {
            if (mc.currentScreen == null) mc.setScreen(new GiftBotScreen(null));
        }
        while (toggleKey.wasPressed()) {
            Cfg.enabled = !Cfg.enabled;
            Cfg.save();
            p.sendMessage(Text.literal("[GiftBot] " + (Cfg.enabled ? "WŁĄCZONY" : "WYŁĄCZONY")), true);
        }
        while (runKey.wasPressed()) {
            if (state == State.IDLE) forceRun = true;
        }
        if (wait > 0) { wait--; return; }

        switch (state) {
            case IDLE -> {
                if (forceRun) {
                    forceRun = false;
                    p.networkHandler.sendChatCommand(Cfg.command);
                    state = State.WAIT_GUI;
                    timer = Cfg.timeout;
                    wait = Cfg.delay;
                    return;
                }
                if (!Cfg.enabled) {
                    // gdy bot wylaczony, obecne paski sa ignorowane (nie odpala sie po wlaczeniu)
                    handled.addAll(((BossBarHudAccessor) mc.inGameHud.getBossBarHud()).giftbot$getBossBars().keySet());
                    return;
                }
                if (cool > 0) { cool--; return; }
                if (bossbarHasGift(mc)) {
                    p.networkHandler.sendChatCommand(Cfg.command);
                    state = State.WAIT_GUI;
                    timer = Cfg.timeout;
                    wait = Cfg.delay;
                }
            }
            case WAIT_GUI -> {
                if (--timer <= 0) { fail(mc, "nie otworzylo sie GUI po /" + Cfg.command); return; }
                if (mc.currentScreen instanceof HandledScreen<?> hs && !(hs instanceof InventoryScreen)) {
                    ScreenHandler h = hs.getScreenHandler();
                    int idx = findChestSlot(h, p);
                    if (idx < 0) return; // GUI jeszcze sie laduje albo nie ma skrzynki (brak giftow)
                    firstSyncId = h.syncId;
                    mc.interactionManager.clickSlot(h.syncId, idx, 0, SlotActionType.PICKUP, p);
                    state = State.WAIT_CLAIM;
                    timer = Cfg.timeout;
                    wait = Cfg.delay;
                }
            }
            case WAIT_CLAIM -> {
                if (--timer <= 0) { fail(mc, "nie znaleziono czeku (nazwany papier) w GUI odbioru"); return; }
                if (mc.currentScreen instanceof HandledScreen<?> hs && !(hs instanceof InventoryScreen)) {
                    ScreenHandler h = hs.getScreenHandler();
                    if (h.syncId == firstSyncId) return; // jeszcze stare GUI
                    for (Slot s : h.slots) {
                        if (s.inventory != p.getInventory() && isCheck(s.getStack())) {
                            for (int i = 0; i < 36; i++) snap[i] = isCheck(p.getInventory().getStack(i));
                            mc.interactionManager.clickSlot(h.syncId, s.id, 0, SlotActionType.PICKUP, p);
                            state = State.AFTER_CLAIM;
                            timer = Cfg.timeout;
                            wait = Cfg.delay;
                            return;
                        }
                    }
                }
            }
            case AFTER_CLAIM -> {
                if (--timer <= 0) { fail(mc, "czek nie trafil do ekwipunku"); return; }
                // jesli serwer oddal czek na kursor - odloz go do pustego slotu gracza
                if (mc.currentScreen instanceof HandledScreen<?> hs && !(hs instanceof InventoryScreen)) {
                    ScreenHandler h = hs.getScreenHandler();
                    if (isCheck(h.getCursorStack())) {
                        for (Slot s : h.slots) {
                            if (s.inventory == p.getInventory() && s.getStack().isEmpty()) {
                                mc.interactionManager.clickSlot(h.syncId, s.id, 0, SlotActionType.PICKUP, p);
                                wait = Cfg.delay;
                                return;
                            }
                        }
                    }
                }
                if (findNewCheck(p) >= 0) {
                    if (mc.currentScreen != null) p.closeHandledScreen();
                    state = State.MOVE;
                    wait = Cfg.delay;
                }
            }
            case MOVE -> {
                int inv = findNewCheck(p);
                if (inv < 0) { fail(mc, "czek zniknal z ekwipunku"); return; }
                int syncId = p.playerScreenHandler.syncId;
                if (inv >= 9) {
                    // main inventory (handler slot == inv) -> zamiana z hotbarem 1
                    mc.interactionManager.clickSlot(syncId, inv, 0, SlotActionType.SWAP, p);
                } else if (inv > 0) {
                    // hotbar (handler slot 36 + inv) -> zamiana z hotbarem 1
                    mc.interactionManager.clickSlot(syncId, 36 + inv, 0, SlotActionType.SWAP, p);
                }
                state = State.USE;
                wait = Cfg.delay;
            }
            case USE -> {
                p.getInventory().selectedSlot = 0;
                if (isCheck(p.getInventory().getStack(0))) {
                    mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                    p.sendMessage(Text.literal("[GiftBot] czek uzyty"), true);
                } else {
                    p.sendMessage(Text.literal("[GiftBot] czek nie trafil na slot 1"), true);
                }
                state = State.IDLE;
                cool = Cfg.cooldown;
            }
        }
    }

    /** True, gdy pojawil sie NOWY bossbar pasujacy do ustawien (domyslnie zielony/lime). */
    private boolean bossbarHasGift(MinecraftClient mc) {
        Map<UUID, ClientBossBar> bars = ((BossBarHudAccessor) mc.inGameHud.getBossBarHud()).giftbot$getBossBars();
        handled.retainAll(bars.keySet());
        for (Map.Entry<UUID, ClientBossBar> e : bars.entrySet()) {
            if (handled.contains(e.getKey())) continue;
            ClientBossBar bar = e.getValue();
            if (Cfg.bossbarColor != null && bar.getColor() != Cfg.bossbarColor) continue;
            if (!textMatches(bar.getName().getString())) continue;
            handled.add(e.getKey());
            return true;
        }
        return false;
    }

    /** Wszystkie slowa z bossbar_keyword musza wystapic w tekscie (w dowolnej kolejnosci, bez wzgledu na wielkosc liter). */
    private boolean textMatches(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        for (String w : Cfg.bossbarKeyword.split(",")) {
            w = w.trim().toLowerCase(Locale.ROOT);
            if (!w.isEmpty() && !t.contains(w)) return false;
        }
        return true;
    }

    private int findChestSlot(ScreenHandler h, ClientPlayerEntity p) {
        if (Cfg.chestSlot >= 0) {
            return Cfg.chestSlot < h.slots.size() && !h.slots.get(Cfg.chestSlot).getStack().isEmpty() ? Cfg.chestSlot : -1;
        }
        for (Slot s : h.slots) {
            if (s.inventory != p.getInventory() && s.getStack().isOf(Items.CHEST)) return s.id;
        }
        return -1;
    }

    /** Czek = papier, domyslnie z wlasna nazwa (opcjonalnie z fragmentem nazwy). */
    private boolean isCheck(ItemStack st) {
        if (st.isEmpty() || !st.isOf(Items.PAPER)) return false;
        if (Cfg.requireName && !st.contains(DataComponentTypes.CUSTOM_NAME)) return false;
        if (!Cfg.checkKeyword.isEmpty()
                && !st.getName().getString().toLowerCase(Locale.ROOT).contains(Cfg.checkKeyword.toLowerCase(Locale.ROOT))) {
            return false;
        }
        return true;
    }

    /** Indeks (0-8 hotbar, 9-35 reszta) czeku, ktory pojawil sie po odbiorze; w ostatecznosci dowolny czek. */
    private int findNewCheck(ClientPlayerEntity p) {
        for (int i = 0; i < 36; i++) {
            if (!snap[i] && isCheck(p.getInventory().getStack(i))) return i;
        }
        for (int i = 0; i < 36; i++) {
            if (isCheck(p.getInventory().getStack(i))) return i;
        }
        return -1;
    }

    private void fail(MinecraftClient mc, String why) {
        if (mc.player != null) {
            if (mc.currentScreen != null) mc.player.closeHandledScreen();
            mc.player.sendMessage(Text.literal("[GiftBot] blad: " + why), false);
        }
        state = State.IDLE;
        cool = Cfg.cooldown;
    }
}
