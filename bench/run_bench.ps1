param(
    [string]$Label = "run",
    [switch]$SkipInstall,
    [string]$Adb = "C:\Users\HarrysofXD\AppData\Local\Android\Sdk\platform-tools\adb.exe",
    [string]$Apk = ""
)

$ErrorActionPreference = "Stop"
$pkg = "com.harrix.gallery.debug"
$main = "$pkg/com.harrix.gallery.activities.MainActivity"
$outDir = Join-Path $PSScriptRoot "results"
New-Item -ItemType Directory -Force $outDir | Out-Null

function Adb {
    param([string[]]$CmdArgs)
    $o = & $AdbExe @CmdArgs 2>&1
    return ($o -join "`n").Trim()
}
$AdbExe = $Adb

function Median([double[]]$Values) {
    if ($Values.Count -eq 0) { return 0 }
    $s = $Values | Sort-Object
    $n = $s.Count
    if ($n % 2 -eq 1) { return $s[($n - 1) / 2] }
    return ($s[$n / 2 - 1] + $s[$n / 2]) / 2.0
}

function Start-Main {
    Adb @("shell", "am", "start", "-W", "-S", "-n", $main) | Out-Null
    Start-Sleep -Milliseconds 1800
}

if (-not $SkipInstall) {
    if (-not $Apk) {
        $Apk = Get-ChildItem (Join-Path $PSScriptRoot "..\app\build\outputs\apk\foss\perf") -Filter "*.apk" |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1 -ExpandProperty FullName
    }
    Write-Host "Installing $Apk"
    Adb @("install", "-r", "-d", $Apk) | Out-Null
}

# Permissions + stable benchmark environment
Adb @("shell", "pm", "grant", $pkg, "android.permission.READ_MEDIA_IMAGES") | Out-Null
Adb @("shell", "pm", "grant", $pkg, "android.permission.READ_MEDIA_VIDEO") | Out-Null
Adb @("shell", "pm", "grant", $pkg, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED") | Out-Null
Adb @("shell", "pm", "grant", $pkg, "android.permission.ACCESS_MEDIA_LOCATION") | Out-Null
Adb @("shell", "appops", "set", $pkg, "MANAGE_EXTERNAL_STORAGE", "allow") | Out-Null
Adb @("shell", "settings", "put", "global", "window_animation_scale", "1.0") | Out-Null
Adb @("shell", "settings", "put", "global", "transition_animation_scale", "1.0") | Out-Null
Adb @("shell", "settings", "put", "global", "animator_duration_scale", "1.0") | Out-Null
Adb @("shell", "svc", "power", "stayon", "true") | Out-Null
Adb @("shell", "input", "keyevent", "224") | Out-Null

# Warm up: first launch populates the media database and thumbnail cache.
Adb @("shell", "am", "force-stop", $pkg) | Out-Null
Adb @("shell", "am", "start", "-W", "-n", $main) | Out-Null
Start-Sleep -Seconds 12
Adb @("shell", "am", "force-stop", $pkg) | Out-Null
Start-Sleep -Seconds 1

# ---------- 1. Cold start (MainActivity, process killed) ----------
$coldTotal = @()
$coldWait = @()
for ($i = 0; $i -lt 7; $i++) {
    Adb @("shell", "am", "force-stop", $pkg) | Out-Null
    Start-Sleep -Milliseconds 800
    $r = Adb @("shell", "am", "start", "-W", "-S", "-n", $main)
    $t = [regex]::Match($r, "TotalTime:\s*(\d+)")
    $w = [regex]::Match($r, "WaitTime:\s*(\d+)")
    if ($t.Success) { $coldTotal += [double]$t.Groups[1].Value }
    if ($w.Success) { $coldWait += [double]$w.Groups[1].Value }
    Start-Sleep -Milliseconds 900
}
Write-Host ("Cold start TotalTime ms: " + ($coldTotal -join ", "))
Start-Sleep -Seconds 8

function Parse-GfxInfo([string]$Text) {
    $r = [ordered]@{}
    $patterns = @{
        "total_frames" = "Total frames rendered:\s*(\d+)"
        "janky_frames" = "Janky frames:\s*(\d+)"
        "janky_percent" = "Janky frames:\s*\d+\s*\(([\d.]+)%\)"
        "p50_ms" = "50th percentile:\s*(\d+)ms"
        "p90_ms" = "90th percentile:\s*(\d+)ms"
        "p95_ms" = "95th percentile:\s*(\d+)ms"
        "p99_ms" = "99th percentile:\s*(\d+)ms"
        "missed_vsync" = "Number Missed Vsync:\s*(\d+)"
        "slow_ui_thread" = "Number Slow UI thread:\s*(\d+)"
        "slow_bitmap_uploads" = "Number Slow bitmap uploads:\s*(\d+)"
        "slow_draw_commands" = "Number Slow issue draw commands:\s*(\d+)"
        "frame_deadline_missed" = "Number Frame deadline missed:\s*(\d+)"
    }
    foreach ($k in $patterns.Keys) {
        $m = [regex]::Match($Text, $patterns[$k])
        if ($m.Success) { $r[$k] = [double]$m.Groups[1].Value } else { $r[$k] = -1 }
    }
    return $r
}

function Swipe-Grid {
    param([int]$Up = 6, [int]$Down = 2)
    for ($i = 0; $i -lt $Up; $i++) {
        Adb @("shell", "input", "touchscreen", "swipe", "540", "1750", "540", "700", "260") | Out-Null
        Start-Sleep -Milliseconds 420
    }
    for ($i = 0; $i -lt $Down; $i++) {
        Adb @("shell", "input", "touchscreen", "swipe", "540", "700", "540", "1750", "260") | Out-Null
        Start-Sleep -Milliseconds 420
    }
}

function UiDump {
    $xml = Adb @("shell", "uiautomator", "dump", "/sdcard/hx_ui.xml") 
    $txt = Adb @("shell", "cat", "/sdcard/hx_ui.xml")
    return $txt
}

# ---------- 2. Folder grid scroll jank (MainActivity) ----------
Adb @("shell", "am", "force-stop", $pkg) | Out-Null
Start-Sleep -Milliseconds 500
Adb @("shell", "am", "start", "-W", "-n", $main) | Out-Null
Start-Sleep -Seconds 5
Adb @("shell", "dumpsys", "gfxinfo", $pkg, "reset") | Out-Null
Swipe-Grid -Up 5 -Down 2
$folderGfx = Parse-GfxInfo (Adb @("shell", "dumpsys", "gfxinfo", $pkg))

# ---------- Open the benchmark folder ----------
$ui = UiDump
$folderTap = $null
$m = [regex]::Match($ui, 'text="Atelier \d+"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
if (-not $m.Success) {
    $m = [regex]::Match($ui, 'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*text="Atelier \d+"')
}
if ($m.Success) {
    $x = [int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2)
    $y = [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
    $folderTap = @($x, $y)
    Adb @("shell", "input", "tap", "$x", "$y") | Out-Null
} else {
    Write-Host "WARN: could not find Atelier 01 in folder grid"
}
Start-Sleep -Seconds 4

# ---------- 3. Media grid scroll jank ----------
Adb @("shell", "dumpsys", "gfxinfo", $pkg, "reset") | Out-Null
Swipe-Grid -Up 7 -Down 3
$mediaGfx = Parse-GfxInfo (Adb @("shell", "dumpsys", "gfxinfo", $pkg))
# bring grid back to top
for ($i = 0; $i -lt 4; $i++) {
    Adb @("shell", "input", "touchscreen", "swipe", "540", "700", "540", "1900", "200") | Out-Null
    Start-Sleep -Milliseconds 250
}
Start-Sleep -Milliseconds 800

# ---------- 4. Tap -> image visible / full ready ----------
function Is-MediaForeground {
    $w = Adb @("shell", "dumpsys", "activity", "activities")
    $m = [regex]::Match($w, "topResumedActivity=ActivityRecord\{[^}]* ([^ ]+/[^ ]+)")
    return $m.Success -and ($m.Groups[1].Value -match "com\.harrix\.gallery\.debug/com\.harrix\.gallery\.activities\.MediaActivity")
}
function Enter-FolderIfNeeded {
    if (Is-MediaForeground) { return $true }
    $u = UiDump
    $mm = [regex]::Match($u, 'text="Atelier \d+"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
    if (-not $mm.Success) { return $false }
    $fx = [int](([int]$mm.Groups[1].Value + [int]$mm.Groups[3].Value) / 2)
    $fy = [int](([int]$mm.Groups[2].Value + [int]$mm.Groups[4].Value) / 2)
    Adb @("shell", "input", "tap", "$fx", "$fy") | Out-Null
    Start-Sleep -Seconds 3
    return (Is-MediaForeground)
}

$tapResults = @()
$attempts = 0
while ($tapResults.Count -lt 6 -and $attempts -lt 14) {
    $attempts++
    if (-not (Enter-FolderIfNeeded)) {
        Start-Sleep -Milliseconds 1200
        continue
    }
    Start-Sleep -Milliseconds 600
    $dump = UiDump
    $items = [regex]::Matches($dump, 'resource-id="com\.harrix\.gallery\.debug:id/media_item_holder"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
    if ($items.Count -eq 0) {
        $items = [regex]::Matches($dump, 'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*resource-id="com\.harrix\.gallery\.debug:id/media_item_holder"')
    }
    $candidates = @()
    foreach ($it in $items) {
        $l = [int]$it.Groups[1].Value; $t = [int]$it.Groups[2].Value
        $r = [int]$it.Groups[3].Value; $b = [int]$it.Groups[4].Value
        if ($t -gt 360 -and $b -lt 2100) {
            $candidates += [pscustomobject]@{ x = [int](($l + $r) / 2); y = [int](($t + $b) / 2) }
        }
    }
    if ($candidates.Count -eq 0) {
        Start-Sleep -Milliseconds 1000
        continue
    }
    $pick = $candidates[$tapResults.Count % $candidates.Count]
    Adb @("logcat", "-c") | Out-Null
    Adb @("shell", "input", "tap", "$($pick.x)", "$($pick.y)") | Out-Null
    Start-Sleep -Milliseconds 2300
    # Dismiss the one-time Android immersive-mode confirmation ("Got it") if present.
    $after = UiDump
    $gotIt = [regex]::Match($after, 'text="Got it"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
    if ($gotIt.Success) {
        $gx = [int](([int]$gotIt.Groups[1].Value + [int]$gotIt.Groups[3].Value) / 2)
        $gy = [int](([int]$gotIt.Groups[2].Value + [int]$gotIt.Groups[4].Value) / 2)
        Adb @("shell", "input", "tap", "$gx", "$gy") | Out-Null
        Start-Sleep -Milliseconds 600
    }
    $log = Adb @("logcat", "-d", "-s", "HX_PERF:D")
    $first = [regex]::Match($log, "event=FIRST_VISIBLE delta_ms=(\d+)")
    $full = [regex]::Match($log, "event=FULL_READY delta_ms=(\d+)")
    if ($first.Success -or $full.Success) {
        $tapResults += [ordered]@{
            first_visible_ms = if ($first.Success) { [double]$first.Groups[1].Value } else { -1 }
            full_ready_ms = if ($full.Success) { [double]$full.Groups[1].Value } else { -1 }
        }
    }
    Adb @("shell", "input", "keyevent", "4") | Out-Null
    Start-Sleep -Milliseconds 1000
}

$result = [ordered]@{
    label = $Label
    timestamp = (Get-Date).ToString("s")
    cold_start_total_ms = @{
        samples = $coldTotal
        median = Median $coldTotal
        mean = if ($coldTotal.Count) { ($coldTotal | Measure-Object -Average).Average } else { 0 }
    }
    cold_start_wait_ms = @{
        samples = $coldWait
        median = Median $coldWait
    }
    folder_grid_scroll = $folderGfx
    media_grid_scroll = $mediaGfx
    tap_to_image = @{
        samples = $tapResults
        first_visible_median_ms = Median ([double[]]($tapResults | ForEach-Object { $_.first_visible_ms }))
        full_ready_median_ms = Median ([double[]]($tapResults | ForEach-Object { $_.full_ready_ms }))
    }
}

$jsonPath = Join-Path $outDir "$Label.json"
$result | ConvertTo-Json -Depth 6 | Set-Content $jsonPath -Encoding UTF8
Write-Host "`n===== $Label ====="
Write-Host ("Cold start median TotalTime: {0:N0} ms (WaitTime {1:N0} ms)" -f $result.cold_start_total_ms.median, $result.cold_start_wait_ms.median)
Write-Host ("Folder grid: frames={0} janky={1} ({2}%) p90={3}ms p95={4}ms p99={5}ms missedVsync={6}" -f $folderGfx.total_frames, $folderGfx.janky_frames, $folderGfx.janky_percent, $folderGfx.p90_ms, $folderGfx.p95_ms, $folderGfx.p99_ms, $folderGfx.missed_vsync)
Write-Host ("Media grid:  frames={0} janky={1} ({2}%) p90={3}ms p95={4}ms p99={5}ms missedVsync={6}" -f $mediaGfx.total_frames, $mediaGfx.janky_frames, $mediaGfx.janky_percent, $mediaGfx.p90_ms, $mediaGfx.p95_ms, $mediaGfx.p99_ms, $mediaGfx.missed_vsync)
Write-Host ("Tap->visible median: {0:N0} ms, full ready median: {1:N0} ms (n={2})" -f $result.tap_to_image.first_visible_median_ms, $result.tap_to_image.full_ready_median_ms, $tapResults.Count)
Write-Host "Saved $jsonPath"
