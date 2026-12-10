using System.Globalization;
using System.Text.Json;

namespace CLIMOV_EurekaBank_REST_DOTNET_GR09.Mashup;

/*
 * Mashup EurekaBank (MAUI): modelos y contrato que implementa cada app (SOAP o REST).
 * Las páginas (MashupPages.cs) solo dependen de IMashupApi, así son iguales en ambas apps.
 */

public sealed class CuentaMashup
{
    public string Codigo { get; set; } = "";
    public string NombreCliente { get; set; } = "";
    public decimal Saldo { get; set; }
    public string Moneda { get; set; } = "";
    public string Estado { get; set; } = "";
    public override string ToString() => $"{Codigo} · {NombreCliente} · {Monedas.Dinero(Saldo, Moneda)}";
}

public sealed class Agencia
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

public sealed class CodigoQr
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

public sealed class ValidacionQr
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

public sealed class ResultadoPagoQr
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

public sealed class PagoQr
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

public sealed record Conversion(decimal ImporteOriginal, string MonedaOrigen, decimal ImporteConvertido, string MonedaDestino, decimal Tasa, string FechaTasa);

/// <summary>Operaciones del servidor EurekaBank que usa el mashup.</summary>
public interface IMashupApi
{
    Task<List<CuentaMashup>> Cuentas();
    Task<List<Agencia>> Agencias();
    Task<List<CodigoQr>> CodigosQr();
    Task<ValidacionQr> ValidarQr(string contenido);
    Task<ResultadoPagoQr> PagarQr(string cuentaOrigen, string token, decimal importe, string claveIdempotencia);
    Task<List<PagoQr>> PagosQr(string? cuenta);
}

public static class Monedas
{
    /// <summary>Código de moneda de EurekaBank → ISO 4217 (01 = Soles, 02 = Dólares).</summary>
    public static string Iso(string? moneda) => moneda switch { "01" => "PEN", "02" => "USD", _ => moneda ?? "" };
    public static string Nombre(string? moneda) => moneda switch { "01" => "Soles", "02" => "Dólares", _ => moneda ?? "" };
    public static string Dinero(decimal? monto, string? moneda) =>
        $"{(moneda == "01" ? "S/" : "$")} {(monto ?? 0).ToString("N2", CultureInfo.InvariantCulture)}";
    public static readonly string[] Destinos = ["USD", "PEN", "EUR", "GBP", "JPY", "MXN", "COP", "BRL", "CAD", "CHF"];
}

/// <summary>API pública Frankfurter (tasas de referencia del BCE y otros bancos centrales).</summary>
public static class Frankfurter
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(12) };

    public static async Task<Conversion> Convertir(decimal monto, string monedaCuenta, string destino)
    {
        var origen = Monedas.Iso(monedaCuenta);
        if (origen == destino) return new Conversion(monto, origen, monto, destino, 1, DateTime.Today.ToString("yyyy-MM-dd"));
        using var respuesta = await Http.GetAsync($"https://api.frankfurter.dev/v2/rates?base={origen}&quotes={destino}");
        if (!respuesta.IsSuccessStatusCode) throw new InvalidOperationException($"Frankfurter respondió HTTP {(int)respuesta.StatusCode}");
        using var json = JsonDocument.Parse(await respuesta.Content.ReadAsStringAsync());
        foreach (var fila in json.RootElement.EnumerateArray())
        {
            if (fila.GetProperty("quote").GetString() != destino) continue;
            var tasa = fila.GetProperty("rate").GetDecimal();
            return new Conversion(monto, origen, Math.Round(monto * tasa, 2), destino, tasa, fila.GetProperty("date").GetString() ?? "");
        }
        throw new InvalidOperationException($"Frankfurter no devolvió una tasa para {destino}");
    }
}
