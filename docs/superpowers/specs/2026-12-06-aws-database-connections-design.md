# Diseño: conexiones de EurekaBank a bases AWS

## Intención

Configurar los cuatro proyectos para que los servidores Java SOAP y REST compartan una base AWS MySQL, y los servidores .NET SOAP y REST compartan una base AWS SQL Server. Las credenciales se mantienen fuera del código y los clientes siguen consumiendo sus servidores de aplicación.

## Alcance

- Guardar los dos juegos de credenciales en un archivo local `.env.aws` en la raíz de la copia, junto a una plantilla `.env.aws.example` sin secretos.
- Agregar un script PowerShell que lea `.env.aws` y asigne `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` y `DB_SSL_MODE` para Java, además de construir `DB_CONNECTION` para .NET.
- Java SOAP y REST conservarán las variables de entorno que ya consumen; .NET SOAP y REST conservarán `DB_CONNECTION`.
- Agregar una guía en la raíz con instrucciones para rellenar `.env.aws`, cargarlo antes de ejecutar los servidores, requisitos de red de AWS y rutas de los esquemas SQL.
- Ignorar `.env.aws` en Git y permitir versionar solo la plantilla.
- Compartir una base por motor entre ambos proyectos del mismo stack: MySQL para Java y SQL Server para .NET.
- No guardar valores reales de contraseña en archivos versionados ni cambiar lógica bancaria o contratos SOAP/REST.

## Enfoques considerados

1. **`.env.aws` más cargador PowerShell (elegido):** deja los secretos en un archivo local ignorado y reutiliza las variables de entorno que los servidores ya leen. Evita bibliotecas dotenv y no altera cómo se despliegan los WAR de Payara.
2. **Variables de entorno escritas a mano en cada terminal:** no guarda secretos en archivos, pero obliga a volver a ingresarlos para las distintas ejecuciones.
3. **Credenciales en código/configuración versionada:** descartado porque expone contraseñas y obliga a editarlas en varios lugares.

## Configuración y base de datos

- La conexión Java habilitará el modo TLS mediante `DB_SSL_MODE`; los proyectos conservarán `DISABLED` como valor predeterminado local y el cargador establecerá `REQUIRED` para cifrar conexiones a AWS.
- La cadena SQL Server usará el endpoint, puerto, base, usuario y contraseña RDS, con `Encrypt=True` y validación del certificado habilitada.
- El esquema MySQL compartido debe incluir `Movimiento.id_movimiento`, requerido por REST Java. Para una base nueva se inicializará primero el esquema y datos SOAP y luego se aplicará una sola vez `20261031-movimiento-orden-global.sql`; el archivo de datos REST no es compatible con esa columna autoincremental añadida.
- Los proyectos .NET compartirán el esquema SQL Server incluido en sus directorios `03. DBB/sqlserver`.
- La guía indicará que RDS permita el puerto del motor desde la IP pública del equipo y recomendará limitar la regla de seguridad a esa IP.

## Verificación prevista

Revisar las variables y los ejemplos contra los cuatro puntos de entrada de servidor, confirmar los requisitos de esquema y comprobar que no se hayan agregado secretos reales. Una conexión real requiere los endpoints y accesos AWS del usuario; no se incluirán en este diseño.
