# GEMINI.md — Rádio PM (`Humorradio` / `cz.taximares.radiopm`)

## 1. Co aplikace dělá
**Rádio PM** je multiplatformní mobilní přehrávač (Kotlin Multiplatform + Compose Multiplatform pro **Android a iOS** + kompaktní režim pro malé displeje/hodinky) zaměřený na:
- **Živé CZ & SK internetové stanice:** vestavěný katalog nejposlouchanějších českých a slovenských rádií (včetně mluveného slova, pohádek a humoru) doplněný o online aktualizaci až 2 500 stanic z Radio-Browser API, filtrování podle země (`CZ + SK` / `Jen CZ` / `Jen SK`) a žánrů, volbu kvality streamu, 4 oblíbené předvolby a plné dekódování české diakritiky v RDS/ICY streamech (`UTF-8`, `Windows-1250`, HTML entity).
- **Přehrávač audioknih s trvalou pamětí:** import jednotlivých audiosouborů (`MP3`, `M4B`, `M4A`, `AAC`, `FLAC`, `OGG`, `OPUS`, `WAV` aj.), celých složek i `.zip` archivů (s podporou české diakritiky `UTF-8` / `CP852` / `Windows-1250`), automatické načítání obálek z ID3/MP4/FLAC tagů či obrázků ve složce/ZIPu, seskupování kapitol do knih a trvalá paměť přehraných dílů i rozposlouchané pozice.
- **Doplňkové funkce:** automatický Light / Dark motiv podle systému, časovač automatického vypnutí (15–90 min na Androidu i iOS), ranní předbuzení 30 minut před systémovým budíkem s plynulým zesílením zvuku (Android), automatické pozastavení při telefonním hovoru a plné ovládání ze zamčené obrazovky, sluchátek i auta (`MediaSession` na Androidu, `MPNowPlayingInfoCenter` + `MPRemoteCommandCenter` na iOS).

## 2. Identifikátory a architektura projektu
- **GitHub repozitář:** `Humorradio`
- **Publikovaný identifikátor (`applicationId` / `BUNDLE_ID`):** `cz.taximares.radiopm` *(zachovat beze změny kvůli publikované aplikaci v Google Play, App Store Connect a klíčům v `ios-keys`)*
- **Technický název v CI (`APP_NAME`):** `RadioPM` (zobrazovaný název: **Rádio PM**)
- **Copyright:** `© 2026 Created by Pavel Mareš`

### Klíčové soubory
- `composeApp/build.gradle.kts` — KMP konfigurace (`androidTarget`, `iosArm64`, `iosSimulatorArm64`), Media3 ExoPlayer závislosti, zarovnání 16 KB stránek paměti (`useLegacyPackaging = false`) a generátor iOS ikony.
- `composeApp/src/commonMain/kotlin/cz/taximares/radiopm/`
  - `RadioController.kt` — datové modely stanic a audioknih, žánrová klasifikace, výpočet stabilního otisku kapitol `historySignature()`, chytrý výběr rozposlouchané kapitoly podle `lastPlayedAtMs`, Smart Rewind (`-2 s`) a `expect object RadioController`.
  - `App.kt` — hlavní UI pro telefon/tablet (`PhoneRadioScreen` s přepínačem `📻 Živé rádio` / `📚 Audioknihy`) i hodinky (`WatchRadioScreen`), boční šuplík katalogu a předvolby.
  - `AudiobookComponents.kt` — komponenty knihovny audioknih, vykreslení 3D vázané knihy s obálkou (`BookCoverIcon`), karta *Pokračovat v poslechu*, automatický scroll na rozposlouchanou kapitolu a hromadné označení předchozích dílů.
- `composeApp/src/androidMain/kotlin/cz/taximares/radiopm/`
  - `MainActivity.kt` — vstupní aktivita, Edge-to-Edge, systémové pickery souborů/složek, otočná korunka hodinek a runtime žádost o `POST_NOTIFICATIONS` (Android 13+).
  - `RadioController.android.kt` — Android stav, `SharedPreferences` úložiště stanic, předvoleb, audioknih a trvalé historie `saved_audiobook_history_json_v1`, časovač vypnutí a předbuzení.
  - `RadioService.kt` — Foreground `Service` (`mediaPlayback`) s ExoPlayerem, `MediaSession`, ošetřením telefonních hovorů, RDS dekodérem a uložením pozice v `onTaskRemoved`.
  - `AudiobookStorageAndroid.kt` — SAF import souborů, stromu složek a `.zip` archivů, downscale obálek a cache rozbalené kapitoly.
  - `WakeAlarmReceiver.kt` — BroadcastReceiver pro spuštění ranního předbuzení s plynulým fade-in náběhem hlasitosti.
- `composeApp/src/iosMain/kotlin/cz/taximares/radiopm/`
  - `RadioController.ios.kt` — iOS `AVPlayer` přehrávač, bezpečný seek po načtení `AVPlayerItem`, trvalá historie poslechu v `NSUserDefaults`, fallback na `backupUrl`, `.m3u`/`.pls` podpora a minutový odpočet časovače vypnutí.
  - `AudiobookStorageIos.kt` — `UIDocumentPicker`, extrakce obálek z ID3/MP4/FLAC, čtení centrálního adresáře ZIPu přímo ze souboru bez načítání celého archivu do RAM a automatický úklid smazaných knih z úložiště iPhonu.
  - `MainViewController.kt` — Compose UI hostitel a bezparametrický můstek pro Swift Lock Screen integraci.
- `iosApp/iosApp/iOSApp.swift` — inicializace `AVAudioSession` a `IosNowPlayingCoordinator` (`MPNowPlayingInfoCenter` + `MPRemoteCommandCenter`).
- `.github/workflows/build.yml` — CI/CD pipeline Stavitele Aplikací pro kompilaci, podpis přes trezor `ios-keys` a publikaci do Google Play a App Store / TestFlightu.

## 3. Poslední provedené změny (prosinec 2026)
- **Chytrá trvalá paměť audioknih a plynulé obnovení poslechu:**
  - Přidán trvalý deník historie poslechu (`audiobook_history_v1`) podle stabilního otisku *kniha + kapitola* (nezávisle na dočasném URI), takže i po smazání přehraných dílů a opětovném importu složky aplikace ví, co už bylo přehráno a kde posluchač skončil.
  - Doplněno časové razítko `lastPlayedAtMs` pro přesný výběr naposledy poslouchané kapitoly, Smart Rewind (`-2 s` po pauze), automatické dokončení kapitoly při přeskočení v posledních 15 s / za 97 %, plynulý restart celé dohrané knihy od 1. dílu a tlačítko pro označení předchozích dílů jako přehraných.
  - Přidán přímý přepínač `📻 Živé rádio ⇄ 📚 Audioknihy` na hlavní obrazovku, karta *Pokračovat v poslechu* nahoře v knihovně, řazení rozposlouchaných knih nahoru a automatické odscrollování na rozposlouchaný díl.
- **Opravy iOS verze:**
  - Opraveno přepisování uložené pozice nulou při startu `AVPlayerItem` (vyčkání na načtení položky před seekem a zápisem času).
  - Doplněno fyzické mazání odebraných audioknih z `Documents/audiobooks_store/` a čištění `tmp/audiobook_zip_cache/` + čtení ZIP centrálního adresáře ze souboru bez načítání celého archivu do RAM.
  - Zprovozněn skutečný minutový odpočet časovače vypnutí, skryto nepodporované systémové předbuzení na iOS, přidáno ovládání ze zamčené obrazovky / CarPlay / AirPods (`MediaPlayer`), fallback na záložní stream a rozbalení `.m3u`/`.pls`.
- **Opravy Android verze, čištění repozitáře a CI:**
  - Přidáno uložení pozice audioknihy v `RadioService.onTaskRemoved` a `MainActivity.onStop`, runtime žádost o `POST_NOTIFICATIONS` (Android 13+), `try/catch` ochrana spouštění služby na pozadí (Android 12–16), omezení RAM cache ikon stanic (`max 250`), 64bitové FNV-1a identifikátory, 16 KB zarovnání nativních knihoven a fallback ikony `<layer-list>` v `res/drawable/` pro Android 7.x.
  - Odstraněny mrtvé větve kódu (`app/`, `composeApp/src/*/kotlin/cz/taximares/humorradio/`, `codemagic.yaml`) i samomazací blok z `composeApp/build.gradle.kts` a opraven auto-bump `APP_VERSION: "{new_ver}"` v `.github/workflows/build.yml`.

## 4. Plán dalších případných úprav (TODO do budoucna)
- Při budoucím přegenerování CI pipeline v novém Staviteli Aplikací možnost přechodu na dvoumodulovou KMP Variantu 2 (`:composeApp` + `:androidApp`, AGP 9.5+, Gradle 9.9+, JDK 21, R8 s `-keep` pravidlem pro `rawMetadata` v Media3 ICY).
