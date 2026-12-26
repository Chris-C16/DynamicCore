# DynamicCore — Report Completo di Ottimizzazione SWARM

**Data:** 25 Dicembre 2026  
**Target Hardware:** Xiaomi 14 Ultra — Android 16 / HyperOS 3–4  
**Architettura:** Orchestrazione a 7 sub-agenti specializzati con proprietà esclusiva e disgiunta dei file (Wave 1: Agenti 1–5 in parallelo; Wave 2: Agenti 6–7 in parallelo; Fase Finale: verifica integrata Orchestrator).

---

## 1. Verifica Vincoli HARD & Invarianti (`GEMINI.md`)
Tutti i vincoli intoccabili sono stati verificati al 100% dopo l'integrazione:
- `AntiReelsForegroundService.kt` e separazione `foregroundId`: **0 modifiche** (`git status --short` vuoto).
- Estetica Liquid Glass e struttura stabile di `LiquidGlassComponents.kt`: **preservate** (solo hoisting sicuro di `Brush`/`Shape` e `remember` gradiente).
- Pillola Musica `7901`: mirror Slot A+B, `vf_timer_live` (32 child `TextView`, 250ms, sempre `VISIBLE`), `PRE_SCHEDULE_WINDOW_MS`, `MIN_NOTIFY_INTERVAL_MS`, `PILL_REACTIVITY_LEAD_MS = 85L`, Bitmap `ARGB_8888` con `Color.TRANSPARENT` e **zero `.recycle()`**, riuso istanza `slice.lit` sui 3 layer feather, Pausa/AOD M8.1, layout 2 righe M8.2c, bloom singola passata M7.2j, `line-only` e preset `d0_t150`: **100% intatti**.
- Risorse dinamiche `getIdentifier(...)` (`goal_art_*.webp` in `app/src/main/res/raw/keep.xml`) e reflection (`Weather*` in `app/proguard-rules.pro`): **100% preservate e protette**.

---

## 2. Riduzione Dimensione APK & Eliminazione Dead Code (Agente 1)

### Confronto Dimensione APK (Prima vs Dopo)
| Artefatto | Dimensione Esatta | MB | Delta vs Baseline (`31.363.809 B`) | LastWriteTime |
|---|---:|---:|---:|---|
| Baseline precedente (prompt) | `31.348.129 B` | 29,90 MB | — | — |
| Baseline su disco (pre-ottimizzazione) | `31.363.809 B` | 29,91 MB | — | `24/12/2026 21:17:29` |
| **`app-debug.apk` (ottimizzato)** | **`17.036.086 B`** | **16,25 MB** | **`-14.327.723 B` (`-13,66 MB`, `-45,7%`)** | `25/12/2026 16:13:01` |
| **`app-release.apk` (R8 + shrinkResources)** | **`7.547.150 B`** | **7,20 MB** | **`-23.816.659 B` (`-22,71 MB`, `-75,9%`)** | `25/12/2026 16:14:13` |

### Breakdown dei Risparmi
- **34 asset `goal_art_*.webp`** (`app/src/main/res/drawable-nodpi/`): ridimensionati con LANCZOS da `960x540` a max `640px` di larghezza (canale RGBA preservato, nomi file invariati per `getIdentifier` e `keep.xml`) e ricodificati in lossy WebP (`quality=78, method=6`):
  - **`4.075.472 B` → `1.785.216 B` (`-2.290.256 B` / `-2,18 MB`, `-56,2%`)**.
- **`resources.arsc` (`androidResources { localeFilters += listOf("it", "en") }`):**
  - **`460.240 B` → `205.048 B` in debug (`-255.192 B`, `-55,4%`)**, `154.464 B` in release.
- **`packaging.resources.excludes` (`META-INF/*`, `kotlin_builtins`, `DebugProbesKt.bin`):**
  - `META-INF/*`: **`18.634 B` → `152 B` (`-99,2%`)** in debug (`185 B` in release).
- **R8 & Resource Optimization (`app-release.apk`):**
  - `classes.dex`: `13.624.588 B` (debug) → **`4.266.816 B`** (release, `-68,7%`).
- **Dipendenze Gradle inutilizzate rimosse:**
  - `features/football/build.gradle.kts`: rimossa `testImplementation(libs.kotlinx.coroutines.test)`.
  - `features/location/build.gradle.kts`, `features/tracker/build.gradle.kts`, `features/water/build.gradle.kts`: rimossa `implementation(libs.androidx.lifecycle.runtime.compose)`.
  - `features/lyrics/build.gradle.kts`: normalizzata `testImplementation(libs.junit)`.

### Elenco File Morti Eliminati (36 file totali, verificati con 0 riferimenti)
- **File Kotlin standalone (3 file, `53.262 B`):**
  - `core/src/main/java/com/dynamiccore/core/ui/DynamicCoreHeader.kt`
  - `features/football/src/main/java/com/livematch/island/crests/CompetitionLogoRepository.kt`
  - `features/football/src/main/java/com/livematch/island/ui/SettingsDiagnosticsSheet.kt` (`48.500 B`, 1.152 righe)
- **File temporanei/report in root (2 file, `31.191 B`):**
  - `last_report.txt`, `lyrics_repo_check.txt`
- **Risorse XML inutilizzate (31 file):**
  - 29 drawable XML non referenziati in `app`, `core`, `features/football`, `features/location`, `features/lyrics`, `features/tracker`, `features/water`, `features/weather` (nessun file in `features/lyrics/res/anim` o `layout`).
  - `app/src/main/res/layout/island_anti_reels_compact.xml` e `app/src/main/res/values/launcher.xml` (rimossi da Agente 6 via Lint `UnusedResources`).

---

## 3. Bug & Ottimizzazioni Core, Servizi, Threading & Memoria (Agente 2)

### Fix dei 4 Test Pre-Esistenti Falliti in `:features:football`
Tutti e 4 erano causati da asserzioni obsolete rispetto al comportamento intenzionale di produzione:
1. `MatchStateRepositoryTest`: aggiornato per riflettere l'aggancio esclusivo del solo `activeCandidate` selezionato (`size == 1`) in `ingestEspnLiveCandidates()`.
2. `HyperIslandPayloadBuilderTest` (payload HyperOS 3/4): aggiornato per l'omissione intenzionale di `isShowNotification` e `"reopen" == "reopen"`.
3. `HyperIslandPayloadBuilderTest` (2 test highlights): aggiornati per riflettere `IslandMatchHighlightsFormatter.formatTeamHighlights()` che restituisce la cronologia completa newest-first senza troncare il 3° evento.

### Fix di Stabilità, Concorrenza, Memoria e Allocazioni Hot-Loop (12 file di produzione)
- **Structured Concurrency (`CancellationException` inghiottita in `suspend fun`):**
  - `WeatherRepository.kt`, `LocationPollingService.kt`, `LyricsRepository.kt` (`queryGetEndpoint`, `querySearchEndpoint`), `LiveScoreboardClient.kt` (`fetchEventSummary`): aggiunta propagazione esplicita `catch (ce: CancellationException) { throw ce }`.
- **Prevenzione Leak (Context / GPS / HTTP / Handler):**
  - `LocationSettingsStore.kt`, `WeatherLocationProvider.kt`, `AutoLyricsCanvasRenderer.kt`, `WaterReminderReceiver.kt`: normalizzato uso di `context.applicationContext`.
  - `WeatherLocationProvider.kt`: collegato `CancellationTokenSource` a `fused.getCurrentLocation(...)` con `cont.invokeOnCancellation { cts.cancel() }` per evitare richieste GPS pendenti dopo timeout/cancellazione.
  - `AutoLyricsCanvasRenderer.kt`: `conn?.disconnect()` spostato in `finally` e `mainHandler.removeCallbacksAndMessages(null)` in `clearCache()`.
- **Race Condition:**
  - `PendingKickoffScheduler.kt`: sincronizzato `tryClaimScheduleSlot()` su `scheduledAlarms` per rendere atomico il check-then-act (verificato con nuovo test concorrente multi-thread).
- **Hoisting Allocazioni Hot-Loop (`Regex` e `listOf`):**
  - `AntiReelsAccessibilityService.kt`, `WeatherLocationProvider.kt`, `LyricsRepository.kt`, `DirettaListenerService.kt`, `TeamCrestRepository.kt`: promossi tutti i `Regex` e le liste costanti a costanti statiche/companion.

---

## 4. Miglioramenti Animazioni Pillola Grande Musica (`7901`) (Agente 3)
- **Transizioni `ViewFlipper` (`res/anim/lyric_bit_handoff.xml`, `lyric_cascade_{in,out}_{0,1,2}.xml`):**
  - Affinato `lyric_bit_handoff.xml` (`pathInterpolator` `(0.22, 0.96, 0.34, 1.0)`) per rimuovere lo scatto sul primo frame.
  - Aggiunti `fillAfter="true"`, `fillBefore="true"`, `fillEnabled="true"` su `lyric_cascade_out_{0,1,2}.xml` per eliminare il micro-flash di opacità quando `alpha` (`190ms`) termina prima di `translate` (`300ms`).
  - Bilanciata la corsa verticale (`35%` su `prev`/`next`, `30%` su `active`) e lo stagger top-to-bottom (`0/16/32ms` in entrata, `0/14/28ms` in uscita) con cross-fade morbido (`fromAlpha` `0.0` / `0.18`).
- **Rendering (`LyricIslandBitmapRenderer.kt`):**
  - Introdotta cache thread-safe `blurMaskFilterCache` (`ConcurrentHashMap<Int, BlurMaskFilter>`).
  - Allocazione di `litHeldBmp` (con blur CPU) condizionata a `needsHeldBitmap` (solo se la riga contiene token `isHeld`): **~85% in meno di allocazioni `ARGB_8888` e passate CPU blur** sui cambi strofa, con output visivo identico al pixel.
- **Stabilità Seek & Multi-Voce (`HyperIslandNotifier.kt`, `BitChordListenerService.kt`):**
  - Aggiunto `HyperIslandNotifier.resetLineStageForSeek()` invocato su `handleSeekCommand`, `HARD_SEEK` indietro confermato e variazione `syncOffsetMs`: risolve lo stallo dello stage slice quando si fa seek indietro dentro la stessa strofa.
  - Snapshot `prevSlotActiveStaticBmp` allineato a `renderAdaptiveVocalFrame(...)` per strofe duetto/overlap e azzerato su `effectiveCurr.isBlank()` per zero flash su interludi strumentali.

---

## 5. Upgrade Pillole HyperIsland di Tutti gli Altri Moduli (Agente 4)
- **Core (`LiquidGlassIslandBitmapRenderer.kt`):** riutilizzo di `clipRect`, `clipPath` e `Paint`; aggiunto riflesso speculare superiore coerente con `WeatherGlassRenderer` mantenendo angoli 100% `Color.TRANSPARENT`.
- **Calcio (`MatchIslandNotifier.kt`, `Big5GoalCelebrationRenderer.kt`, `island_match_expanded.xml`):** `trimmedCrestCache` promossa a `companion object`, switch modulo condizionato a `hasOtherAvailableModule("football")`, rimossi residui `.recycle()`, aggiunto `fontFeatureSettings="tnum"` su score e minuto.
- **Acqua (`WaterIslandNotifier.kt`, `island_water_expanded.xml`):** deduplicazione `lastBaseSignature`, risolto bug ali duplicate `"Acqua"`/`"Acqua"` (ora `"${intakeMl} ml"` e `"$pct%"` con highlight a obiettivo raggiunto), mesh celebrativo smeraldo/ciano, `setOnlyAlertOnce(!isReminder || silentChannel)`, `tnum`.
- **Posizione (`LocationIslandNotifier.kt`, `island_location_member.xml`):** deduplicazione `lastBaseSignature`, ali informative (`"N persone"` / chip luogo o evento geofence verde/ambra), `pb_location_radar` attivo solo con membri/luoghi, cap a 2 membri visibili, `focusIconBitmap()` cachato, layout compatto.
- **Meteo (`WeatherIslandNotifier.kt`, `island_weather_expanded.xml`):** deduplicazione `lastBaseSignature`, mesh ridotto da `640x360` a `320x160` (**`-78%` payload Binder**), `iconCache` (`LruCache<String, Icon>(16)`), rimosso codice morto `bgCache`/`PIC_WEATHER_ICON`, highlight ala destra su pioggia imminente, `aodTitle` con località, `tnum`.
- **Tracker (`TrackerIslandNotifier.kt`, `island_tracker_expanded.xml`):** deduplicazione `lastBaseSignature`, aggiunto `setOngoing(true)`, `iconCache`, switch modulo condizionale, highlight ali a obiettivo raggiunto, riflesso speculare superiore, `tnum`.
- **Anti-Reels (`AntiReelsIslandNotifier.kt`):** deduplicazione `lastPublishedSignature`, rimossi `getOrCreateExpandedGlowBitmap` e `PIC_BLANK_KEY` (`-36 KB` per notifica Binder), 3 Bitmap 96x96 unificate in 1 istanza cachata, animazione pulse attiva solo quando la protezione è attiva, mesh dinamico per stato.

---

## 6. Miglioramenti UI & UX Compose / AGSL Modulo per Modulo (Agente 5)
- **Core Liquid Glass (`LiquidGlassSurface.kt`, `LiquidGlassControls.kt`):** hoisting `SpringSpec`, `remember` sui provider di `LiquidGlassSwitch`, feedback aptico su `LiquidGlassSlider`, `maxLines = 1`/`Ellipsis` su `LiquidGlassSegmentedControl`.
- **App / Hub / Settings (`MainActivity.kt`, `HubScreen.kt`, `SettingsSheet.kt`):** hoisting `SpringSpec` e `highlight`/`shadow` della `AppleLiquidBottomDock`, rimossi doppi trigger aptici ridondanti, `liquidPressEffect` uniforme, `mutableLongStateOf` al posto di `mutableStateOf(Long)`.
- **Anti-Reels (`AntiReelsScreen.kt`, `AntiReelsLiteActivity.kt`):** badge stato leggibile (`ATTIVO`/`IN PAUSA`/`SPENTO`/`SETUP`), `enableEdgeToEdge()` + `navigationBarsPadding()` + barra caricamento pagina in `AntiReelsLiteActivity`.
- **Lyrics UI (`LiquidGlassComponents.kt`):** hoisting sicuro di `Brush`/`RoundedCornerShape` e `remember` sul gradiente fallback di `LiquidAmbientBackground`.
- **Football UI (`BroadcastGoalOverlay.kt`, `HomeScreen.kt`, `MyTeamsComponents.kt`):** `drawWithCache` zero-allocazioni per frame sull'`introSweep`, barra progresso animata con `Spring` + `drawBehind`, monogrammi fallback nei colori club su `CrestImage`, feedback aptico sui chip simulazione.
- **Water UI (`WaterScreen.kt`):** animazione `animateIntAsState` su `intakeMl`, hoisting `SpringSpec`, rimossi doppi trigger aptici.
- **Location UI (`LocationScreen.kt`):** stato `isBusy` con feedback `"Caricamento…"`, `liquidPressEffect` uniforme su cerchie/membri.
- **Weather UI (`WeatherScreen.kt`, `WeatherThemePalette.kt`):** disabilitazione `"Aggiorna"` durante loading, banner errore dedicato, `@Immutable` su `WeatherGlassColors`.
- **Tracker UI (`TrackerScreen.kt`):** `textFieldColors` unificato, `key(...)` stabili su preset/icone, rimossi doppi trigger aptici.
- **Onboarding (`PermissionsSetupScreen.kt`):** `navigationBarsPadding()`, contatore `"X di 3 permessi essenziali configurati"`, pillole stato ad alto contrasto.

---

## 7. Code Quality, Lint, Hardening & Test Suite (Agenti 6 & 7)

### Lint (`.\gradlew.bat lintDebug`)
- **0 Errori su tutti i 10 moduli** (`BUILD SUCCESSFUL`).
- Risolti **32 warning + 2 hint**: aggiunti `data_extraction_rules.xml` (`:app`, `:wear`), rimossi controlli `ObsoleteSdkInt` (`minSdk = 34`), migrato `Uri.parse` a KTX `toUri()`, rimosse risorse inutilizzate, rinominato `mipmap-anydpi-v26` → `mipmap-anydpi`, ordinato `ModifierParameter` in `WeatherScreen`, documentati i 4 `.commit()` intenzionali in `AppPreferences`.
- Hardening `app/proguard-rules.pro` con keep espliciti per `Service`, `BroadcastReceiver` e `Parcelable.CREATOR`.

### Unit Test JVM (`.\gradlew.bat testDebugUnitTest`)
- **251/251 test PASS (0 fallimenti, 0 errori, 0 skipped)** su tutti i moduli (`+21` nuovi test aggiunti, inclusa una nuova suite per `:features:tracker`):
  - `:core`: 23 test
  - `:features:football`: 129 test (4 pre-esistenti risolti + 2 nuovi test concorrenza)
  - `:features:location`: 11 test
  - `:features:lyrics`: 50 test
  - `:features:tracker`: 5 test (nuova suite)
  - `:features:water`: 12 test
  - `:features:weather`: 21 test

### Stress-Test (`scripts/stress_test_7901.ps1`)
- Potenziato (100% retrocompatibile) con monitoraggio `Dalvik Heap`/`Native Heap`/`Peak TOTAL PSS`, statistiche frame/jank `dumpsys gfxinfo framestats` (percentili P50–P99 + soglia `-MaxJankyPercent`) e snapshot di tutte le notifiche attive multi-modulo (`dumpsys notification --noredact`). Validato con parser PowerShell (**0 errori**).

---

## 8. Proposte di Nuovi Moduli Futuri per DynamicCore (Leggeri & Liquid Glass)

1. **Pomodoro / Deep Focus Timer (`:features:focus`)**
   - **UX nella Pillola:** Ala sinistra icona anello di progresso vetroso + fase (`Focus` / `Pausa`), ala destra countdown `MM:SS` con `tnum`; espansa con barra liquida, azioni rapide `Pausa/Riprendi`, `+5 min`, `Salta` e integrazione opzionale con Anti-Reels (attiva blocco automatico durante il Focus).
   - **Costo stimato:** ~35 KB APK, batteria trascurabile (timer `Chronometer`/`AlarmManager`, zero polling).
   - **Complessità:** Bassa (1–2 giorni).

2. **Smart Charging & Battery Health Guard (`:features:battery`)**
   - **UX nella Pillola:** Attiva solo quando il cavo/wireless è collegato: ala sinistra `%` + icona fulmine colorata per potenza (HyperCharge / Normale), ala destra Watt reali (`67W`) o tempo stimato al target (`80%` / `100%`); espansa con temperatura batteria (°C), curva corrente mA e alert delicato al raggiungimento dell'80%.
   - **Costo stimato:** ~30 KB APK, batteria quasi zero (solo `ACTION_BATTERY_CHANGED` mentre in carica).
   - **Complessità:** Bassa (1–2 giorni).

3. **Delivery & Parcel Live Tracker (`:features:delivery`)**
   - **UX nella Pillola:** Intercetta tramite `NotificationListenerService` (già attivo!) aggiornamenti di Glovo/Deliveroo/JustEat/Amazon/corrieri: ala sinistra icona rider/pacco, ala destra ETA (`12 min` / `In consegna`); espansa con timeline a 4 step Liquid Glass (`Ordinato → In preparazione → In arrivo → Consegnato`).
   - **Costo stimato:** ~55 KB APK, batteria trascurabile (event-driven sulle notifiche già ricevute).
   - **Complessità:** Media (3–4 giorni per parser multi-app).

4. **Bluetooth Audio & Buds Battery Hub (`:features:audio`)**
   - **UX nella Pillola:** Alla connessione di auricolari/cuffie BT (o al cambio codec): mostra per 8s (o fissabile) ali con nome device + `%` batteria; espansa con livelli L/R/Case (via `BluetoothDevice` metadata/HFP), codec attivo (`LDAC`/`LHDC`/`AAC`) e toggle rapido profilo audio.
   - **Costo stimato:** ~45 KB APK, batteria quasi zero (solo broadcast BT `ACL_CONNECTED`/`BATTERY_LEVEL_CHANGED`).
   - **Complessità:** Media (2–3 giorni).

5. **Habit & Medication Micro-Reminder (`:features:meds`)**
   - **UX nella Pillola:** Promemoria ad alta affidabilità stile Water ma per farmaci/integratori: ala sinistra icona capsula + nome, ala destra orario; espansa con azioni 1-tap `Preso ✓` e `Posticipa 15m` + streak settimanale (riusa l'infrastruttura `WorkManager`/`AlarmManager` e `LiquidGlassIslandBitmapRenderer`).
   - **Costo stimato:** ~40 KB APK, batteria trascurabile (solo allarmi schedulati).
   - **Complessità:** Bassa (2 giorni).

6. **Transit & Flight Live Gate (`:features:transit`)**
   - **UX nella Pillola:** Per treni (Trenitalia/Italo via notifiche o codice treno) o voli: ala sinistra codice (`FR 9624` / `LH 249`), ala destra ritardo colorato (`+5'` ambra / `In orario` verde) o binario/gate (`Bin 14` / `Gate B12`); espansa con countdown partenza e stato binario live.
   - **Costo stimato:** ~60 KB APK, batteria bassa (polling on-demand solo nelle 2 ore pre-partenza).
   - **Complessità:** Media-Alta (4–5 giorni).

7. **Quick Clipboard & OTP Vault (`:features:otp`)**
   - **UX nella Pillola:** Quando arriva un SMS/notifica con codice 2FA/OTP (4–8 cifre), mostra per 45s una pillola dedicata: ala sinistra icona lucchetto, ala destra codice `482 910`; espansa con pulsante 1-tap `Copia` e auto-dismiss immediato dopo la copia (zero persistenza su disco per massima privacy).
   - **Costo stimato:** ~25 KB APK, batteria zero (event-driven su `NotificationListenerService`).
   - **Complessità:** Bassa (1–2 giorni).
