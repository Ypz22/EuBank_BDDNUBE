package ec.edu.monster.controladores;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Mashup EurekaBank: el navegador llama a estas rutas y aquí se reenvían al servicio REST
 * (agencias, códigos QR y pagos QR). Las respuestas JSON del servidor se devuelven tal cual.
 */
@RestController
@RequestMapping("/dashboard/mashup")
public class MashupController {

    private final RestTemplate restTemplate;
    private final String apiUrl;

    public MashupController(@Value("${eubank.rest.url}") String apiUrl) {
        this.apiUrl = apiUrl.replaceAll("/$", "");
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(15000);
        this.restTemplate = new RestTemplate(factory);
    }

    @GetMapping("/agencias")
    public ResponseEntity<?> agencias() {
        return reenviar(HttpMethod.GET, "/agencias", null, null, null);
    }

    @GetMapping("/qr")
    public ResponseEntity<?> codigosQR() {
        return reenviar(HttpMethod.GET, "/qr", null, null, null);
    }

    @GetMapping("/qr/validar")
    public ResponseEntity<?> validarQR(@RequestParam(required = false) String token) {
        return reenviar(HttpMethod.GET, "/qr/validar", "token", token, null);
    }

    /** 200 = pago confirmado; 409 = la clave ya se usó; 400 = rechazado (el cuerpo trae el motivo). */
    @PostMapping("/qr/pagos")
    public ResponseEntity<?> pagarQR(@RequestBody Map<String, Object> pago) {
        return reenviar(HttpMethod.POST, "/qr/pagos", null, null, pago);
    }

    @GetMapping("/qr/pagos")
    public ResponseEntity<?> pagosQR(@RequestParam(required = false) String cuenta) {
        return reenviar(HttpMethod.GET, "/qr/pagos", "cuenta", cuenta, null);
    }

    private ResponseEntity<?> reenviar(HttpMethod metodo, String ruta, String parametro, String valor, Object cuerpo) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(apiUrl + ruta);
        if (parametro != null && valor != null && !valor.isBlank()) {
            uri.queryParam(parametro, valor);
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_JSON));
        try {
            ResponseEntity<String> respuesta = restTemplate.exchange(uri.build().encode().toUri(), metodo,
                    new HttpEntity<>(cuerpo, headers), String.class);
            return json(respuesta.getStatusCode().value(), respuesta.getBody());
        } catch (HttpStatusCodeException ex) {
            // 400/409 del pago QR: se reenvía el mismo cuerpo para que el usuario vea el motivo.
            return json(ex.getStatusCode().value(), ex.getResponseBodyAsString());
        } catch (RestClientException ex) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("codigo", -1, "mensaje", "No se pudo conectar con el servicio REST: " + ex.getMessage()));
        }
    }

    private static ResponseEntity<String> json(int estado, String cuerpo) {
        return ResponseEntity.status(estado).contentType(MediaType.APPLICATION_JSON)
                .body(cuerpo == null || cuerpo.isBlank() ? "{}" : cuerpo);
    }
}
