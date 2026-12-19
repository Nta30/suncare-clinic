param(
  [ValidateSet('Check', 'Backend', 'Frontend')]
  [string]$Component = 'Check'
)
$ErrorActionPreference = 'Stop'
$demoRoot = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$demoApi = 'http://127.0.0.1:18081'
$demoWeb = 'http://127.0.0.1:5190'

function Assert-DemoBackend {
  $listener = Get-NetTCPConnection -LocalPort 18081 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
  if (-not $listener) { return $false }
  $process = Get-CimInstance Win32_Process -Filter "ProcessId=$($listener.OwningProcess)"
  if ($process.CommandLine -notmatch 'databaseName=SuncareClinicMigrationTest' -or
      $process.CommandLine -notmatch 'spring.flyway.enabled=false') {
    throw 'Port18081 belongs to an unverified backend. No process was stopped.'
  }
  $health = Invoke-RestMethod "$demoApi/api/health"
  if ($health.status -ne 'UP') { throw 'Demo backend is not UP' }
  return $true
}

if ($Component -eq 'Backend') {
  if (Assert-DemoBackend) { Write-Host "Demo backend already running: $demoApi"; exit }
  Set-Location (Join-Path $demoRoot 'backend')
  $demoJava = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { Join-Path $env:USERPROFILE '.jdks/openjdk-21.0.2/bin/java.exe' }
  $demoAuth = Join-Path (Split-Path $demoRoot -Parent) 'jdbc-auth/13.4.0'
  if (-not (Test-Path $demoJava) -or -not (Test-Path 'target/backend-0.0.1-SNAPSHOT.jar') -or -not (Test-Path $demoAuth)) {
    throw 'Java21, built backend JAR, and JDBC native auth directory are required.'
  }
  & $demoJava "-Djava.library.path=$demoAuth" -jar target/backend-0.0.1-SNAPSHOT.jar `
    '--server.address=127.0.0.1' '--server.port=18081' `
    '--spring.datasource.url=jdbc:sqlserver://127.0.0.1:1433;databaseName=SuncareClinicMigrationTest;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true' `
    '--spring.flyway.enabled=false' '--spring.sql.init.mode=never' '--suncare.bootstrap.admin.enabled=false' `
    '--suncare.clinical.carryover-enabled=false' '--suncare.clinical.expiry-enabled=false' '--suncare.sepay.enabled=false' `
    '--suncare.billing.facility-name=Suncare Clinic - DEMO' '--suncare.billing.facility-address=Dia chi gia phuc vu demo do an'
} elseif ($Component -eq 'Frontend') {
  if (-not (Assert-DemoBackend)) { throw 'Start the verified demo Backend first.' }
  if (Get-NetTCPConnection -LocalPort 5190 -State Listen -ErrorAction SilentlyContinue) {
    Write-Host 'Port5190 already in use. Keep the verified sprint frontend, or close it manually and rerun this command. No process was stopped.'
    exit
  }
  Set-Location (Join-Path $demoRoot 'frontend')
  $env:SUNCARE_API_TARGET = $demoApi
  & node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5190 --strictPort
} else {
  if (-not (Assert-DemoBackend)) { throw 'Demo backend is not running. Use -Component Backend.' }
  Write-Host "Backend verified by launch command and health: $demoApi"
  Write-Host "Frontend for this release: $demoWeb"
  Write-Host 'Do not use default backend port8080. The default application.properties still points to the old main database.'
}
