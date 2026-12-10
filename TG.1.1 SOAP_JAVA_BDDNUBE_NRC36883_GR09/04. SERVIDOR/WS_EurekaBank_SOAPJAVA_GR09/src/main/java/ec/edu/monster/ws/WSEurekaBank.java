package ec.edu.monster.ws;

import ec.edu.monster.model.AgenciaData;
import ec.edu.monster.model.CodigoQRData;
import ec.edu.monster.model.DatosCuenta;
import ec.edu.monster.model.MovimientoData;
import ec.edu.monster.model.PagoQRData;
import ec.edu.monster.model.ResultadoOperacion;
import ec.edu.monster.model.ResultadoPagoQR;
import ec.edu.monster.model.ValidacionQR;
//import ec.edu.monster.model.MovimientoRequestDto;
import ec.edu.monster.service.EurekaService;
import ec.edu.monster.service.Login;
import ec.edu.monster.service.MashupService;
import java.math.BigDecimal;
import jakarta.jws.WebService;
import jakarta.jws.WebMethod;
import jakarta.jws.WebParam;
import jakarta.jws.WebResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@WebService(serviceName = "WSEurekaBank")
public class WSEurekaBank {

    private static final String DEFAULT_COD_EMPLEADO = "0001";
    private final EurekaService eurekaService = new EurekaService();
    private final Login loginService = new Login();
    private final MashupService mashupService = new MashupService();

    /**
     * 1. Traer movimientos de una cuenta
     */
    @WebMethod(operationName = "traerMovimientos")
    @WebResult(name = "MovimientoData")
    public List<MovimientoData> traerMovimientos(@WebParam(name = "cuenta") String cuenta) {
        try {
            return eurekaService.leerMovimientos(cuenta);
        } catch (Exception e) {
            System.err.println("Error en traerMovimientos: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    /**
     * 2. Registrar movimiento: Depósito, Retiro o Transferencia
     */
    @WebMethod(operationName = "regMovimiento")
    @WebResult(name = "resultado")
    public ResultadoOperacion regMovimiento(
            @WebParam(name = "cuentaOrigen") String cuentaOrigen,
            @WebParam(name = "cuentaDestino") String cuentaDestino,
            @WebParam(name = "tipo") String tipo,
            @WebParam(name = "importe") double importe) {

        try {
            // Validaciones básicas
            if (cuentaOrigen == null || cuentaOrigen.trim().isEmpty()) {
                return ResultadoOperacion.error("Cuenta origen es requerida");
            }
            if (importe <= 0) {
                return ResultadoOperacion.error("El importe debe ser mayor a 0");
            }
            if (tipo == null || tipo.trim().isEmpty()) {
                return ResultadoOperacion.error("Tipo de movimiento es requerido");
            }

            String tipoUpper = tipo.toUpperCase();

            switch (tipoUpper) {
                case "DEPOSITO":
                    if (cuentaDestino != null && !cuentaDestino.trim().isEmpty()) {
                        return ResultadoOperacion.error("Depósito no debe tener cuenta destino");
                    }
                    eurekaService.registrarDeposito(cuentaOrigen, importe, DEFAULT_COD_EMPLEADO);
                    return ResultadoOperacion.exito();

                case "RETIRO":
                    if (cuentaDestino != null && !cuentaDestino.trim().isEmpty()) {
                        return ResultadoOperacion.error("Retiro no debe tener cuenta destino");
                    }
                    eurekaService.registrarRetiro(cuentaOrigen, importe, DEFAULT_COD_EMPLEADO);
                    return ResultadoOperacion.exito();

                case "TRANSFERENCIA":
                    if (cuentaDestino == null || cuentaDestino.trim().isEmpty()) {
                        return ResultadoOperacion.error("Cuenta destino es requerida para transferencia");
                    }
                    eurekaService.registrarTransferencia(cuentaOrigen, cuentaDestino, importe, DEFAULT_COD_EMPLEADO);
                    return ResultadoOperacion.exito();

                default:
                    return ResultadoOperacion.error("Tipo de movimiento no válido: " + tipo);
            }

        } catch (RuntimeException e) {
            // Errores del servicio (saldo insuficiente, cuenta no existe, etc.)
            return ResultadoOperacion.error(e.getMessage());
        } catch (Exception e) {
            System.err.println("Error inesperado: " + e.getMessage());
            e.printStackTrace();
            return ResultadoOperacion.error("Error interno del servidor");
        }
    }

    /**
     * 3. Login de usuario
     */
    @WebMethod(operationName = "iniciarSesion")
    @WebResult(name = "resultado")
    public boolean iniciarSesion(
            @WebParam(name = "usuario") String usuario,
            @WebParam(name = "contrasena") String contrasena) {
        try {
            return loginService.IniciarSesion(usuario, contrasena);
        } catch (Exception e) {
            System.err.println("Error en login: " + e.getMessage());
            e.printStackTrace(System.err);
            return false;
        }
    }

    @WebMethod(operationName = "traerCuentasConClientes")
    @WebResult(name = "GetDatosCuentasResult")
    public List<DatosCuenta> traerCuentasConClientes() {
        try {
            return eurekaService.leerCuentasConClientes();
        } catch (Exception e) {
            System.err.println("Error en traerCuentasConClientes: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    // Lista estática inicializada con los tipos permitidos
    private static final List<String> TIPO_MOVIMIENTOS_PERMITIDOS = Arrays.asList(
            "DEPOSITO",
            "RETIRO",
            "TRANSFERENCIA"
    );

    @WebMethod(operationName = "tipoMovimientosPermitidos")
    @WebResult(name = "tipoMovimiento")
    public List<String> obtenerTipoMovimientosPermitidos() {
        try {
            return new ArrayList<>(TIPO_MOVIMIENTOS_PERMITIDOS); // Devuelve una copia
        } catch (Exception e) {
            System.err.println("Error al obtener los tipos de movimientos: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    // ===================== Mashup: agencias y pagos con QR =====================

    /** Agencias activas para el mapa (Leaflet + OpenStreetMap + OSRM en el cliente). */
    @WebMethod(operationName = "traerAgencias")
    @WebResult(name = "agencia")
    public List<AgenciaData> traerAgencias() {
        try {
            return mashupService.leerAgencias();
        } catch (Exception e) {
            System.err.println("Error en traerAgencias: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    /** Códigos QR de los establecimientos, con su estado de vigencia. */
    @WebMethod(operationName = "traerCodigosQR")
    @WebResult(name = "codigoQR")
    public List<CodigoQRData> traerCodigosQR() {
        try {
            return mashupService.leerCodigosQR();
        } catch (Exception e) {
            System.err.println("Error en traerCodigosQR: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    /** Valida el contenido leído del QR y devuelve a quién se va a pagar. */
    @WebMethod(operationName = "validarQR")
    @WebResult(name = "validacion")
    public ValidacionQR validarQR(@WebParam(name = "token") String token) {
        try {
            return mashupService.validarQR(token);
        } catch (Exception e) {
            System.err.println("Error en validarQR: " + e.getMessage());
            ValidacionQR v = new ValidacionQR();
            v.setCodigo(-1);
            v.setMensaje("Error interno del servidor");
            return v;
        }
    }

    /** Paga al establecimiento del QR desde la cuenta de origen. */
    @WebMethod(operationName = "pagarQR")
    @WebResult(name = "comprobante")
    public ResultadoPagoQR pagarQR(
            @WebParam(name = "cuentaOrigen") String cuentaOrigen,
            @WebParam(name = "token") String token,
            @WebParam(name = "importe") BigDecimal importe,
            @WebParam(name = "claveIdempotencia") String claveIdempotencia) {
        try {
            return mashupService.pagarQR(cuentaOrigen, token, importe, claveIdempotencia, DEFAULT_COD_EMPLEADO);
        } catch (Exception e) {
            System.err.println("Error en pagarQR: " + e.getMessage());
            ResultadoPagoQR r = new ResultadoPagoQR();
            r.setCodigo(-1);
            r.setMensaje("Error interno del servidor");
            return r;
        }
    }

    /** Historial de pagos QR; con cuenta, solo los que hizo o recibió esa cuenta. */
    @WebMethod(operationName = "traerPagosQR")
    @WebResult(name = "pagoQR")
    public List<PagoQRData> traerPagosQR(@WebParam(name = "cuenta") String cuenta) {
        try {
            return mashupService.leerPagosQR(cuenta);
        } catch (Exception e) {
            System.err.println("Error en traerPagosQR: " + e.getMessage());
            return new ArrayList<>();
        }
    }
}
