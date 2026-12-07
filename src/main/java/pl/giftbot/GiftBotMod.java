package pl.giftbot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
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

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Properties;

public class GiftBotMod implements ClientModInitializer {

    private enum State { IDLE, WAIT_GUI, WAIT_CLAIM, AFTER_CLAIM, MOVE, USE }

    // --- ustawienia (plik config/giftbot.properties) ---
    private BossBar.Color bossbarColor = BossBar.Color.GREEN; // kolor bossbara (GREEN = lime); null = ignoruj kolor
    private String bossbarKeyword = "odbierz,/gift"; // slowa (po przecinku), ktore MUSZA byc na bossbarze - kolejnosc bez znaczenia; puste = ignoruj
    private String command = "gift";         // komenda (bez /)
    private String checkKeyword = "";        // opcjonalny fragment nazwy czeku (puste = dowolny nazwany papier)
    private boolean requireName = true;      // czek musi miec wlasna nazwe
    private int chestSlot = -1;              // -1 = pierwszy niepusty slot w GUI
    private int delay = 6;                   // opoznienie miedzy krokami (ticki)
    private int timeout = 100;               // max czas oczekiwania na krok (ticki)
    private int cooldown = 100;              // przerwa po zakonczeniu (ticki)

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
        loadConfig();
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
        if (wait > 0) { wait--; return; }

        switch (state) {
            case IDLE -> {
                if (cool > 0) { cool--; return; }
                if (bossbarHasGift(mc)) {
                    p.networkHandler.sendChatCommand(command);
                    state = State.WAIT_GUI;
                    timer = timeout;
                    wait = delay;
                }
            }
            case WAIT_GUI -> {
                if (--timer <= 0) { fail(mc, "nie otworzylo sie GUI po /" + command); return; }
                if (mc.currentScreen instanceof HandledScreen<?> hs && !(hs instanceof InventoryScreen)) {
                    ScreenHandler h = hs.getScreenHandler();
                    int idx = findChestSlot(h, p);
                    if (idx < 0) return; // GUI jeszcze sie laduje albo nie ma skrzynki (brak giftow)
                    firstSyncId = h.syncId;
                    mc.interactionManager.clickSlot(h.syncId, idx, 0, SlotActionType.PICKUP, p);
                    state = State.WAIT_CLAIM;
                    timer = timeout;
                    wait = delay;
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
                            timer = timeout;
                            wait = delay;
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
                                wait = delay;
                                return;
                            }
                        }
                    }
                }
                if (findNewCheck(p) >= 0) {
                    if (mc.currentScreen != null) p.closeHandledScreen();
                    state = State.MOVE;
                    wait = delay;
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
                wait = delay;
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
                cool = cooldown;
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
            if (bossbarColor != null && bar.getColor() != bossbarColor) continue;
            if (!textMatches(bar.getName().getString())) continue;
            handled.add(e.getKey());
            return true;
        }
        return false;
    }

    /** Wszystkie slowa z bossbar_keyword musza wystapic w tekscie (w dowolnej kolejnosci, bez wzgledu na wielkosc liter). */
    private boolean textMatches(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        for (String w : bossbarKeyword.split(",")) {
            w = w.trim().toLowerCase(Locale.ROOT);
            if (!w.isEmpty() && !t.contains(w)) return false;
        }
        return true;
    }

    private int findChestSlot(ScreenHandler h, ClientPlayerEntity p) {
        if (chestSlot >= 0) {
            return chestSlot < h.slots.size() && !h.slots.get(chestSlot).getStack().isEmpty() ? chestSlot : -1;
        }
        for (Slot s : h.slots) {
            if (s.inventory != p.getInventory() && s.getStack().isOf(Items.CHEST)) return s.id;
        }
        return -1;
    }

    /** Czek = papier, domyslnie z wlasna nazwa (opcjonalnie z fragmentem nazwy). */
    private boolean isCheck(ItemStack st) {
        if (st.isEmpty() || !st.isOf(Items.PAPER)) return false;
        if (requireName && !st.contains(DataComponentTypes.CUSTOM_NAME)) return false;
        if (!checkKeyword.isEmpty()
                && !st.getName().getString().toLowerCase(Locale.ROOT).contains(checkKeyword.toLowerCase(Locale.ROOT))) {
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
        cool = cooldown;
    }

    private void loadConfig() {
        Path f = FabricLoader.getInstance().getConfigDir().resolve("giftbot.properties");
        Properties pr = new Properties();
        if (Files.exists(f)) {
            try (Reader r = Files.newBufferedReader(f)) { pr.load(r); } catch (IOException ignored) { }
        }
        bossbarKeyword = pr.getProperty("bossbar_keyword", bossbarKeyword).trim();
        String col = pr.getProperty("bossbar_color", bossbarColor == null ? "" : bossbarColor.name()).trim().toUpperCase(Locale.ROOT);
        if (col.equals("LIME")) col = "GREEN";
        if (col.isEmpty()) {
            bossbarColor = null;
        } else {
            try { bossbarColor = BossBar.Color.valueOf(col); } catch (IllegalArgumentException ignored) { bossbarColor = BossBar.Color.GREEN; }
        }
        command = pr.getProperty("command", command);
        checkKeyword = pr.getProperty("check_keyword", checkKeyword);
        requireName = Boolean.parseBoolean(pr.getProperty("require_custom_name", String.valueOf(requireName)).trim());
        chestSlot = intProp(pr, "chest_slot", chestSlot);
        delay = intProp(pr, "delay_ticks", delay);
        timeout = intProp(pr, "timeout_ticks", timeout);
        cooldown = intProp(pr, "cooldown_ticks", cooldown);

        pr.setProperty("bossbar_keyword", bossbarKeyword);
        pr.setProperty("bossbar_color", bossbarColor == null ? "" : bossbarColor.name());
        pr.setProperty("command", command);
        pr.setProperty("check_keyword", checkKeyword);
        pr.setProperty("require_custom_name", String.valueOf(requireName));
        pr.setProperty("chest_slot", String.valueOf(chestSlot));
        pr.setProperty("delay_ticks", String.valueOf(delay));
        pr.setProperty("timeout_ticks", String.valueOf(timeout));
        pr.setProperty("cooldown_ticks", String.valueOf(cooldown));
        try (Writer w = Files.newBufferedWriter(f)) { pr.store(w, "GiftBot"); } catch (IOException ignored) { }
    }

    private static int intProp(Properties pr, String key, int def) {
        try { return Integer.parseInt(pr.getProperty(key, String.valueOf(def)).trim()); }
        catch (NumberFormatException e) { return def; }
    }
}
