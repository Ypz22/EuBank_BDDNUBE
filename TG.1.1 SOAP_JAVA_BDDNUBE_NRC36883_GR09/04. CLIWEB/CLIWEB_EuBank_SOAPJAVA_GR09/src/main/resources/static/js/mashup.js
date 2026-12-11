/*
 * EurekaBank Mashup web: conversión de moneda (Frankfurter), agencias con mapa y rutas
 * (Leaflet + OpenStreetMap + OSRM) y pagos con código QR (html5-qrcode + qrcode-generator).
 *
 * Es el mismo archivo en los cuatro clientes web. Cada cliente llama a
 * EurekaMashup.init(adaptador) con funciones que consultan su propio servidor (SOAP o REST):
 *   cuentas(), agencias(), codigosQR(), validarQR(token),
 *   pagarQR({cuentaOrigen, token, importe, claveIdempotencia}), pagosQR(cuenta)
 * y, opcionalmente, alPagar() para refrescar la vista de cuentas después de un pago.
 */
(function () {
  'use strict';

  const PREFIJO_QR = 'EUREKABANK|PAY|';
  const MONEDA_ISO = { '01': 'PEN', '02': 'USD' };
  const MONEDA_NOMBRE = { '01': 'Soles', '02': 'Dólares' };
  const DESTINOS = ['USD', 'PEN', 'EUR', 'GBP', 'JPY', 'MXN', 'COP', 'BRL', 'CAD', 'CHF'];
  const FRANKFURTER = 'https://api.frankfurter.dev/v2/rates';
  const OSRM = 'https://router.project-osrm.org/route/v1/driving/';
  const QUITO = [-0.1807, -78.4678];
  const CDN = {
    leafletCss: 'https://unpkg.com/leaflet@1.9.4/dist/leaflet.css',
    leafletJs: 'https://unpkg.com/leaflet@1.9.4/dist/leaflet.js',
    lectorQr: 'https://unpkg.com/html5-qrcode@2.3.8/html5-qrcode.min.js',
    generadorQr: 'https://unpkg.com/qrcode-generator@1.4.4/qrcode.js'
  };

  let api = null;
  let nav = null;
  const cargados = new Set();
  const estado = { cuentas: [], codigos: [], mapa: null, origen: null, marcadorOrigen: null, capaRutas: null,
    agencias: [], seleccionada: null, lector: null, qr: null, clave: null };

  // ------------------------------------------------------------------ utilidades

  const $ = (id) => document.getElementById(id);
  const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const dinero = (monto, moneda) => `${moneda === '01' ? 'S/' : '$'} ${Number(monto || 0).toFixed(2)}`;
  const iso = (moneda) => MONEDA_ISO[moneda] || moneda || 'USD';
  const mostrar = (el, visible) => el && el.classList.toggle('hidden', !visible);
  const uuid = () => (window.crypto && crypto.randomUUID) ? crypto.randomUUID()
    : 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
      const r = Math.random() * 16 | 0; return (c === 'x' ? r : (r & 0x3 | 0x8)).toString(16);
    });

  function aviso(el, texto, tipo) {
    if (!el) return;
    const clases = { error: 'border-red-400 bg-red-100 text-red-700', ok: 'border-green-400 bg-green-50 text-green-800',
      info: 'border-slate-300 bg-slate-100 text-slate-800' };
    el.className = `mb-4 rounded-lg border px-4 py-3 text-sm ${clases[tipo || 'info']}`;
    el.textContent = texto;
    mostrar(el, !!texto);
  }

  function cargarRecurso(url) {
    if (cargados.has(url)) return Promise.resolve();
    return new Promise((resolve, reject) => {
      const css = url.endsWith('.css');
      const el = document.createElement(css ? 'link' : 'script');
      if (css) { el.rel = 'stylesheet'; el.href = url; } else { el.src = url; }
      el.onload = () => { cargados.add(url); resolve(); };
      el.onerror = () => reject(new Error('No se pudo cargar ' + url));
      document.head.appendChild(el);
    });
  }

  /** Acepta EUREKABANK|PAY|token, un enlace con ?token= o el token solo. */
  function extraerToken(texto) {
    let t = String(texto || '').trim();
    if (t.toUpperCase().startsWith(PREFIJO_QR)) t = t.slice(PREFIJO_QR.length);
    else if (t.includes('token=')) t = decodeURIComponent(t.split('token=')[1].split(/[&#]/)[0]);
    return t.trim().toLowerCase();
  }

  async function leerCuentas() {
    estado.cuentas = (await api.cuentas()).filter((c) => !c.estado || c.estado === 'ACTIVO');
    return estado.cuentas;
  }

  // ------------------------------------------------------------------ estructura

  const tarjeta = (titulo, subtitulo, cuerpo) => `
    <div class="overflow-hidden rounded-xl bg-white shadow-lg">
      <div class="bg-gradient-to-r from-eubank-primary to-eubank-secondary px-6 py-4 text-white"><h2 class="text-lg font-bold">${titulo}</h2></div>
      <div class="p-6">
        <div class="mb-6 rounded-lg bg-gradient-to-r from-slate-50 to-slate-100 p-4 shadow-sm">
          <h3 class="text-lg font-semibold text-eubank-primary">${titulo}</h3><p class="text-sm text-gray-600">${subtitulo}</p>
        </div>${cuerpo}
      </div>
    </div>`;

  const campo = 'mt-2 w-full rounded-lg border border-gray-300 px-3 py-2';
  const botonPrimario = 'rounded-lg bg-gradient-to-r from-eubank-primary to-eubank-secondary px-6 py-2 font-medium text-white transition hover:-translate-y-0.5 hover:shadow-lg disabled:opacity-60';
  const botonSecundario = 'rounded-lg bg-gray-200 px-4 py-2 text-gray-800 hover:bg-gray-300';

  const PANELES = {
    'mashup-conversion': ['Conversión de moneda', tarjeta('Conversión de moneda',
      'Consulta el equivalente de un importe de tu cuenta en otra moneda con la tasa de referencia de la API pública Frankfurter.', `
      <form id="mxConvForm" class="grid gap-4 md:grid-cols-[minmax(0,1fr)_minmax(0,0.8fr)_200px_auto] md:items-end">
        <label class="text-sm font-medium text-gray-700">Cuenta de origen<select id="mxConvCuenta" required class="${campo}"></select></label>
        <label class="text-sm font-medium text-gray-700">Importe a convertir<input id="mxConvImporte" type="number" min="0.01" step="0.01" required inputmode="decimal" placeholder="Escribe un importe" class="${campo}"/></label>
        <label class="text-sm font-medium text-gray-700">Convertir a<select id="mxConvMoneda" class="${campo}">${DESTINOS.map((m) => `<option>${m}</option>`).join('')}</select></label>
        <button id="mxConvBoton" class="${botonPrimario}">Convertir</button>
      </form>
      <div id="mxConvAviso" class="hidden"></div>
      <div id="mxConvResultado" class="mt-6 hidden rounded-xl border border-slate-200 bg-slate-50 p-6"></div>`)],

    'mashup-agencias': ['Agencias', tarjeta('Agencias y rutas',
      'Mapa de OpenStreetMap con las agencias de EurekaBank ordenadas por distancia y la mejor ruta calculada con OSRM. Toca el mapa para cambiar el punto de partida.', `
      <div id="mxAgAviso" class="hidden"></div>
      <div class="grid gap-6 lg:grid-cols-[1fr_360px]">
        <div id="mxMapa" class="mashup-mapa h-[480px] w-full rounded-xl border border-gray-200"></div>
        <div class="space-y-4">
          <button id="mxUbicacion" type="button" class="${botonSecundario} w-full">Usar mi ubicación</button>
          <div id="mxRuta"></div>
          <h4 class="text-xs font-bold uppercase tracking-widest text-eubank-secondary">Agencias activas</h4>
          <div id="mxListaAgencias" class="max-h-[340px] space-y-2 overflow-y-auto pr-1"></div>
        </div>
      </div>`)],

    'mashup-pagos': ['Pagos QR', tarjeta('Pagos con código QR',
      'Paga a un comercio escaneando su código QR. El QR solo contiene un token: el servidor valida el comercio, debita la cuenta y acredita al comercio en una sola transacción.', `
      <div class="mb-6 flex flex-wrap gap-2" role="tablist">
        <button type="button" class="mx-sub rounded-lg px-4 py-2 text-sm font-medium" data-sub="mxPagar">Pagar con QR</button>
        <button type="button" class="mx-sub rounded-lg px-4 py-2 text-sm font-medium" data-sub="mxCodigos">Códigos de comercios</button>
        <button type="button" class="mx-sub rounded-lg px-4 py-2 text-sm font-medium" data-sub="mxHistorial">Historial de pagos</button>
      </div>

      <section id="mxPagar" class="mx-subpanel">
        <div id="mxPagoAviso" class="hidden"></div>
        <div id="mxPaso1" class="grid gap-6 lg:grid-cols-2">
          <div>
            <div id="mxLector" class="overflow-hidden rounded-xl border border-dashed border-gray-300 bg-gray-50 text-center text-sm text-gray-500"><p class="p-10">La cámara está apagada.</p></div>
            <div class="mt-3 flex gap-2"><button id="mxCamara" type="button" class="${botonPrimario}">Escanear con la cámara</button><button id="mxDetener" type="button" class="${botonSecundario} hidden">Detener cámara</button></div>
          </div>
          <form id="mxManual" class="space-y-4">
            <p class="text-sm text-gray-600">¿No tienes cámara? Escribe el token del comercio o pega el contenido del QR.</p>
            <label class="block text-sm font-medium text-gray-700">Código del comercio<input id="mxToken" autocomplete="off" spellcheck="false" placeholder="ej. 3f1c9a2e-5b7d-4e8a-9c6f-1a2b3c4d5e6f" class="${campo} font-mono"></label>
            <button class="${botonPrimario}">Buscar comercio</button>
          </form>
        </div>
        <form id="mxPaso2" class="hidden max-w-xl space-y-4">
          <div class="rounded-xl border border-slate-200 bg-slate-50 p-5">
            <p class="text-xs font-bold uppercase tracking-widest text-eubank-secondary">Va a pagar a</p>
            <p id="mxComercio" class="mt-1 text-xl font-bold text-eubank-primary"></p>
            <p id="mxComercioDetalle" class="text-sm text-gray-600"></p>
          </div>
          <label class="block text-sm font-medium text-gray-700">Cuenta de origen<select id="mxCuentaPago" required class="${campo}"></select></label>
          <label class="block text-sm font-medium text-gray-700"><span id="mxImporteEtiqueta">Importe</span><input id="mxImporte" type="number" required min="0.01" step="0.01" placeholder="0.00" class="${campo}"></label>
          <p class="text-xs text-gray-500">El pago se debita de inmediato de la cuenta seleccionada.</p>
          <div class="flex justify-end gap-3"><button id="mxCancelar" type="button" class="${botonSecundario}">Cancelar</button><button id="mxConfirmar" class="${botonPrimario}">Confirmar pago</button></div>
        </form>
        <div id="mxPaso3" class="hidden max-w-xl"></div>
      </section>

      <section id="mxCodigos" class="mx-subpanel hidden">
        <div id="mxCodigosAviso" class="hidden"></div>
        <div id="mxListaCodigos" class="grid gap-4 sm:grid-cols-2 xl:grid-cols-3"></div>
      </section>

      <section id="mxHistorial" class="mx-subpanel hidden">
        <label class="mb-4 block max-w-xs text-sm font-medium text-gray-700">Filtrar por cuenta<select id="mxHistCuenta" class="${campo}"><option value="">-- Todas las cuentas --</option></select></label>
        <div id="mxHistAviso" class="hidden"></div>
        <div id="mxHistTotales" class="mb-4 flex flex-wrap gap-3"></div>
        <div class="overflow-x-auto"><table class="min-w-full divide-y divide-gray-200"><thead><tr><th>Fecha</th><th>Referencia</th><th>Cuenta origen</th><th>Comercio</th><th>Importe</th><th>Estado</th></tr></thead><tbody id="mxHistCuerpo" class="divide-y divide-gray-200 bg-white"></tbody></table></div>
      </section>`)]
  };

  function construir(contenedor) {
    const estilo = document.createElement('style');
    estilo.textContent = `
      .mashup-mapa{position:relative;z-index:0}
      .mx-sub{background:#f1f5f9;color:#173f66}.mx-sub.mx-activo{background:#0b1f3a;color:#fff}
      #mashup-pagos table thead,#mashup-pagos table thead th{background:#0b1f3a;color:#fff}
      #mashup-pagos table th{padding:.75rem 1rem;text-align:left;font-size:.75rem;text-transform:uppercase;white-space:nowrap}
      #mashup-pagos table td{padding:.75rem 1rem;font-size:.875rem;white-space:nowrap}
      #mxLector video{width:100%!important}
      .mx-agencia.mx-sel{border-color:#173f66;box-shadow:0 0 0 2px #c7d7ea}`;
    document.head.appendChild(estilo);

    const plantilla = nav.querySelector('.tab-button:not(.active)') || nav.querySelector('.tab-button');
    Object.entries(PANELES).forEach(([id, [etiqueta, html]]) => {
      const boton = document.createElement('button');
      boton.type = 'button';
      boton.className = plantilla ? plantilla.className.replace(/\bactive\b|\bbg-white\/15\b/g, ' ') : 'tab-button';
      if (!boton.classList.contains('tab-button')) boton.classList.add('tab-button');
      boton.dataset.tab = id;
      boton.textContent = etiqueta;
      nav.appendChild(boton);

      const panel = document.createElement('section');
      panel.id = id;
      panel.className = 'tab-pane hidden';
      panel.innerHTML = html;
      contenedor.appendChild(panel);
    });

    // Activación propia de las pestañas del mashup (la página puede tener su propio manejador).
    nav.addEventListener('click', (e) => {
      const boton = e.target.closest('.tab-button');
      if (!boton) return;
      if (boton.dataset.tab !== 'mashup-pagos') detenerLector();
      if (!PANELES[boton.dataset.tab]) return;
      nav.querySelectorAll('.tab-button').forEach((b) => {
        const on = b === boton;
        b.classList.toggle('active', on);
        b.classList.toggle('bg-white/15', on);
        b.classList.toggle('text-white', on);
        b.classList.toggle('text-white/75', !on);
      });
      document.querySelectorAll('.tab-pane').forEach((p) => p.classList.toggle('hidden', p.id !== boton.dataset.tab));
      abrir(boton.dataset.tab);
    });
  }

  function abrir(id) {
    if (id === 'mashup-conversion') abrirConversion();
    if (id === 'mashup-agencias') abrirAgencias();
    if (id === 'mashup-pagos') abrirPagos();
  }

  // ------------------------------------------------------------------ conversión

  async function abrirConversion() {
    aviso($('mxConvAviso'), '');
    try {
      const cuentas = await leerCuentas();
      $('mxConvCuenta').innerHTML = cuentas.map((c) =>
        `<option value="${esc(c.codigo)}">${esc(c.codigo)} · ${esc(c.nombreCliente)} · ${dinero(c.saldo, c.moneda)}</option>`).join('');
      actualizarLimiteImporte();
    } catch (e) { aviso($('mxConvAviso'), 'No se pudieron cargar las cuentas: ' + e.message, 'error'); }
  }

  function actualizarLimiteImporte() {
    const cuenta = estado.cuentas.find((c) => c.codigo === $('mxConvCuenta').value);
    const importe = $('mxConvImporte');
    const saldo = Number(cuenta?.saldo);
    const saldoValido = Number.isFinite(saldo) && saldo >= 0;

    importe.max = saldoValido ? String(saldo) : '0';
    importe.value = '';
    mostrar($('mxConvResultado'), false);
    aviso($('mxConvAviso'), '');
  }

  async function convertir(e) {
    e.preventDefault();
    const cuenta = estado.cuentas.find((c) => c.codigo === $('mxConvCuenta').value);
    if (!cuenta) return;
    const importe = Number($('mxConvImporte').value);
    const saldo = Number(cuenta.saldo);
    if (!Number.isFinite(importe) || importe <= 0) {
      return aviso($('mxConvAviso'), 'Escribe un importe mayor que cero.', 'error');
    }
    if (importe > saldo) {
      return aviso($('mxConvAviso'), `El importe no puede superar el saldo disponible de ${dinero(saldo, cuenta.moneda)}.`, 'error');
    }
    const origen = iso(cuenta.moneda), destino = $('mxConvMoneda').value, boton = $('mxConvBoton');
    boton.disabled = true; boton.textContent = 'Consultando Frankfurter…'; aviso($('mxConvAviso'), '');
    try {
      let tasa = 1, fecha = new Date().toISOString().slice(0, 10);
      if (origen !== destino) {
        const r = await fetch(`${FRANKFURTER}?base=${origen}&quotes=${destino}`, { headers: { Accept: 'application/json' } });
        if (!r.ok) throw new Error('Frankfurter respondió HTTP ' + r.status);
        const datos = await r.json();
        const fila = Array.isArray(datos) ? datos.find((x) => x.quote === destino) : null;
        if (!fila) throw new Error('Frankfurter no devolvió una tasa para ' + destino);
        tasa = Number(fila.rate); fecha = fila.date;
      }
      const convertido = importe * tasa;
      const formato = (n, m) => new Intl.NumberFormat('es-EC', { style: 'currency', currency: m }).format(n);
      $('mxConvResultado').innerHTML = `
        <p class="text-xs font-bold uppercase tracking-widest text-eubank-secondary">Equivalencia estimada</p>
        <div class="mt-2 flex flex-wrap items-baseline gap-3 text-2xl font-bold text-eubank-primary">
          <span>${esc(formato(importe, origen))}</span><span class="text-gray-400">→</span><span class="text-green-700">${esc(formato(convertido, destino))}</span>
        </div>
        <p class="mt-2 text-sm text-gray-600">Cuenta ${esc(cuenta.codigo)} (${esc(MONEDA_NOMBRE[cuenta.moneda] || origen)}) · Tasa: 1 ${origen} = ${tasa.toLocaleString('es-EC', { maximumFractionDigits: 6 })} ${destino} · Fecha de la tasa: ${esc(fecha)}</p>
        <p class="mt-1 text-xs text-gray-500">La equivalencia es informativa y no modifica el saldo. Fuente: Frankfurter (api.frankfurter.dev).</p>`;
      mostrar($('mxConvResultado'), true);
    } catch (err) {
      mostrar($('mxConvResultado'), false);
      aviso($('mxConvAviso'), 'No se pudo consultar la tasa de cambio: ' + err.message, 'error');
    } finally { boton.disabled = false; boton.textContent = 'Convertir'; }
  }

  // ------------------------------------------------------------------ agencias

  function distanciaKm(a, b) {
    const R = 6371, r = (x) => x * Math.PI / 180;
    const dLat = r(b[0] - a[0]), dLon = r(b[1] - a[1]);
    const h = Math.sin(dLat / 2) ** 2 + Math.cos(r(a[0])) * Math.cos(r(b[0])) * Math.sin(dLon / 2) ** 2;
    return 2 * R * Math.asin(Math.sqrt(h));
  }

  async function abrirAgencias() {
    if (estado.mapa) { setTimeout(() => estado.mapa.invalidateSize(), 50); return; }
    aviso($('mxAgAviso'), 'Cargando agencias…', 'info');
    try {
      await cargarRecurso(CDN.leafletCss);
      await cargarRecurso(CDN.leafletJs);
      const lista = await api.agencias();
      estado.agencias = lista.filter((a) => Math.abs(a.latitud) <= 90 && Math.abs(a.longitud) <= 180);
    } catch (e) { aviso($('mxAgAviso'), 'No se pudieron cargar las agencias: ' + e.message, 'error'); return; }

    const L = window.L;
    estado.mapa = L.map('mxMapa').setView(QUITO, 12);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '&copy; OpenStreetMap' }).addTo(estado.mapa);
    estado.mapa.on('click', (ev) => fijarOrigen([ev.latlng.lat, ev.latlng.lng], 'Origen cambiado al punto marcado en el mapa.'));
    estado.agencias.forEach((a) => L.marker([a.latitud, a.longitud]).addTo(estado.mapa)
      .bindPopup(`<b>${esc(a.nombre)}</b><br>${esc(a.direccion)}<br>${esc(a.servicios || '')}`)
      .on('click', () => calcularRuta(a)));
    setTimeout(() => estado.mapa.invalidateSize(), 50);
    fijarOrigen(QUITO, `${estado.agencias.length} agencias. Origen: centro de Quito. Usa tu ubicación o toca el mapa para cambiarlo.`);
  }

  function usarUbicacion() {
    if (!navigator.geolocation) { aviso($('mxAgAviso'), 'El navegador no permite obtener la ubicación.', 'error'); return; }
    aviso($('mxAgAviso'), 'Obteniendo tu ubicación…', 'info');
    navigator.geolocation.getCurrentPosition((pos) => {
      const punto = [pos.coords.latitude, pos.coords.longitude];
      const cerca = estado.agencias.some((a) => distanciaKm(punto, [a.latitud, a.longitud]) <= 150);
      if (cerca) fijarOrigen(punto, 'Ruta desde tu ubicación actual.');
      else fijarOrigen(QUITO, 'Tu ubicación está a más de 150 km de las agencias: se usa el centro de Quito. Toca el mapa para cambiar el origen.');
    }, () => aviso($('mxAgAviso'), 'No se pudo obtener tu ubicación. Toca el mapa para fijar el origen.', 'error'),
    { enableHighAccuracy: true, timeout: 8000 });
  }

  function fijarOrigen(punto, mensaje) {
    const L = window.L;
    estado.origen = punto;
    if (estado.marcadorOrigen) estado.marcadorOrigen.setLatLng(punto);
    else estado.marcadorOrigen = L.circleMarker(punto, { radius: 9, color: '#fff', weight: 3, fillColor: '#2563eb', fillOpacity: 1 })
      .addTo(estado.mapa).bindPopup('Punto de partida');
    estado.agencias.forEach((a) => { a.km = distanciaKm(punto, [a.latitud, a.longitud]); });
    estado.agencias.sort((x, y) => x.km - y.km);
    pintarAgencias();
    aviso($('mxAgAviso'), mensaje, 'ok');
    if (estado.agencias.length) calcularRuta(estado.seleccionada || estado.agencias[0]);
  }

  function pintarAgencias() {
    $('mxListaAgencias').innerHTML = estado.agencias.map((a, i) => `
      <div class="mx-agencia flex items-center justify-between gap-3 rounded-lg border border-gray-200 bg-white p-3 ${a === estado.seleccionada ? 'mx-sel' : ''}">
        <div class="min-w-0"><p class="font-semibold text-eubank-primary">${esc(a.nombre)}</p>
          <p class="text-xs text-gray-500">${esc(a.direccion)} · ${a.km.toFixed(1)} km${i === 0 ? ' · la más cercana' : ''}</p>
          ${a.horario ? `<p class="text-xs text-gray-500">${esc(a.horario)}</p>` : ''}</div>
        <button type="button" data-agencia="${i}" class="rounded-lg bg-eubank-secondary px-3 py-2 text-xs font-semibold text-white">Ruta</button>
      </div>`).join('');
  }

  function instruccion(p) {
    const giro = { left: 'a la izquierda', right: 'a la derecha', 'slight left': 'ligeramente a la izquierda',
      'slight right': 'ligeramente a la derecha', 'sharp left': 'fuerte a la izquierda', 'sharp right': 'fuerte a la derecha',
      straight: 'recto', uturn: 'en U' }[p.maneuver.modifier] || '';
    const calle = p.name ? ` por ${esc(p.name)}` : '';
    switch (p.maneuver.type) {
      case 'depart': return `Sal${calle}`;
      case 'arrive': return 'Llegas a la agencia';
      case 'roundabout': case 'rotary': return `En el redondel, toma la salida ${p.maneuver.exit ?? ''}${calle}`;
      default: return `Gira ${giro}${calle}`.replace('Gira recto', 'Sigue recto');
    }
  }

  async function calcularRuta(agencia) {
    const L = window.L;
    estado.seleccionada = agencia; pintarAgencias();
    const origen = estado.origen, destino = [agencia.latitud, agencia.longitud];
    $('mxRuta').innerHTML = `<div class="rounded-lg border border-gray-200 p-4 text-sm">Calculando ruta a <b>${esc(agencia.nombre)}</b>…</div>`;
    try {
      const url = `${OSRM}${origen[1]},${origen[0]};${destino[1]},${destino[0]}?overview=full&geometries=geojson&alternatives=3&steps=true`;
      const r = await fetch(url);
      if (!r.ok) throw new Error('OSRM ' + r.status);
      const datos = await r.json();
      if (datos.code !== 'Ok' || !datos.routes.length) throw new Error('Sin rutas');
      // Mejor ruta = menor tiempo estimado; las demás se dibujan como alternativas.
      const rutas = [...datos.routes].sort((a, b) => a.duration - b.duration);
      if (estado.capaRutas) estado.capaRutas.remove();
      estado.capaRutas = L.layerGroup().addTo(estado.mapa);
      rutas.slice(1).forEach((ru) => L.geoJSON(ru.geometry, { style: { color: '#8a9a92', weight: 5, opacity: 0.7, dashArray: '6 8' } }).addTo(estado.capaRutas));
      const mejor = L.geoJSON(rutas[0].geometry, { style: { color: '#173f66', weight: 7 } }).addTo(estado.capaRutas);
      estado.mapa.fitBounds(mejor.getBounds().extend(origen), { padding: [30, 30] });
      const pasos = rutas[0].legs[0].steps.filter((p) => p.name || p.maneuver.type === 'arrive').slice(0, 12)
        .map((p) => `<li>${instruccion(p)}</li>`).join('');
      $('mxRuta').innerHTML = `
        <div class="rounded-lg border border-gray-200 p-4">
          <p class="font-semibold text-eubank-primary">${esc(agencia.nombre)}</p>
          <p class="text-xl font-bold text-green-700">${(rutas[0].distance / 1000).toFixed(1)} km · ${Math.round(rutas[0].duration / 60)} min</p>
          ${rutas.length > 1 ? `<p class="text-xs text-gray-500">${rutas.length - 1} ruta(s) alternativa(s) en gris: ${rutas.slice(1).map((x) => Math.round(x.duration / 60) + ' min').join(', ')}</p>` : ''}
          <ol class="mt-2 list-decimal space-y-1 pl-5 text-sm text-gray-700">${pasos}</ol>
        </div>`;
    } catch (e) {
      if (estado.capaRutas) estado.capaRutas.remove();
      estado.capaRutas = L.layerGroup([L.polyline([origen, destino], { color: '#a33b32', dashArray: '4 6' })]).addTo(estado.mapa);
      $('mxRuta').innerHTML = `<div class="rounded-lg border border-red-300 bg-red-50 p-4 text-sm text-red-700">
        No se pudo calcular la ruta con OSRM. Distancia en línea recta a ${esc(agencia.nombre)}: ${agencia.km.toFixed(1)} km.</div>`;
    }
  }

  // ------------------------------------------------------------------ pagos QR

  function abrirPagos() {
    if (!document.querySelector('.mx-sub.mx-activo')) subpanel('mxPagar');
  }

  function subpanel(id) {
    document.querySelectorAll('.mx-sub').forEach((b) => b.classList.toggle('mx-activo', b.dataset.sub === id));
    document.querySelectorAll('.mx-subpanel').forEach((p) => p.classList.toggle('hidden', p.id !== id));
    if (id !== 'mxPagar') detenerLector();
    if (id === 'mxCodigos') cargarCodigos();
    if (id === 'mxHistorial') cargarHistorial();
  }

  async function iniciarLector() {
    aviso($('mxPagoAviso'), '');
    try {
      await cargarRecurso(CDN.lectorQr);
      $('mxLector').innerHTML = '';
      estado.lector = new window.Html5Qrcode('mxLector');
      await estado.lector.start({ facingMode: 'environment' }, { fps: 10, qrbox: { width: 240, height: 240 } },
        (texto) => { detenerLector(); validar(texto); }, () => {});
      mostrar($('mxCamara'), false); mostrar($('mxDetener'), true);
    } catch (e) {
      estado.lector = null;
      $('mxLector').innerHTML = '<p class="p-10">La cámara está apagada.</p>';
      aviso($('mxPagoAviso'), 'No se pudo abrir la cámara (' + (e.message || e) + '). Usa el ingreso manual.', 'error');
    }
  }

  function detenerLector() {
    const lector = estado.lector;
    estado.lector = null;
    if (lector) lector.stop().catch(() => {}).finally(() => { $('mxLector').innerHTML = '<p class="p-10">La cámara está apagada.</p>'; });
    mostrar($('mxCamara'), true); mostrar($('mxDetener'), false);
  }

  async function validar(contenido) {
    const token = extraerToken(contenido);
    if (!token) { aviso($('mxPagoAviso'), 'Escanea un código o escribe el token del comercio.', 'error'); return; }
    aviso($('mxPagoAviso'), 'Validando código…', 'info');
    try {
      const v = await api.validarQR(token);
      if (Number(v.codigo) !== 1) { aviso($('mxPagoAviso'), v.mensaje || 'Código QR no válido.', 'error'); return; }
      const cuentas = (await leerCuentas()).filter((c) => c.moneda === v.moneda && c.codigo !== v.cuentaReceptora);
      estado.qr = v; estado.clave = uuid();
      $('mxComercio').textContent = v.establecimiento;
      $('mxComercioDetalle').textContent = `RUC ${v.ruc}${v.direccion ? ' · ' + v.direccion : ''} · Cobra en ${MONEDA_NOMBRE[v.moneda] || v.moneda}`;
      $('mxImporteEtiqueta').textContent = `Importe (${iso(v.moneda)})`;
      $('mxCuentaPago').innerHTML = cuentas.map((c) =>
        `<option value="${esc(c.codigo)}">${esc(c.codigo)} · ${esc(c.nombreCliente)} · saldo ${dinero(c.saldo, c.moneda)}</option>`).join('');
      $('mxImporte').value = '';
      aviso($('mxPagoAviso'), cuentas.length ? '' : `No hay cuentas activas en ${MONEDA_NOMBRE[v.moneda] || v.moneda} para pagar a este comercio.`, 'error');
      mostrar($('mxPaso1'), false); mostrar($('mxPaso2'), true); mostrar($('mxPaso3'), false);
      $('mxConfirmar').disabled = !cuentas.length;
    } catch (e) { aviso($('mxPagoAviso'), 'No se pudo validar el código: ' + e.message, 'error'); }
  }

  async function confirmarPago(e) {
    e.preventDefault();
    const importe = Number($('mxImporte').value);
    const cuenta = estado.cuentas.find((c) => c.codigo === $('mxCuentaPago').value);
    if (!cuenta || !(importe > 0) || Math.round(importe * 100) !== importe * 100) {
      aviso($('mxPagoAviso'), 'Ingresa un importe mayor que cero con hasta dos decimales.', 'error'); return;
    }
    if (importe > Number(cuenta.saldo)) { aviso($('mxPagoAviso'), 'Saldo insuficiente en la cuenta seleccionada.', 'error'); return; }
    const boton = $('mxConfirmar'); boton.disabled = true; boton.textContent = 'Procesando…';
    try {
      const r = await api.pagarQR({ cuentaOrigen: cuenta.codigo, token: estado.qr.token, importe: importe.toFixed(2), claveIdempotencia: estado.clave });
      if (Number(r.codigo) !== 1) { aviso($('mxPagoAviso'), r.mensaje || 'No se pudo procesar el pago.', 'error'); return; }
      aviso($('mxPagoAviso'), 'Pago realizado correctamente.', 'ok');
      $('mxPaso3').innerHTML = `
        <div class="rounded-xl border border-green-300 bg-green-50 p-6">
          <p class="text-xs font-bold uppercase tracking-widest text-green-800">Comprobante electrónico</p>
          <p class="mt-1 text-3xl font-bold text-eubank-primary">${dinero(r.importe, r.moneda)}</p>
          <dl class="mt-4 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
            <dt class="text-gray-500">Comercio</dt><dd class="font-medium">${esc(r.establecimiento)}</dd>
            <dt class="text-gray-500">RUC</dt><dd>${esc(r.ruc)}</dd>
            <dt class="text-gray-500">Cuenta de origen</dt><dd>${esc(r.cuentaOrigen)}</dd>
            <dt class="text-gray-500">Fecha</dt><dd>${esc(r.fecha)}</dd>
            <dt class="text-gray-500">Estado</dt><dd class="font-semibold text-green-700">CONFIRMADO</dd>
            <dt class="text-gray-500">Referencia</dt><dd class="font-mono text-xs">${esc(r.referencia)}</dd>
          </dl>
          <button id="mxNuevoPago" type="button" class="${botonPrimario} mt-6">Nuevo pago</button>
        </div>`;
      mostrar($('mxPaso2'), false); mostrar($('mxPaso3'), true);
      estado.qr = null; estado.clave = null;
      if (typeof api.alPagar === 'function') api.alPagar();
    } catch (err) { aviso($('mxPagoAviso'), 'No se pudo procesar el pago: ' + err.message, 'error'); }
    finally { boton.disabled = false; boton.textContent = 'Confirmar pago'; }
  }

  function reiniciarPago() {
    estado.qr = null; estado.clave = null; $('mxToken').value = '';
    aviso($('mxPagoAviso'), '');
    mostrar($('mxPaso1'), true); mostrar($('mxPaso2'), false); mostrar($('mxPaso3'), false);
  }

  async function cargarCodigos() {
    aviso($('mxCodigosAviso'), 'Cargando códigos…', 'info');
    try {
      await cargarRecurso(CDN.generadorQr);
      estado.codigos = await api.codigosQR();
      aviso($('mxCodigosAviso'), estado.codigos.length ? 'Escanea un código vigente con otro dispositivo o pulsa «Pagar con este código».' : 'No hay códigos QR registrados.', 'info');
      $('mxListaCodigos').innerHTML = estado.codigos.map((q, i) => {
        const vigente = q.vigente === true || q.vigente === 'true';
        let imagen = '<div class="flex h-48 items-center justify-center text-sm text-gray-400">No disponible</div>';
        if (vigente && window.qrcode) {
          const g = window.qrcode(0, 'M'); g.addData(PREFIJO_QR + q.token); g.make();
          imagen = `<div class="mx-auto w-48">${g.createSvgTag({ cellSize: 5, margin: 2, scalable: true })}</div>`;
        }
        const motivo = vigente ? 'VIGENTE' : (q.estado !== 'ACTIVO' ? 'INACTIVO' : 'EXPIRADO');
        const color = vigente ? 'bg-green-100 text-green-800' : 'bg-red-100 text-red-800';
        return `<div class="rounded-xl border border-gray-200 p-4 ${vigente ? '' : 'opacity-70'}">
          ${imagen}
          <p class="mt-3 font-semibold text-eubank-primary">${esc(q.establecimiento)}</p>
          <p class="text-xs text-gray-500">RUC ${esc(q.ruc)} · Cobra en ${esc(MONEDA_NOMBRE[q.moneda] || q.moneda)}</p>
          <p class="mt-1 break-all font-mono text-[11px] text-gray-500">${esc(q.token)}</p>
          <div class="mt-3 flex items-center justify-between"><span class="rounded-full px-2.5 py-0.5 text-xs font-medium ${color}">${motivo}</span>
          <button type="button" data-codigo="${i}" class="rounded-lg bg-eubank-secondary px-3 py-2 text-xs font-semibold text-white">Pagar con este código</button></div>
        </div>`;
      }).join('');
    } catch (e) { aviso($('mxCodigosAviso'), 'No se pudieron cargar los códigos QR: ' + e.message, 'error'); }
  }

  async function cargarHistorial() {
    const select = $('mxHistCuenta'), elegido = select.value;
    try {
      const cuentas = await leerCuentas();
      select.innerHTML = '<option value="">-- Todas las cuentas --</option>' + cuentas.map((c) =>
        `<option value="${esc(c.codigo)}">${esc(c.codigo)} · ${esc(c.nombreCliente)}</option>`).join('');
      select.value = elegido;
      const pagos = await api.pagosQR(select.value);
      aviso($('mxHistAviso'), pagos.length ? '' : 'Aún no hay pagos con QR.', 'info');
      const totales = {};
      pagos.forEach((p) => { totales[p.moneda] = (totales[p.moneda] || 0) + Number(p.importe); });
      $('mxHistTotales').innerHTML = Object.entries(totales).map(([m, t]) =>
        `<div class="rounded-lg bg-slate-100 px-4 py-2 text-sm"><span class="text-gray-500">Total en ${esc(MONEDA_NOMBRE[m] || m)}:</span> <b>${dinero(t, m)}</b></div>`).join('')
        + (pagos.length ? `<div class="rounded-lg bg-slate-100 px-4 py-2 text-sm"><span class="text-gray-500">Pagos:</span> <b>${pagos.length}</b></div>` : '');
      $('mxHistCuerpo').innerHTML = pagos.map((p) => `<tr class="hover:bg-gray-50">
        <td>${esc(p.fecha)}</td><td class="font-mono text-xs">${esc(p.referencia)}</td>
        <td>${esc(p.cuentaOrigen)} · ${esc(p.nombreCliente)}</td><td>${esc(p.establecimiento)}</td>
        <td class="font-semibold">${dinero(p.importe, p.moneda)}</td>
        <td><span class="rounded-full bg-green-100 px-2.5 py-0.5 text-xs font-medium text-green-800">${esc(p.estado)}</span></td></tr>`).join('');
    } catch (e) { aviso($('mxHistAviso'), 'No se pudo cargar el historial: ' + e.message, 'error'); }
  }

  // ------------------------------------------------------------------ inicio

  function eventos() {
    $('mxConvForm').addEventListener('submit', convertir);
    $('mxConvCuenta').addEventListener('change', actualizarLimiteImporte);
    $('mxUbicacion').addEventListener('click', usarUbicacion);
    $('mxListaAgencias').addEventListener('click', (e) => {
      const b = e.target.closest('[data-agencia]');
      if (b) calcularRuta(estado.agencias[Number(b.dataset.agencia)]);
    });
    document.querySelectorAll('.mx-sub').forEach((b) => b.addEventListener('click', () => subpanel(b.dataset.sub)));
    $('mxCamara').addEventListener('click', iniciarLector);
    $('mxDetener').addEventListener('click', detenerLector);
    $('mxManual').addEventListener('submit', (e) => { e.preventDefault(); validar($('mxToken').value); });
    $('mxPaso2').addEventListener('submit', confirmarPago);
    $('mxCancelar').addEventListener('click', reiniciarPago);
    $('mxPaso3').addEventListener('click', (e) => { if (e.target.id === 'mxNuevoPago') reiniciarPago(); });
    $('mxListaCodigos').addEventListener('click', (e) => {
      const b = e.target.closest('[data-codigo]');
      if (!b) return;
      reiniciarPago(); subpanel('mxPagar'); validar(estado.codigos[Number(b.dataset.codigo)].token);
    });
    $('mxHistCuenta').addEventListener('change', cargarHistorial);
  }

  function init(adaptador, opciones) {
    api = adaptador;
    const o = opciones || {};
    nav = document.querySelector(o.nav || 'nav[aria-label="Navegación principal"]');
    const contenedor = document.querySelector(o.contenedor || '.tab-content') || document.querySelector('main');
    if (!nav || !contenedor) { console.error('EurekaMashup: no se encontró la navegación o el contenedor.'); return; }
    construir(contenedor);
    eventos();
  }

  window.EurekaMashup = { init, extraerToken, PREFIJO_QR };
})();
