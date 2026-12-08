[CmdletBinding()]
param(
    [string]$EnvFilePath
)

$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($EnvFilePath)) {
    $loaderPath = $PSCommandPath
    if ([string]::IsNullOrWhiteSpace($loaderPath)) {
        $loaderPath = $MyInvocation.MyCommand.Path
    }

    $loaderDirectory = $PSScriptRoot
    if ([string]::IsNullOrWhiteSpace($loaderDirectory) -and -not [string]::IsNullOrWhiteSpace($loaderPath)) {
        $loaderDirectory = Split-Path -Parent $loaderPath
    }
    if ([string]::IsNullOrWhiteSpace($loaderDirectory)) {
        $loaderDirectory = (Get-Location).Path
    }

    $EnvFilePath = Join-Path $loaderDirectory '.env.aws'
}

if (-not (Test-Path -LiteralPath $EnvFilePath -PathType Leaf)) {
    throw "No se encontró el archivo de configuración: $EnvFilePath. Copia .env.aws.example como .env.aws y completa sus campos."
}

$allowedKeys = @(
    'MYSQL_HOST', 'MYSQL_PORT', 'MYSQL_DATABASE', 'MYSQL_USER', 'MYSQL_PASSWORD', 'MYSQL_SSL_MODE',
    'SQLSERVER_HOST', 'SQLSERVER_PORT', 'SQLSERVER_DATABASE', 'SQLSERVER_USER', 'SQLSERVER_PASSWORD'
)
$requiredKeys = $allowedKeys
$values = @{}
$lineNumber = 0

foreach ($line in Get-Content -LiteralPath $EnvFilePath -Encoding UTF8) {
    $lineNumber++
    $trimmed = $line.Trim()
    if ($trimmed.Length -eq 0 -or $trimmed.StartsWith('#')) {
        continue
    }

    if ($line -notmatch '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') {
        throw "Formato inválido en $EnvFilePath, línea $lineNumber. Usa CLAVE=VALOR."
    }

    $key = $Matches[1].ToUpperInvariant()
    $rawValue = $Matches[2].Trim()
    if ($allowedKeys -notcontains $key) {
        throw "Clave desconocida en $EnvFilePath, línea ${lineNumber}: $key"
    }
    if ($values.ContainsKey($key)) {
        throw "Clave duplicada en $EnvFilePath, línea ${lineNumber}: $key"
    }

    if ($rawValue.Length -ge 2 -and
        (($rawValue.StartsWith('"') -and $rawValue.EndsWith('"')) -or
         ($rawValue.StartsWith("'") -and $rawValue.EndsWith("'")))) {
        $value = $rawValue.Substring(1, $rawValue.Length - 2)
    } elseif ($rawValue.StartsWith('"') -or $rawValue.EndsWith('"') -or
              $rawValue.StartsWith("'") -or $rawValue.EndsWith("'")) {
        throw "Valor entre comillas sin cerrar en $EnvFilePath, línea $lineNumber."
    } else {
        $value = $rawValue
    }

    $values[$key] = $value
}

$missingKeys = @($requiredKeys | Where-Object { -not $values.ContainsKey($_) -or [string]::IsNullOrWhiteSpace($values[$_]) })
if ($missingKeys.Count -gt 0) {
    throw "Faltan valores requeridos en ${EnvFilePath}: $($missingKeys -join ', ')"
}

foreach ($portKey in @('MYSQL_PORT', 'SQLSERVER_PORT')) {
    $port = 0
    if (-not [int]::TryParse($values[$portKey], [ref]$port) -or $port -lt 1 -or $port -gt 65535) {
        throw "$portKey debe ser un puerto numérico entre 1 y 65535."
    }
}

$sslMode = $values['MYSQL_SSL_MODE'].ToUpperInvariant()
$supportedSslModes = @('DISABLED', 'PREFERRED', 'REQUIRED', 'VERIFY_CA', 'VERIFY_IDENTITY')
if ($supportedSslModes -notcontains $sslMode) {
    throw "MYSQL_SSL_MODE no es válido. Valores permitidos: $($supportedSslModes -join ', ')"
}

$sqlBuilder = New-Object System.Data.SqlClient.SqlConnectionStringBuilder
$sqlBuilder['Data Source'] = "tcp:$($values['SQLSERVER_HOST']),$($values['SQLSERVER_PORT'])"
$sqlBuilder['Initial Catalog'] = $values['SQLSERVER_DATABASE']
$sqlBuilder['User ID'] = $values['SQLSERVER_USER']
$sqlBuilder['Password'] = $values['SQLSERVER_PASSWORD']
$sqlBuilder['Encrypt'] = $true
$sqlBuilder['TrustServerCertificate'] = $true
$sqlBuilder['MultipleActiveResultSets'] = $true
$sqlBuilder['Connect Timeout'] = 30

$environment = @{
    MYSQL_HOST = $values['MYSQL_HOST']
    MYSQL_PORT = $values['MYSQL_PORT']
    SQLSERVER_HOST = $values['SQLSERVER_HOST']
    SQLSERVER_PORT = $values['SQLSERVER_PORT']
    SQLSERVER_DATABASE = $values['SQLSERVER_DATABASE']
    SQLSERVER_USER = $values['SQLSERVER_USER']
    SQLSERVER_PASSWORD = $values['SQLSERVER_PASSWORD']
    DB_HOST = $values['MYSQL_HOST']
    DB_PORT = $values['MYSQL_PORT']
    DB_NAME = $values['MYSQL_DATABASE']
    DB_USER = $values['MYSQL_USER']
    DB_PASSWORD = $values['MYSQL_PASSWORD']
    DB_SSL_MODE = $sslMode
    DB_CONNECTION = $sqlBuilder.ConnectionString
}

foreach ($name in $environment.Keys) {
    Set-Item -Path "Env:$name" -Value $environment[$name]
}

Write-Output 'Configuración AWS cargada en esta sesión de PowerShell; no se muestran credenciales.'
