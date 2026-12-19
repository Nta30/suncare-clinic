param(
    [Parameter(Mandatory = $true)][string]$JdbcNativeDirectory,
    [string]$EmulatorSerial = 'emulator-5554'
)

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
if (-not $env:JAVA_HOME -or -not $env:ANDROID_HOME) {
    throw 'Set JAVA_HOME (Java 21) and ANDROID_HOME first.'
}
if (Get-NetTCPConnection -State Listen -LocalPort 8081 -ErrorAction SilentlyContinue) {
    throw 'Port 8081 is already in use; this runner will not stop another server.'
}
$adb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
if ((& $adb -s $EmulatorSerial shell getprop sys.boot_completed) -ne '1') {
    throw 'Start an independent test emulator and wait for boot completion first.'
}
if (-not (Test-Path app/build/outputs/apk/debug/app-debug.apk)) {
    throw 'Run gradlew.bat :app:assembleDebug first.'
}
$env:SUNCARE_TEST_EMULATOR = $EmulatorSerial
$env:PATH = "$env:JAVA_HOME/bin;$env:PATH"
New-Item -ItemType Directory -Force build/r06b1-harness | Out-Null
& ../backend/mvnw.cmd -f ../backend/pom.xml dependency:build-classpath "-Dmdep.outputFile=$((Get-Location).Path)/build/r06b1-classpath.txt" -q *> build/r06b1-dependencies.log
if ($LASTEXITCODE -ne 0) { throw 'Dependency resolution failed; see build/r06b1-dependencies.log.' }
$testClasspath = (Get-Content build/r06b1-classpath.txt -Raw).Trim() + ';../backend/target/classes;../backend/target/test-classes'
& "$env:JAVA_HOME/bin/javac.exe" -cp $testClasspath -d build/r06b1-harness tests/backend/AndroidOnsiteFixture.java
if ($LASTEXITCODE -ne 0) { throw 'Compile failed. Backend classes and test fixture must already be compiled.' }
$ErrorActionPreference = 'Continue' # Java agent warnings on stderr are not process failures in Windows PowerShell.
& "$env:JAVA_HOME/bin/java.exe" "-Djava.library.path=$JdbcNativeDirectory" `
    '-Dspring.datasource.url=jdbc:sqlserver://127.0.0.1:1433;databaseName=SuncareClinicMigrationTest;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true' `
    '-Dspring.flyway.enabled=false' '-Dspring.sql.init.mode=never' '-Dspring.profiles.active=migrationtest' `
    '-Dlogging.level.root=ERROR' '-Ddebug=false' -cp "build/r06b1-harness;$testClasspath" `
    com.suncare.clinic.modules.appointment.AndroidOnsiteFixture *> build/r06b1-harness.log
$ErrorActionPreference = 'Stop'
if ($LASTEXITCODE -ne 0) { throw 'Real API scenario failed; inspect build/r06b1-harness.log and build/r06b1-connected.log locally.' }
Write-Output 'Real API scenario completed; compare build/r06b1-data-before.txt and r06b1-data-after.txt.'
