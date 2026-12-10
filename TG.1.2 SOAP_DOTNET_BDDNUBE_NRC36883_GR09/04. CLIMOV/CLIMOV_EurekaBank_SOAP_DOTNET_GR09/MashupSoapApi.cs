using System.Globalization;
using System.Xml.Linq;
using CLIMOV_EurekaBank_SOAP_DOTNET_GR09.Mashup;

namespace CLIMOV_EurekaBank_SOAP_DOTNET_GR09;

/// <summary>
/// Mashup sobre MovimientosService.svc (SOAP .NET): GetDatosCuentas, GetAgencias, GetCodigosQR,
/// ValidarQR, PagarQR y GetPagosQR.
/// </summary>
internal sealed class MashupSoapApi : IMashupApi
{
    public static readonly MashupSoapApi Instancia = new();
    private const string Ns = SoapTransport.MovementsNamespace;

    private static Task<XElement> Llamar(string operacion, params (string Nombre, string Valor)[] parametros) =>
        SoapTransport.CallAsync("MovimientosService.svc", Ns, "IMovimientosService", operacion,
            parametros.Select(p => SoapTransport.Argument(Ns, p.Nombre, p.Valor)).ToArray());

    private static string? Opcional(XElement item, string nombre) =>
        SoapTransport.Text(item, nombre) is { Length: > 0 } texto ? texto : null;

    public async Task<List<CuentaMashup>> Cuentas() => (await BankApi.Accounts()).Select(c => new CuentaMashup
    {
        Codigo = c.Codigo, NombreCliente = c.NombreCliente, Saldo = c.Saldo, Moneda = c.Moneda, Estado = c.Estado
    }).ToList();

    public async Task<List<Agencia>> Agencias() =>
        SoapTransport.Items(await Llamar("GetAgencias"), "GetAgenciasResult", "AgenciaData").Select(i => new Agencia
        {
            Codigo = SoapTransport.Text(i, "Codigo"), Nombre = SoapTransport.Text(i, "Nombre"),
            Direccion = SoapTransport.Text(i, "Direccion"), Ciudad = SoapTransport.Text(i, "Ciudad"),
            Telefono = Opcional(i, "Telefono"), Horario = Opcional(i, "Horario"), Servicios = Opcional(i, "Servicios"),
            Latitud = (double)SoapTransport.Decimal(i, "Latitud"), Longitud = (double)SoapTransport.Decimal(i, "Longitud")
        }).ToList();

    public async Task<List<CodigoQr>> CodigosQr() =>
        SoapTransport.Items(await Llamar("GetCodigosQR"), "GetCodigosQRResult", "CodigoQRData").Select(i => new CodigoQr
        {
            Token = SoapTransport.Text(i, "Token"), Estado = SoapTransport.Text(i, "Estado"),
            Vigente = SoapTransport.Text(i, "Vigente") == "true", FechaExpiracion = Opcional(i, "FechaExpiracion"),
            Establecimiento = SoapTransport.Text(i, "Establecimiento"), Ruc = SoapTransport.Text(i, "Ruc"),
            Direccion = Opcional(i, "Direccion"), CuentaReceptora = SoapTransport.Text(i, "CuentaReceptora"), Moneda = SoapTransport.Text(i, "Moneda")
        }).ToList();

    public async Task<ValidacionQr> ValidarQr(string contenido)
    {
        var i = Unico(await Llamar("ValidarQR", ("token", contenido)), "ValidarQRResult");
        return new ValidacionQr
        {
            Codigo = int.TryParse(SoapTransport.Text(i, "Codigo"), out var codigo) ? codigo : -1, Mensaje = SoapTransport.Text(i, "Mensaje"),
            Token = Opcional(i, "Token"), Establecimiento = Opcional(i, "Establecimiento"), Ruc = Opcional(i, "Ruc"),
            Direccion = Opcional(i, "Direccion"), CuentaReceptora = Opcional(i, "CuentaReceptora"), Moneda = Opcional(i, "Moneda")
        };
    }

    public async Task<ResultadoPagoQr> PagarQr(string cuentaOrigen, string token, decimal importe, string claveIdempotencia)
    {
        var i = Unico(await Llamar("PagarQR", ("cuentaOrigen", cuentaOrigen), ("token", token),
            ("importe", importe.ToString(CultureInfo.InvariantCulture)), ("claveIdempotencia", claveIdempotencia)), "PagarQRResult");
        return new ResultadoPagoQr
        {
            Codigo = int.TryParse(SoapTransport.Text(i, "Codigo"), out var codigo) ? codigo : -1, Mensaje = SoapTransport.Text(i, "Mensaje"),
            Referencia = Opcional(i, "Referencia"), Fecha = Opcional(i, "Fecha"), CuentaOrigen = Opcional(i, "CuentaOrigen"),
            Establecimiento = Opcional(i, "Establecimiento"), Ruc = Opcional(i, "Ruc"),
            Importe = Opcional(i, "Importe") is null ? null : SoapTransport.Decimal(i, "Importe"), Moneda = Opcional(i, "Moneda")
        };
    }

    public async Task<List<PagoQr>> PagosQr(string? cuenta) =>
        SoapTransport.Items(await Llamar("GetPagosQR", ("cuenta", cuenta ?? "")), "GetPagosQRResult", "PagoQRData").Select(i => new PagoQr
        {
            Referencia = SoapTransport.Text(i, "Referencia"), Fecha = SoapTransport.Text(i, "Fecha"),
            CuentaOrigen = SoapTransport.Text(i, "CuentaOrigen"), NombreCliente = SoapTransport.Text(i, "NombreCliente"),
            Establecimiento = SoapTransport.Text(i, "Establecimiento"), Ruc = SoapTransport.Text(i, "Ruc"),
            CuentaReceptora = SoapTransport.Text(i, "CuentaReceptora"), Importe = SoapTransport.Decimal(i, "Importe"),
            Moneda = SoapTransport.Text(i, "Moneda"), Estado = SoapTransport.Text(i, "Estado")
        }).ToList();

    private static XElement Unico(XElement respuesta, string resultado) =>
        SoapTransport.Result(respuesta, resultado).Elements().FirstOrDefault()
        ?? throw new InvalidOperationException($"La respuesta de {resultado} no trae datos.");
}
