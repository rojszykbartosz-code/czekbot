package pl.giftbot;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.boss.BossBar;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/** Ustawienia moda (plik config/giftbot.properties). */
public final class Cfg {
    private Cfg() { }

    public static boolean enabled = true;                          // bot wlaczony/wylaczony
    public static BossBar.Color bossbarColor = BossBar.Color.GREEN; // GREEN = lime; null = dowolny kolor
    public static String bossbarKeyword = "odbierz,/gift";         // slowa po przecinku (kolejnosc bez znaczenia); puste = ignoruj
    public static String command = "gift";                         // komenda (bez /)
    public static String checkKeyword = "";                        // fragment nazwy czeku (puste = dowolny)
    public static boolean requireName = true;                      // czek musi miec wlasna nazwe
    public static int chestSlot = -1;                              // -1 = auto (item chest)
    public static int delay = 6;                                   // opoznienie miedzy krokami (ticki)
    public static int timeout = 100;                               // max czas na krok (ticki)
    public static int cooldown = 100;                              // przerwa po zakonczeniu (ticki)

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("giftbot.properties");
    }

    public static void load() {
        Properties pr = new Properties();
        Path f = file();
        if (Files.exists(f)) {
            try (Reader r = Files.newBufferedReader(f)) { pr.load(r); } catch (IOException ignored) { }
        }
        enabled = Boolean.parseBoolean(pr.getProperty("enabled", String.valueOf(enabled)).trim());
        bossbarKeyword = pr.getProperty("bossbar_keyword", bossbarKeyword).trim();
        String col = pr.getProperty("bossbar_color", bossbarColor == null ? "" : bossbarColor.name()).trim().toUpperCase(Locale.ROOT);
        if (col.equals("LIME")) col = "GREEN";
        if (col.isEmpty()) {
            bossbarColor = null;
        } else {
            try { bossbarColor = BossBar.Color.valueOf(col); } catch (IllegalArgumentException e) { bossbarColor = BossBar.Color.GREEN; }
        }
        command = pr.getProperty("command", command).trim();
        checkKeyword = pr.getProperty("check_keyword", checkKeyword);
        requireName = Boolean.parseBoolean(pr.getProperty("require_custom_name", String.valueOf(requireName)).trim());
        chestSlot = intProp(pr, "chest_slot", chestSlot);
        delay = intProp(pr, "delay_ticks", delay);
        timeout = intProp(pr, "timeout_ticks", timeout);
        cooldown = intProp(pr, "cooldown_ticks", cooldown);
        save();
    }

    public static void save() {
        Properties pr = new Properties();
        pr.setProperty("enabled", String.valueOf(enabled));
        pr.setProperty("bossbar_keyword", bossbarKeyword);
        pr.setProperty("bossbar_color", bossbarColor == null ? "" : bossbarColor.name());
        pr.setProperty("command", command);
        pr.setProperty("check_keyword", checkKeyword);
        pr.setProperty("require_custom_name", String.valueOf(requireName));
        pr.setProperty("chest_slot", String.valueOf(chestSlot));
        pr.setProperty("delay_ticks", String.valueOf(delay));
        pr.setProperty("timeout_ticks", String.valueOf(timeout));
        pr.setProperty("cooldown_ticks", String.valueOf(cooldown));
        try (Writer w = Files.newBufferedWriter(file())) { pr.store(w, "GiftBot"); } catch (IOException ignored) { }
    }

    private static int intProp(Properties pr, String key, int def) {
        try { return Integer.parseInt(pr.getProperty(key, String.valueOf(def)).trim()); }
        catch (NumberFormatException e) { return def; }
    }
}
