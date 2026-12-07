GiftBot - Fabric 1.21.4

BUDOWANIE (najprosciej):
1. Pobierz Fabric example mod (github.com/FabricMC/fabric-example-mod), gałąź 1.21.4.
2. Podmien w nim: src/ , build.gradle , gradle.properties , settings.gradle plikami z tego folderu
   (zostaw jego gradlew / gradle/wrapper).
3. W folderze uruchom:  gradlew build
4. Gotowy mod: build/libs/giftbot-1.0.0.jar  -> do folderu mods.

DZIALANIE:
Pojawia sie NOWY zielony (lime) bossbar z tekstem zawierajacym "odbierz" i "/gift" (kolejnosc bez znaczenia) -> /gift -> klik skrzynki (item chest) w GUI "Gift" -> w GUI "Gift - Odbior" klik czeku
(nazwany papier) -> przeniesienie na slot 1 -> PPM.

USTAWIENIA: config/giftbot.properties (tworzy sie po 1. uruchomieniu):
 bossbar_color (GREEN=lime; puste = dowolny kolor), bossbar_keyword (slowa po przecinku, domyslnie odbierz,/gift), command, check_keyword (puste = dowolny nazwany papier), require_custom_name,
 chest_slot (-1 = auto: item chest), delay_ticks, timeout_ticks, cooldown_ticks
