# GateOpener 2.0

Jedna aplikacja na telefon z Androidem 9 lub nowszym. Telefon przechowuje konfigurację,
a Android Auto wyświetla wybrane skróty. Do działania wystarcza REST API Home Assistant.

## Pierwsze uruchomienie

1. W profilu Home Assistant otwórz **Bezpieczeństwo** i utwórz długoterminowy token dostępu dla GateOpener.
2. Na telefonie wybierz **Połącz z Home Assistant**. Podaj adres HTTPS osiągalny także z sieci komórkowej,
   np. `https://ha.example.com`, bez końcowego `/api/`. Wklej sam token, bez słowa `Bearer`.
3. **Testuj połączenie** sprawdza adres i token przez `GET /api/`. **Sprawdź i zapisz** powtarza test
   przed zapisem. Oba przyciski pozostawiają poprzednie ustawienia w razie błędu.
4. Wybierz **Dodaj urządzenie**, wyszukaj encję po nazwie lub identyfikatorze, wybierz akcję, ikonę
   i widoczność w Android Auto. Możesz dodać kilka akcji tej samej encji jako osobne kafelki.
5. W menu ⋮ można ustawić kolejność lub edytować urządzenie. Usuwanie skrótu jest dostępne w edytorze.
   Nie usuwa encji z Home Assistant.

Po aktualizacji z poprzedniej wersji skonfiguruj połączenie i dodaj bramę raz na każdym telefonie.
Poprzednie APK zawierały token. Po skonfigurowaniu nowego tokena i przeniesieniu wszystkich jego
użytkowników unieważnij stary w Home Assistant. Projekt nie odczytuje już `secrets.properties`.

## Sterowanie

| Domena | Akcje |
| --- | --- |
| `cover` | Otwórz, zamknij, zatrzymaj, przełącz, zależnie od funkcji encji |
| `switch`, `light` | Włącz, wyłącz, przełącz |
| `button` | Naciśnij |
| `scene` | Aktywuj |
| `script` | Uruchom |

Wcześniejsza wersja używała **Przełącz** (`cover.toggle`). Ta akcja może też zamknąć lub
zatrzymać bramę. Jeżeli napęd zapewnia niezależne otwieranie, wybierz **Otwórz** (`cover.open_cover`).
Sprawdź działanie wybranej akcji na postoju, gdy masz bramę w polu widzenia.

Na telefonie wykonanie polecenia wymaga potwierdzenia. W Android Auto jedno dotknięcie kafelka
uruchamia akcję. Przy większej liczbie urządzeń wybierz **Więcej**. Liczba wyświetlanych skrótów
zależy od limitów ekranu samochodu, więc umieść najważniejsze na początku listy.

Stan widoczny na telefonie pochodzi z ostatniego odczytu `GET /api/states`. Listę można odświeżyć ręcznie.
Potwierdzenie z Home Assistant oznacza obsłużenie polecenia. Fizyczne położenie bramy trzeba
zweryfikować osobno. Po utracie odpowiedzi sprawdź stan przed ponownym dotknięciem kafelka.
Aplikacja nie kolejkuje żądań sterujących i nie ponawia ich automatycznie.

## Zmiana połączenia

W ustawieniach wklej nowy token i wybierz **Sprawdź i zapisz**. Kolejne żądania z obu ekranów
użyją nowego tokena. Zmiana adresu wymaga podania tokena dla nowego serwera i potwierdzenia
usunięcia skrótów. Opcja **Usuń połączenie** usuwa lokalną konfigurację, a sam token można
unieważnić w profilu Home Assistant.

Konfiguracja jest szyfrowana za pomocą AES-GCM z kluczem w Android Keystore i zapisywana
przez DataStore w katalogu wyłączonym z kopii zapasowych. Po utracie klucza lub uszkodzeniu
pliku wymagana jest ponowna konfiguracja.

## Budowanie i testy

Projekt wymaga Android SDK 35 i JDK zgodnego z Android Gradle Plugin 8.9, np. JDK 17.
Na Windows w katalogu projektu uruchom:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Wersja debug trafia do `automotive/build/outputs/apk/debug/automotive-debug.apk`.
Wariant release wymaga podpisania swoim kluczem. Aktualizacja zainstalowanej aplikacji wymaga
tego samego podpisu co dotychczasowe APK.

Na oddzielnym emulatorze testowym uruchom `.\gradlew.bat connectedDebugAndroidTest`.
Testy używają lokalnego serwera HTTPS lub atrap, a do testowania szablonów samochodowych służy
`TestCarContext`. Nie wymagają prywatnych danych ani dostępu do domowego serwera.

[REST API Home Assistant](https://contributors.home-assistant.io/core/internals/rest-api/) ·
[Akcje cover](https://www.home-assistant.io/integrations/cover/) ·
[Android Auto dla IoT](https://developer.android.com/training/cars/apps/iot)
