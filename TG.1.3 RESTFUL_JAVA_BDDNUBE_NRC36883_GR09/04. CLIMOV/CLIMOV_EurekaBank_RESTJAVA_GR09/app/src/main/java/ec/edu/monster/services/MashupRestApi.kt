package ec.edu.monster.services

import ec.edu.monster.BuildConfig
import ec.edu.monster.mashup.Agencia
import ec.edu.monster.mashup.CodigoQr
import ec.edu.monster.mashup.CuentaMashup
import ec.edu.monster.mashup.MashupApi
import ec.edu.monster.mashup.PagoQr
import ec.edu.monster.mashup.ResultadoPagoQr
import ec.edu.monster.mashup.ValidacionQr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Mashup sobre la API REST de EurekaBank: GET /cuentas, /agencias, /qr, /qr/validar,
 * POST /qr/pagos (200 confirmado, 409 ya procesado, 400 rechazado) y GET /qr/pagos.
 */
object MashupRestApi : MashupApi {
    private val base = BuildConfig.REST_API_URL.trimEnd('/')

    override suspend fun cuentas() = arreglo(pedir("GET", "/cuentas")).map { o ->
        CuentaMashup(o.texto("codigo") ?: "", o.texto("nombreCliente") ?: "", o.decimal("saldo") ?: BigDecimal.ZERO,
            o.texto("moneda") ?: "", o.texto("estado") ?: "")
    }

    override suspend fun agencias() = arreglo(pedir("GET", "/agencias")).map { o ->
        Agencia(o.texto("codigo") ?: "", o.texto("nombre") ?: "", o.texto("direccion") ?: "", o.texto("ciudad") ?: "",
            o.texto("telefono"), o.texto("horario"), o.texto("servicios"), o.optDouble("latitud"), o.optDouble("longitud"))
    }

    override suspend fun codigosQr() = arreglo(pedir("GET", "/qr")).map { o ->
        CodigoQr(o.texto("token") ?: "", o.texto("estado") ?: "", o.optBoolean("vigente"), o.texto("fechaExpiracion"),
            o.texto("establecimiento") ?: "", o.texto("ruc") ?: "", o.texto("direccion"), o.texto("cuentaReceptora") ?: "",
            o.texto("moneda") ?: "")
    }

    override suspend fun validarQr(contenido: String): ValidacionQr {
        val o = JSONObject(pedir("GET", "/qr/validar?token=" + URLEncoder.encode(contenido, "UTF-8")))
        return ValidacionQr(o.optInt("codigo", -1), o.texto("mensaje") ?: "", o.texto("token"), o.texto("establecimiento"),
            o.texto("ruc"), o.texto("direccion"), o.texto("cuentaReceptora"), o.texto("moneda"))
    }

    override suspend fun pagarQr(cuentaOrigen: String, token: String, importe: BigDecimal, claveIdempotencia: String): ResultadoPagoQr {
        val cuerpo = JSONObject().put("cuentaOrigen", cuentaOrigen).put("token", token)
            .put("importe", importe).put("claveIdempotencia", claveIdempotencia)
        val o = JSONObject(pedir("POST", "/qr/pagos", cuerpo.toString()))
        return ResultadoPagoQr(o.optInt("codigo", -1), o.texto("mensaje") ?: "", o.texto("referencia"), o.texto("fecha"),
            o.texto("cuentaOrigen"), o.texto("establecimiento"), o.texto("ruc"), o.decimal("importe"), o.texto("moneda"))
    }

    override suspend fun pagosQr(cuenta: String?): List<PagoQr> {
        val consulta = if (cuenta.isNullOrBlank()) "" else "?cuenta=" + URLEncoder.encode(cuenta, "UTF-8")
        return arreglo(pedir("GET", "/qr/pagos$consulta")).map { o ->
            PagoQr(o.texto("referencia") ?: "", o.texto("fecha") ?: "", o.texto("cuentaOrigen") ?: "", o.texto("nombreCliente") ?: "",
                o.texto("establecimiento") ?: "", o.texto("ruc") ?: "", o.texto("cuentaReceptora") ?: "",
                o.decimal("importe") ?: BigDecimal.ZERO, o.texto("moneda") ?: "", o.texto("estado") ?: "")
        }
    }

    // ------------------------------------------------------------------ HTTP

    private suspend fun pedir(metodo: String, ruta: String, cuerpo: String? = null): String = withContext(Dispatchers.IO) {
        val conexion = URL(base + ruta).openConnection() as HttpURLConnection
        try {
            conexion.requestMethod = metodo
            conexion.connectTimeout = 8000
            conexion.readTimeout = 15000
            conexion.setRequestProperty("Accept", "application/json")
            if (cuerpo != null) {
                conexion.doOutput = true
                conexion.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conexion.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            }
            val estado = conexion.responseCode
            val flujo = if (estado in 200..299) conexion.inputStream else conexion.errorStream
            val texto = flujo?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            // 400/409 del pago QR traen { codigo: -1, mensaje }: se devuelven para mostrar el motivo.
            if (estado !in 200..299 && !texto.trimStart().startsWith("{")) throw IllegalStateException("Error del servidor ($estado)")
            texto
        } finally {
            conexion.disconnect()
        }
    }

    private fun arreglo(texto: String): List<JSONObject> {
        val a = JSONArray(texto)
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    private fun JSONObject.texto(nombre: String): String? = if (isNull(nombre)) null else optString(nombre)
    private fun JSONObject.decimal(nombre: String): BigDecimal? = if (isNull(nombre)) null else optString(nombre).toBigDecimalOrNull()
}
