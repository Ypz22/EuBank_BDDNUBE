# Configurar AWS RDS para los cuatro proyectos

Esta guía conecta los dos proyectos Java a una instancia RDS for MySQL y los dos proyectos .NET a una instancia RDS for SQL Server. Cada pareja comparte su base de datos. No se guardan credenciales en los proyectos ni en Git.

## 1. Completar las credenciales locales

Si `.env.aws` todavía no existe, copia `.env.aws.example` como `.env.aws` y completa estos campos. Si ya existe y tiene valores, no vuelvas a copiar la plantilla encima:

| Campo | Valor |
| --- | --- |
| `MYSQL_HOST` | Endpoint DNS de RDS MySQL, sin `https://` y sin `:puerto` |
| `MYSQL_PORT` | Puerto de RDS MySQL, normalmente `3306` |
| `MYSQL_DATABASE` | `eurekabank` (el esquema SQL actual usa ese nombre) |
| `MYSQL_USER`, `MYSQL_PASSWORD` | Usuario y contraseña MySQL de RDS |
| `MYSQL_SSL_MODE` | Deja `REQUIRED` para cifrar la conexión |
| `SQLSERVER_HOST` | Endpoint DNS de RDS SQL Server, sin protocolo ni puerto |
| `SQLSERVER_PORT` | Puerto de RDS SQL Server, normalmente `1433` |
| `SQLSERVER_DATABASE` | `EurekaBank` (los scripts SQL actuales usan ese nombre) |
| `SQLSERVER_USER`, `SQLSERVER_PASSWORD` | Usuario y contraseña SQL Server de RDS |

Si una contraseña contiene `#`, `;`, `=`, espacios o comillas, escríbela entre comillas, por ejemplo `MYSQL_PASSWORD="mi;clave#privada"`. No compartas ni subas `.env.aws`: Git lo ignora.

## 2. Cargar valores en PowerShell

Abre PowerShell en la carpeta raíz y ejecuta:

```powershell
. .\Import-AwsDbEnv.ps1
```

El punto, un espacio y la ruta hacen que las variables queden en la sesión actual. Inicia los servidores desde esa misma ventana. Si Payara ya estaba iniciado, detén y reinicia el dominio desde esa sesión para que su proceso herede el nuevo entorno. Si usas NetBeans para administrarlo, ciérralo y vuelve a abrirlo desde esa sesión; una ventana ya abierta no recibe cambios de entorno.

Si PowerShell bloquea el script por su política de ejecución, abre una sesión temporal con `powershell.exe -NoProfile -ExecutionPolicy Bypass` y ejecuta ahí el comando anterior. El ajuste aplica a esa ventana, no cambia la política permanente del equipo.

El cargador publica `MYSQL_HOST`, `MYSQL_PORT`, `SQLSERVER_HOST` y `SQLSERVER_PORT` para las pruebas de red. Configura `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` y `DB_SSL_MODE` para Java. También construye `DB_CONNECTION` para .NET con `Encrypt=True` y `TrustServerCertificate=False`; así se valida el certificado del servidor.

## 3. Permitir acceso seguro en AWS

Para conectar desde tu computadora, el grupo de seguridad de cada RDS debe permitir conexiones entrantes desde tu IP pública actual al puerto de su motor (3306 para MySQL y 1433 para SQL Server). No abras esos puertos a `0.0.0.0/0`. La instancia debe aceptar conexiones desde fuera de la VPC si no usas VPN, túnel o una máquina dentro de AWS. Revisa las opciones de conectividad de [RDS MySQL](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/USER_ConnectToInstance.html).

MySQL usa el modo TLS `REQUIRED`, que cifra el canal. Para validar también que el certificado corresponde al endpoint, Connector/J permite `VERIFY_IDENTITY`; requiere configurar la CA de RDS en el truststore de Java. SQL Server queda cifrado y con validación de certificado. Si aparece un error de confianza, instala/configura la CA de RDS siguiendo [TLS para conexiones MySQL](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/securing-mysql-connections.html) y [TLS para conexiones SQL Server](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/SQLServer.Concepts.General.SSL.Using.html). No desactives la validación del certificado para ocultar ese error.

Antes de iniciar las aplicaciones, puedes revisar que los puertos respondan:

```powershell
Test-NetConnection $env:MYSQL_HOST -Port $env:MYSQL_PORT
Test-NetConnection $env:SQLSERVER_HOST -Port $env:SQLSERVER_PORT
```

En ambos resultados, `TcpTestSucceeded` debe ser `True`. Un resultado falso normalmente indica endpoint, puerto, IP autorizada o conectividad de la instancia.

## 4. Crear e inicializar los esquemas

### MySQL compartido por SOAP Java y REST Java

La base debe llamarse `eurekabank`. Crea la base vacía si aún no existe y ejecuta, en este orden, usando MySQL Workbench u otro cliente conectado a RDS con el usuario indicado:

1. `TG.1.1 SOAP_JAVA_BDDNUBE_NRC36883_GR09/03. DBB/mysql/init/01-eurekabank-schema.sql`
2. `TG.1.1 SOAP_JAVA_BDDNUBE_NRC36883_GR09/03. DBB/mysql/init/02-eurekabank-data.sql`
3. `TG.1.3 RESTFUL_JAVA_BDDNUBE_NRC36883_GR09/03. DBB/mysql/migrations/20261031-movimiento-orden-global.sql`

La migración agrega `Movimiento.id_movimiento`, requerido por REST, después de que los datos de ejemplo SOAP estén cargados. El archivo de datos REST inserta movimientos sin enumerar columnas y no corresponde usarlo con la columna global añadida. Si ya inicializaste la base con los scripts SOAP, aplica solo esa migración una vez. No vuelvas a cargar los datos de ejemplo si ya existen.

### SQL Server compartido por SOAP .NET y REST .NET

La base debe llamarse `EurekaBank`. Conéctate a RDS SQL Server con SQL Server Management Studio (SSMS) y ejecuta el script:

`TG.1.2 SOAP_DOTNET_BDDNUBE_NRC36883_GR09/03. DBB/sqlserver/eurekabank.sql`

El script crea el esquema y carga los datos de ejemplo; también es el esquema que usa REST .NET. Si tu usuario de RDS no puede crear la base, créala primero desde una cuenta con permisos y ejecuta el script conectado a `EurekaBank`.

## 5. Iniciar cada servidor

Mantén cargadas las variables con el comando de la sección 2. Los comandos se ejecutan desde la raíz del repositorio.

| Proyecto | Inicio |
| --- | --- |
| SOAP Java | Construye el WAR actualizado con `mvn -f "TG.1.1 SOAP_JAVA_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EurekaBank_SOAPJAVA_GR09/pom.xml" clean package` o usa **Clean and Build** en NetBeans para ese módulo; despliega `TG.1.1 SOAP_JAVA_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EurekaBank_SOAPJAVA_GR09/target/WS_EurekaBank_SOAPJAVA_GR09.war` en Payara. |
| SOAP .NET | `dotnet run --project "TG.1.2 SOAP_DOTNET_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EuBank_SOAPDOTNET_GR09/WS_EuBank_SOAPDOTNET_GR09.csproj"` |
| REST Java | Construye el WAR actualizado con `mvn -f "TG.1.3 RESTFUL_JAVA_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EurekaBank_RESTJAVA_GR09/pom.xml" clean package` o usa **Clean and Build** en NetBeans para ese módulo; despliega `TG.1.3 RESTFUL_JAVA_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EurekaBank_RESTJAVA_GR09/target/WS_EurekaBank_RESTJAVA_GR09.war` en Payara. |
| REST .NET | `dotnet run --project "TG.1.4 RESTFUL_DOTNET_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EuBank_RESTDOTNET_GR09/WS_EuBank_REST_DOTNET_GR09.csproj" --urls http://localhost:9090` |

Los comandos específicos de clientes y ejecución local están en el README de cada proyecto. Para una comprobación inicial, usa inicio de sesión y consultas de cuentas/movimientos. Evita operaciones que escriben en la base hasta confirmar que la conexión y los datos de prueba son correctos.

## Referencias AWS

- [Conectarse a una instancia RDS MySQL](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/USER_ConnectToInstance.html)
- [Cifrar conexiones a RDS MySQL](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/securing-mysql-connections.html)
- [Usar TLS con RDS SQL Server](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/SQLServer.Concepts.General.SSL.Using.html)

Desde PowerShell, copia la plantilla solo cuando todavía no tengas un `.env.aws`: `if (-not (Test-Path .env.aws)) { Copy-Item .env.aws.example .env.aws }`. El archivo `.env.aws` ya está creado en la raíz de este proyecto como plantilla local; solo falta completar sus valores.
