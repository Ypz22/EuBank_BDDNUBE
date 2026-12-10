using System.Globalization;
using System.Text.RegularExpressions;
using Microsoft.Data.SqlClient;

namespace WS_EuBank_SOAPDOTNET_GR09;

/// <summary>Mashup EurekaBank: agencias (mapa), códigos QR y pagos QR sobre SQL Server.</summary>
public sealed partial class MashupRepository(string connectionString)
{
    public const string PrefijoQr = "EUREKABANK|PAY|";
    private const string EmployeeCode = "0001";
    private const decimal ImporteMaximo = 9999999999.99m;
    private const string Formato = "yyyy-MM-dd HH:mm:ss";

    private SqlConnection Open() => new(connectionString);

    /// <summary>Agencias activas con coordenadas válidas.</summary>
    public async Task<List<AgenciaData>> AgenciasAsync(CancellationToken ct = default)
    {
        const string sql = """
            SELECT chr_agencodigo, vch_agennombre, vch_agendireccion, vch_agenciudad, vch_agentelefono,
                   vch_agenhorario, vch_agenservicios, dec_agenlatitud, dec_agenlongitud
            FROM dbo.Agencia
            WHERE vch_agenestado = 'ACTIVO'
              AND dec_agenlatitud BETWEEN -90 AND 90 AND dec_agenlongitud BETWEEN -180 AND 180
            ORDER BY chr_agencodigo
            """;
        await using var connection = Open();
        await connection.OpenAsync(ct);
        await using var command = new SqlCommand(sql, connection);
        await using var reader = await command.ExecuteReaderAsync(ct);
        var list = new List<AgenciaData>();
        while (await reader.ReadAsync(ct))
            list.Add(new AgenciaData
            {
                Codigo = reader.GetString(0).Trim(),
                Nombre = reader.GetString(1),
                Direccion = reader.GetString(2),
                Ciudad = reader.GetString(3),
                Telefono = Text(reader, 4),
                Horario = Text(reader, 5),
                Servicios = Text(reader, 6),
                Latitud = (double)reader.GetDecimal(7),
                Longitud = (double)reader.GetDecimal(8)
            });
        return list;
    }

    /// <summary>Todos los códigos QR, indicando cuáles están vigentes para pagar.</summary>
    public async Task<List<CodigoQRData>> CodigosQrAsync(CancellationToken ct = default)
    {
        await using var connection = Open();
        await connection.OpenAsync(ct);
        await using var command = new SqlCommand(SelectQr + " ORDER BY e.vch_estanombre, q.int_qrcodigo", connection);
        await using var reader = await command.ExecuteReaderAsync(ct);
        var list = new List<CodigoQRData>();
        while (await reader.ReadAsync(ct))
        {
            var qr = QrInfo.Read(reader);
            list.Add(new CodigoQRData
            {
                Token = qr.Token,
                Estado = qr.Estado,
                Vigente = qr.MotivoNoVigente() is null,
                FechaExpiracion = qr.Expiracion?.ToString(Formato, CultureInfo.InvariantCulture),
                Establecimiento = qr.Establecimiento,
                Ruc = qr.Ruc,
                Direccion = qr.Direccion,
                CuentaReceptora = qr.CuentaReceptora,
                Moneda = qr.Moneda
            });
        }
        return list;
    }

    /// <summary>Valida el contenido leído del QR y devuelve a quién se va a pagar.</summary>
    public async Task<ValidacionQR> ValidarQrAsync(string? contenido, CancellationToken ct = default)
    {
        var token = NormalizarToken(contenido);
        if (token is null) return new ValidacionQR { Codigo = -1, Mensaje = "Este código QR no es de EurekaBank", Token = contenido };

        await using var connection = Open();
        await connection.OpenAsync(ct);
        var qr = await FindQrAsync(connection, null, token, ct);
        var motivo = qr is null ? "Código QR no encontrado" : qr.MotivoNoVigente();
        if (motivo is not null) return new ValidacionQR { Codigo = -1, Mensaje = motivo, Token = token };
        return new ValidacionQR
        {
            Codigo = 1, Mensaje = "Código QR válido", Token = token, Establecimiento = qr!.Establecimiento,
            Ruc = qr.Ruc, Direccion = qr.Direccion, CuentaReceptora = qr.CuentaReceptora, Moneda = qr.Moneda
        };
    }

    /// <summary>
    /// Paga al establecimiento del QR: debita la cuenta de origen, acredita la del comercio y registra
    /// el pago en una sola transacción. La clave de idempotencia evita cobrar dos veces.
    /// </summary>
    public async Task<ResultadoPagoQR> PagarQrAsync(string? cuentaOrigen, string? contenido, decimal importe,
        string? claveIdempotencia, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(cuentaOrigen)) return Error("Seleccione la cuenta de origen");
        var token = NormalizarToken(contenido);
        if (token is null) return Error("Este código QR no es de EurekaBank");
        if (importe <= 0 || importe > ImporteMaximo || decimal.Round(importe, 2) != importe)
            return Error("Ingrese un importe mayor que cero con hasta dos decimales");
        var clave = string.IsNullOrWhiteSpace(claveIdempotencia) ? Guid.NewGuid().ToString() : claveIdempotencia.Trim();
        if (clave.Length > 64) return Error("La clave de idempotencia no puede superar 64 caracteres");
        var origen = cuentaOrigen.Trim();

        await using var connection = Open();
        await connection.OpenAsync(ct);
        await using var transaction = (SqlTransaction)await connection.BeginTransactionAsync(ct);
        try
        {
            await using (var existe = new SqlCommand("SELECT 1 FROM dbo.PagoQR WHERE vch_pagoclave=@clave", connection, transaction))
            {
                existe.Parameters.AddWithValue("@clave", clave);
                if (await existe.ExecuteScalarAsync(ct) is not null) throw new PagoDuplicadoException();
            }

            var qr = await FindQrAsync(connection, transaction, token, ct);
            var motivo = qr is null ? "Código QR no encontrado" : qr.MotivoNoVigente();
            if (motivo is not null) throw new InvalidOperationException(motivo);
            if (origen == qr!.CuentaReceptora) throw new InvalidOperationException("La cuenta de origen no puede ser la del comercio");

            // Bloquea ambas cuentas en orden para evitar bloqueos cruzados entre pagos simultáneos.
            var ordenadas = new[] { origen, qr.CuentaReceptora }.OrderBy(c => c, StringComparer.Ordinal).ToArray();
            var bloqueadas = new Dictionary<string, (string Moneda, string Estado, decimal Saldo)>();
            foreach (var cuenta in ordenadas)
                if (await LockAccountAsync(connection, transaction, cuenta, ct) is { } datos) bloqueadas[cuenta] = datos;
            if (!bloqueadas.TryGetValue(origen, out var cuentaOrigenDatos))
                throw new InvalidOperationException($"La cuenta {origen} no existe");
            if (cuentaOrigenDatos.Estado != "ACTIVO") throw new InvalidOperationException($"La cuenta {origen} no está activa");
            if (cuentaOrigenDatos.Moneda != qr.Moneda) throw new InvalidOperationException("La moneda de la cuenta no coincide con la del comercio");
            if (cuentaOrigenDatos.Saldo < importe) throw new InvalidOperationException($"Saldo insuficiente en la cuenta {origen}");

            await MoveAsync(connection, transaction, origen, importe, false, qr.CuentaReceptora, ct);
            await MoveAsync(connection, transaction, qr.CuentaReceptora, importe, true, origen, ct);

            var referencia = "EB-" + Guid.NewGuid().ToString().ToUpperInvariant();
            var ahora = DateTime.Now;
            ahora = ahora.AddTicks(-(ahora.Ticks % TimeSpan.TicksPerSecond));
            await using (var insert = new SqlCommand("""
                INSERT INTO dbo.PagoQR (vch_pagoreferencia, chr_cuencodigo, chr_estacodigo, int_qrcodigo, dec_pagoimporte,
                                        chr_monecodigo, vch_pagoestado, vch_pagoclave, dtt_pagofecha, chr_emplcodigo)
                VALUES (@referencia, @origen, @establecimiento, @qr, @importe, @moneda, 'CONFIRMADO', @clave, @fecha, @empleado)
                """, connection, transaction))
            {
                insert.Parameters.AddWithValue("@referencia", referencia);
                insert.Parameters.AddWithValue("@origen", origen);
                insert.Parameters.AddWithValue("@establecimiento", qr.CodigoEstablecimiento);
                insert.Parameters.AddWithValue("@qr", qr.Id);
                insert.Parameters.AddWithValue("@importe", importe);
                insert.Parameters.AddWithValue("@moneda", qr.Moneda);
                insert.Parameters.AddWithValue("@clave", clave);
                insert.Parameters.AddWithValue("@fecha", ahora);
                insert.Parameters.AddWithValue("@empleado", EmployeeCode);
                await insert.ExecuteNonQueryAsync(ct);
            }
            await transaction.CommitAsync(ct);
            return new ResultadoPagoQR
            {
                Codigo = 1, Mensaje = "Pago realizado correctamente", Referencia = referencia,
                Fecha = ahora.ToString(Formato, CultureInfo.InvariantCulture), CuentaOrigen = origen,
                Establecimiento = qr.Establecimiento, Ruc = qr.Ruc, Importe = importe, Moneda = qr.Moneda
            };
        }
        catch (Exception ex)
        {
            await transaction.RollbackAsync(CancellationToken.None);
            // 2627/2601: la restricción UNIQUE de la clave rechazó un pago simultáneo con la misma clave.
            var duplicado = ex is PagoDuplicadoException || ex is SqlException { Number: 2627 or 2601 };
            return Error(duplicado ? MensajeDuplicado : ex.Message);
        }
    }

    public const string MensajeDuplicado = "La solicitud ya fue procesada";

    /// <summary>Pagos QR; con cuenta, solo los que hizo o recibió esa cuenta.</summary>
    public async Task<List<PagoQRData>> PagosQrAsync(string? cuenta, CancellationToken ct = default)
    {
        var filtrar = !string.IsNullOrWhiteSpace(cuenta);
        var sql = """
            SELECT p.vch_pagoreferencia, p.dtt_pagofecha, p.chr_cuencodigo,
                   CONCAT(cl.vch_cliepaterno, ' ', cl.vch_cliematerno, ', ', cl.vch_clienombre),
                   e.vch_estanombre, e.chr_estaruc, e.chr_cuencodigo, p.dec_pagoimporte, p.chr_monecodigo, p.vch_pagoestado
            FROM dbo.PagoQR p
            JOIN dbo.Establecimiento e ON e.chr_estacodigo = p.chr_estacodigo
            JOIN dbo.Cuenta c ON c.chr_cuencodigo = p.chr_cuencodigo
            JOIN dbo.Cliente cl ON cl.chr_cliecodigo = c.chr_cliecodigo
            """ + (filtrar ? " WHERE p.chr_cuencodigo = @cuenta OR e.chr_cuencodigo = @cuenta" : "")
            + " ORDER BY p.dtt_pagofecha DESC, p.int_pagocodigo DESC";
        await using var connection = Open();
        await connection.OpenAsync(ct);
        await using var command = new SqlCommand(sql, connection);
        if (filtrar) command.Parameters.AddWithValue("@cuenta", cuenta!.Trim());
        await using var reader = await command.ExecuteReaderAsync(ct);
        var list = new List<PagoQRData>();
        while (await reader.ReadAsync(ct))
            list.Add(new PagoQRData
            {
                Referencia = reader.GetString(0),
                Fecha = reader.GetDateTime(1).ToString(Formato, CultureInfo.InvariantCulture),
                CuentaOrigen = reader.GetString(2).Trim(),
                NombreCliente = reader.GetString(3),
                Establecimiento = reader.GetString(4),
                Ruc = reader.GetString(5).Trim(),
                CuentaReceptora = reader.GetString(6).Trim(),
                Importe = reader.GetDecimal(7),
                Moneda = reader.GetString(8).Trim(),
                Estado = reader.GetString(9)
            });
        return list;
    }

    /// <summary>
    /// Acepta el contenido del QR (EUREKABANK|PAY|token), un enlace con ?token= o el token solo.
    /// Devuelve el token en minúsculas, o null si no tiene formato de UUID.
    /// </summary>
    public static string? NormalizarToken(string? contenido)
    {
        if (string.IsNullOrWhiteSpace(contenido)) return null;
        var texto = contenido.Trim();
        if (texto.StartsWith(PrefijoQr, StringComparison.OrdinalIgnoreCase)) texto = texto[PrefijoQr.Length..];
        else if (texto.IndexOf("token=", StringComparison.Ordinal) is var i and >= 0)
            texto = Uri.UnescapeDataString(texto[(i + 6)..].Split('&', '#')[0]);
        texto = texto.Trim().ToLowerInvariant();
        return TokenRegex().IsMatch(texto) ? texto : null;
    }

    [GeneratedRegex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")]
    private static partial Regex TokenRegex();

    // ------------------------------------------------------------------ apoyo

    private const string SelectQr = """
        SELECT q.int_qrcodigo, q.vch_qrtoken, q.vch_qrestado, q.dtt_qrexpiracion,
               CASE WHEN q.dtt_qrexpiracion IS NOT NULL AND q.dtt_qrexpiracion <= SYSDATETIME() THEN 1 ELSE 0 END,
               e.chr_estacodigo, e.vch_estanombre, e.chr_estaruc, e.vch_estadireccion, e.vch_estaestado,
               e.chr_cuencodigo, c.chr_monecodigo
        FROM dbo.CodigoQR q
        JOIN dbo.Establecimiento e ON e.chr_estacodigo = q.chr_estacodigo
        JOIN dbo.Cuenta c ON c.chr_cuencodigo = e.chr_cuencodigo
        """;

    private static async Task<QrInfo?> FindQrAsync(SqlConnection connection, SqlTransaction? transaction, string token, CancellationToken ct)
    {
        var sql = transaction is null
            ? SelectQr + " WHERE q.vch_qrtoken = @token"
            : SelectQr.Replace("FROM dbo.CodigoQR q", "FROM dbo.CodigoQR q WITH (UPDLOCK, ROWLOCK)") + " WHERE q.vch_qrtoken = @token";
        await using var command = new SqlCommand(sql, connection, transaction);
        command.Parameters.AddWithValue("@token", token);
        await using var reader = await command.ExecuteReaderAsync(ct);
        return await reader.ReadAsync(ct) ? QrInfo.Read(reader) : null;
    }

    private static async Task<(string Moneda, string Estado, decimal Saldo)?> LockAccountAsync(
        SqlConnection connection, SqlTransaction transaction, string account, CancellationToken ct)
    {
        await using var command = new SqlCommand(
            "SELECT chr_monecodigo, vch_cuenestado, dec_cuensaldo FROM dbo.Cuenta WITH (UPDLOCK, ROWLOCK, HOLDLOCK) WHERE chr_cuencodigo=@code",
            connection, transaction);
        command.Parameters.AddWithValue("@code", account);
        await using var reader = await command.ExecuteReaderAsync(ct);
        return await reader.ReadAsync(ct) ? (reader.GetString(0).Trim(), reader.GetString(1), reader.GetDecimal(2)) : null;
    }

    /// <summary>Igual que una transferencia: 009 (salida) en origen y 008 (ingreso) en el comercio.</summary>
    private static async Task MoveAsync(SqlConnection connection, SqlTransaction transaction, string account,
        decimal amount, bool incoming, string reference, CancellationToken ct)
    {
        await using var select = new SqlCommand(
            "SELECT dec_cuensaldo, int_cuencontmov, vch_cuenestado FROM dbo.Cuenta WITH (UPDLOCK, ROWLOCK, HOLDLOCK) WHERE chr_cuencodigo=@code",
            connection, transaction);
        select.Parameters.AddWithValue("@code", account);
        await using var reader = await select.ExecuteReaderAsync(ct);
        if (!await reader.ReadAsync(ct)) throw new InvalidOperationException($"La cuenta {account} no existe");
        var balance = reader.GetDecimal(0);
        var count = reader.GetInt32(1);
        var active = reader.GetString(2) == "ACTIVO";
        await reader.CloseAsync();
        if (!active) throw new InvalidOperationException($"La cuenta {account} no está activa");
        if (!incoming && balance < amount) throw new InvalidOperationException($"Saldo insuficiente en la cuenta {account}");

        await using (var update = new SqlCommand(
            "UPDATE dbo.Cuenta SET dec_cuensaldo=@balance, int_cuencontmov=@count WHERE chr_cuencodigo=@code",
            connection, transaction))
        {
            update.Parameters.AddWithValue("@balance", balance + (incoming ? amount : -amount));
            update.Parameters.AddWithValue("@count", count + 1);
            update.Parameters.AddWithValue("@code", account);
            await update.ExecuteNonQueryAsync(ct);
        }
        await using var insert = new SqlCommand("""
            INSERT INTO dbo.Movimiento(chr_cuencodigo,int_movinumero,dtt_movifecha,chr_emplcodigo,chr_tipocodigo,dec_moviimporte,chr_cuenreferencia)
            SELECT @code, COALESCE(MAX(int_movinumero),0)+1, CONVERT(date, GETDATE()), @employee, @type, @amount, @reference
            FROM dbo.Movimiento WHERE chr_cuencodigo=@code
            """, connection, transaction);
        insert.Parameters.AddWithValue("@code", account);
        insert.Parameters.AddWithValue("@employee", EmployeeCode);
        insert.Parameters.AddWithValue("@type", incoming ? "008" : "009");
        insert.Parameters.AddWithValue("@amount", amount);
        insert.Parameters.AddWithValue("@reference", reference);
        await insert.ExecuteNonQueryAsync(ct);
    }

    private static string? Text(SqlDataReader reader, int index) => reader.IsDBNull(index) ? null : reader.GetString(index);
    private static ResultadoPagoQR Error(string? mensaje) =>
        new() { Codigo = -1, Mensaje = string.IsNullOrWhiteSpace(mensaje) ? "No se pudo procesar el pago" : mensaje };

    private sealed class PagoDuplicadoException() : Exception(MensajeDuplicado);

    private sealed record QrInfo(int Id, string Token, string Estado, DateTime? Expiracion, bool Expirado,
        string CodigoEstablecimiento, string Establecimiento, string Ruc, string? Direccion, string EstadoEstablecimiento,
        string CuentaReceptora, string Moneda)
    {
        public static QrInfo Read(SqlDataReader r) => new(r.GetInt32(0), r.GetString(1), r.GetString(2),
            r.IsDBNull(3) ? null : r.GetDateTime(3), r.GetInt32(4) == 1, r.GetString(5).Trim(), r.GetString(6),
            r.GetString(7).Trim(), r.IsDBNull(8) ? null : r.GetString(8), r.GetString(9), r.GetString(10).Trim(), r.GetString(11).Trim());

        /// <summary>null si el QR se puede usar; si no, el motivo para el usuario.</summary>
        public string? MotivoNoVigente() =>
            Estado != "ACTIVO" ? "Código QR inactivo"
            : Expirado ? "Código QR expirado"
            : EstadoEstablecimiento != "ACTIVO" ? "Establecimiento inactivo"
            : null;
    }
}

public sealed class AgenciaData
{
    public string Codigo { get; set; } = "";
    public string Nombre { get; set; } = "";
    public string Direccion { get; set; } = "";
    public string Ciudad { get; set; } = "";
    public string? Telefono { get; set; }
    public string? Horario { get; set; }
    public string? Servicios { get; set; }
    public double Latitud { get; set; }
    public double Longitud { get; set; }
}

public sealed class CodigoQRData
{
    public string Token { get; set; } = "";
    public string Estado { get; set; } = "";
    public bool Vigente { get; set; }
    public string? FechaExpiracion { get; set; }
    public string Establecimiento { get; set; } = "";
    public string Ruc { get; set; } = "";
    public string? Direccion { get; set; }
    public string CuentaReceptora { get; set; } = "";
    public string Moneda { get; set; } = "";
}

public sealed class ValidacionQR
{
    public int Codigo { get; set; }
    public string Mensaje { get; set; } = "";
    public string? Token { get; set; }
    public string? Establecimiento { get; set; }
    public string? Ruc { get; set; }
    public string? Direccion { get; set; }
    public string? CuentaReceptora { get; set; }
    public string? Moneda { get; set; }
}

public sealed class ResultadoPagoQR
{
    public int Codigo { get; set; }
    public string Mensaje { get; set; } = "";
    public string? Referencia { get; set; }
    public string? Fecha { get; set; }
    public string? CuentaOrigen { get; set; }
    public string? Establecimiento { get; set; }
    public string? Ruc { get; set; }
    public decimal? Importe { get; set; }
    public string? Moneda { get; set; }
}

public sealed class PagoQRData
{
    public string Referencia { get; set; } = "";
    public string Fecha { get; set; } = "";
    public string CuentaOrigen { get; set; } = "";
    public string NombreCliente { get; set; } = "";
    public string Establecimiento { get; set; } = "";
    public string Ruc { get; set; } = "";
    public string CuentaReceptora { get; set; } = "";
    public decimal Importe { get; set; }
    public string Moneda { get; set; } = "";
    public string Estado { get; set; } = "";
}
