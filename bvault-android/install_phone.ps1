<#
.SYNOPSIS
    Builds the BeatVault app and installs it on the phone connected by USB.

.DESCRIPTION
    The new version goes over the installed one, so the session and the library are kept.
    The phone needs "USB debugging" (Settings > System > Developer options; those appear
    after tapping the build number seven times).

.PARAMETER SkipBuild
    Installs the APK of the last build, whichever it was: one made by Android Studio may
    trust the test CA of dev/local_stack.py.

.PARAMETER Test
    Runs the tests and the lint too, and installs only if they pass.

.PARAMETER Serial
    Which device to use, as "adb devices" names it. Needed only with several phones.

.EXAMPLE
    .\bvault-android\install_phone.ps1
#>
param(
    [switch]$SkipBuild,
    [switch]$Test,
    [string]$Serial
)

$ErrorActionPreference = 'Stop'
$appId = 'com.beatvault.app.debug'
$apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'

function Stop-WithMessage([string]$Message) {
    Write-Host $Message -ForegroundColor Red
    exit 1
}

# The adb of the SDK that Gradle uses: other copies on the PATH may be of another
# version, and then each one kills the server of the other.
function Find-Adb {
    $properties = Join-Path $PSScriptRoot 'local.properties'
    $sdk = $env:ANDROID_HOME
    if (Test-Path $properties) {
        $line = Get-Content $properties | Where-Object { $_ -match '^\s*sdk\.dir\s*=' } | Select-Object -First 1
        if ($line) { $sdk = ($line -replace '^[^=]*=\s*', '') -replace '\\(.)', '$1' }
    }
    if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    $path = Join-Path $sdk 'platform-tools\adb.exe'
    if (-not (Test-Path $path)) { Stop-WithMessage "adb is not in $path. Install the SDK Platform-Tools." }
    $path
}

# Waits for a phone that accepts commands, saying what is missing meanwhile.
function Wait-Phone {
    $deadline = (Get-Date).AddMinutes(2)
    $lastHint = ''
    while ($true) {
        $devices = @(& $adb devices | Where-Object { $_ -match '^(\S+)\t(.+)$' } | ForEach-Object {
            $name, $state = $_ -split "`t"
            [pscustomobject]@{ Serial = $name; State = $state.Trim() }
        })
        if ($Serial) { $devices = @($devices | Where-Object { $_.Serial -eq $Serial }) }
        else { $devices = @($devices | Where-Object { $_.Serial -notlike 'emulator-*' }) }

        if ($devices.Count -gt 1) {
            Stop-WithMessage "Several phones are connected. Choose one with -Serial: $($devices.Serial -join ', ')"
        }
        if ($devices.Count -eq 0) {
            $hint = 'Waiting for the phone: connect it by USB, with "USB debugging" turned on.'
        } elseif ($devices[0].State -eq 'device') {
            return $devices[0].Serial
        } elseif ($devices[0].State -eq 'unauthorized') {
            $hint = 'Unlock the phone and accept "Allow USB debugging".'
        } else {
            $hint = "The phone is '$($devices[0].State)'. If it stays so, unplug it and plug it in again."
        }

        if ($hint -ne $lastHint) { Write-Host $hint -ForegroundColor Yellow; $lastHint = $hint }
        if ((Get-Date) -gt $deadline) { Stop-WithMessage 'No phone ready after two minutes.' }
        Start-Sleep -Seconds 2
    }
}

$adb = Find-Adb

# First of all, so that a missing phone is noticed before the build and not after it.
Write-Host '[1/3] Looking for the phone...' -ForegroundColor Cyan
$phone = Wait-Phone
Write-Host "      $(& $adb -s $phone shell getprop ro.product.model) ($phone)"

if ($SkipBuild) {
    Write-Host '[2/3] Using the last build.' -ForegroundColor Cyan
    if (-not (Test-Path $apk)) { Stop-WithMessage 'There is no APK yet: run it without -SkipBuild.' }
} else {
    Write-Host '[2/3] Building the app...' -ForegroundColor Cyan
    $tasks = @(':app:assembleDebug')
    if ($Test) { $tasks = @('testDebugUnitTest', ':engine:test', ':app:lintDebug') + $tasks }
    Push-Location $PSScriptRoot
    try {
        # noLocalCa: a phone must not trust the throwaway CA of dev/local_stack.py.
        # no-daemon: the Gradle daemons would stay around with gigabytes of memory.
        & .\gradlew.bat @tasks '-PnoLocalCa' '--no-daemon' '--console=plain' '-q'
        $built = $LASTEXITCODE -eq 0
    } finally {
        Pop-Location
    }
    if (-not $built) { Stop-WithMessage 'The build failed; nothing was installed.' }
}
$file = Get-Item $apk
Write-Host ('      {0} ({1:N1} MB, {2:yyyy-MM-dd HH:mm})' -f $file.FullName, ($file.Length / 1MB), $file.LastWriteTime)

Write-Host '[3/3] Installing it...' -ForegroundColor Cyan
& $adb -s $phone install -r $apk
if ($LASTEXITCODE -ne 0) {
    Stop-WithMessage @"
It could not be installed; the reason is above.
If it is INSTALL_FAILED_UPDATE_INCOMPATIBLE, the installed app was signed on another PC and
has to be removed first. That deletes its session and its downloads on the phone:
    & '$adb' -s $phone uninstall $appId
"@
}
& $adb -s $phone shell am start -n "$appId/com.beatvault.app.MainActivity" | Out-Null
Write-Host 'Done: BeatVault is open on the phone.' -ForegroundColor Green
