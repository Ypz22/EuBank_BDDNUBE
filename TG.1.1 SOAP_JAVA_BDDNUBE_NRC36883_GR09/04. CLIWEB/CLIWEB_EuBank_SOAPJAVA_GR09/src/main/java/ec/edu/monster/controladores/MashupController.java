package ec.edu.monster.controladores;

import ec.edu.monster.servicios.EuBankService;
import ec.edu.monster.ws.eurekabank.ResultadoPagoQR;
import java.math.BigDecimal;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mashup EurekaBank: rutas JSON que usa el navegador. Cada una llama a la operación SOAP
 * correspondiente del servidor (traerAgencias, traerCodigosQR, validarQR, pagarQR, traerPagosQR).
 */
@RestController
@RequestMapping("/dashboard/mashup")
public class MashupController {

    private final EuBankService service;

    public MashupController(EuBankService service) {
        this.service = service;
    }

    @GetMapping("/agencias")
    public ResponseEntity<?> agencias() {
        return llamar(service::traerAgencias);
    }

    @GetMapping("/qr")
    public ResponseEntity<?> codigosQR() {
        return llamar(service::traerCodigosQR);
    }

    @GetMapping("/qr/validar")
    public ResponseEntity<?> validarQR(@RequestParam(required = false) String token) {
        return llamar(() -> service.validarQR(token));
    }

    /** 200 = pago confirmado; 409 = la clave ya se usó; 400 = rechazado (el cuerpo trae el motivo). */
    @PostMapping("/qr/pagos")
    public ResponseEntity<?> pagarQR(@RequestBody PagoForm pago) {
        try {
            ResultadoPagoQR resultado = service.pagarQR(pago.cuentaOrigen(), pago.token(), pago.importe(), pago.claveIdempotencia());
            if (resultado.getCodigo() == 1) {
                return ResponseEntity.ok(resultado);
            }
            boolean duplicado = "La solicitud ya fue procesada".equals(resultado.getMensaje());
            return ResponseEntity.status(duplicado ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST).body(resultado);
        } catch (RuntimeException ex) {
            return errorServicio(ex);
        }
    }

    @GetMapping("/qr/pagos")
    public ResponseEntity<?> pagosQR(@RequestParam(required = false) String cuenta) {
        return llamar(() -> service.traerPagosQR(cuenta));
    }

    private static ResponseEntity<?> llamar(Supplier<?> operacion) {
        try {
            return ResponseEntity.ok(operacion.get());
        } catch (RuntimeException ex) {
            return errorServicio(ex);
        }
    }

    private static ResponseEntity<?> errorServicio(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("codigo", -1, "mensaje", "No se pudo conectar con el servicio SOAP: " + ex.getMessage()));
    }

    public record PagoForm(String cuentaOrigen, String token, BigDecimal importe, String claveIdempotencia) {
    }
}
