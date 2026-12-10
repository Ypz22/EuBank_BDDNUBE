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
import org.ksoap2.SoapEnvelope
import org.ksoap2.SoapFault
import org.ksoap2.serialization.SoapObject
import org.ksoap2.serialization.SoapPrimitive
import org.ksoap2.serialization.SoapSerializationEnvelope
import org.ksoap2.transport.HttpTransportSE
import java.math.BigDecimal

/**
 * Mashup sobre el servicio SOAP de EurekaBank (WSEurekaBank): traerCuentasConClientes, traerAgencias,
 * traerCodigosQR, validarQR, pagarQR y traerPagosQR.
 */
object MashupSoapApi : MashupApi {
    private const val NAMESPACE = "http://ws.monster.edu.ec/"
    private const val URL = BuildConfig.SOAP_URL

    override suspend fun cuentas() = lista("traerCuentasConClientes") { o ->
        CuentaMashup(o.texto("Codigo") ?: "", o.texto("NombreCliente") ?: "", o.decimal("Saldo") ?: BigDecimal.ZERO,
            o.texto("Moneda") ?: "", o.texto("Estado") ?: "")
    }

    override suspend fun agencias() = lista("traerAgencias") { o ->
        Agencia(o.texto("codigo") ?: "", o.texto("nombre") ?: "", o.texto("direccion") ?: "", o.texto("ciudad") ?: "",
            o.texto("telefono"), o.texto("horario"), o.texto("servicios"),
            o.texto("latitud")?.toDoubleOrNull() ?: 0.0, o.texto("longitud")?.toDoubleOrNull() ?: 0.0)
    }

    override suspend fun codigosQr() = lista("traerCodigosQR") { o ->
        CodigoQr(o.texto("token") ?: "", o.texto("estado") ?: "", o.texto("vigente") == "true", o.texto("fechaExpiracion"),
            o.texto("establecimiento") ?: "", o.texto("ruc") ?: "", o.texto("direccion"), o.texto("cuentaReceptora") ?: "",
            o.texto("moneda") ?: "")
    }

    override suspend fun validarQr(contenido: String): ValidacionQr {
        val o = uno("validarQR", "token" to contenido)
        return ValidacionQr(o.texto("codigo")?.toIntOrNull() ?: -1, o.texto("mensaje") ?: "", o.texto("token"),
            o.texto("establecimiento"), o.texto("ruc"), o.texto("direccion"), o.texto("cuentaReceptora"), o.texto("moneda"))
    }

    override suspend fun pagarQr(cuentaOrigen: String, token: String, importe: BigDecimal, claveIdempotencia: String): ResultadoPagoQr {
        val o = uno("pagarQR", "cuentaOrigen" to cuentaOrigen, "token" to token,
            "importe" to importe.toPlainString(), "claveIdempotencia" to claveIdempotencia)
        return ResultadoPagoQr(o.texto("codigo")?.toIntOrNull() ?: -1, o.texto("mensaje") ?: "", o.texto("referencia"),
            o.texto("fecha"), o.texto("cuentaOrigen"), o.texto("establecimiento"), o.texto("ruc"), o.decimal("importe"), o.texto("moneda"))
    }

    override suspend fun pagosQr(cuenta: String?) = lista("traerPagosQR", "cuenta" to (cuenta ?: "")) { o ->
        PagoQr(o.texto("referencia") ?: "", o.texto("fecha") ?: "", o.texto("cuentaOrigen") ?: "", o.texto("nombreCliente") ?: "",
            o.texto("establecimiento") ?: "", o.texto("ruc") ?: "", o.texto("cuentaReceptora") ?: "",
            o.decimal("importe") ?: BigDecimal.ZERO, o.texto("moneda") ?: "", o.texto("estado") ?: "")
    }

    // ------------------------------------------------------------------ ksoap2

    /** Llama a la operación y devuelve el cuerpo de la respuesta (operacionResponse). */
    private suspend fun llamar(operacion: String, vararg parametros: Pair<String, String>): SoapObject = withContext(Dispatchers.IO) {
        val request = SoapObject(NAMESPACE, operacion)
        parametros.forEach { (nombre, valor) -> request.addProperty(nombre, valor) }
        val envelope = SoapSerializationEnvelope(SoapEnvelope.VER11).apply {
            dotNet = false
            implicitTypes = true   // sin xsi:type: JAX-WS toma el tipo de su propio esquema
            setOutputSoapObject(request)
        }
        HttpTransportSE(URL, 15000).call("$NAMESPACE$operacion", envelope)
        when (val cuerpo = envelope.bodyIn) {
            is SoapFault -> throw IllegalStateException(cuerpo.faultstring ?: "Error SOAP")
            is SoapObject -> cuerpo
            else -> throw IllegalStateException("Respuesta SOAP vacía")
        }
    }

    private suspend fun <T> lista(operacion: String, vararg parametros: Pair<String, String>, mapear: (SoapObject) -> T): List<T> {
        val cuerpo = llamar(operacion, *parametros)
        return (0 until cuerpo.propertyCount).mapNotNull { cuerpo.getProperty(it) as? SoapObject }.map(mapear)
    }

    private suspend fun uno(operacion: String, vararg parametros: Pair<String, String>): SoapObject {
        val cuerpo = llamar(operacion, *parametros)
        return (0 until cuerpo.propertyCount).firstNotNullOfOrNull { cuerpo.getProperty(it) as? SoapObject }
            ?: throw IllegalStateException("La respuesta de $operacion no trae datos")
    }

    private fun SoapObject.texto(nombre: String): String? {
        if (!hasProperty(nombre)) return null
        return when (val v = getProperty(nombre)) {
            null -> null
            is SoapPrimitive -> v.toString()
            is SoapObject -> if (v.propertyCount == 0) "" else v.toString()
            else -> v.toString()
        }
    }

    private fun SoapObject.decimal(nombre: String): BigDecimal? = texto(nombre)?.trim()?.toBigDecimalOrNull()
}
