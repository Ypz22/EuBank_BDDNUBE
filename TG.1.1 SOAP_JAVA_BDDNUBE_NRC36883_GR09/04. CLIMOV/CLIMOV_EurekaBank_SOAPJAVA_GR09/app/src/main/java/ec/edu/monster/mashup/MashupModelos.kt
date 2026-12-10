package ec.edu.monster.mashup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URL

/*
 * Mashup EurekaBank (móvil): modelos y contrato que implementa cada app (SOAP o REST).
 * Las pantallas (MashupScreens.kt) solo dependen de MashupApi, así son iguales en ambas apps.
 */

data class CuentaMashup(
    val codigo: String,
    val nombreCliente: String,
    val saldo: BigDecimal,
    val moneda: String,
    val estado: String
)

data class Agencia(
    val codigo: String,
    val nombre: String,
    val direccion: String,
    val ciudad: String,
    val telefono: String?,
    val horario: String?,
    val servicios: String?,
    val latitud: Double,
    val longitud: Double
)

data class CodigoQr(
    val token: String,
    val estado: String,
    val vigente: Boolean,
    val fechaExpiracion: String?,
    val establecimiento: String,
    val ruc: String,
    val direccion: String?,
    val cuentaReceptora: String,
    val moneda: String
)

data class ValidacionQr(
    val codigo: Int,
    val mensaje: String,
    val token: String?,
    val establecimiento: String?,
    val ruc: String?,
    val direccion: String?,
    val cuentaReceptora: String?,
    val moneda: String?
)

data class ResultadoPagoQr(
    val codigo: Int,
    val mensaje: String,
    val referencia: String?,
    val fecha: String?,
    val cuentaOrigen: String?,
    val establecimiento: String?,
    val ruc: String?,
    val importe: BigDecimal?,
    val moneda: String?
)

data class PagoQr(
    val referencia: String,
    val fecha: String,
    val cuentaOrigen: String,
    val nombreCliente: String,
    val establecimiento: String,
    val ruc: String,
    val cuentaReceptora: String,
    val importe: BigDecimal,
    val moneda: String,
    val estado: String
)

data class Conversion(
    val importeOriginal: BigDecimal,
    val monedaOrigen: String,
    val importeConvertido: BigDecimal,
    val monedaDestino: String,
    val tasa: BigDecimal,
    val fechaTasa: String
)

/** Operaciones del servidor EurekaBank que usa el mashup. Se llaman desde corrutinas. */
interface MashupApi {
    suspend fun cuentas(): List<CuentaMashup>
    suspend fun agencias(): List<Agencia>
    suspend fun codigosQr(): List<CodigoQr>
    suspend fun validarQr(contenido: String): ValidacionQr
    suspend fun pagarQr(cuentaOrigen: String, token: String, importe: BigDecimal, claveIdempotencia: String): ResultadoPagoQr
    suspend fun pagosQr(cuenta: String?): List<PagoQr>
}

object Monedas {
    /** Código de moneda de EurekaBank → ISO 4217 (01 = Soles, 02 = Dólares). */
    fun iso(moneda: String): String = when (moneda) { "01" -> "PEN"; "02" -> "USD"; else -> moneda }
    fun nombre(moneda: String): String = when (moneda) { "01" -> "Soles"; "02" -> "Dólares"; else -> moneda }
    fun dinero(monto: BigDecimal?, moneda: String?): String =
        "${if (moneda == "01") "S/" else "$"} ${(monto ?: BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP).toPlainString()}"
    val destinos = listOf("USD", "PEN", "EUR", "GBP", "JPY", "MXN", "COP", "BRL", "CAD", "CHF")
}

/** API pública Frankfurter (tasas de referencia del BCE y otros bancos centrales). */
object Frankfurter {
    private const val URL_TASAS = "https://api.frankfurter.dev/v2/rates"

    suspend fun convertir(monto: BigDecimal, monedaCuenta: String, destino: String): Conversion = withContext(Dispatchers.IO) {
        val origen = Monedas.iso(monedaCuenta)
        if (origen == destino) {
            return@withContext Conversion(monto, origen, monto, destino, BigDecimal.ONE,
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()))
        }
        val conexion = URL("$URL_TASAS?base=$origen&quotes=$destino").openConnection() as HttpURLConnection
        try {
            conexion.connectTimeout = 8000
            conexion.readTimeout = 10000
            conexion.setRequestProperty("Accept", "application/json")
            if (conexion.responseCode != 200) throw IllegalStateException("Frankfurter respondió HTTP ${conexion.responseCode}")
            val filas = JSONArray(conexion.inputStream.bufferedReader().use { it.readText() })
            val fila = (0 until filas.length()).map { filas.getJSONObject(it) }.firstOrNull { it.optString("quote") == destino }
                ?: throw IllegalStateException("Frankfurter no devolvió una tasa para $destino")
            val tasa = BigDecimal(fila.get("rate").toString())
            Conversion(monto, origen, monto.multiply(tasa).setScale(2, RoundingMode.HALF_UP), destino, tasa, fila.optString("date"))
        } finally {
            conexion.disconnect()
        }
    }
}
