param(
  [Parameter(Mandatory = $true)]
  [ValidateSet('SuncareClinicMigrationTest', 'SuncareClinic')]
  [string]$Database
)

$ErrorActionPreference = 'Stop'
$analytePath = Join-Path $PSScriptRoot 'Seed-ServiceAnalytes.sql'
$analyteConnection = New-Object System.Data.SqlClient.SqlConnection "Server=127.0.0.1,1433;Database=$Database;Integrated Security=True;Encrypt=True;TrustServerCertificate=True"
try {
  $analyteConnection.Open()
  $analyteCommand = $analyteConnection.CreateCommand()
  $analyteCommand.CommandTimeout = 120
  $analyteCommand.CommandText = Get-Content -LiteralPath $analytePath -Raw -Encoding UTF8
  [void]$analyteCommand.Parameters.Add('@ExpectedDatabase', [System.Data.SqlDbType]::NVarChar, 128)
  $analyteCommand.Parameters['@ExpectedDatabase'].Value = $Database
  $analyteReader = $analyteCommand.ExecuteReader()
  try {
    do {
      while ($analyteReader.Read()) {
        $analyteRow = [ordered]@{}
        for ($analyteIndex = 0; $analyteIndex -lt $analyteReader.FieldCount; $analyteIndex++) {
          $analyteRow[$analyteReader.GetName($analyteIndex)] = $analyteReader.GetValue($analyteIndex)
        }
        [pscustomobject]$analyteRow
      }
    } while ($analyteReader.NextResult())
  } finally { $analyteReader.Close() }
} finally { $analyteConnection.Dispose() }
