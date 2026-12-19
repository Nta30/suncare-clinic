param([string]$Server = '127.0.0.1,1433')

$ErrorActionPreference = 'Stop'
$builder = New-Object System.Data.SqlClient.SqlConnectionStringBuilder
$builder['Data Source'] = $Server
$builder['Initial Catalog'] = 'SuncareClinicMigrationTest'
$builder['Integrated Security'] = $true
$builder['Encrypt'] = $true
$builder['TrustServerCertificate'] = $true
$connection = New-Object System.Data.SqlClient.SqlConnection ($builder.get_ConnectionString())
$rows = New-Object 'System.Collections.Generic.List[object]'
$failure = $null
$reader = $null
try {
    $connection.Open()
    $command = $connection.CreateCommand()
    $command.CommandTimeout = 60
    $command.CommandText = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'ONSITE_CONTRACTION_PREFLIGHT.sql') -Raw
    $reader = $command.ExecuteReader()
    do {
        while ($reader.Read()) {
            $rows.Add([pscustomobject]@{
                Metric = $reader.GetString(0)
                Policy = $reader.GetString(1)
                Rows = $reader.GetInt64(2)
                Finding = $reader.GetString(3)
                MigrationAuthorized = $reader.GetBoolean(4)
            })
        }
    } while ($reader.NextResult())
} catch { $failure = $_ }
finally {
    if ($null -ne $reader) { $reader.Dispose() }
    $connection.Dispose()
}
$rows | Format-Table -AutoSize
if ($null -ne $failure) { throw $failure }
Write-Output 'DATA_GATE_CLEAR only. No migration is authorized; verify callers, schema, backup and writer shutdown separately.'
