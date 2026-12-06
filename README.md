# Jamnik na tylnym ekranie (Xiaomi 18 Pro / Pro Max)

Animowany czarny jamnik (chodzi, biega, węszy, macha ogonem, podskakuje; po dotknięciu zwija się w precel i śpi, kolejne dotknięcie go budzi), nad nim duża godzina, pod nią data z dniem tygodnia, w prawym górnym rogu ikona pogody i temperatura w °C dla bieżącej lokalizacji (Open-Meteo, bez klucza API).

## Budowanie
1. Otwórz folder w Android Studio (File → Open), pozwól mu pobrać Gradle i SDK.
2. Podłącz telefon z włączonym debugowaniem USB (Ustawienia → O telefonie → 7× „Wersja HyperOS”, potem Opcje programisty → Debugowanie USB).
3. Run ▶. Przy pierwszym starcie zezwól na lokalizację.

## Jak jamnik trafia na tylny ekran
HyperOS blokuje zwykłe aplikacje na tylnym wyświetlaczu, ale wpuszcza aktywności oznaczone
`<meta-data android:name="miui.rear.policy" android:value="1" />` (tak robi aparat Xiaomi).
`DogActivity` ma ten znacznik, a `JamnikService` uruchamia ją na wyświetlaczu #1 za każdym razem,
gdy tylny ekran się włącza. Pomysł zaczerpnięty z otwartych projektów dla Xiaomi 17/18 Pro
(np. github.com/Hogiebear7/system-rear).

## Shizuku (zalecane)
Bez Shizuku launcher tylnego ekranu Xiaomi często przykrywa jamnika zaraz po wybudzeniu.
Z Shizuku aplikacja uruchamia jamnika poleceniem `am start --display 1` i (opcjonalnie)
zatrzymuje launcher Xiaomi (`am force-stop com.xiaomi.subscreencenter`), a po wyłączeniu
jamnika przywraca go. Shizuku: Sklep Play → „Shizuku”, uruchomienie przez Debugowanie
bezprzewodowe (po każdym restarcie telefonu).

## Działanie w tle
Aplikacja uruchamia usługę `JamnikService`, która działa cały czas bez widocznego powiadomienia (włączanie i wyłączanie – z ikony aplikacji):
- gdy tylny ekran się włącza (także po odblokowaniu), usługa kładzie na nim jamnika jako okno nakładki,
- gdy ekran gaśnie, jamnik jest usuwany, więc animacja nie zużywa baterii,
- po restarcie telefonu usługa startuje sama (o ile jamnik nie został wyłączony),
- ostatnia pogoda jest zapamiętywana i pokazuje się od razu po włączeniu ekranu.

### Pierwsze uruchomienie – ekran konfiguracji prowadzi przez 2 kroki
1. Lokalizacja (pogoda).
2. „Wyświetlanie nad innymi aplikacjami”.

Aplikacja nie prosi o zgodę na powiadomienia, więc stałe powiadomienie usługi nie pojawia się na pasku. Jeśli zgoda była wcześniej udzielona, przycisk „Ukryj powiadomienie jamnika” otwiera ustawienia, w których można je wyłączyć.

### Na Xiaomi koniecznie także (przyciski na ekranie konfiguracji)
- **Bez ograniczeń baterii**,
- **Autostart** oraz **Wyświetlanie wyskakujących okien podczas działania w tle** (Uprawnienia Xiaomi),
- opcjonalnie lokalizacja „Zezwalaj zawsze” – wtedy pogoda odświeża się także, gdy aplikacja nie jest na wierzchu,
- w ostatnich aplikacjach można przypiąć kartę „Jamnik” (kłódka), żeby HyperOS jej nie zamykał.

Awaryjnie, jeśli tylny ekran nie przyjmuje nakładki, przez ADB:
```
adb shell dumpsys display | grep mDisplayId
adb shell am start --display <ID> -n pl.jamnik.reardisplay/.DogActivity
```

## Dostosowanie
- `assets/jamnik.html` – cała animacja i wygląd (działa też w zwykłej przeglądarce).
- Zmienna CSS `--cam-left` przesuwa godzinę w prawo, gdyby zasłaniała ją wyspa aparatów.
