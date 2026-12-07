package pl.giftbot;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

/** Ekran ustawien GiftBot (domyslnie klawisz G, do zmiany w GUI albo w Sterowaniu). */
public class GiftBotScreen extends Screen {
    private final Screen parent;

    private ButtonWidget bToggle, bColor, bName, bOpen, bTog, bRun;
    private TextFieldWidget fKeyword, fCommand, fCheck, fSlot, fDelay, fTimeout, fCooldown;
    private KeyBinding listening = null;
    private int top;

    public GiftBotScreen(Screen parent) {
        super(Text.literal("GiftBot"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        top = Math.max(30, this.height / 2 - 105);
        int lx = cx - 205;
        int rx = cx + 5;

        // lewa kolumna: przyciski
        bToggle = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
            Cfg.enabled = !Cfg.enabled;
            Cfg.save();
            refresh();
        }).dimensions(lx, top, 200, 20).build());

        bColor = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
            BossBar.Color[] v = BossBar.Color.values();
            if (Cfg.bossbarColor == null) {
                Cfg.bossbarColor = v[0];
            } else {
                int next = Cfg.bossbarColor.ordinal() + 1;
                Cfg.bossbarColor = next >= v.length ? null : v[next];
            }
            refresh();
        }).dimensions(lx, top + 24, 200, 20).build());

        bName = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
            Cfg.requireName = !Cfg.requireName;
            refresh();
        }).dimensions(lx, top + 48, 200, 20).build());

        bOpen = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> { listening = GiftBotMod.openKey; refresh(); })
                .dimensions(lx, top + 82, 200, 20).build());
        bTog = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> { listening = GiftBotMod.toggleKey; refresh(); })
                .dimensions(lx, top + 106, 200, 20).build());
        bRun = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> { listening = GiftBotMod.runKey; refresh(); })
                .dimensions(lx, top + 130, 200, 20).build());

        // prawa kolumna: pola tekstowe
        fKeyword = field(rx + 100, top, 100, Cfg.bossbarKeyword, 100);
        fCommand = field(rx + 100, top + 22, 100, Cfg.command, 50);
        fCheck = field(rx + 100, top + 44, 100, Cfg.checkKeyword, 50);
        fSlot = field(rx + 100, top + 66, 100, String.valueOf(Cfg.chestSlot), 4);
        fDelay = field(rx + 100, top + 88, 100, String.valueOf(Cfg.delay), 5);
        fTimeout = field(rx + 100, top + 110, 100, String.valueOf(Cfg.timeout), 5);
        fCooldown = field(rx + 100, top + 132, 100, String.valueOf(Cfg.cooldown), 6);
        for (TextFieldWidget t : new TextFieldWidget[]{fSlot, fDelay, fTimeout, fCooldown}) {
            t.setTextPredicate(s -> s.matches("-?\\d*"));
        }

        addDrawableChild(ButtonWidget.builder(Text.literal("Zapisz i zamknij"), b -> close())
                .dimensions(cx - 100, top + 164, 200, 20).build());

        refresh();
    }

    private TextFieldWidget field(int x, int y, int w, String value, int maxLen) {
        TextFieldWidget t = new TextFieldWidget(this.textRenderer, x, y, w, 18, Text.empty());
        t.setMaxLength(maxLen);
        t.setText(value);
        addDrawableChild(t);
        return t;
    }

    private Text keyText(String label, KeyBinding kb) {
        Text key = listening == kb
                ? Text.literal("> naciśnij klawisz <").formatted(Formatting.YELLOW)
                : kb.getBoundKeyLocalizedText();
        return Text.literal(label + ": ").append(key);
    }

    private void refresh() {
        bToggle.setMessage(Text.literal("Bot: " + (Cfg.enabled ? "WŁĄCZONY" : "WYŁĄCZONY")));
        bColor.setMessage(Text.literal("Kolor bossbara: " + (Cfg.bossbarColor == null ? "dowolny" : Cfg.bossbarColor.name())));
        bName.setMessage(Text.literal("Czek musi mieć nazwę: " + (Cfg.requireName ? "TAK" : "NIE")));
        bOpen.setMessage(keyText("Klawisz: to menu", GiftBotMod.openKey));
        bTog.setMessage(keyText("Klawisz: włącz/wyłącz", GiftBotMod.toggleKey));
        bRun.setMessage(keyText("Klawisz: uruchom teraz", GiftBotMod.runKey));
    }

    private void bind(InputUtil.Key key) {
        listening.setBoundKey(key);
        listening = null;
        KeyBinding.updateKeysByCode();
        this.client.options.write();
        refresh();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (listening != null) {
            bind(keyCode == GLFW.GLFW_KEY_ESCAPE ? InputUtil.UNKNOWN_KEY : InputUtil.fromKeyCode(keyCode, scanCode));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (listening != null) return true;
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (listening != null) {
            bind(InputUtil.Type.MOUSE.createFromCode(button));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int cx = this.width / 2;
        int rx = cx + 5;
        ctx.drawCenteredTextWithShadow(this.textRenderer, this.title, cx, top - 16, 0xFFFFFF);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("Słowa na bossbarze"), rx, top + 5, 0xFFFFFF);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("Komenda (bez /)"), rx, top + 27, 0xFFFFFF);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("Fragment nazwy czeku"), rx, top + 49, 0xFFFFFF);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("Slot skrzynki (-1 auto)"), rx, top + 71, 0xFFFFFF);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("Opóźnienie (ticki)"), rx, top + 93, 0xFFFFFF);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("Timeout (ticki)"), rx, top + 115, 0xFFFFFF);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("Przerwa (ticki)"), rx, top + 137, 0xFFFFFF);
    }

    private static int num(TextFieldWidget t, int def) {
        try { return Integer.parseInt(t.getText().trim()); } catch (NumberFormatException e) { return def; }
    }

    private void apply() {
        Cfg.bossbarKeyword = fKeyword.getText().trim();
        String cmd = fCommand.getText().trim();
        while (cmd.startsWith("/")) cmd = cmd.substring(1);
        if (!cmd.isEmpty()) Cfg.command = cmd;
        Cfg.checkKeyword = fCheck.getText().trim();
        Cfg.chestSlot = num(fSlot, Cfg.chestSlot);
        Cfg.delay = Math.max(0, num(fDelay, Cfg.delay));
        Cfg.timeout = Math.max(1, num(fTimeout, Cfg.timeout));
        Cfg.cooldown = Math.max(0, num(fCooldown, Cfg.cooldown));
        Cfg.save();
    }

    @Override
    public void close() {
        apply();
        this.client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
