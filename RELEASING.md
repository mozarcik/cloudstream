# Wydania tego forka

Główna gałąź: `new-ui`. Gałąź `master` to czysta kopia upstreamu (recloudstream/cloudstream), z której
pobierane są aktualizacje.

## Numer wersji

`X.Y.Z.N`, np. `4.9.1.1`:

- `X.Y.Z` to wersja upstreamu, czyli `versionName` w `gradle/libs.versions.toml`. Zmienia się tylko przy
  aktualizacji z upstreamu.
- `N` to własny numer wydania. Podbijasz go przy każdym wydaniu, a po aktualizacji z upstreamu zaczynasz
  znowu od `1`.

Numeru nie wpisuje się w żadnym pliku. Release bierze go z tagu (`-PappVersionName`). Zwykłe buildy
(PR, lokalne) mają wersję upstreamu, np. `4.9.1`.

`versionCode` liczy się z wersji: `4.9.1.1` → `4090101`. Rośnie zarówno przy podbiciu `N`, jak i po
aktualizacji z upstreamu. Każda część poza pierwszą musi być mniejsza od 100.

## Przepływ

1. Praca na osobnej gałęzi i PR do `new-ui`. Workflow **CI** uruchamia testy jednostkowe i buduje APK
   debug, do pobrania jako artefakt.
2. Merge do `new-ui` uruchamia workflow **Pre-release**. Wykonuje testy, buduje wersję prerelease
   (`com.lagradost.cloudstream3.prerelease`) podpisaną własnym kluczem i publikuje ją jako release
   `pre-release`. Tag `pre-release` zostaje przesunięty na zbudowany commit. Zainstalowana wersja
   prerelease porównuje commit tego tagu ze swoim, więc sama zaproponuje aktualizację.
3. Wydanie stabilne: tag `v<wersja upstreamu>.<N>` na commicie z `new-ui`, np.
   ```
   git tag v4.9.1.1 && git push origin v4.9.1.1
   ```
   Można też utworzyć release w interfejsie GitHuba z takim tagiem. Nie zaznaczaj wtedy „pre-release”,
   bo aplikacja szuka najnowszego stabilnego wydania.

   Workflow **Release** sprawdza format tagu, zgodność z wersją upstreamu i to, czy commit jest na
   `new-ui`. Potem uruchamia testy, buduje wersję stabilną (`com.lagradost.cloudstream3`) podpisaną
   własnym kluczem i publikuje plik `4.9.1.1.apk` jako najnowszy release. Zainstalowana wersja
   stabilna proponuje aktualizację, gdy nazwa pliku różni się od jej wersji.

## Aktualizacja z upstreamu

```
git fetch https://github.com/recloudstream/cloudstream master
git checkout master && git merge --ff-only FETCH_HEAD && git push origin master
git checkout -b sync-upstream new-ui && git merge master   # potem PR do new-ui
```

Po merge `versionName` w `libs.versions.toml` może się zmienić, np. na `4.9.2`. Następny tag to wtedy
`v4.9.2.1`.

## Jednorazowa konfiguracja repozytorium

- Settings → General → Default branch: `new-ui`.
- Settings → Secrets and variables → Actions, sekrety:
  - `SIGNING_KEYSTORE_BASE64`: keystore zakodowany w base64 (`base64 -w0 release.jks`),
  - `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`.

  Bez nich workflowy Pre-release i Release kończą się błędem. APK podpisany innym kluczem i tak nie
  zainstalowałby się jako aktualizacja.
- Opcjonalnie: Settings → Rules (lub Branches) dla `new-ui` z wymaganym PR i zielonym checkiem `CI / build`.

Lokalny build podpisany własnym kluczem (te same zmienne co w CI):

```
SIGNING_KEYSTORE_PATH=/ścieżka/release.jks SIGNING_STORE_PASSWORD=… SIGNING_KEY_ALIAS=… SIGNING_KEY_PASSWORD=… \
  ./gradlew :app:assembleStableRelease -PappVersionName=4.9.1.1
```

## Uwaga przy pierwszej instalacji

Wersja stabilna ma ten sam identyfikator co oficjalny CloudStream. Jeśli zainstalowana jest wersja
podpisana innym kluczem (oficjalna albo debug), Android nie zainstaluje na nią tej wersji. Trzeba ją raz
odinstalować, najlepiej po zrobieniu kopii zapasowej w ustawieniach.
