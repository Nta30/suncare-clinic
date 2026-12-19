param(
    [string]$AdbPath = 'adb',
    [string]$DeviceSerial = 'emulator-5554',
    [string]$JdbcAuthDirectory,
    [switch]$Offline
)

$ErrorActionPreference = 'Stop'
$backendPort = 8081
$backendDirectory = Join-Path (Split-Path -Parent $PSScriptRoot) 'backend'
$logDirectory = Join-Path $PSScriptRoot 'build'
$stdoutLog = Join-Path $logDirectory 'android-local-backend.out.log'
$stderrLog = Join-Path $logDirectory 'android-local-backend.err.log'

function Test-BackendReady {
    try {
        $api = Invoke-RestMethod "http://127.0.0.1:$backendPort/api/health" -TimeoutSec 2
        $health = Invoke-RestMethod "http://127.0.0.1:$backendPort/actuator/health" -TimeoutSec 2
        return $api.service -eq 'suncare-clinic' -and $health.status -eq 'UP'
    } catch {
        return $false
    }
}

if (-not (Test-BackendReady)) {
    if (Get-NetTCPConnection -LocalPort $backendPort -State Listen -ErrorAction SilentlyContinue) {
        throw "Port $backendPort is occupied by a service that did not pass the Suncare health check."
    }

    New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null
    $originalPath = $env:Path
    try {
        if ($JdbcAuthDirectory) {
            $env:Path = "$(Resolve-Path -LiteralPath $JdbcAuthDirectory);$originalPath"
        }
        $springArguments = @(
            '--spring.profiles.active=migrationtest'
            '--spring.flyway.enabled=false'
            '--server.address=127.0.0.1'
            "--server.port=$backendPort"
            '--suncare.bootstrap.admin.enabled=false'
            '--suncare.clinical.expiry-enabled=false'
            '--suncare.clinical.carryover-enabled=false'
        ) -join ' '
        $mavenArguments = @('spring-boot:run', ('"-Dspring-boot.run.arguments={0}"' -f $springArguments))
        if ($Offline) { $mavenArguments = @('-o') + $mavenArguments }
        $launcher = Start-Process -FilePath (Join-Path $backendDirectory 'mvnw.cmd') `
            -WorkingDirectory $backendDirectory `
            -ArgumentList $mavenArguments `
            -WindowStyle Hidden -RedirectStandardOutput $stdoutLog -RedirectStandardError $stderrLog -PassThru
    } finally {
        $env:Path = $originalPath
    }

    $deadline = [DateTime]::UtcNow.AddSeconds(90)
    while (-not (Test-BackendReady)) {
        if ($launcher.HasExited -or [DateTime]::UtcNow -ge $deadline) {
            throw "Backend on port $backendPort did not become ready. See $stdoutLog and $stderrLog."
        }
        Start-Sleep -Seconds 2
    }
    Write-Output "Started migrationtest backend on port $backendPort."
} else {
    Write-Output "Reusing the healthy Suncare backend on port $backendPort."
}

& $AdbPath -s $DeviceSerial reverse tcp:8080 "tcp:$backendPort"
if ($LASTEXITCODE -ne 0) {
    throw "ADB reverse failed for $DeviceSerial. Start the emulator and run the script again."
}
Write-Output "$DeviceSerial can reach the backend through 127.0.0.1:8080."
