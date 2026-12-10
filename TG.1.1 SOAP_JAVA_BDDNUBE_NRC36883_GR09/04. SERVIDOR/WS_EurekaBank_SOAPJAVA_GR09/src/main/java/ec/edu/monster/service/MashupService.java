package ec.edu.monster.service;

import ec.edu.monster.dao.MashupRepository;
import ec.edu.monster.model.AgenciaData;
import ec.edu.monster.model.CodigoQRData;
import ec.edu.monster.model.PagoQRData;
import ec.edu.monster.model.ResultadoPagoQR;
import ec.edu.monster.model.ValidacionQR;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Reglas del mashup: agencias, validación de QR y pagos QR. */
public class MashupService {

    /** Prefijo del contenido del QR: EUREKABANK|PAY|<token>. */
    public static final String PREFIJO_QR = "EUREKABANK|PAY|";

    private static final Pattern UUID_TOKEN = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final BigDecimal IMPORTE_MAXIMO = new BigDecimal("9999999999.99");

    private final MashupRepository repository = new MashupRepository();

    public List<AgenciaData> leerAgencias() {
        return repository.leerAgencias();
    }

    public List<CodigoQRData> leerCodigosQR() {
        return repository.leerCodigosQR();
    }

    public ValidacionQR validarQR(String contenido) {
        String token = normalizarToken(contenido);
        if (token == null) {
            ValidacionQR v = new ValidacionQR();
            v.setCodigo(-1);
            v.setMensaje("Este código QR no es de EurekaBank");
            v.setToken(contenido);
            return v;
        }
        return repository.validarQR(token);
    }

    public ResultadoPagoQR pagarQR(String cuentaOrigen, String contenidoQR, BigDecimal importe,
            String claveIdempotencia, String codEmp) {
        if (cuentaOrigen == null || cuentaOrigen.isBlank()) {
            return error("Seleccione la cuenta de origen");
        }
        String token = normalizarToken(contenidoQR);
        if (token == null) {
            return error("Este código QR no es de EurekaBank");
        }
        if (importe == null || importe.signum() <= 0 || importe.compareTo(IMPORTE_MAXIMO) > 0
                || importe.stripTrailingZeros().scale() > 2) {
            return error("Ingrese un importe mayor que cero con hasta dos decimales");
        }
        String clave = claveIdempotencia == null || claveIdempotencia.isBlank()
                ? UUID.randomUUID().toString()
                : claveIdempotencia.trim();
        if (clave.length() > 64) {
            return error("La clave de idempotencia no puede superar 64 caracteres");
        }
        return repository.pagarQR(cuentaOrigen.trim(), token, importe.setScale(2, RoundingMode.UNNECESSARY), clave, codEmp);
    }

    public List<PagoQRData> leerPagosQR(String cuenta) {
        return repository.leerPagosQR(cuenta);
    }

    /**
     * Acepta el contenido del QR (EUREKABANK|PAY|token), un enlace con ?token= o el token solo.
     * Devuelve el token en minúsculas, o null si no tiene formato de UUID.
     */
    public static String normalizarToken(String contenido) {
        if (contenido == null) {
            return null;
        }
        String texto = contenido.trim();
        if (texto.regionMatches(true, 0, PREFIJO_QR, 0, PREFIJO_QR.length())) {
            texto = texto.substring(PREFIJO_QR.length());
        } else {
            int i = texto.indexOf("token=");
            if (i >= 0) {
                texto = texto.substring(i + 6).split("[&#]", 2)[0];
                texto = URLDecoder.decode(texto, StandardCharsets.UTF_8);
            }
        }
        texto = texto.trim().toLowerCase(Locale.ROOT);
        return UUID_TOKEN.matcher(texto).matches() ? texto : null;
    }

    private static ResultadoPagoQR error(String mensaje) {
        ResultadoPagoQR r = new ResultadoPagoQR();
        r.setCodigo(-1);
        r.setMensaje(mensaje);
        return r;
    }
}
