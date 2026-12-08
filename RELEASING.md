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

1. Praca na osobnej gałęzi i PR do `new-ui`. Workflow **CI** uruchamia tylko testy jednostkowe (bez
   budowania APK). Merge do `new-ui` niczego nie buduje.
2. Wydanie: tag `v<wersja upstreamu>.<N>` na commicie z `new-ui`, np.
   ```
   git tag v4.9.1.1 && git push origin v4.9.1.1
   ```
   Można też utworzyć release w interfejsie GitHuba z takim tagiem. Nie zaznaczaj wtedy „pre-release”.

   Workflow **Release** to jedyne miejsce, w którym budowana jest aplikacja. Sprawdza format tagu,
   zgodność z wersją upstreamu i to, czy commit jest na `new-ui`. Potem uruchamia testy i buduje wariant
   `prereleaseRelease` (`com.lagradost.cloudstream3.prerelease`, wersja `4.9.1.1-PRE`) podpisany własnym
   kluczem, a następnie:
   - publikuje plik `4.9.1.1.apk` jako najnowszy release `v4.9.1.1` na GitHubie,
   - przesuwa tag i release `pre-release` na ten commit (z tym samym APK), bo wbudowany updater wersji
     prerelease porównuje commit tego tagu ze swoim,
   - wysyła APK do Solarisa na kanale `stable`, czyli jako aplikację, a nie wersję testową. Changelog to
     treść release z GitHuba.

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
  - `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`,
  - `STORE_URL` (np. `https://solaris.motyczko.pl`, bez końcowego `/`) i `STORE_CI_TOKEN` (token CI
    z Solarisa). Bez nich release nie jest wysyłany do Solarisa (tylko ostrzeżenie w logu).

  Bez sekretów podpisu workflow Release kończy się błędem. APK podpisany innym kluczem i tak nie
  zainstalowałby się jako aktualizacja.
- Opcjonalnie: Settings → Rules (lub Branches) dla `new-ui` z wymaganym PR i zielonym checkiem `CI / build`.

Lokalny build podpisany własnym kluczem (te same zmienne co w CI):

```
SIGNING_KEYSTORE_PATH=/ścieżka/release.jks SIGNING_STORE_PASSWORD=… SIGNING_KEY_ALIAS=… SIGNING_KEY_PASSWORD=… \
  ./gradlew :app:assemblePrereleaseRelease -PappVersionName=4.9.1.1
```

## Uwaga przy pierwszej instalacji

Wydawana jest wersja prerelease (`com.lagradost.cloudstream3.prerelease`), więc instaluje się obok
oficjalnego CloudStream i nie koliduje z nim. Jeśli wcześniej była zainstalowana wersja prerelease
podpisana innym kluczem, trzeba ją raz odinstalować (najlepiej po zrobieniu kopii zapasowej w ustawieniach).
