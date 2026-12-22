# GEMINI.md — DynamicCore Project Constitution

## 1. Identità del Progetto & Target Hardware
- **App:** `DynamicCore` — app Android nativa rootless (Kotlin, Jetpack Compose, `RemoteViews`, `NotificationListenerService`, HyperOS Focus Island API, AGSL `RuntimeShader`).
- **Target primario:** Xiaomi 14 Ultra — Android 16 / HyperOS 3.
- **Notifica principale:** Focus Island ID `7901` (`HyperIslandCoordinator.NOTIFICATION_ID`), canale `bitchord_lyrics_live_pill`.
- **Obiettivo attuale:** esperienza lyrics word-synced 1:1 con BitChord, zero parole skippate, stabilità totale della pillola espansa su Pausa / Play / Skip, AOD e layout puliti.

## 2. Invarianti Congelati (NON REGREDIRE MAI)
Prima di modificare qualsiasi file, verifica di non rompere nessuno di questi punti già validati:
1. **Bitmap & Memoria:** tutte le Bitmap devono essere `Bitmap.Config.ARGB_8888` con sfondo `Color.TRANSPARENT`. **MAI** chiamare `.recycle()`. I 3 layer feather di ogni slice devono passare la **stessa istanza `Bitmap`** (`slice.lit`) per deduplicazione `RemoteViews.BitmapCache`.
2. **Mirror Slot A+B:** mantenere intatto il mirror su `!lineChanged && activeFlipperSlot == 1` (elimina il blackout sulle righe dispari).
3. **Timer `vf_timer_live`:** phase-aligned `250ms` con 32 child `TextView`, sempre `View.VISIBLE` sia in Play che in Pausa (in Pausa: 32 child con stesso testo `MM:SS` statico, `displayedChild = 0`). **MAI** tornare al `Chronometer` nativo (bug `:51`).
4. **Pausa & AOD (M8.1):**
   - In Pausa (`!isPlaying`), `suppressWingBannerUntilMs = 0L`, `useFrozenFocus = false`: mostrare sempre `PIC_PAUSE` + titolo formattato nelle ali.
   - Su AOD, `aodTitle` e `ticker` devono mostrare il titolo pulito del brano (mai `"DynamicLyrics"` hardcoded, né fallback `"DynamicCore"` quando lyrics è attivo).
5. **Layout Strofe a 2 Righe (M8.2c):** `AUTO_FIT_SIZES_SP = 14.5f, 13.8f`, `buildBalancedTwoLineText`, padding verticale asimmetrico compatto (`4dp/1dp` riga 0, `1dp/4dp` riga 1), `android:gravity="center_vertical|start"` su `ll_lyric_active_{a,b}`.
6. **Rendering Visivo (M7.2j):** bloom singola passata pulito (zero doppia passata che genera ombre sporche), blur `prev`/`next` a `0.35f`, `held` composto (`1.035`/`1.045`, `-4.5%`), lead unico `PILL_REACTIVITY_LEAD_MS = 85L`.
7. **Invarianza Notifica `7901`:** `setOngoing(true)`, `setOnlyAlertOnce(true)`, `smallIcon` costante (`smallWaveIcon`), `vf_disc_rotator` sempre `View.VISIBLE`, chiavi `miui.focus.pics` stabili, `ctrl.transportControls?.play()/pause()` come Level 1, dedup `reason=syncActive` in `HyperIslandNotificationRouter`, guardie anti-cancel M7.1g/i, `PillDiagnosticLog` sempre attivo.
8. **Moduli da non toccare salvo richiesta esplicita:** modulo `football`, testi `line-only` (`!isWordSyncedLine`), preset rapido `d0_t150`.

## 3. Regole Operative & Qualità
- **Leggi prima di scrivere:** verifica sempre i call-site reali in `BitChordListenerService.kt`, `HyperIslandNotifier.kt`, `HyperIslandNotificationRouter.kt`, `LyricIslandBitmapRenderer.kt`, `LyricSweepLayoutRegistry.kt`.
- **Verifica con prove reali:**
  - Per logica di scheduling, slicing, timing e stato: scrivi ed esegui **unit test JVM** (`.\gradlew.bat :features:lyrics:testDebugUnitTest`).
  - Per bug di sistema HyperOS: usa `PillDiagnosticLog` o (solo se il dispositivo è già connesso via USB/Wi-Fi, verificando prima con `adb devices` con timeout breve) `adb logcat` mirato.
  - Compila sempre l'APK finale con `.\gradlew.bat :app:assembleDebug` e riporta percorso, dimensione e `LastWriteTime`.
- **Igiene del codice e dei token:** modifiche chirurgiche e minimali, nessun refactoring non richiesto, nessuna cancellazione di log diagnostici utili.
