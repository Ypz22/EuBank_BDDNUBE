# EurekaBank SOAP .NET

Servidor SOAP 1.1 y clientes .NET de consola, web, escritorio y móvil. Las interfaces y operaciones se conservan; la persistencia usa Microsoft SQL Server.

## Base de datos

Requisitos: SQL Server en ejecución, `sqlcmd` y .NET 10. El servidor local predeterminado se conecta a `localhost`, base `EurekaBank`, mediante autenticación integrada de Windows.

Desde la raíz del repositorio, ejecuta:

```powershell
sqlcmd -S localhost -E -b -i "TG.1.2 SOAP_DOTNET_BDDNUBE_NRC36883_GR09/03. DBB/sqlserver/eurekabank.sql"
```

El script crea la base si hace falta, define las tablas e índices, y carga las filas de ejemplo una sola vez. Si usas otra instancia o autenticación SQL, configura `DB_CONNECTION` antes de iniciar el servidor:

```powershell
$env:DB_CONNECTION = "Server=localhost;Database=EurekaBank;User ID=USUARIO;Password=CLAVE;Encrypt=True;TrustServerCertificate=True"
```

## Iniciar el servidor y los clientes

Servidor SOAP (escucha en `http://localhost:9091`):

```powershell
dotnet run --project "04. SERVIDOR/WS_EuBank_SOAPDOTNET_GR09/WS_EuBank_SOAPDOTNET_GR09.csproj"
```

- WSDL de autenticación: `http://localhost:9091/Services/LoginService.svc?wsdl`
- WSDL de cuentas y movimientos: `http://localhost:9091/Services/MovimientosService.svc?wsdl`

En terminales separadas:

```powershell
dotnet run --project "04. CLICON/CLICON_EuBank_SOAP_DOTNET_GR09/CLICON_EuBank_SOAP_DOTNET_GR09.csproj"
dotnet run --project "04. CLIWEB/CLIWEB_EuBank_SOAP_DOTNET_GR09/CLIWEB_EuBank_SOAP_DOTNET_GR09.csproj"
dotnet run --project "04. CLIESC/CLIESC_EuBank_SOAP_DOTNET_GR09/CLIESC_EuBank_SOAP_DOTNET_GR09.csproj"
```

La web abre en `http://localhost:8092`. El cliente móvil requiere el workload MAUI; en Android Emulator, el servidor anfitrión se alcanza por `10.0.2.2:9091`.

Los clientes permiten iniciar sesión, consultar cuentas y movimientos, y registrar depósitos, retiros y transferencias. Las transferencias se confirman dentro de una transacción SQL Server.

## Configuracion de AWS RDS

Consulta la [guia compartida de AWS](../AWS-DATABASE-SETUP.md) para configurar .env.aws, cargar credenciales en PowerShell e inicializar la base de datos compartida.

Para este proyecto SQL Server, el script acepta el nombre configurado en `SQLSERVER_DATABASE`. Desde la raíz de esta carpeta, carga `.env.aws` y ejecuta el script solo si la base todavía no tiene las tablas de EurekaBank:

```powershell
. ..\Import-AwsDbEnv.ps1
Test-NetConnection $env:SQLSERVER_HOST -Port ([int]$env:SQLSERVER_PORT) -InformationLevel Quiet
$env:SQLCMDPASSWORD = $env:SQLSERVER_PASSWORD
sqlcmd -S "tcp:$($env:SQLSERVER_HOST),$($env:SQLSERVER_PORT)" -U $env:SQLSERVER_USER -d master -v "DatabaseName=$($env:SQLSERVER_DATABASE)" -i "03. DBB\sqlserver\eurekabank.sql" -b
Remove-Item Env:SQLCMDPASSWORD
```

El script conserva `EurekaBank` como nombre predeterminado para el entorno local. En AWS se conecta a `$env:SQLSERVER_DATABASE`; no ejecutes la carga inicial una segunda vez si ya tiene datos.
