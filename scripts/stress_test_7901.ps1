<#
.SYNOPSIS
    Stress-test ADB automatico per la Focus Island / notifica 7901 di DynamicCore (HyperOS 3 / Android 16).

.DESCRIPTION
    Esegue cicli realistici tramite ADB su dispositivo Xiaomi/Android connesso:
      - Verifica connessione dispositivo (`adb devices`)
      - Pulisce logcat (`adb logcat -c`) e salva snapshot iniziale di `dumpsys meminfo`
      - Cicli di Play/Pausa (`KEYCODE_MEDIA_PLAY_PAUSE`), Skip avanti/indietro (`KEYCODE_MEDIA_NEXT` / `KEYCODE_MEDIA_PREVIOUS`),
        e Screen Off/On (`KEYCODE_SLEEP` / `KEYCODE_WAKEUP`) per testare AOD e resume della pillola 7901
      - Verifica periodica della notifica ID `7901` e canale `bitchord_lyrics_live_pill` via `dumpsys notification --noredact`
      - Campionamento memoria periodico e calcolo delta iniziale vs finale (TOTAL PSS, Java/Dalvik Heap, Native Heap, Graphics, Peak PSS)
      - Raccolta statistiche frame/jank (`dumpsys gfxinfo com.dynamiccore.app framestats`, con reset iniziale e soglia `-MaxJankyPercent`)
      - Dump delle notifiche Focus/HyperIsland attive per tutti i moduli DynamicCore (`dumpsys notification --noredact` filtrato per package)
      - Analisi `adb logcat -d` per crash (`FATAL EXCEPTION` / `AndroidRuntime`), ANR e errori diagnostici
        (`PillDiagnosticLog`, `Cancel7901`, `BitChord`, `HyperIsland`, `DynamicCore`)
      - Stampa report finale PASS/FAIL e salva report testuale opzionale (`-OutputReport`)

.PARAMETER Cycles
    Numero di cicli di stress test da eseguire (default: 10).

.PARAMETER DelayMs
    Pausa in millisecondi tra un'azione ADB e la successiva (default: 2500).

.PARAMETER PackageName
    Package name dell'app DynamicCore da monitorare (default: "com.dynamiccore.app").

.PARAMETER Serial
    Seriale ADB del dispositivo target (opzionale; obbligatorio se sono connessi piu' dispositivi).

.PARAMETER OutputReport
    Percorso file opzionale su cui salvare il report testuale completo ed estratti logcat (UTF-8).

.PARAMETER MemSampleEvery
    Ogni quanti cicli campionare `dumpsys meminfo` durante il test (default: 3).

.PARAMETER MaxMemDeltaKb
    Soglia di avviso (in KB) per la crescita di TOTAL PSS tra inizio e fine test (default: 40960 = 40 MB).

.PARAMETER SkipScreenToggle
    Se impostato, salta i comandi `KEYCODE_SLEEP` / `KEYCODE_WAKEUP` (utile se lo schermo ha PIN o test rapido solo media).

.PARAMETER MaxJankyPercent
    Soglia di avviso (%) per i frame janky rilevati da `dumpsys gfxinfo` (default: 15.0).

.PARAMETER SkipGfxInfo
    Se impostato, salta la raccolta delle metriche `dumpsys gfxinfo framestats`.

.EXAMPLE
    .\scripts\stress_test_7901.ps1

.EXAMPLE
    .\scripts\stress_test_7901.ps1 -Cycles 20 -DelayMs 2000 -OutputReport ".\stress_report_7901.txt"

.EXAMPLE
    .\scripts\stress_test_7901.ps1 -Cycles 5 -Serial "192.168.1.50:5555" -SkipScreenToggle
#>

[CmdletBinding()]
param(
    [ValidateRange(1, 500)]
    [int]$Cycles = 10,

    [ValidateRange(250, 30000)]
    [int]$DelayMs = 2500,

    [ValidateNotNullOrEmpty()]
    [string]$PackageName = "com.dynamiccore.app",

    [string]$Serial = "",

    [string]$OutputReport = "",

    [ValidateRange(1, 100)]
    [int]$MemSampleEvery = 3,

    [ValidateRange(1024, 1048576)]
    [int]$MaxMemDeltaKb = 40960,

    [switch]$SkipScreenToggle,

    [ValidateRange(0, 100)]
    [double]$MaxJankyPercent = 15.0,

    [switch]$SkipGfxInfo
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

# Costanti target DynamicCore Focus Island 7901
$NotificationId = 7901
$NotificationChannel = "bitchord_lyrics_live_pill"

# ---------------------------------------------------------------------------
# Helper ADB
# ---------------------------------------------------------------------------

function Assert-AdbAvailable {
    $adbCmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($null -eq $adbCmd) {
        Write-Host "[ERRORE] Comando 'adb' non trovato nel PATH." -ForegroundColor Red
        Write-Host "Installa Android Platform-Tools e assicurati che adb.exe sia nel PATH." -ForegroundColor Yellow
        exit 2
    }
}

function Invoke-Adb {
    param(
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments,
        [switch]$IgnoreExitCode
    )

    $fullArgs = New-Object System.Collections.Generic.List[string]
    if (-not [string]::IsNullOrWhiteSpace($Serial)) {
        $fullArgs.Add("-s")
        $fullArgs.Add($Serial)
    }
    foreach ($arg in $Arguments) {
        $fullArgs.Add($arg)
    }

    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $output = & adb @fullArgs 2>&1
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevEap
    }

    $lines = @()
    if ($null -ne $output) {
        foreach ($item in $output) {
            $lines += $item.ToString()
        }
    }

    if (-not $IgnoreExitCode -and $exitCode -ne 0) {
        $joined = ($lines -join [Environment]::NewLine)
        throw "ADB fallito (exit=$exitCode): adb $($fullArgs -join ' ')`n$joined"
    }

    return [PSCustomObject]@{
        ExitCode = $exitCode
        Lines    = $lines
        Text     = ($lines -join "`n")
    }
}

function Resolve-TargetDevice {
    $res = Invoke-Adb -Arguments @("devices")
    $online = New-Object System.Collections.Generic.List[string]
    $unauthorized = New-Object System.Collections.Generic.List[string]
    $offline = New-Object System.Collections.Generic.List[string]

    foreach ($line in $res.Lines) {
        $trimmed = $line.Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed.StartsWith("List of devices")) {
            continue
        }
        $parts = $trimmed -split "\s+"
        if ($parts.Count -ge 2) {
            $devSerial = $parts[0]
            $devState = $parts[1]
            switch ($devState) {
                "device"       { $online.Add($devSerial) }
                "unauthorized" { $unauthorized.Add($devSerial) }
                "offline"      { $offline.Add($devSerial) }
            }
        }
    }

    if (-not [string]::IsNullOrWhiteSpace($Serial)) {
        if ($online -contains $Serial) {
            return $Serial
        }
        Write-Host "[ERRORE] Dispositivo con seriale '$Serial' non trovato in stato 'device'." -ForegroundColor Red
        if ($online.Count -gt 0) {
            Write-Host ("Dispositivi disponibili: " + ($online -join ", ")) -ForegroundColor Yellow
        }
        exit 2
    }

    if ($online.Count -eq 0) {
        Write-Host "[ERRORE] Nessun dispositivo ADB connesso e autorizzato." -ForegroundColor Red
        if ($unauthorized.Count -gt 0) {
            Write-Host ("Dispositivi non autorizzati (accetta il prompt Debug USB sul telefono): " + ($unauthorized -join ", ")) -ForegroundColor Yellow
        }
        if ($offline.Count -gt 0) {
            Write-Host ("Dispositivi offline (prova 'adb reconnect' o ricollega USB/Wi-Fi): " + ($offline -join ", ")) -ForegroundColor Yellow
        }
        Write-Host "Istruzioni rapide:" -ForegroundColor Cyan
        Write-Host "  1. Abilita Debug USB (o Debug wireless) su Xiaomi 14 Ultra" -ForegroundColor Gray
        Write-Host "  2. Collega il dispositivo e verifica con: adb devices" -ForegroundColor Gray
        Write-Host "  3. Avvia la riproduzione musicale e riesegui .\scripts\stress_test_7901.ps1" -ForegroundColor Gray
        exit 2
    }

    if ($online.Count -gt 1) {
        Write-Host "[ERRORE] Rilevati piu' dispositivi ADB connessi: $($online -join ', ')" -ForegroundColor Red
        Write-Host "Specifica il target con -Serial <id>, ad esempio: .\scripts\stress_test_7901.ps1 -Serial `"$($online[0])`"" -ForegroundColor Yellow
        exit 2
    }

    return $online[0]
}

# ---------------------------------------------------------------------------
# Helper Diagnostica (Meminfo, Notifica 7901, Logcat)
# ---------------------------------------------------------------------------

function Get-MemInfoSnapshot {
    param([string]$Label)

    $res = Invoke-Adb -Arguments @("shell", "dumpsys", "meminfo", $PackageName) -IgnoreExitCode
    $text = $res.Text

    $totalPssKb = $null
    $javaHeapKb = $null
    $dalvikHeapPssKb = $null
    $dalvikHeapAllocKb = $null
    $nativeHeapKb = $null
    $nativeHeapAllocKb = $null
    $graphicsKb = $null
    $viewsCount = $null
    $viewRootCount = $null
    $processRunning = $true

    if ($text -match "No process found for") {
        $processRunning = $false
    } else {
        # Android 14/15/16 App Summary & TOTAL PSS parsing
        if ($text -match "(?m)^\s*TOTAL\s+PSS:\s*(\d+)") {
            $totalPssKb = [int]$Matches[1]
        } elseif ($text -match "(?m)^\s*TOTAL\s+(\d+)\s+") {
            $totalPssKb = [int]$Matches[1]
        }

        if ($text -match "(?m)^\s*Java Heap:\s*(\d+)") {
            $javaHeapKb = [int]$Matches[1]
        }
        if ($text -match "(?m)^\s*Native Heap:\s*(\d+)") {
            $nativeHeapKb = [int]$Matches[1]
        }
        if ($text -match "(?m)^\s*Graphics:\s*(\d+)") {
            $graphicsKb = [int]$Matches[1]
        }
        # Tabella dettagliata Dalvik Heap / Native Heap (PSS + Heap Alloc)
        if ($text -match "(?m)^\s*Dalvik Heap\s+(\d+)\s+\d+\s+\d+\s+\d+\s+(\d+)\s+(\d+)\s+\d+") {
            $dalvikHeapPssKb = [int]$Matches[1]
            $dalvikHeapAllocKb = [int]$Matches[3]
        } elseif ($text -match "(?m)^\s*Dalvik Heap\s+(\d+)") {
            $dalvikHeapPssKb = [int]$Matches[1]
        }
        if ($text -match "(?m)^\s*Native Heap\s+(\d+)\s+\d+\s+\d+\s+\d+\s+(\d+)\s+(\d+)\s+\d+") {
            if ($null -eq $nativeHeapKb) { $nativeHeapKb = [int]$Matches[1] }
            $nativeHeapAllocKb = [int]$Matches[3]
        }
        if ($text -match "Views:\s*(\d+)") {
            $viewsCount = [int]$Matches[1]
        }
        if ($text -match "ViewRootImpl:\s*(\d+)") {
            $viewRootCount = [int]$Matches[1]
        }
    }

    return [PSCustomObject]@{
        Timestamp         = (Get-Date).ToString("HH:mm:ss")
        Label             = $Label
        ProcessRunning    = $processRunning
        TotalPssKb        = $totalPssKb
        JavaHeapKb        = $javaHeapKb
        DalvikHeapPssKb   = $dalvikHeapPssKb
        DalvikHeapAllocKb = $dalvikHeapAllocKb
        NativeHeapKb      = $nativeHeapKb
        NativeHeapAllocKb = $nativeHeapAllocKb
        GraphicsKb        = $graphicsKb
        Views             = $viewsCount
        ViewRootImpl      = $viewRootCount
    }
}

function Format-MemVal {
    param($ValueKb)
    if ($null -eq $ValueKb) { return "N/D" }
    $mb = [Math]::Round(([double]$ValueKb / 1024.0), 2)
    return ("{0} KB ({1:N2} MB)" -f $ValueKb, $mb)
}

function Format-MemDelta {
    param($StartKb, $EndKb)
    if ($null -eq $StartKb -or $null -eq $EndKb) { return "N/D" }
    $delta = [int]$EndKb - [int]$StartKb
    $mb = [Math]::Round(([double]$delta / 1024.0), 2)
    $sign = if ($delta -ge 0) { "+" } else { "" }
    return ("{0}{1} KB ({0}{2:N2} MB)" -f $sign, $delta, $mb)
}

function Test-Notification7901 {
    $res = Invoke-Adb -Arguments @("shell", "dumpsys", "notification", "--noredact") -IgnoreExitCode
    $text = $res.Text

    $escapedPkg = [Regex]::Escape($PackageName)
    $hasRecord7901 = ($text -match ("NotificationRecord\([^\)]*pkg=" + $escapedPkg + "[^\)]*id=" + $NotificationId + "\b"))
    $hasChannel = ($text -match [Regex]::Escape($NotificationChannel))

    # Fallback se formato dumpsys varia tra OEM/versioni
    if (-not $hasRecord7901) {
        $hasRecord7901 = ($text -match ($escapedPkg + ".*" + $NotificationId) -and $hasChannel)
    }

    $ongoingDetected = $false
    if ($hasRecord7901) {
        $idx = $text.IndexOf("id=$NotificationId")
        if ($idx -ge 0) {
            $sliceLen = [Math]::Min(1800, $text.Length - $idx)
            $snippet = $text.Substring($idx, $sliceLen)
            if ($snippet -match "ONGOING_EVENT|isOngoing=true|flags=0x[0-9a-fA-F]*[2367abefABEF]") {
                $ongoingDetected = $true
            }
        }
    }

    return [PSCustomObject]@{
        Found7901    = $hasRecord7901
        FoundChannel = $hasChannel
        Ongoing      = $ongoingDetected
    }
}

function Get-GfxInfoSnapshot {
    $res = Invoke-Adb -Arguments @("shell", "dumpsys", "gfxinfo", $PackageName, "framestats") -IgnoreExitCode
    $text = $res.Text

    $available = -not ($text -match "No process found for" -or [string]::IsNullOrWhiteSpace($text))
    $totalFrames = $null
    $jankyFrames = $null
    $jankyPercent = $null
    $p50Ms = $null
    $p90Ms = $null
    $p95Ms = $null
    $p99Ms = $null
    $missedVsync = $null
    $highInputLatency = $null
    $slowUiThread = $null

    if ($available) {
        if ($text -match "Total frames rendered:\s*(\d+)") {
            $totalFrames = [int]$Matches[1]
        }
        if ($text -match "Janky frames:\s*(\d+)\s*\(([\d\.]+)%\)") {
            $jankyFrames = [int]$Matches[1]
            $jankyPercent = [double]::Parse($Matches[2], [System.Globalization.CultureInfo]::InvariantCulture)
        }
        if ($text -match "50th percentile:\s*(\d+)ms") { $p50Ms = [int]$Matches[1] }
        if ($text -match "90th percentile:\s*(\d+)ms") { $p90Ms = [int]$Matches[1] }
        if ($text -match "95th percentile:\s*(\d+)ms") { $p95Ms = [int]$Matches[1] }
        if ($text -match "99th percentile:\s*(\d+)ms") { $p99Ms = [int]$Matches[1] }
        if ($text -match "Number Missed Vsync:\s*(\d+)") { $missedVsync = [int]$Matches[1] }
        if ($text -match "Number High input latency:\s*(\d+)") { $highInputLatency = [int]$Matches[1] }
        if ($text -match "Number Slow UI thread:\s*(\d+)") { $slowUiThread = [int]$Matches[1] }
    }

    return [PSCustomObject]@{
        Available        = $available
        TotalFrames      = $totalFrames
        JankyFrames      = $jankyFrames
        JankyPercent     = $jankyPercent
        P50Ms            = $p50Ms
        P90Ms            = $p90Ms
        P95Ms            = $p95Ms
        P99Ms            = $p99Ms
        MissedVsync      = $missedVsync
        HighInputLatency = $highInputLatency
        SlowUiThread     = $slowUiThread
    }
}

function Resolve-DynamicCoreModuleName {
    param([string]$Channel, [string]$Id, [string]$Snippet)
    $combined = "$Channel $Snippet"
    if ($combined -match "bitchord_lyrics|lyrics") { return "lyrics" }
    if ($combined -match "livematch|football|match_island") { return "football" }
    if ($combined -match "weather") { return "weather" }
    if ($combined -match "water") { return "water" }
    if ($combined -match "location|geofence") { return "location" }
    if ($combined -match "tracker") { return "tracker" }
    if ($combined -match "anti_reels|antireels|anti-reels") { return "anti-reels" }
    if ($Id -eq "$NotificationId") { return "focus-7901" }
    return "other"
}

function Get-DynamicCoreNotificationsSnapshot {
    $res = Invoke-Adb -Arguments @("shell", "dumpsys", "notification", "--noredact") -IgnoreExitCode
    $text = $res.Text
    $records = New-Object System.Collections.Generic.List[object]
    if ([string]::IsNullOrWhiteSpace($text)) {
        return $records
    }

    $escapedPkg = [Regex]::Escape($PackageName)
    $pattern = "NotificationRecord\([^\)]*pkg=$escapedPkg[^\)]*\)"
    $matchesList = [Regex]::Matches($text, $pattern)
    $seenKeys = New-Object System.Collections.Generic.HashSet[string]

    foreach ($m in $matchesList) {
        $header = $m.Value
        $idVal = if ($header -match "\bid=(-?\d+)") { $Matches[1] } else { "?" }
        $tagVal = if ($header -match "\btag=([^\s\)]+)") { $Matches[1] } else { "null" }

        $startIdx = $m.Index
        $sliceLen = [Math]::Min(2200, $text.Length - $startIdx)
        $snippet = $text.Substring($startIdx, $sliceLen)

        $channelVal = if ($snippet -match "mChannel=NotificationChannel\{mId='([^']+)'") {
            $Matches[1]
        } elseif ($snippet -match "channel=([^\s,\)]+)") {
            $Matches[1]
        } else {
            "unknown"
        }

        $dedupKey = "$idVal|$tagVal|$channelVal"
        if (-not $seenKeys.Add($dedupKey)) {
            continue
        }

        $isOngoing = ($snippet -match "ONGOING_EVENT|isOngoing=true|flags=0x[0-9a-fA-F]*[2367abefABEF]")
        $hasFocus = ($snippet -match "miui\.focus\.param|param_island|param_v2")
        $moduleName = Resolve-DynamicCoreModuleName -Channel $channelVal -Id $idVal -Snippet $snippet

        $records.Add([PSCustomObject]@{
            Id             = $idVal
            Tag            = $tagVal
            Channel        = $channelVal
            Module         = $moduleName
            Ongoing        = $isOngoing
            HasFocusIsland = $hasFocus
        })
    }

    return $records
}

function Send-KeyEvent {
    param(
        [Parameter(Mandatory = $true)]
        [string]$KeyCode,
        [int]$WaitMs = $DelayMs
    )
    Invoke-Adb -Arguments @("shell", "input", "keyevent", $KeyCode) | Out-Null
    if ($WaitMs -gt 0) {
        Start-Sleep -Milliseconds $WaitMs
    }
}

# ---------------------------------------------------------------------------
# Avvio Stress Test
# ---------------------------------------------------------------------------

Assert-AdbAvailable
$targetSerial = Resolve-TargetDevice
$Serial = $targetSerial

$deviceModel = (Invoke-Adb -Arguments @("shell", "getprop", "ro.product.model") -IgnoreExitCode).Text.Trim()
$androidVer = (Invoke-Adb -Arguments @("shell", "getprop", "ro.build.version.release") -IgnoreExitCode).Text.Trim()
$startTime = Get-Date

Write-Host "==================================================================" -ForegroundColor Cyan
Write-Host " DynamicCore Focus Island 7901 — ADB Stress Test" -ForegroundColor Cyan
Write-Host "==================================================================" -ForegroundColor Cyan
Write-Host (" Dispositivo : {0} ({1}, Android {2})" -f $targetSerial, $deviceModel, $androidVer)
Write-Host (" Package     : {0}" -f $PackageName)
Write-Host (" Notifica    : ID={0} / Channel={1}" -f $NotificationId, $NotificationChannel)
Write-Host (" Parametri   : Cycles={0}, DelayMs={1}ms, ScreenToggle={2}" -f $Cycles, $DelayMs, (-not $SkipScreenToggle.IsPresent))
Write-Host "------------------------------------------------------------------" -ForegroundColor DarkGray

Write-Host "[1/4] Pulizia buffer logcat (adb logcat -c) e reset gfxinfo..." -ForegroundColor Yellow
Invoke-Adb -Arguments @("logcat", "-c") | Out-Null
if (-not $SkipGfxInfo) {
    Invoke-Adb -Arguments @("shell", "dumpsys", "gfxinfo", $PackageName, "reset") -IgnoreExitCode | Out-Null
}

Write-Host "[2/4] Snapshot iniziale memoria, notifica 7901 e moduli attivi..." -ForegroundColor Yellow
$memSamples = New-Object System.Collections.Generic.List[object]
$initialMem = Get-MemInfoSnapshot -Label "Initial"
$memSamples.Add($initialMem)
Write-Host ("      Initial TOTAL PSS: {0} | Java: {1} | Dalvik PSS: {2} | Native: {3} | Graphics: {4}" -f `
    (Format-MemVal $initialMem.TotalPssKb), `
    (Format-MemVal $initialMem.JavaHeapKb), `
    (Format-MemVal $initialMem.DalvikHeapPssKb), `
    (Format-MemVal $initialMem.NativeHeapKb), `
    (Format-MemVal $initialMem.GraphicsKb))

$initialModuleNotifs = Get-DynamicCoreNotificationsSnapshot
Write-Host ("      Initial DynamicCore active notifications: {0}" -f $initialModuleNotifs.Count)

$notifChecksTotal = 0
$notif7901Hits = 0
$notifChannelHits = 0
$cycleLog = New-Object System.Collections.Generic.List[string]

$initNotif = Test-Notification7901
$notifChecksTotal++
if ($initNotif.Found7901) { $notif7901Hits++ }
if ($initNotif.FoundChannel) { $notifChannelHits++ }
Write-Host ("      Initial 7901 check: Present={0}, Channel={1}, Ongoing={2}" -f $initNotif.Found7901, $initNotif.FoundChannel, $initNotif.Ongoing)

Write-Host "[3/4] Esecuzione $Cycles cicli di stress test..." -ForegroundColor Yellow

$completedCycles = 0
for ($c = 1; $c -le $Cycles; $c++) {
    Write-Host ("  -> Ciclo {0}/{1}: Play/Pause -> Skip -> {2}" -f $c, $Cycles, $(if ($SkipScreenToggle) { "Verify" } else { "AOD/Wake -> Verify" })) -ForegroundColor White

    # 1. Play -> Pausa -> Play
    Send-KeyEvent -KeyCode "KEYCODE_MEDIA_PLAY_PAUSE" -WaitMs $DelayMs
    $pauseCheck = Test-Notification7901
    $notifChecksTotal++
    if ($pauseCheck.Found7901) { $notif7901Hits++ }
    if ($pauseCheck.FoundChannel) { $notifChannelHits++ }

    Send-KeyEvent -KeyCode "KEYCODE_MEDIA_PLAY_PAUSE" -WaitMs $DelayMs

    # 2. Skip traccia (Next sempre, Previous sui cicli pari)
    Send-KeyEvent -KeyCode "KEYCODE_MEDIA_NEXT" -WaitMs $DelayMs
    if (($c % 2) -eq 0) {
        Send-KeyEvent -KeyCode "KEYCODE_MEDIA_PREVIOUS" -WaitMs $DelayMs
    }

    # 3. Simulazione AOD / Screen Off & Resume
    $aodStatus = "SKIPPED"
    if (-not $SkipScreenToggle) {
        Send-KeyEvent -KeyCode "KEYCODE_SLEEP" -WaitMs ([Math]::Max(1500, [int]($DelayMs * 0.8)))
        $aodCheck = Test-Notification7901
        $notifChecksTotal++
        if ($aodCheck.Found7901) { $notif7901Hits++ }
        if ($aodCheck.FoundChannel) { $notifChannelHits++ }
        $aodStatus = if ($aodCheck.Found7901) { "7901_OK" } else { "7901_MISSING" }

        Send-KeyEvent -KeyCode "KEYCODE_WAKEUP" -WaitMs $DelayMs
    }

    # 4. Verifica notifica 7901 attiva dopo il ciclo
    $postCheck = Test-Notification7901
    $notifChecksTotal++
    if ($postCheck.Found7901) { $notif7901Hits++ }
    if ($postCheck.FoundChannel) { $notifChannelHits++ }

    $lineSummary = ("Cycle {0:D2}: pause7901={1}, aod={2}, post7901={3}, channel={4}" -f `
        $c, $pauseCheck.Found7901, $aodStatus, $postCheck.Found7901, $postCheck.FoundChannel)
    $cycleLog.Add($lineSummary)
    Write-Host ("     " + $lineSummary) -ForegroundColor Gray

    # 5. Campionamento periodico memoria
    if (($c % $MemSampleEvery) -eq 0 -and $c -lt $Cycles) {
        $sample = Get-MemInfoSnapshot -Label ("Cycle-" + $c)
        $memSamples.Add($sample)
        Write-Host ("     Meminfo [Cycle-{0}]: TOTAL PSS={1} (Delta={2})" -f `
            $c, (Format-MemVal $sample.TotalPssKb), (Format-MemDelta $initialMem.TotalPssKb $sample.TotalPssKb)) -ForegroundColor DarkCyan
    }

    $completedCycles++
}

# Snapshot finale memoria, gfxinfo e notifiche attive di tutti i moduli
$finalMem = Get-MemInfoSnapshot -Label "Final"
$memSamples.Add($finalMem)
$finalModuleNotifs = Get-DynamicCoreNotificationsSnapshot
$gfxSnapshot = if (-not $SkipGfxInfo) { Get-GfxInfoSnapshot } else { $null }

# ---------------------------------------------------------------------------
# Raccolta e analisi Logcat
# ---------------------------------------------------------------------------

Write-Host "[4/4] Raccolta e analisi logcat (adb logcat -d)..." -ForegroundColor Yellow
$logcatRes = Invoke-Adb -Arguments @("logcat", "-d", "-v", "time") -IgnoreExitCode
$logLines = $logcatRes.Lines

$fatalMatches = New-Object System.Collections.Generic.List[string]
$anrMatches = New-Object System.Collections.Generic.List[string]
$diagErrors = New-Object System.Collections.Generic.List[string]
$cancel7901Events = New-Object System.Collections.Generic.List[string]

$escapedPkgPattern = [Regex]::Escape($PackageName)
$inAppFatalBlock = $false

for ($i = 0; $i -lt $logLines.Count; $i++) {
    $line = $logLines[$i]

    # Rilevazione blocchi FATAL EXCEPTION / AndroidRuntime associati al package
    if ($line -match "FATAL EXCEPTION") {
        $lookaheadEnd = [Math]::Min($logLines.Count - 1, $i + 6)
        $belongsToApp = $false
        for ($j = $i; $j -le $lookaheadEnd; $j++) {
            if ($logLines[$j] -match $escapedPkgPattern -or $logLines[$j] -match "com\.bitchord|com\.dynamiccore|com\.livematch") {
                $belongsToApp = $true
                break
            }
        }
        $inAppFatalBlock = $belongsToApp
        if ($belongsToApp) {
            $fatalMatches.Add($line)
        }
        continue
    }

    if ($inAppFatalBlock) {
        if ($line -match "AndroidRuntime") {
            $fatalMatches.Add($line)
            if ($fatalMatches.Count -gt 80) {
                $inAppFatalBlock = $false
            }
            continue
        } else {
            $inAppFatalBlock = $false
        }
    }

    # Rilevazione ANR per il package
    if (($line -match "ANR in\s+$escapedPkgPattern") -or ($line -match "Application Not Responding" -and $line -match $escapedPkgPattern)) {
        $anrMatches.Add($line)
    }

    # Eventi di cancellazione inattesa 7901
    if ($line -match "Cancel7901|manager\.cancel\(7901\)") {
        $cancel7901Events.Add($line)
    }

    # Errori / Eccezioni nei tag diagnostici di DynamicCore / BitChord / HyperIsland
    if ($line -match "PillDiagnosticLog|BitChord|HyperIsland|DynamicCore|LyricsRepo|Cancel7901") {
        if ($line -match "\s[EF]/|Exception|Error|ERR\]|failed|Crash|IllegalState|NullPointer|OutOfMemory|TransactionTooLarge") {
            $diagErrors.Add($line)
        }
    }
}

# ---------------------------------------------------------------------------
# Valutazione PASS / FAIL
# ---------------------------------------------------------------------------

$endTime = Get-Date
$elapsed = $endTime - $startTime
$totalPssDeltaKb = if ($null -ne $initialMem.TotalPssKb -and $null -ne $finalMem.TotalPssKb) {
    [int]$finalMem.TotalPssKb - [int]$initialMem.TotalPssKb
} else {
    $null
}
$peakTotalPssKb = $null
foreach ($ms in $memSamples) {
    if ($null -ne $ms.TotalPssKb) {
        if ($null -eq $peakTotalPssKb -or [int]$ms.TotalPssKb -gt $peakTotalPssKb) {
            $peakTotalPssKb = [int]$ms.TotalPssKb
        }
    }
}

$failReasons = New-Object System.Collections.Generic.List[string]
$warnReasons = New-Object System.Collections.Generic.List[string]

if ($fatalMatches.Count -gt 0) {
    $failReasons.Add("Rilevate $($fatalMatches.Count) righe di FATAL EXCEPTION / AndroidRuntime crash.")
}
if ($anrMatches.Count -gt 0) {
    $failReasons.Add("Rilevati $($anrMatches.Count) eventi ANR per $PackageName.")
}
if (-not $finalMem.ProcessRunning) {
    $failReasons.Add("Processo $PackageName non piu' attivo a fine stress test.")
}
if ($notif7901Hits -eq 0) {
    $failReasons.Add("Notifica ID $NotificationId mai rilevata su $notifChecksTotal controlli (verifica che la musica sia in riproduzione e il permesso Notification Listener attivo).")
} elseif ($notif7901Hits -lt $notifChecksTotal) {
    $warnReasons.Add("Notifica ID $NotificationId assente in $($notifChecksTotal - $notif7901Hits)/$notifChecksTotal controlli.")
}
if ($null -ne $totalPssDeltaKb -and $totalPssDeltaKb -gt $MaxMemDeltaKb) {
    $warnReasons.Add("Delta TOTAL PSS (+$totalPssDeltaKb KB) supera la soglia di avviso ($MaxMemDeltaKb KB): possibile memory leak.")
}
if ($null -ne $gfxSnapshot -and $null -ne $gfxSnapshot.TotalFrames -and $gfxSnapshot.TotalFrames -gt 0 -and $null -ne $gfxSnapshot.JankyPercent -and $gfxSnapshot.JankyPercent -gt $MaxJankyPercent) {
    $warnReasons.Add(("Janky frames ({0:N2}% su {1} frame) supera la soglia ({2:N1}%)." -f $gfxSnapshot.JankyPercent, $gfxSnapshot.TotalFrames, $MaxJankyPercent))
}
if ($diagErrors.Count -gt 0) {
    $warnReasons.Add("Rilevate $($diagErrors.Count) righe di errore nei log diagnostici (BitChord/HyperIsland/PillDiagnosticLog).")
}

$verdict = if ($failReasons.Count -eq 0) { "PASS" } else { "FAIL" }

# ---------------------------------------------------------------------------
# Costruzione Report Finale
# ---------------------------------------------------------------------------

$report = New-Object System.Collections.Generic.List[string]
$report.Add("==================================================================")
$report.Add(" REPORT STRESS TEST FOCUS ISLAND 7901 — $verdict")
$report.Add("==================================================================")
$report.Add(("Data / Ora         : {0} -> {1} (durata {2:mm\:ss})" -f $startTime.ToString("yyyy-MM-dd HH:mm:ss"), $endTime.ToString("HH:mm:ss"), $elapsed))
$report.Add(("Dispositivo        : {0} ({1}, Android {2})" -f $targetSerial, $deviceModel, $androidVer))
$report.Add(("Package            : {0}" -f $PackageName))
$report.Add(("Cicli eseguiti     : {0}/{1} (DelayMs={2}ms, ScreenToggle={3})" -f $completedCycles, $Cycles, $DelayMs, (-not $SkipScreenToggle.IsPresent)))
$report.Add(("Notifica 7901      : {0}/{1} rilevamenti (canale '{2}': {3}/{1})" -f $notif7901Hits, $notifChecksTotal, $NotificationChannel, $notifChannelHits))
$report.Add("------------------------------------------------------------------")
$report.Add(" MEMORIA (dumpsys meminfo $PackageName)")
$report.Add("------------------------------------------------------------------")
$report.Add(("  TOTAL PSS   : Init={0} | Final={1} | Delta={2} | Peak={3}" -f (Format-MemVal $initialMem.TotalPssKb), (Format-MemVal $finalMem.TotalPssKb), (Format-MemDelta $initialMem.TotalPssKb $finalMem.TotalPssKb), (Format-MemVal $peakTotalPssKb)))
$report.Add(("  Java Heap   : Init={0} | Final={1} | Delta={2}" -f (Format-MemVal $initialMem.JavaHeapKb), (Format-MemVal $finalMem.JavaHeapKb), (Format-MemDelta $initialMem.JavaHeapKb $finalMem.JavaHeapKb)))
$report.Add(("  Dalvik Heap : Init={0} | Final={1} | Delta={2} (Alloc Final={3})" -f (Format-MemVal $initialMem.DalvikHeapPssKb), (Format-MemVal $finalMem.DalvikHeapPssKb), (Format-MemDelta $initialMem.DalvikHeapPssKb $finalMem.DalvikHeapPssKb), (Format-MemVal $finalMem.DalvikHeapAllocKb)))
$report.Add(("  Native Heap : Init={0} | Final={1} | Delta={2} (Alloc Final={3})" -f (Format-MemVal $initialMem.NativeHeapKb), (Format-MemVal $finalMem.NativeHeapKb), (Format-MemDelta $initialMem.NativeHeapKb $finalMem.NativeHeapKb), (Format-MemVal $finalMem.NativeHeapAllocKb)))
$report.Add(("  Graphics    : Init={0} | Final={1} | Delta={2}" -f (Format-MemVal $initialMem.GraphicsKb), (Format-MemVal $finalMem.GraphicsKb), (Format-MemDelta $initialMem.GraphicsKb $finalMem.GraphicsKb)))
$report.Add(("  Views/Roots : Init={0}/{1} | Final={2}/{3}" -f $initialMem.Views, $initialMem.ViewRootImpl, $finalMem.Views, $finalMem.ViewRootImpl))
$report.Add("------------------------------------------------------------------")
$report.Add(" FRAME / JANK STATS (dumpsys gfxinfo $PackageName framestats)")
$report.Add("------------------------------------------------------------------")
if ($SkipGfxInfo) {
    $report.Add("  Raccolta saltata (-SkipGfxInfo).")
} elseif ($null -eq $gfxSnapshot -or -not $gfxSnapshot.Available) {
    $report.Add("  Dati gfxinfo non disponibili (processo senza finestra UI attiva o non trovato).")
} else {
    $jankStr = if ($null -ne $gfxSnapshot.JankyFrames -and $null -ne $gfxSnapshot.JankyPercent) {
        "{0} ({1:N2}%)" -f $gfxSnapshot.JankyFrames, $gfxSnapshot.JankyPercent
    } else { "N/D" }
    $report.Add(("  Total Frames      : {0} | Janky: {1}" -f $(if ($null -ne $gfxSnapshot.TotalFrames) { $gfxSnapshot.TotalFrames } else { "N/D" }), $jankStr))
    $report.Add(("  Percentili (ms)   : P50={0} | P90={1} | P95={2} | P99={3}" -f `
        $(if ($null -ne $gfxSnapshot.P50Ms) { "$($gfxSnapshot.P50Ms)ms" } else { "N/D" }), `
        $(if ($null -ne $gfxSnapshot.P90Ms) { "$($gfxSnapshot.P90Ms)ms" } else { "N/D" }), `
        $(if ($null -ne $gfxSnapshot.P95Ms) { "$($gfxSnapshot.P95Ms)ms" } else { "N/D" }), `
        $(if ($null -ne $gfxSnapshot.P99Ms) { "$($gfxSnapshot.P99Ms)ms" } else { "N/D" })))
    $report.Add(("  Anomalie Pipeline : MissedVsync={0} | HighInputLatency={1} | SlowUI={2}" -f `
        $(if ($null -ne $gfxSnapshot.MissedVsync) { $gfxSnapshot.MissedVsync } else { "N/D" }), `
        $(if ($null -ne $gfxSnapshot.HighInputLatency) { $gfxSnapshot.HighInputLatency } else { "N/D" }), `
        $(if ($null -ne $gfxSnapshot.SlowUiThread) { $gfxSnapshot.SlowUiThread } else { "N/D" })))
}
$report.Add("------------------------------------------------------------------")
$report.Add(" NOTIFICHE ATTIVE DYNAMICCORE (TUTTI I MODULI)")
$report.Add("------------------------------------------------------------------")
$report.Add(("  Conteggio attive : Init={0} | Final={1}" -f $initialModuleNotifs.Count, $finalModuleNotifs.Count))
if ($finalModuleNotifs.Count -eq 0) {
    $report.Add("  Nessuna notifica attiva trovata per $PackageName a fine test.")
} else {
    foreach ($n in $finalModuleNotifs) {
        $report.Add(("  - id={0} | mod={1} | ch={2} | ongoing={3} | focus={4}" -f $n.Id, $n.Module, $n.Channel, $n.Ongoing, $n.HasFocusIsland))
    }
}
$report.Add("------------------------------------------------------------------")
$report.Add(" ANALISI LOGCAT")
$report.Add("------------------------------------------------------------------")
$report.Add(("  Fatal Crashes      : {0}" -f $fatalMatches.Count))
$report.Add(("  ANR                : {0}" -f $anrMatches.Count))
$report.Add(("  Eventi Cancel7901  : {0}" -f $cancel7901Events.Count))
$report.Add(("  Errori Diagnostici : {0}" -f $diagErrors.Count))

if ($failReasons.Count -gt 0) {
    $report.Add("------------------------------------------------------------------")
    $report.Add(" MOTIVI FAIL:")
    foreach ($r in $failReasons) { $report.Add("  [FAIL] $r") }
}
if ($warnReasons.Count -gt 0) {
    $report.Add("------------------------------------------------------------------")
    $report.Add(" WARNING:")
    foreach ($w in $warnReasons) { $report.Add("  [WARN] $w") }
}

if ($fatalMatches.Count -gt 0) {
    $report.Add("------------------------------------------------------------------")
    $report.Add(" ESTRATTO FATAL EXCEPTION (max 25 righe):")
    foreach ($fl in ($fatalMatches | Select-Object -First 25)) { $report.Add("  $fl") }
}
if ($anrMatches.Count -gt 0) {
    $report.Add("------------------------------------------------------------------")
    $report.Add(" ESTRATTO ANR:")
    foreach ($al in ($anrMatches | Select-Object -First 15)) { $report.Add("  $al") }
}
if ($diagErrors.Count -gt 0) {
    $report.Add("------------------------------------------------------------------")
    $report.Add(" ESTRATTO ERRORI DIAGNOSTICI (max 25 righe):")
    foreach ($dl in ($diagErrors | Select-Object -First 25)) { $report.Add("  $dl") }
}

$report.Add("==================================================================")

# Output a console
Write-Host ""
foreach ($line in $report) {
    if ($line -match "— PASS") {
        Write-Host $line -ForegroundColor Green
    } elseif ($line -match "— FAIL|\[FAIL\]") {
        Write-Host $line -ForegroundColor Red
    } elseif ($line -match "\[WARN\]") {
        Write-Host $line -ForegroundColor Yellow
    } else {
        Write-Host $line
    }
}

# Salvataggio report opzionale su file
if (-not [string]::IsNullOrWhiteSpace($OutputReport)) {
    $fullReport = New-Object System.Collections.Generic.List[string]
    foreach ($l in $report) { $fullReport.Add($l) }
    $fullReport.Add("")
    $fullReport.Add("TIMELINE MEMORIA:")
    foreach ($s in $memSamples) {
        $fullReport.Add(("  [{0}] {1,-10} | PSS={2} | Java={3} | Dalvik={4} | Native={5} | Graphics={6}" -f `
            $s.Timestamp, $s.Label, (Format-MemVal $s.TotalPssKb), (Format-MemVal $s.JavaHeapKb), (Format-MemVal $s.DalvikHeapPssKb), (Format-MemVal $s.NativeHeapKb), (Format-MemVal $s.GraphicsKb)))
    }
    $fullReport.Add("")
    $fullReport.Add("SNAPSHOT NOTIFICHE INIZIALI ($($initialModuleNotifs.Count)):")
    foreach ($n in $initialModuleNotifs) {
        $fullReport.Add(("  - id={0} | mod={1} | ch={2} | ongoing={3} | focus={4}" -f $n.Id, $n.Module, $n.Channel, $n.Ongoing, $n.HasFocusIsland))
    }
    $fullReport.Add("")
    $fullReport.Add("DETTAGLIO CICLI:")
    foreach ($cl in $cycleLog) { $fullReport.Add("  $cl") }
    if ($cancel7901Events.Count -gt 0) {
        $fullReport.Add("")
        $fullReport.Add("EVENTI CANCEL7901 (max 30 righe):")
        foreach ($ce in ($cancel7901Events | Select-Object -First 30)) { $fullReport.Add("  $ce") }
    }

    $parentDir = Split-Path -Path $OutputReport -Parent
    if (-not [string]::IsNullOrWhiteSpace($parentDir) -and -not (Test-Path -Path $parentDir)) {
        New-Item -ItemType Directory -Path $parentDir -Force | Out-Null
    }
    $fullReport | Set-Content -Path $OutputReport -Encoding UTF8
    Write-Host ("Report completo salvato in: {0}" -f (Resolve-Path $OutputReport)) -ForegroundColor Cyan
}

if ($verdict -eq "PASS") {
    exit 0
} else {
    exit 1
}
