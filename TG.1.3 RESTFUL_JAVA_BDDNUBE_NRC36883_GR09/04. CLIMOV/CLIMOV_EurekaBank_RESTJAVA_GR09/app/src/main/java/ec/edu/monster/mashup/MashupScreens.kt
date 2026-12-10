package ec.edu.monster.mashup

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.util.UUID
import kotlin.coroutines.resume

/*
 * Pantallas del mashup EurekaBank: conversión de moneda (Frankfurter), agencias con mapa y rutas
 * (Leaflet + OpenStreetMap + OSRM en assets/mapa_agencias.html) y pagos con código QR (ZXing).
 */

private object Paleta {
    val primario = Color(0xFF0B1F3A)
    val secundario = Color(0xFF173F66)
    val fondo = Color(0xFFF4F7FB)
    val borde = Color(0xFFCBD5E1)
    val gris = Color(0xFF64748B)
    val exito = Color(0xFF16804A)
    val error = Color(0xFFB42318)
}

const val PREFIJO_QR = "EUREKABANK|PAY|"

enum class MashupDestino { Menu, Conversion, Agencias, PagarQr, Codigos, Historial }

/** Punto de entrada: menú del mashup con navegación propia. [alSalir] vuelve a las cuentas. */
@Composable
fun MashupApp(api: MashupApi, alSalir: () -> Unit) {
    var destino by rememberSaveable { mutableStateOf(MashupDestino.Menu) }
    var tokenParaPagar by rememberSaveable { mutableStateOf<String?>(null) }
    val volver = { if (destino == MashupDestino.Menu) alSalir() else destino = MashupDestino.Menu }
    BackHandler { volver() }
    when (destino) {
        MashupDestino.Menu -> MenuMashup(alSalir) { destino = it }
        MashupDestino.Conversion -> ConversionScreen(api, volver)
        MashupDestino.Agencias -> AgenciasScreen(api, volver)
        MashupDestino.PagarQr -> PagarQrScreen(api, tokenParaPagar, volver) { tokenParaPagar = null }
        MashupDestino.Codigos -> CodigosQrScreen(api, volver) { tokenParaPagar = it; destino = MashupDestino.PagarQr }
        MashupDestino.Historial -> HistorialScreen(api, volver)
    }
}

// ------------------------------------------------------------------ comunes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Pantalla(titulo: String, alVolver: () -> Unit, contenido: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        containerColor = Paleta.fondo,
        topBar = {
            TopAppBar(
                title = { Text(titulo, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = alVolver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Paleta.primario, titleContentColor = Color.White, navigationIconContentColor = Color.White
                )
            )
        }
    ) { contenido(it) }
}

@Composable
private fun Tarjeta(contenido: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(14.dp)
    ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { contenido() } }
}

@Composable
private fun Aviso(texto: String, error: Boolean = false) {
    Text(
        texto,
        color = if (error) Paleta.error else Paleta.exito,
        modifier = Modifier.fillMaxWidth()
            .background(if (error) Color(0xFFFFF0EE) else Color(0xFFE8F5EE), RoundedCornerShape(10.dp))
            .padding(12.dp)
    )
}

@Composable
private fun Etiqueta(nombre: String, valor: String?, destacado: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(nombre, color = Paleta.gris)
        Spacer(Modifier.width(12.dp))
        Text(valor ?: "-", fontWeight = if (destacado) FontWeight.Bold else FontWeight.Medium,
            color = if (destacado) Paleta.exito else Color.Unspecified)
    }
}

@Composable
private fun Seccion(texto: String) {
    Text(texto.uppercase(), color = Paleta.secundario, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun Cargando() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Paleta.primario) }
}

@Composable
private fun ErrorConReintento(mensaje: String, reintentar: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Aviso(mensaje, error = true)
        Spacer(Modifier.height(12.dp))
        Button(onClick = reintentar, colors = ButtonDefaults.buttonColors(containerColor = Paleta.primario)) { Text("Reintentar") }
    }
}

private val botonPrimario @Composable get() = ButtonDefaults.buttonColors(containerColor = Paleta.primario)

private fun mensajeDe(e: Throwable) = e.message?.takeIf { it.isNotBlank() } ?: "No se pudo conectar con el servidor."

// ------------------------------------------------------------------ menú

@Composable
private fun MenuMashup(alSalir: () -> Unit, ir: (MashupDestino) -> Unit) {
    Pantalla("Servicios EurekaBank", alSalir) { padding ->
        Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Mashup: servicios de EurekaBank combinados con APIs públicas.", color = Paleta.gris)
            OpcionMenu(Icons.Filled.QrCodeScanner, "Pagar con QR", "Escanea el código del comercio y paga desde tu cuenta") { ir(MashupDestino.PagarQr) }
            OpcionMenu(Icons.Filled.QrCode2, "Códigos QR de comercios", "Códigos de cobro registrados en EurekaBank") { ir(MashupDestino.Codigos) }
            OpcionMenu(Icons.AutoMirrored.Filled.ReceiptLong, "Historial de pagos QR", "Pagos realizados y recibidos con QR") { ir(MashupDestino.Historial) }
            OpcionMenu(Icons.Filled.CurrencyExchange, "Conversión de moneda", "Saldo en otra moneda con tasas de Frankfurter") { ir(MashupDestino.Conversion) }
            OpcionMenu(Icons.Filled.Place, "Agencias y rutas", "Mapa OpenStreetMap con la mejor ruta (OSRM)") { ir(MashupDestino.Agencias) }
        }
    }
}

@Composable
private fun OpcionMenu(icono: ImageVector, titulo: String, detalle: String, alTocar: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = alTocar),
        colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(Paleta.primario, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(icono, contentDescription = null, tint = Color.White)
            }
            Column(Modifier.padding(start = 14.dp)) {
                Text(titulo, fontWeight = FontWeight.Bold, color = Paleta.primario)
                Text(detalle, color = Paleta.gris, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ------------------------------------------------------------------ conversión

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConversionScreen(api: MashupApi, alVolver: () -> Unit) {
    var cuentas by remember { mutableStateOf<List<CuentaMashup>?>(null) }
    var errorCarga by remember { mutableStateOf<String?>(null) }
    var recarga by remember { mutableIntStateOf(0) }
    var cuenta by remember { mutableStateOf<CuentaMashup?>(null) }
    var destino by remember { mutableStateOf("EUR") }
    var resultado by remember { mutableStateOf<Conversion?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var consultando by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(recarga) {
        errorCarga = null
        try {
            cuentas = api.cuentas().filter { it.estado.isBlank() || it.estado == "ACTIVO" }
            cuenta = cuentas?.firstOrNull()
        } catch (e: Exception) { errorCarga = mensajeDe(e) }
    }

    Pantalla("Conversión de moneda", alVolver) { padding ->
        val lista = cuentas
        when {
            errorCarga != null -> ErrorConReintento(errorCarga!!) { recarga++ }
            lista == null -> Cargando()
            else -> Column(
                Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Consulta cuánto vale el saldo de una cuenta en otra moneda. Las tasas vienen de la API pública Frankfurter.",
                    color = Paleta.gris)
                Seccion("Cuenta")
                lista.forEach { c ->
                    FilterChip(selected = c == cuenta, onClick = { cuenta = c; resultado = null },
                        label = { Text("${c.codigo} · ${c.nombreCliente} · ${Monedas.dinero(c.saldo, c.moneda)}") },
                        modifier = Modifier.fillMaxWidth())
                }
                Seccion("Convertir a")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Monedas.destinos.forEach { m ->
                        FilterChip(selected = m == destino, onClick = { destino = m; resultado = null }, label = { Text(m) })
                    }
                }
                Button(
                    enabled = cuenta != null && !consultando, colors = botonPrimario,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    onClick = {
                        val c = cuenta ?: return@Button
                        consultando = true; error = null
                        scope.launch {
                            try { resultado = Frankfurter.convertir(c.saldo, c.moneda, destino) }
                            catch (e: Exception) { error = "No se pudo consultar la tasa de cambio: ${mensajeDe(e)}" }
                            finally { consultando = false }
                        }
                    }
                ) { Text(if (consultando) "Consultando Frankfurter…" else "Convertir") }
                error?.let { Aviso(it, error = true) }
                resultado?.let { r ->
                    Tarjeta {
                        Seccion("Equivalencia estimada")
                        Text("${r.importeOriginal.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()} ${r.monedaOrigen}", color = Paleta.gris)
                        Text("= ${r.importeConvertido.toPlainString()} ${r.monedaDestino}", style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold, color = Paleta.exito)
                        Etiqueta("Tasa", "1 ${r.monedaOrigen} = ${r.tasa.stripTrailingZeros().toPlainString()} ${r.monedaDestino}")
                        Etiqueta("Fecha de la tasa", r.fechaTasa)
                        Text("Valor informativo: no modifica el saldo de la cuenta.", color = Paleta.gris, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ agencias

@Composable
private fun AgenciasScreen(api: MashupApi, alVolver: () -> Unit) {
    val contexto = LocalContext.current
    var permisoResuelto by remember { mutableStateOf(tienePermisoUbicacion(contexto)) }
    var ubicacion by remember { mutableStateOf<Location?>(null) }
    var ubicacionLista by remember { mutableStateOf(false) }
    var agencias by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var intento by remember { mutableIntStateOf(0) }

    LaunchedEffect(intento) {
        error = null
        try {
            val arreglo = JSONArray()
            api.agencias().forEach { a ->
                arreglo.put(JSONObject().put("codigo", a.codigo).put("nombre", a.nombre).put("direccion", a.direccion)
                    .put("ciudad", a.ciudad).put("telefono", a.telefono ?: "").put("horario", a.horario ?: "")
                    .put("servicios", a.servicios ?: "").put("latitud", a.latitud).put("longitud", a.longitud))
            }
            agencias = arreglo.toString()
        } catch (e: Exception) { error = "No se pudieron cargar las agencias: ${mensajeDe(e)}" }
    }
    val pedirPermiso = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permisoResuelto = true }
    LaunchedEffect(Unit) {
        if (!permisoResuelto) pedirPermiso.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    LaunchedEffect(permisoResuelto) {
        if (permisoResuelto) {
            ubicacion = if (tienePermisoUbicacion(contexto)) withTimeoutOrNull(8_000) { ubicacionActual(contexto) } else null
            ubicacionLista = true
        }
    }

    Pantalla("Agencias y rutas", alVolver) { padding ->
        val datos = agencias
        when {
            error != null -> ErrorConReintento(error!!) { intento++ }
            !ubicacionLista || datos == null -> Cargando()
            else -> {
                val html = remember { contexto.assets.open("mapa_agencias.html").bufferedReader().use { it.readText() } }
                val lat = ubicacion?.latitude?.toString() ?: "null"
                val lon = ubicacion?.longitude?.toString() ?: "null"
                AndroidView(
                    modifier = Modifier.padding(padding).fillMaxSize(),
                    factory = { ctx ->
                        @SuppressLint("SetJavaScriptEnabled")
                        val web = WebView(ctx).apply {
                            // MATCH_PARENT: el mapa usa alturas en %, con WRAP_CONTENT quedaría en 0 px.
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String?) {
                                    view.evaluateJavascript("iniciar($datos, $lat, $lon);", null)
                                }
                            }
                            loadDataWithBaseURL("https://eurekabank.local/", html, "text/html", "UTF-8", null)
                        }
                        web
                    }
                )
            }
        }
    }
}

private fun tienePermisoUbicacion(contexto: Context) =
    ContextCompat.checkSelfPermission(contexto, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(contexto, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
private suspend fun ubicacionActual(contexto: Context): Location? {
    val lm = contexto.getSystemService(LocationManager::class.java) ?: return null
    val proveedor = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .firstOrNull { lm.isProviderEnabled(it) } ?: return null
    return suspendCancellableCoroutine { cont ->
        val cancelar = CancellationSignal()
        cont.invokeOnCancellation { cancelar.cancel() }
        LocationManagerCompat.getCurrentLocation(lm, proveedor, cancelar, ContextCompat.getMainExecutor(contexto)) { loc ->
            if (cont.isActive) cont.resume(loc ?: lm.getLastKnownLocation(proveedor))
        }
    }
}

// ------------------------------------------------------------------ pagar con QR

@Composable
private fun PagarQrScreen(api: MashupApi, tokenInicial: String?, alVolver: () -> Unit, alUsarToken: () -> Unit) {
    var contenido by rememberSaveable { mutableStateOf("") }
    var qr by remember { mutableStateOf<ValidacionQr?>(null) }
    var clave by remember { mutableStateOf("") }
    var cuentas by remember { mutableStateOf<List<CuentaMashup>>(emptyList()) }
    var cuenta by remember { mutableStateOf<CuentaMashup?>(null) }
    var importe by remember { mutableStateOf("") }
    var comprobante by remember { mutableStateOf<ResultadoPagoQr?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun validar(texto: String) {
        if (texto.isBlank()) { error = "Escanea un código o escribe el token del comercio."; return }
        trabajando = true; error = null
        scope.launch {
            try {
                val v = api.validarQr(texto.trim())
                if (v.codigo != 1) { error = v.mensaje.ifBlank { "Código QR no válido." }; return@launch }
                cuentas = api.cuentas().filter { (it.estado.isBlank() || it.estado == "ACTIVO") && it.moneda == v.moneda && it.codigo != v.cuentaReceptora }
                cuenta = cuentas.firstOrNull()
                importe = ""
                clave = UUID.randomUUID().toString()   // misma clave si se reintenta: el servidor no cobra dos veces
                qr = v
            } catch (e: Exception) { error = "No se pudo validar el código: ${mensajeDe(e)}" }
            finally { trabajando = false }
        }
    }

    LaunchedEffect(tokenInicial) {
        if (!tokenInicial.isNullOrBlank()) { contenido = tokenInicial; alUsarToken(); validar(tokenInicial) }
    }

    // Lector QR de ZXing: devuelve el texto del código (EUREKABANK|PAY|token).
    val escaner = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { contenido = it; validar(it) } }

    fun reiniciar() { qr = null; comprobante = null; importe = ""; error = null; contenido = "" }

    Pantalla(if (comprobante != null) "Comprobante" else "Pagar con QR", alVolver) { padding ->
        Column(
            Modifier.padding(padding).imePadding().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val pago = comprobante
            val validado = qr
            when {
                pago != null -> {
                    Aviso("Pago realizado correctamente.")
                    Tarjeta {
                        Seccion("Comprobante electrónico")
                        Text(Monedas.dinero(pago.importe, pago.moneda), style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold, color = Paleta.primario)
                        Etiqueta("Comercio", pago.establecimiento)
                        Etiqueta("RUC", pago.ruc)
                        Etiqueta("Cuenta de origen", pago.cuentaOrigen)
                        Etiqueta("Fecha", pago.fecha)
                        Etiqueta("Estado", "CONFIRMADO", destacado = true)
                        Text("Referencia: ${pago.referencia}", color = Paleta.gris, style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace)
                    }
                    Button(onClick = { reiniciar() }, colors = botonPrimario, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Nuevo pago") }
                    OutlinedButton(onClick = alVolver, modifier = Modifier.fillMaxWidth()) { Text("Volver al menú") }
                }
                validado == null -> {
                    Text("Escanea el código QR del comercio con la cámara o escribe su token.", color = Paleta.gris)
                    Button(
                        onClick = {
                            escaner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                .setPrompt("Apunta al código QR del comercio").setBeepEnabled(false).setOrientationLocked(false))
                        },
                        enabled = !trabajando, colors = botonPrimario, modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                        Text("  Escanear con la cámara", fontWeight = FontWeight.Bold)
                    }
                    Seccion("O ingresa el código manualmente")
                    OutlinedTextField(
                        value = contenido, onValueChange = { contenido = it }, singleLine = true,
                        label = { Text("Token del comercio") }, placeholder = { Text("3f1c9a2e-5b7d-4e8a-…") }, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = { validar(contenido) }, enabled = !trabajando, modifier = Modifier.fillMaxWidth()) {
                        Text(if (trabajando) "Validando…" else "Buscar comercio")
                    }
                }
                else -> {
                    Tarjeta {
                        Seccion("Va a pagar a")
                        Text(validado.establecimiento ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Paleta.primario)
                        Etiqueta("RUC", validado.ruc)
                        validado.direccion?.takeIf { it.isNotBlank() }?.let { Etiqueta("Dirección", it) }
                        Etiqueta("Cobra en", Monedas.nombre(validado.moneda ?: ""))
                    }
                    Seccion("Cuenta de origen")
                    if (cuentas.isEmpty()) Aviso("No hay cuentas activas en ${Monedas.nombre(validado.moneda ?: "")} para pagar a este comercio.", error = true)
                    cuentas.forEach { c ->
                        FilterChip(selected = c == cuenta, onClick = { cuenta = c },
                            label = { Text("${c.codigo} · ${c.nombreCliente} · ${Monedas.dinero(c.saldo, c.moneda)}") }, modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedTextField(
                        value = importe, onValueChange = { importe = it.replace(',', '.') }, singleLine = true,
                        label = { Text("Importe (${Monedas.iso(validado.moneda ?: "")})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                    )
                    Text("El pago se debita de inmediato de la cuenta seleccionada.", color = Paleta.gris, style = MaterialTheme.typography.bodySmall)
                    Button(
                        enabled = !trabajando && cuenta != null, colors = botonPrimario, modifier = Modifier.fillMaxWidth().height(52.dp),
                        onClick = {
                            val origen = cuenta ?: return@Button
                            val valor = importe.toBigDecimalOrNull()
                            if (valor == null || valor.signum() <= 0 || valor.stripTrailingZeros().scale() > 2) {
                                error = "Ingresa un importe mayor que cero con hasta dos decimales."; return@Button
                            }
                            if (valor > origen.saldo) { error = "Saldo insuficiente en la cuenta seleccionada."; return@Button }
                            trabajando = true; error = null
                            scope.launch {
                                try {
                                    val r = api.pagarQr(origen.codigo, validado.token ?: contenido, valor, clave)
                                    if (r.codigo == 1) comprobante = r else error = r.mensaje.ifBlank { "No se pudo procesar el pago." }
                                } catch (e: Exception) { error = "No se pudo procesar el pago: ${mensajeDe(e)}" }
                                finally { trabajando = false }
                            }
                        }
                    ) { Text(if (trabajando) "Procesando pago…" else "Confirmar pago", fontWeight = FontWeight.Bold) }
                    OutlinedButton(onClick = { reiniciar() }, enabled = !trabajando, modifier = Modifier.fillMaxWidth()) { Text("Cancelar") }
                }
            }
            error?.let { Aviso(it, error = true) }
        }
    }
}

// ------------------------------------------------------------------ códigos QR

@Composable
private fun CodigosQrScreen(api: MashupApi, alVolver: () -> Unit, alPagar: (String) -> Unit) {
    var codigos by remember { mutableStateOf<List<CodigoQr>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var recarga by remember { mutableIntStateOf(0) }
    LaunchedEffect(recarga) {
        error = null
        try { codigos = api.codigosQr() } catch (e: Exception) { error = "No se pudieron cargar los códigos QR: ${mensajeDe(e)}" }
    }
    Pantalla("Códigos QR de comercios", alVolver) { padding ->
        val lista = codigos
        when {
            error != null -> ErrorConReintento(error!!) { recarga++ }
            lista == null -> Cargando()
            else -> LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("Escanea un código vigente con otro teléfono o toca «Pagar con este código».", color = Paleta.gris) }
                if (lista.isEmpty()) item { Aviso("No hay códigos QR registrados.") }
                items(lista, key = { it.token }) { q ->
                    Tarjeta {
                        if (q.vigente) {
                            val imagen = remember(q.token) { generarQr(PREFIJO_QR + q.token) }
                            imagen?.let {
                                Image(it.asImageBitmap(), contentDescription = "Código QR de ${q.establecimiento}",
                                    modifier = Modifier.size(200.dp).align(Alignment.CenterHorizontally))
                            }
                        }
                        Text(q.establecimiento, fontWeight = FontWeight.Bold, color = Paleta.primario, style = MaterialTheme.typography.titleMedium)
                        Etiqueta("RUC", q.ruc)
                        Etiqueta("Cobra en", Monedas.nombre(q.moneda))
                        Etiqueta("Estado", if (q.vigente) "VIGENTE" else if (q.estado != "ACTIVO") "INACTIVO" else "EXPIRADO", destacado = q.vigente)
                        Text(q.token, color = Paleta.gris, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        if (q.vigente) {
                            Button(onClick = { alPagar(q.token) }, colors = botonPrimario, modifier = Modifier.fillMaxWidth()) { Text("Pagar con este código") }
                        }
                    }
                }
            }
        }
    }
}

private fun generarQr(texto: String): Bitmap? =
    try { BarcodeEncoder().encodeBitmap(texto, BarcodeFormat.QR_CODE, 512, 512) } catch (e: Exception) { null }

// ------------------------------------------------------------------ historial

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistorialScreen(api: MashupApi, alVolver: () -> Unit) {
    var cuentas by remember { mutableStateOf<List<CuentaMashup>>(emptyList()) }
    var filtro by rememberSaveable { mutableStateOf<String?>(null) }
    var pagos by remember { mutableStateOf<List<PagoQr>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var recarga by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { try { cuentas = api.cuentas() } catch (_: Exception) { } }
    LaunchedEffect(filtro, recarga) {
        error = null; pagos = null
        try { pagos = api.pagosQr(filtro) } catch (e: Exception) { error = "No se pudo cargar el historial: ${mensajeDe(e)}" }
    }
    Pantalla("Historial de pagos QR", alVolver) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Seccion("Filtrar por cuenta")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = filtro == null, onClick = { filtro = null }, label = { Text("Todas") })
                    cuentas.forEach { c -> FilterChip(selected = filtro == c.codigo, onClick = { filtro = c.codigo }, label = { Text(c.codigo) }) }
                }
            }
            val lista = pagos
            when {
                error != null -> item { Aviso(error!!, error = true); OutlinedButton(onClick = { recarga++ }) { Text("Reintentar") } }
                lista == null -> item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Paleta.primario) } }
                lista.isEmpty() -> item { Aviso("Aún no hay pagos con QR.") }
                else -> {
                    item {
                        Tarjeta {
                            Etiqueta("Pagos", lista.size.toString())
                            lista.groupBy { it.moneda }.forEach { (m, ps) ->
                                Etiqueta("Total en ${Monedas.nombre(m)}", Monedas.dinero(ps.fold(BigDecimal.ZERO) { a, p -> a + p.importe }, m), destacado = true)
                            }
                        }
                    }
                    items(lista, key = { it.referencia }) { p ->
                        Tarjeta {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(p.establecimiento, fontWeight = FontWeight.Bold, color = Paleta.primario)
                                Text(Monedas.dinero(p.importe, p.moneda), fontWeight = FontWeight.Bold)
                            }
                            Etiqueta("Cuenta de origen", "${p.cuentaOrigen} · ${p.nombreCliente}")
                            Etiqueta("Fecha", p.fecha)
                            Etiqueta("Estado", p.estado, destacado = true)
                            Text("Referencia: ${p.referencia}", color = Paleta.gris, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
}
