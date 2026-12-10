using System.Globalization;
using System.Text.Json;
using Microsoft.Maui.Controls.Shapes;
using ZXing;
using ZXing.Common;
using ZXing.QrCode;

namespace CLIMOV_EurekaBank_SOAP_DOTNET_GR09.Mashup;

/*
 * Pantallas del mashup EurekaBank: conversión de moneda (Frankfurter), agencias con mapa y rutas
 * (Leaflet + OpenStreetMap + OSRM en Resources/Raw/mapa_agencias.html) y pagos con código QR (ZXing.Net).
 */

internal static class Ui
{
    public static readonly Color Primario = Color.FromArgb("#0B1F3A");
    public static readonly Color Secundario = Color.FromArgb("#173F66");
    public static readonly Color Fondo = Color.FromArgb("#F4F7FB");
    public static readonly Color Gris = Color.FromArgb("#64748B");
    public static readonly Color Verde = Color.FromArgb("#16804A");
    public static readonly Color Rojo = Color.FromArgb("#B42318");

    public static Label Texto(string texto, double tamano = 14, bool negrita = false, Color? color = null) => new()
    {
        Text = texto, FontSize = tamano, FontAttributes = negrita ? FontAttributes.Bold : FontAttributes.None,
        TextColor = color ?? Color.FromArgb("#1F2937"), LineBreakMode = LineBreakMode.WordWrap
    };

    public static Label Seccion(string texto) => Texto(texto.ToUpperInvariant(), 12, true, Secundario);

    public static Button Boton(string texto, bool primario = true) => new()
    {
        Text = texto, CornerRadius = 10, HeightRequest = 48, FontAttributes = FontAttributes.Bold,
        BackgroundColor = primario ? Primario : Colors.White, TextColor = primario ? Colors.White : Primario,
        BorderColor = Primario, BorderWidth = primario ? 0 : 1
    };

    public static Border Tarjeta(params View[] hijos)
    {
        var pila = new VerticalStackLayout { Spacing = 6 };
        foreach (var h in hijos) pila.Children.Add(h);
        return new Border
        {
            BackgroundColor = Colors.White, Stroke = Color.FromArgb("#E1E7EF"), Padding = 16,
            StrokeShape = new RoundRectangle { CornerRadius = 14 }, Content = pila
        };
    }

    public static Grid Fila(string nombre, string? valor, bool destacado = false)
    {
        var fila = new Grid { ColumnDefinitions = { new ColumnDefinition(GridLength.Auto), new ColumnDefinition(GridLength.Star) }, ColumnSpacing = 12 };
        fila.Add(Texto(nombre, 13, color: Gris), 0, 0);
        var v = Texto(valor ?? "-", 14, true, destacado ? Verde : null);
        v.HorizontalTextAlignment = TextAlignment.End;
        fila.Add(v, 1, 0);
        return fila;
    }

    public static Border Aviso(string texto, bool error = false) => new()
    {
        BackgroundColor = error ? Color.FromArgb("#FFF0EE") : Color.FromArgb("#E8F5EE"), Padding = 12, StrokeThickness = 0,
        StrokeShape = new RoundRectangle { CornerRadius = 10 }, Content = Texto(texto, 14, color: error ? Rojo : Verde)
    };

    public static Border Campo(View vista) => new()
    {
        BackgroundColor = Colors.White, Stroke = Color.FromArgb("#CBD5E1"), Padding = new Thickness(10, 2),
        StrokeShape = new RoundRectangle { CornerRadius = 10 }, Content = vista
    };

    public static ActivityIndicator Cargando() => new() { IsRunning = true, Color = Primario, VerticalOptions = LayoutOptions.Center };

    public static string MensajeDe(Exception e) => string.IsNullOrWhiteSpace(e.Message) ? "No se pudo conectar con el servidor." : e.Message;

    public static bool LeerImporte(string? texto, out decimal valor) =>
        decimal.TryParse((texto ?? "").Replace(',', '.'), NumberStyles.Number, CultureInfo.InvariantCulture, out valor)
        && valor > 0 && decimal.Round(valor, 2) == valor;
}

/// <summary>Base: título, fondo y contenido construido de forma asíncrona con manejo de errores.</summary>
public abstract class MashupPage : ContentPage
{
    protected MashupPage(string titulo)
    {
        Title = titulo;
        BackgroundColor = Ui.Fondo;
        Content = Ui.Cargando();
    }

    protected async Task Cargar(Func<Task<View>> construir)
    {
        Content = Ui.Cargando();
        try { Content = new ScrollView { Content = await construir() }; }
        catch (Exception e)
        {
            var reintentar = Ui.Boton("Reintentar");
            reintentar.Clicked += async (_, _) => await Cargar(construir);
            Content = new VerticalStackLayout { Padding = 24, Spacing = 12, VerticalOptions = LayoutOptions.Center, Children = { Ui.Aviso(Ui.MensajeDe(e), true), reintentar } };
        }
    }

    protected static VerticalStackLayout Pila(params View[] hijos)
    {
        var pila = new VerticalStackLayout { Padding = 16, Spacing = 12 };
        foreach (var h in hijos) pila.Children.Add(h);
        return pila;
    }
}

// ------------------------------------------------------------------ menú

public sealed class MashupMenuPage : MashupPage
{
    public MashupMenuPage(IMashupApi api) : base("Servicios EurekaBank")
    {
        var pila = Pila(Ui.Texto("Mashup: servicios de EurekaBank combinados con APIs públicas.", color: Ui.Gris));
        void Opcion(string titulo, string detalle, Func<Page> pagina)
        {
            var tarjeta = Ui.Tarjeta(Ui.Texto(titulo, 16, true, Ui.Primario), Ui.Texto(detalle, 13, color: Ui.Gris));
            var toque = new TapGestureRecognizer();
            toque.Tapped += async (_, _) => await Navigation.PushAsync(pagina());
            tarjeta.GestureRecognizers.Add(toque);
            pila.Children.Add(tarjeta);
        }
        Opcion("Pagar con QR", "Escanea el código del comercio y paga desde tu cuenta", () => new PagarQrPage(api));
        Opcion("Códigos QR de comercios", "Códigos de cobro registrados en EurekaBank", () => new CodigosQrPage(api));
        Opcion("Historial de pagos QR", "Pagos realizados y recibidos con QR", () => new HistorialQrPage(api));
        Opcion("Conversión de moneda", "Saldo en otra moneda con tasas de Frankfurter", () => new ConversionPage(api));
        Opcion("Agencias y rutas", "Mapa OpenStreetMap con la mejor ruta (OSRM)", () => new AgenciasPage(api));
        Content = new ScrollView { Content = pila };
    }
}

// ------------------------------------------------------------------ conversión

public sealed class ConversionPage : MashupPage
{
    public ConversionPage(IMashupApi api) : base("Conversión de moneda")
    {
        _ = Cargar(async () =>
        {
            var cuentas = (await api.Cuentas()).Where(c => string.IsNullOrEmpty(c.Estado) || c.Estado == "ACTIVO").ToList();
            var cuenta = new Picker { Title = "Cuenta", ItemsSource = cuentas, SelectedIndex = cuentas.Count > 0 ? 0 : -1 };
            var destino = new Picker { Title = "Convertir a", ItemsSource = Monedas.Destinos, SelectedIndex = 2 };
            var resultado = new VerticalStackLayout { Spacing = 8 };
            var convertir = Ui.Boton("Convertir");
            convertir.Clicked += async (_, _) =>
            {
                resultado.Children.Clear();
                if (cuenta.SelectedItem is not CuentaMashup c || destino.SelectedItem is not string m) return;
                convertir.IsEnabled = false; convertir.Text = "Consultando Frankfurter…";
                try
                {
                    var r = await Frankfurter.Convertir(c.Saldo, c.Moneda, m);
                    resultado.Children.Add(Ui.Tarjeta(
                        Ui.Seccion("Equivalencia estimada"),
                        Ui.Texto($"{r.ImporteOriginal.ToString("N2", CultureInfo.InvariantCulture)} {r.MonedaOrigen}", color: Ui.Gris),
                        Ui.Texto($"= {r.ImporteConvertido.ToString("N2", CultureInfo.InvariantCulture)} {r.MonedaDestino}", 26, true, Ui.Verde),
                        Ui.Fila("Tasa", $"1 {r.MonedaOrigen} = {r.Tasa.ToString("0.######", CultureInfo.InvariantCulture)} {r.MonedaDestino}"),
                        Ui.Fila("Fecha de la tasa", r.FechaTasa),
                        Ui.Texto("Valor informativo: no modifica el saldo de la cuenta.", 12, color: Ui.Gris)));
                }
                catch (Exception e) { resultado.Children.Add(Ui.Aviso("No se pudo consultar la tasa de cambio: " + Ui.MensajeDe(e), true)); }
                finally { convertir.IsEnabled = true; convertir.Text = "Convertir"; }
            };
            return Pila(Ui.Texto("Consulta cuánto vale el saldo de una cuenta en otra moneda. Las tasas vienen de la API pública Frankfurter.", color: Ui.Gris),
                Ui.Seccion("Cuenta"), Ui.Campo(cuenta), Ui.Seccion("Convertir a"), Ui.Campo(destino), convertir, resultado);
        });
    }
}

// ------------------------------------------------------------------ agencias

/// <summary>mapa_agencias.html (Leaflet + OpenStreetMap + OSRM) en un WebView; la app le pasa las agencias y la ubicación.</summary>
public sealed class AgenciasPage : ContentPage
{
    private readonly IMashupApi _api;
    private readonly WebView _web = new();
    private string _llamada = "";
    private bool _cargada;

    public AgenciasPage(IMashupApi api)
    {
        _api = api;
        Title = "Agencias y rutas";
        BackgroundColor = Ui.Fondo;
        Content = Ui.Cargando();
        _web.Navigated += async (_, e) =>
        {
            if (e.Result != WebNavigationResult.Success || _llamada.Length == 0) return;
            var js = _llamada; _llamada = "";   // solo una vez
            await _web.EvaluateJavaScriptAsync(js);
        };
    }

    protected override async void OnAppearing()
    {
        base.OnAppearing();
        if (_cargada) return;
        _cargada = true;
        try
        {
            var agencias = await _api.Agencias();
            var ubicacion = await ObtenerUbicacion();
            await using var archivo = await FileSystem.OpenAppPackageFileAsync("mapa_agencias.html");
            using var lector = new StreamReader(archivo);
            var html = await lector.ReadToEndAsync();
            var datos = JsonSerializer.Serialize(agencias, new JsonSerializerOptions { PropertyNamingPolicy = JsonNamingPolicy.CamelCase });
            var lat = ubicacion?.Latitude.ToString(CultureInfo.InvariantCulture) ?? "null";
            var lon = ubicacion?.Longitude.ToString(CultureInfo.InvariantCulture) ?? "null";
            _llamada = $"iniciar({datos}, {lat}, {lon});";
            _web.Source = new HtmlWebViewSource { Html = html, BaseUrl = "https://eurekabank.local/" };
            Content = _web;
        }
        catch (Exception e)
        {
            Content = new VerticalStackLayout { Padding = 24, VerticalOptions = LayoutOptions.Center, Children = { Ui.Aviso("No se pudieron cargar las agencias: " + Ui.MensajeDe(e), true) } };
        }
    }

    private static async Task<Location?> ObtenerUbicacion()
    {
        try
        {
            if (await Permissions.RequestAsync<Permissions.LocationWhenInUse>() != PermissionStatus.Granted) return null;
            return await Geolocation.GetLocationAsync(new GeolocationRequest(GeolocationAccuracy.Medium, TimeSpan.FromSeconds(8)))
                ?? await Geolocation.GetLastKnownLocationAsync();
        }
        catch (Exception)
        {
            return null;   // sin GPS o sin permiso: el mapa usa el centro de Quito
        }
    }
}

// ------------------------------------------------------------------ pagar con QR

/// <summary>Pago con QR: foto del código (o token escrito) → validar en el servidor → confirmar → comprobante.</summary>
public sealed class PagarQrPage : ContentPage
{
    private readonly IMashupApi _api;
    private Entry _token = new();
    private VerticalStackLayout _mensajes = new() { Spacing = 8 };
    private bool _trabajando;

    public PagarQrPage(IMashupApi api, string? tokenInicial = null)
    {
        _api = api;
        Title = "Pagar con QR";
        BackgroundColor = Ui.Fondo;
        MostrarEscaneo(tokenInicial);
        if (!string.IsNullOrWhiteSpace(tokenInicial)) Dispatcher.Dispatch(async () => await Validar(tokenInicial));
    }

    // Cada pantalla crea controles nuevos: en Android una vista no puede tener dos padres.
    private void MostrarEscaneo(string? texto = null)
    {
        _token = new Entry { Placeholder = "Token del comercio (3f1c9a2e-5b7d-…)", Keyboard = Keyboard.Plain, Text = texto };
        _mensajes = new VerticalStackLayout { Spacing = 8 };
        var escanear = Ui.Boton("Escanear con la cámara");
        escanear.Clicked += async (_, _) => await Escanear(galeria: false);
        var galeria = Ui.Boton("Elegir imagen del QR", primario: false);
        galeria.Clicked += async (_, _) => await Escanear(galeria: true);
        var buscar = Ui.Boton("Buscar comercio", primario: false);
        buscar.Clicked += async (_, _) => await Validar(_token.Text);
        Content = new ScrollView
        {
            Content = new VerticalStackLayout
            {
                Padding = 16, Spacing = 12,
                Children =
                {
                    Ui.Texto("Toma una foto al código QR del comercio (completo y enfocado), elige una imagen o escribe su token.", color: Ui.Gris),
                    escanear, galeria, Ui.Seccion("O ingresa el código manualmente"), Ui.Campo(_token), buscar, _mensajes
                }
            }
        };
    }

    /// <summary>Foto con la app de cámara (o imagen de la galería) y lectura del QR con ZXing.Net.</summary>
    private async Task Escanear(bool galeria)
    {
        if (_trabajando) return;
        _mensajes.Children.Clear();
        try
        {
            FileResult? foto;
            if (galeria) foto = await MediaPicker.Default.PickPhotoAsync(new MediaPickerOptions { Title = "Imagen del código QR" });
            else
            {
                if (!MediaPicker.Default.IsCaptureSupported) { Mensaje("Este teléfono no tiene cámara. Elige una imagen o escribe el token.", true); return; }
                if (await Permissions.RequestAsync<Permissions.Camera>() != PermissionStatus.Granted)
                {
                    Mensaje("Se necesita permiso de cámara para escanear. También puedes elegir una imagen o escribir el token.", true);
                    return;
                }
                foto = await MediaPicker.Default.CapturePhotoAsync(new MediaPickerOptions { Title = "Código QR del comercio" });
            }
            if (foto is null) return;   // canceló

            _trabajando = true;
            Mensaje("Leyendo el código QR…", false);
            byte[] bytes;
            await using (var flujo = await foto.OpenReadAsync())
            using (var memoria = new MemoryStream())
            {
                await flujo.CopyToAsync(memoria);
                bytes = memoria.ToArray();
            }
            var texto = await Task.Run(() => LectorQr.Leer(bytes));
            _trabajando = false;
            _mensajes.Children.Clear();
            if (texto is null) { Mensaje("No se encontró un código QR en la imagen. Acércate y que el código salga completo y enfocado.", true); return; }
            _token.Text = texto;
            await Validar(texto);
        }
        catch (Exception)
        {
            _trabajando = false;
            _mensajes.Children.Clear();
            Mensaje("No se pudo abrir la cámara. Elige una imagen o escribe el token del QR.", true);
        }
    }

    private async Task Validar(string? contenido)
    {
        if (_trabajando) return;
        _mensajes.Children.Clear();
        if (string.IsNullOrWhiteSpace(contenido)) { Mensaje("Escanea un código o escribe el token del comercio.", true); return; }
        _trabajando = true;
        try
        {
            var qr = await _api.ValidarQr(contenido.Trim());
            if (qr.Codigo != 1) { Mensaje(string.IsNullOrWhiteSpace(qr.Mensaje) ? "Código QR no válido." : qr.Mensaje, true); return; }
            var cuentas = (await _api.Cuentas())
                .Where(c => (string.IsNullOrEmpty(c.Estado) || c.Estado == "ACTIVO") && c.Moneda == qr.Moneda && c.Codigo != qr.CuentaReceptora).ToList();
            MostrarConfirmacion(qr, cuentas);
        }
        catch (Exception e) { Mensaje("No se pudo validar el código: " + Ui.MensajeDe(e), true); }
        finally { _trabajando = false; }
    }

    private void MostrarConfirmacion(ValidacionQr qr, List<CuentaMashup> cuentas)
    {
        _mensajes = new VerticalStackLayout { Spacing = 8 };
        var clave = Guid.NewGuid().ToString();   // misma clave si se reintenta: el servidor no cobra dos veces
        var cuenta = new Picker { Title = "Cuenta de origen", ItemsSource = cuentas, SelectedIndex = cuentas.Count > 0 ? 0 : -1 };
        var importe = new Entry { Placeholder = $"Importe ({Monedas.Iso(qr.Moneda)})", Keyboard = Keyboard.Numeric };
        var confirmar = Ui.Boton("Confirmar pago");
        var cancelar = Ui.Boton("Cancelar", primario: false);
        cancelar.Clicked += (_, _) => MostrarEscaneo();
        confirmar.Clicked += async (_, _) =>
        {
            _mensajes.Children.Clear();
            if (cuenta.SelectedItem is not CuentaMashup origen) { Mensaje("Selecciona la cuenta de origen.", true); return; }
            if (!Ui.LeerImporte(importe.Text, out var valor)) { Mensaje("Ingresa un importe mayor que cero con hasta dos decimales.", true); return; }
            if (valor > origen.Saldo) { Mensaje("Saldo insuficiente en la cuenta seleccionada.", true); return; }
            confirmar.IsEnabled = false; confirmar.Text = "Procesando pago…";
            try
            {
                var r = await _api.PagarQr(origen.Codigo, qr.Token ?? _token.Text ?? "", valor, clave);
                if (r.Codigo == 1) MostrarComprobante(r);
                else Mensaje(string.IsNullOrWhiteSpace(r.Mensaje) ? "No se pudo procesar el pago." : r.Mensaje, true);
            }
            catch (Exception e) { Mensaje("No se pudo procesar el pago: " + Ui.MensajeDe(e), true); }
            finally { confirmar.IsEnabled = true; confirmar.Text = "Confirmar pago"; }
        };

        var datos = new List<View> { Ui.Seccion("Va a pagar a"), Ui.Texto(qr.Establecimiento ?? "", 22, true, Ui.Primario), Ui.Fila("RUC", qr.Ruc) };
        if (!string.IsNullOrWhiteSpace(qr.Direccion)) datos.Add(Ui.Fila("Dirección", qr.Direccion));
        datos.Add(Ui.Fila("Cobra en", Monedas.Nombre(qr.Moneda)));
        var pila = new VerticalStackLayout { Padding = 16, Spacing = 12, Children = { Ui.Tarjeta([.. datos]), Ui.Seccion("Cuenta de origen") } };
        if (cuentas.Count == 0) pila.Children.Add(Ui.Aviso($"No hay cuentas activas en {Monedas.Nombre(qr.Moneda)} para pagar a este comercio.", true));
        else pila.Children.Add(Ui.Campo(cuenta));
        pila.Children.Add(Ui.Campo(importe));
        pila.Children.Add(Ui.Texto("El pago se debita de inmediato de la cuenta seleccionada.", 12, color: Ui.Gris));
        pila.Children.Add(confirmar);
        pila.Children.Add(cancelar);
        pila.Children.Add(_mensajes);
        Content = new ScrollView { Content = pila };
    }

    private void MostrarComprobante(ResultadoPagoQr r)
    {
        Title = "Comprobante";
        var nuevo = Ui.Boton("Nuevo pago");
        nuevo.Clicked += (_, _) => { Title = "Pagar con QR"; MostrarEscaneo(); };
        var volver = Ui.Boton("Volver al menú", primario: false);
        volver.Clicked += async (_, _) => await Navigation.PopAsync();
        var referencia = Ui.Texto("Referencia: " + r.Referencia, 12, color: Ui.Gris);
        referencia.FontFamily = "monospace";
        Content = new ScrollView
        {
            Content = new VerticalStackLayout
            {
                Padding = 16, Spacing = 12,
                Children =
                {
                    Ui.Aviso("Pago realizado correctamente."),
                    Ui.Tarjeta(Ui.Seccion("Comprobante electrónico"), Ui.Texto(Monedas.Dinero(r.Importe, r.Moneda), 28, true, Ui.Primario),
                        Ui.Fila("Comercio", r.Establecimiento), Ui.Fila("RUC", r.Ruc), Ui.Fila("Cuenta de origen", r.CuentaOrigen),
                        Ui.Fila("Fecha", r.Fecha), Ui.Fila("Estado", "CONFIRMADO", destacado: true), referencia),
                    nuevo, volver
                }
            }
        };
    }

    private void Mensaje(string texto, bool error) => _mensajes.Children.Add(Ui.Aviso(texto, error));
}

// ------------------------------------------------------------------ códigos QR

public sealed class CodigosQrPage : MashupPage
{
    public const string PrefijoQr = "EUREKABANK|PAY|";

    public CodigosQrPage(IMashupApi api) : base("Códigos QR de comercios")
    {
        _ = Cargar(async () =>
        {
            var codigos = await api.CodigosQr();
            var pila = Pila(Ui.Texto("Escanea un código vigente con otro teléfono o toca «Pagar con este código».", color: Ui.Gris));
            if (codigos.Count == 0) pila.Children.Add(Ui.Aviso("No hay códigos QR registrados."));
            foreach (var q in codigos)
            {
                var hijos = new List<View>();
                if (q.Vigente)
                    hijos.Add(new GraphicsView { Drawable = new QrDibujo(PrefijoQr + q.Token), WidthRequest = 200, HeightRequest = 200, HorizontalOptions = LayoutOptions.Center });
                hijos.Add(Ui.Texto(q.Establecimiento, 17, true, Ui.Primario));
                hijos.Add(Ui.Fila("RUC", q.Ruc));
                hijos.Add(Ui.Fila("Cobra en", Monedas.Nombre(q.Moneda)));
                hijos.Add(Ui.Fila("Estado", q.Vigente ? "VIGENTE" : q.Estado != "ACTIVO" ? "INACTIVO" : "EXPIRADO", destacado: q.Vigente));
                hijos.Add(Ui.Texto(q.Token, 12, color: Ui.Gris));
                if (q.Vigente)
                {
                    var pagar = Ui.Boton("Pagar con este código");
                    var token = q.Token;
                    pagar.Clicked += async (_, _) => await Navigation.PushAsync(new PagarQrPage(api, token));
                    hijos.Add(pagar);
                }
                pila.Children.Add(Ui.Tarjeta([.. hijos]));
            }
            return pila;
        });
    }

    /// <summary>Dibuja el código QR (matriz de ZXing.Net) en un GraphicsView.</summary>
    private sealed class QrDibujo(string texto) : IDrawable
    {
        private readonly BitMatrix _matriz = new QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, 0, 0,
            new Dictionary<EncodeHintType, object> { [EncodeHintType.MARGIN] = 2, [EncodeHintType.ERROR_CORRECTION] = ZXing.QrCode.Internal.ErrorCorrectionLevel.M });

        public void Draw(ICanvas canvas, RectF area)
        {
            var lado = Math.Min(area.Width, area.Height);
            var modulo = lado / _matriz.Width;
            canvas.FillColor = Colors.White;
            canvas.FillRectangle(0, 0, lado, lado);
            canvas.FillColor = Colors.Black;
            for (var y = 0; y < _matriz.Height; y++)
                for (var x = 0; x < _matriz.Width; x++)
                    if (_matriz[x, y]) canvas.FillRectangle(x * modulo, y * modulo, modulo + 0.5f, modulo + 0.5f);
        }
    }
}

// ------------------------------------------------------------------ historial

public sealed class HistorialQrPage : MashupPage
{
    private readonly IMashupApi _api;
    private List<CuentaMashup> _cuentas = [];
    private string? _filtro;

    public HistorialQrPage(IMashupApi api) : base("Historial de pagos QR")
    {
        _api = api;
        _ = Cargar(Construir);
    }

    private async Task<View> Construir()
    {
        if (_cuentas.Count == 0) _cuentas = await _api.Cuentas();
        var pagos = await _api.PagosQr(_filtro);
        var opciones = new List<string> { "Todas las cuentas" };
        opciones.AddRange(_cuentas.Select(c => c.Codigo));
        var filtro = new Picker { Title = "Filtrar por cuenta", ItemsSource = opciones, SelectedIndex = _filtro is null ? 0 : opciones.IndexOf(_filtro) };
        filtro.SelectedIndexChanged += async (_, _) =>
        {
            _filtro = filtro.SelectedIndex <= 0 ? null : opciones[filtro.SelectedIndex];
            await Cargar(Construir);
        };
        var pila = Pila(Ui.Seccion("Filtrar por cuenta"), Ui.Campo(filtro));
        if (pagos.Count == 0) { pila.Children.Add(Ui.Aviso("Aún no hay pagos con QR.")); return pila; }
        var totales = new List<View> { Ui.Fila("Pagos", pagos.Count.ToString(CultureInfo.InvariantCulture)) };
        foreach (var g in pagos.GroupBy(p => p.Moneda))
            totales.Add(Ui.Fila($"Total en {Monedas.Nombre(g.Key)}", Monedas.Dinero(g.Sum(p => p.Importe), g.Key), destacado: true));
        pila.Children.Add(Ui.Tarjeta([.. totales]));
        foreach (var p in pagos)
            pila.Children.Add(Ui.Tarjeta(
                Ui.Texto($"{p.Establecimiento} · {Monedas.Dinero(p.Importe, p.Moneda)}", 16, true, Ui.Primario),
                Ui.Fila("Cuenta de origen", $"{p.CuentaOrigen} · {p.NombreCliente}"),
                Ui.Fila("Fecha", p.Fecha), Ui.Fila("Estado", p.Estado, destacado: true),
                Ui.Texto("Referencia: " + p.Referencia, 12, color: Ui.Gris)));
        return pila;
    }
}
