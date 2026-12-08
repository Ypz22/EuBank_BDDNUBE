$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$loader = Join-Path $repoRoot 'Import-AwsDbEnv.ps1'
$tempRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("aws-db-env-test-" + [guid]::NewGuid().ToString('N'))
$names = @('MYSQL_HOST', 'MYSQL_PORT', 'SQLSERVER_HOST', 'SQLSERVER_PORT', 'DB_HOST', 'DB_PORT', 'DB_NAME', 'DB_USER', 'DB_PASSWORD', 'DB_SSL_MODE', 'DB_CONNECTION')
$original = @{}
foreach ($name in $names) {
    $original[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

function Assert-Equal {
    param([string]$Name, [object]$Expected, [object]$Actual)
    if ($Expected -cne $Actual) {
        throw "Assertion failed for $Name."
    }
}

function Write-TestEnvironment {
    param([string]$Path, [switch]$OmitSqlPassword)
    $lines = @(
        '# test credentials are synthetic'
        'MYSQL_HOST=mysql.example.invalid'
        'MYSQL_PORT=3306'
        'MYSQL_DATABASE=eurekabank'
        'MYSQL_USER=java_user'
        'MYSQL_PASSWORD=" Mysql;#=secret "'
        'MYSQL_SSL_MODE=REQUIRED'
        'SQLSERVER_HOST=sql.example.invalid'
        'SQLSERVER_PORT=1433'
        'SQLSERVER_DATABASE=EurekaBank'
        'SQLSERVER_USER=dotnet_user'
    )
    if (-not $OmitSqlPassword) {
        $lines += "SQLSERVER_PASSWORD='Sql; #= `"secret`"'"
    }
    Set-Content -LiteralPath $Path -Value $lines -Encoding utf8
}

New-Item -ItemType Directory -Path $tempRoot -Force | Out-Null
try {
    $envFile = Join-Path $tempRoot 'valid.env'
    Write-TestEnvironment -Path $envFile
    . $loader -EnvFilePath $envFile

    Assert-Equal -Name 'Java host mapping' -Expected 'mysql.example.invalid' -Actual $env:DB_HOST
    Assert-Equal -Name 'MySQL reachability host mapping' -Expected 'mysql.example.invalid' -Actual $env:MYSQL_HOST
    Assert-Equal -Name 'MySQL reachability port mapping' -Expected '3306' -Actual $env:MYSQL_PORT
    Assert-Equal -Name 'SQL Server reachability host mapping' -Expected 'sql.example.invalid' -Actual $env:SQLSERVER_HOST
    Assert-Equal -Name 'SQL Server reachability port mapping' -Expected '1433' -Actual $env:SQLSERVER_PORT
    Assert-Equal -Name 'Java password preservation' -Expected ' Mysql;#=secret ' -Actual $env:DB_PASSWORD
    Assert-Equal -Name 'Java TLS mapping' -Expected 'REQUIRED' -Actual $env:DB_SSL_MODE

    $sqlBuilder = New-Object System.Data.SqlClient.SqlConnectionStringBuilder $env:DB_CONNECTION
    Assert-Equal -Name 'SQL host mapping' -Expected 'tcp:sql.example.invalid,1433' -Actual $sqlBuilder['Data Source']
    Assert-Equal -Name 'SQL database mapping' -Expected 'EurekaBank' -Actual $sqlBuilder['Initial Catalog']
    Assert-Equal -Name 'SQL password escaping' -Expected 'Sql; #= "secret"' -Actual $sqlBuilder['Password']
    Assert-Equal -Name 'SQL encryption' -Expected $true -Actual $sqlBuilder['Encrypt']
    Assert-Equal -Name 'SQL certificate validation' -Expected $false -Actual $sqlBuilder['TrustServerCertificate']

    $missingFile = Join-Path $tempRoot 'missing.env'
    Write-TestEnvironment -Path $missingFile -OmitSqlPassword
    $env:DB_HOST = 'sentinel-host'
    $env:DB_CONNECTION = 'sentinel-connection'
    $missingError = $null
    try {
        . $loader -EnvFilePath $missingFile
    } catch {
        $missingError = $_.Exception.Message
    }
    if ($missingError -notmatch 'SQLSERVER_PASSWORD') {
        throw 'Missing required key did not produce a useful error.'
    }
    Assert-Equal -Name 'No partial update on invalid file' -Expected 'sentinel-host' -Actual $env:DB_HOST
    Assert-Equal -Name 'Connection not partially updated' -Expected 'sentinel-connection' -Actual $env:DB_CONNECTION

    Write-Output 'AWS environment loader checks passed.'
} finally {
    foreach ($name in $names) {
        [Environment]::SetEnvironmentVariable($name, $original[$name], 'Process')
    }
    Remove-Item -LiteralPath $tempRoot -Recurse -Force -ErrorAction SilentlyContinue
}
