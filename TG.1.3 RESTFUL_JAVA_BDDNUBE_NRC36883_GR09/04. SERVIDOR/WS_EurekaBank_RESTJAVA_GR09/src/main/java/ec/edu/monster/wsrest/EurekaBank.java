package ec.edu.monster.wsrest;

import ec.edu.monster.model.DatosCuenta;
import ec.edu.monster.model.MovimientoData;
import ec.edu.monster.model.MovimientoRequestDto;
import ec.edu.monster.model.ResultadoOperacion;
import ec.edu.monster.model.ResultadoPagoQR;
import ec.edu.monster.service.EurekaService;
import ec.edu.monster.service.Login;
import ec.edu.monster.service.MashupService;
import java.math.BigDecimal;
import jakarta.enterprise.context.RequestScoped;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Arrays;
import java.util.List;

@Path("eurekabank")
@RequestScoped
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class EurekaBank {

    private static final String DEFAULT_COD_EMPLEADO = "0001";
    private static final List<String> TIPOS_PERMITIDOS = Arrays.asList(
            "DEPOSITO", "RETIRO", "TRANSFERENCIA");

    private final EurekaService eurekaService = new EurekaService();
    private final Login loginService = new Login();
    private final MashupService mashupService = new MashupService();

    @GET
    @Path("cuentas")
    public Response traerCuentasConClientes() {
        try {
            return Response.ok(eurekaService.leerCuentasConClientes()).build();
        } catch (Exception e) {
            return error(500, "Error al obtener cuentas");
        }
    }

    @GET
    @Path("movimientos")
    public Response traerMovimientos(@QueryParam("cuenta") String cuenta) {
        try {
            List<MovimientoData> movimientos = eurekaService.leerMovimientos(cuenta);
            return Response.ok(movimientos).build();
        } catch (Exception e) {
            return error(500, "Error al obtener movimientos");
        }
    }

    @POST
    @Path("movimientos")
    public Response registrarMovimiento(MovimientoRequestDto request) {
        if (request == null || request.getCuentaOrigen() == null
                || request.getCuentaOrigen().isBlank()) {
            return error(400, "Cuenta origen es requerida");
        }
        if (!Double.isFinite(request.getImporte()) || request.getImporte() <= 0) {
            return error(400, "El importe debe ser mayor a 0");
        }
        if (request.getTipo() == null || request.getTipo().isBlank()) {
            return error(400, "Tipo de movimiento es requerido");
        }

        String tipo = request.getTipo().trim().toUpperCase(java.util.Locale.ROOT);
        try {
            switch (tipo) {
                case "DEPOSITO" -> {
                    if (hasValue(request.getCuentaDestino())) {
                        return error(400, "Depósito no debe tener cuenta destino");
                    }
                    eurekaService.registrarDeposito(request.getCuentaOrigen(), request.getImporte(), DEFAULT_COD_EMPLEADO);
                }
                case "RETIRO" -> {
                    if (hasValue(request.getCuentaDestino())) {
                        return error(400, "Retiro no debe tener cuenta destino");
                    }
                    eurekaService.registrarRetiro(request.getCuentaOrigen(), request.getImporte(), DEFAULT_COD_EMPLEADO);
                }
                case "TRANSFERENCIA" -> {
                    if (!hasValue(request.getCuentaDestino())) {
                        return error(400, "Cuenta destino es requerida para transferencia");
                    }
                    eurekaService.registrarTransferencia(request.getCuentaOrigen(), request.getCuentaDestino(),
                            request.getImporte(), DEFAULT_COD_EMPLEADO);
                }
                default -> {
                    return error(400, "Tipo de movimiento no válido: " + request.getTipo());
                }
            }
            return Response.ok(ResultadoOperacion.exito()).build();
        } catch (RuntimeException e) {
            return error(400, e.getMessage());
        }
    }

    @POST
    @Path("login")
    public Response iniciarSesion(LoginRequest request) {
        if (request == null || !hasValue(request.usuario) || !hasValue(request.contrasena)) {
            return error(400, "Usuario y contraseña son requeridos");
        }
        try {
            boolean valido = loginService.IniciarSesion(request.usuario, request.contrasena);
            ResultadoOperacion resultado = valido
                    ? new ResultadoOperacion(1, "Login exitoso")
                    : ResultadoOperacion.error("Usuario o contraseña incorrectos");
            return Response.ok(resultado).build();
        } catch (RuntimeException e) {
            return error(500, "Error al validar credenciales");
        }
    }

    @GET
    @Path("tipos")
    public List<String> obtenerTiposPermitidos() {
        return TIPOS_PERMITIDOS;
    }

    // ===================== Mashup: agencias y pagos con QR =====================

    /** Agencias activas para el mapa (Leaflet + OpenStreetMap + OSRM en el cliente). */
    @GET
    @Path("agencias")
    public Response traerAgencias() {
        try {
            return Response.ok(mashupService.leerAgencias()).build();
        } catch (RuntimeException e) {
            return error(500, "Error al obtener agencias");
        }
    }

    /** Códigos QR de los establecimientos, con su estado de vigencia. */
    @GET
    @Path("qr")
    public Response traerCodigosQR() {
        try {
            return Response.ok(mashupService.leerCodigosQR()).build();
        } catch (RuntimeException e) {
            return error(500, "Error al obtener códigos QR");
        }
    }

    /** Valida el contenido leído del QR. Responde 200 con codigo 1 (válido) o -1 y el motivo. */
    @GET
    @Path("qr/validar")
    public Response validarQR(@QueryParam("token") String token) {
        try {
            return Response.ok(mashupService.validarQR(token)).build();
        } catch (RuntimeException e) {
            return error(500, "Error al validar el código QR");
        }
    }

    /** Paga al establecimiento del QR. 200 = confirmado, 409 = ya procesado, 400 = rechazado. */
    @POST
    @Path("qr/pagos")
    public Response pagarQR(PagoQRRequest request) {
        if (request == null) {
            return error(400, "Datos del pago incompletos");
        }
        try {
            ResultadoPagoQR resultado = mashupService.pagarQR(request.cuentaOrigen, request.token,
                    request.importe, request.claveIdempotencia, DEFAULT_COD_EMPLEADO);
            int status = resultado.getCodigo() == 1 ? 200
                    : "La solicitud ya fue procesada".equals(resultado.getMensaje()) ? 409 : 400;
            return Response.status(status).entity(resultado).build();
        } catch (RuntimeException e) {
            return error(500, "Error al procesar el pago");
        }
    }

    /** Historial de pagos QR; con cuenta, solo los que hizo o recibió esa cuenta. */
    @GET
    @Path("qr/pagos")
    public Response traerPagosQR(@QueryParam("cuenta") String cuenta) {
        try {
            return Response.ok(mashupService.leerPagosQR(cuenta)).build();
        } catch (RuntimeException e) {
            return error(500, "Error al obtener pagos QR");
        }
    }

    public static class PagoQRRequest {
        public String cuentaOrigen;
        public String token;
        public BigDecimal importe;
        public String claveIdempotencia;
    }

    public static class LoginRequest {
        public String usuario;
        public String contrasena;
    }

    private static boolean hasValue(String value) {
        return value != null && !value.isBlank();
    }

    private static Response error(int status, String mensaje) {
        return Response.status(status)
                .entity(ResultadoOperacion.error(mensaje == null ? "Error interno del servidor" : mensaje))
                .build();
    }
}
