using Microsoft.AspNetCore.Mvc;

/// <summary>Mashup EurekaBank: agencias para el mapa y pagos con código QR.</summary>
[ApiController]
[Route("api")]
public sealed class MashupController(MashupRepository repository) : ControllerBase
{
    /// <summary>Agencias activas (el cliente las dibuja con Leaflet + OpenStreetMap y traza rutas con OSRM).</summary>
    [HttpGet("agencias")]
    public async Task<IActionResult> Agencias(CancellationToken ct) => Ok(await repository.AgenciasAsync(ct));

    /// <summary>Códigos QR de los establecimientos, con su estado de vigencia.</summary>
    [HttpGet("qr")]
    public async Task<IActionResult> CodigosQr(CancellationToken ct) => Ok(await repository.CodigosQrAsync(ct));

    /// <summary>Valida el contenido leído del QR: 200 con codigo 1 (válido) o -1 y el motivo.</summary>
    [HttpGet("qr/validar")]
    public async Task<IActionResult> ValidarQr([FromQuery] string? token, CancellationToken ct) =>
        Ok(await repository.ValidarQrAsync(token, ct));

    /// <summary>Paga al establecimiento del QR: 200 = confirmado, 409 = ya procesado, 400 = rechazado.</summary>
    [HttpPost("qr/pagos")]
    public async Task<IActionResult> PagarQr([FromBody] PagoQRRequest request, CancellationToken ct)
    {
        var result = await repository.PagarQrAsync(request.CuentaOrigen, request.Token, request.Importe, request.ClaveIdempotencia, ct);
        return result.Codigo == 1 ? Ok(result)
            : result.Mensaje == MashupRepository.MensajeDuplicado ? Conflict(result)
            : BadRequest(result);
    }

    /// <summary>Historial de pagos QR; con cuenta, solo los que hizo o recibió esa cuenta.</summary>
    [HttpGet("qr/pagos")]
    public async Task<IActionResult> PagosQr([FromQuery] string? cuenta, CancellationToken ct) =>
        Ok(await repository.PagosQrAsync(cuenta, ct));
}

public record PagoQRRequest(string? CuentaOrigen, string? Token, decimal Importe, string? ClaveIdempotencia);
