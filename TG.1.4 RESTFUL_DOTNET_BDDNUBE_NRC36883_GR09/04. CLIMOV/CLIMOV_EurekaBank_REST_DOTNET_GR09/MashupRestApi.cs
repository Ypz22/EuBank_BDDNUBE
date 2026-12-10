using System.Net.Http.Json;
using System.Text.Json;
using CLIMOV_EurekaBank_REST_DOTNET_GR09.Mashup;

namespace CLIMOV_EurekaBank_REST_DOTNET_GR09;

/// <summary>
/// Mashup sobre la API REST .NET: GET /cuentas, /agencias, /qr, /qr/validar,
/// POST /qr/pagos (200 confirmado, 409 ya procesado, 400 rechazado) y GET /qr/pagos.
/// </summary>
internal sealed class MashupRestApi : IMashupApi
{
    public static readonly MashupRestApi Instancia = new();
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(20) };
    private static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web);
    private static string Base => BankApi.ServerBaseUrl;

    public async Task<List<CuentaMashup>> Cuentas() => await Http.GetFromJsonAsync<List<CuentaMashup>>($"{Base}/cuentas", Json) ?? [];
    public async Task<List<Agencia>> Agencias() => await Http.GetFromJsonAsync<List<Agencia>>($"{Base}/agencias", Json) ?? [];
    public async Task<List<CodigoQr>> CodigosQr() => await Http.GetFromJsonAsync<List<CodigoQr>>($"{Base}/qr", Json) ?? [];

    public async Task<ValidacionQr> ValidarQr(string contenido) =>
        await Http.GetFromJsonAsync<ValidacionQr>($"{Base}/qr/validar?token={Uri.EscapeDataString(contenido)}", Json)
        ?? new ValidacionQr { Codigo = -1, Mensaje = "Respuesta vacía del servidor" };

    public async Task<ResultadoPagoQr> PagarQr(string cuentaOrigen, string token, decimal importe, string claveIdempotencia)
    {
        using var respuesta = await Http.PostAsJsonAsync($"{Base}/qr/pagos", new { cuentaOrigen, token, importe, claveIdempotencia }, Json);
        // 400/409 traen { codigo: -1, mensaje } con el motivo del rechazo.
        var resultado = await respuesta.Content.ReadFromJsonAsync<ResultadoPagoQr>(Json);
        return resultado ?? throw new InvalidOperationException($"Error del servidor ({(int)respuesta.StatusCode}).");
    }

    public async Task<List<PagoQr>> PagosQr(string? cuenta)
    {
        var consulta = string.IsNullOrWhiteSpace(cuenta) ? "" : $"?cuenta={Uri.EscapeDataString(cuenta)}";
        return await Http.GetFromJsonAsync<List<PagoQr>>($"{Base}/qr/pagos{consulta}", Json) ?? [];
    }
}
