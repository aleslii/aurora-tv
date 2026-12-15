/* ============================================================================
 * MÓDULO 4D • FICHA DEL EXPEDIENTE PARA COPIAR (MJ NUEVA)
 * ----------------------------------------------------------------------------
 * Apartado aparte dentro de «Cubrir MJ» (solo en MJ nuevas): se crea solo con los
 * datos de la MJ y del expediente y se copia con formato para pegarlo en el correo.
 *   · Proveedor actual, expediente actual, rutas afectadas (todas las del expediente
 *     separadas por guion), duración propuesta, importe de licitación (Valor en Euros),
 *     frase de tarifas, vehículos y capacidad, SDA, fecha estimada de publicación.
 *   · Proveedores propuestos (código, nombre, correo y homologado).
 *   · Tabla con las 18 columnas oficiales; la última fila es el contrato caducado.
 * Además: en los expedientes de prórroga (…61) la fecha del contrato es la del
 * contrato ORIGINAL (helper fechasContratoOriginal, usado también por la MJ).
 * ========================================================================== */
(function () {
  window.CEX = window.CEX || {};

  const up = (s) => String(s || '').trim().toUpperCase();
  const esc = (s) => String(s === undefined || s === null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  const st = () => window.CEX.state || { records: [] };
  const toast = (t) => (window.CEX.showToast ? window.CEX.showToast(t) : console.log(t));
  const MESES = ['Enero', 'Febrero', 'Marzo', 'Abril', 'Mayo', 'Junio', 'Julio', 'Agosto', 'Septiembre', 'Octubre', 'Noviembre', 'Diciembre'];

  // ------------------------------------------------------------------ utilidades de expediente
  const tokensRuta = (txt) => String(txt || '').toUpperCase().split(/[\s,;\/-]+/).map((t) => t.trim()).filter((t) => t.length >= 6);

  /** Todas las rutas del expediente (líneas con el mismo nº de expediente), separadas por guion. */
  const rutasDelExpediente = (rec, expediente) => {
    if (!rec) return [];
    const exp = up(expediente || rec.expediente);
    const out = [];
    const add = (t) => { if (t && !out.includes(t)) out.push(t); };
    tokensRuta(rec.codigoRuta).forEach(add);
    if (exp) {
      (st().records || []).forEach((r) => {
        if (r.eliminado === true || up(r.expediente) !== exp) return;
        if (rec.delegacion && r.delegacion && up(r.delegacion) !== up(rec.delegacion)) return;
        tokensRuta(r.codigoRuta).forEach(add);
      });
    }
    return out;
  };

  /** Contrato al que se refiere la MJ (si la línea viene de un cambio de proveedor, el del proveedor que se va). */
  const contratoReferido = (rec) => {
    if (!rec) return null;
    const cp = rec.cambioProveedor && rec.cambioProveedor.expediente ? rec.cambioProveedor : null;
    if (!cp) return rec;
    const all = st().records || [];
    const match = all.find((r) => up(r.expediente) === up(cp.expediente) && (!rec.codigoRuta || !r.codigoRuta || (window.CEX.rutasCoinciden ? window.CEX.rutasCoinciden(r.codigoRuta, rec.codigoRuta) : true)));
    return match || { ...rec, ...cp, codigoRuta: rec.codigoRuta, nomenclatura: rec.nomenclatura, zona: rec.zona, delegacion: rec.delegacion };
  };

  /**
   * Expedientes de prórroga (…61): la fecha del contrato y la de inicio del servicio son las del contrato ORIGINAL.
   * Devuelve { fechaContrato, fechaInicioServicio, expedienteOriginal } o null si no es prórroga o no se encuentra.
   */
  const fechasContratoOriginal = (rec) => {
    if (!rec || !rec.expediente) return null;
    const info = window.CEX.analyzeExp61 ? window.CEX.analyzeExp61(rec.expediente, rec.sda) : null;
    const exp = up(rec.expediente);
    const isP = info ? !!info.isProrroga61 : exp.endsWith('61');
    if (!isP) return null;
    const base = up((info && info.baseExp) || exp.slice(0, -2));
    if (!base || base === exp) return null;
    const all = st().records || [];
    const mismas = all.filter((r) => up(r.expediente) === base);
    const orig = mismas.find((r) => window.CEX.rutasCoinciden ? window.CEX.rutasCoinciden(r.codigoRuta, rec.codigoRuta) : true) || mismas[0];
    if (orig && (orig.fechaContrato || orig.fechaInicioServicio)) {
      return { fechaContrato: orig.fechaContrato || orig.fechaInicioServicio, fechaInicioServicio: orig.fechaInicioServicio || orig.fechaContrato, expedienteOriginal: base };
    }
    // Sin la línea original: el SAP nacional puede traer la fecha de inicio del expediente base
    try {
      const sn = window.CEX._sn && window.CEX._sn.sapNac;
      const rows = sn && (sn.rows || sn.data || []);
      const row = Array.isArray(rows) ? rows.find((x) => up(x.e || x.expediente) === base) : null;
      const f = row && (row.ini || row.ff);
      if (f) return { fechaContrato: f, fechaInicioServicio: f, expedienteOriginal: base };
    } catch (e) {}
    return null;
  };

  // ------------------------------------------------------------------ formatos
  const fmtFecha = (iso) => (window.CEX.formatDateES ? window.CEX.formatDateES(iso) : String(iso || ''));
  const fmtImporteTabla = (v) => {
    const n = window.CEX.parseSpanishAmount ? window.CEX.parseSpanishAmount(v) : Number(v);
    return n === null || n === undefined || isNaN(n) ? String(v || '') : n.toFixed(2).replace('.', ',');
  };
  const fmtEsMiles = (v) => {
    const n = window.CEX.parseSpanishAmount ? window.CEX.parseSpanishAmount(v) : Number(String(v).replace(/\./g, '').replace(',', '.'));
    if (n === null || n === undefined || isNaN(n)) return String(v || '');
    const [e, d] = Math.abs(n).toFixed(2).split('.');
    return (n < 0 ? '-' : '') + e.replace(/\B(?=(\d{3})+(?!\d))/g, '.') + ',' + d;
  };
  // Igual que en los correos: «3 MES + 3 MESES», «6 MES + 6 MESES»
  const duracionTxt = (k5, k6) => `${k5} MES + ${k6} MESES`;

  /** MJ TRADE (plantilla TRADE o SDA = TRADE): ficha sin proveedores propuestos, SDA ni fecha de publicación. */
  const esTrade = (rec) => {
    const sel = document.getElementById('mj-tipo-select');
    const txt = up(sel?.options?.[sel.selectedIndex]?.text || sel?.value || '');
    return txt.includes('TRADE') || up(rec && rec.sda) === 'TRADE';
  };
  const textoTradePorDefecto = (rec) => {
    const edad = String((rec && rec.tradeEdadMJ) || '').replace(/[^0-9]/g, '');
    return `TRADE MAYOR DE ${edad || '60'} AÑOS`;
  };

  // ------------------------------------------------------------------ correos de los proveedores (se recuerdan para todos)
  const DOC_EMAILS = 'PROVEEDORES_EMAIL';
  let emails = null;
  const claveProv = (nif, nombre) => up(nif || nombre).replace(/[^A-Z0-9]/g, '');
  const cargarEmails = async () => {
    if (emails) return emails;
    emails = {};
    try { Object.assign(emails, JSON.parse(localStorage.getItem('cex_prov_emails') || '{}')); } catch (e) {}
    try {
      if (window.CEX.isFirebaseReady && window.CEX.isFirebaseReady() && window.CEX.loadSapNacionalConfig) {
        const d = await window.CEX.loadSapNacionalConfig(DOC_EMAILS);
        if (d) Object.keys(d).forEach((k) => { if (k !== 'rowUpdatedAt' && d[k]) emails[k] = d[k]; });
      }
    } catch (e) {}
    return emails;
  };
  const guardarEmail = (clave, email) => {
    if (!clave) return;
    emails = emails || {};
    emails[clave] = email;
    try { localStorage.setItem('cex_prov_emails', JSON.stringify(emails)); } catch (e) {}
    if (window.CEX.isFirebaseReady && window.CEX.isFirebaseReady() && window.CEX.saveSapNacionalConfig) window.CEX.saveSapNacionalConfig(DOC_EMAILS, { [clave]: email });
  };

  /** "NOMBRE APELLIDOS (NIF)" -> { nombre, nif, codigo } buscando el código contable en las líneas. */
  const datosProveedor = (texto, delegacion) => {
    const t = String(texto || '').trim();
    if (!t) return null;
    const m = t.match(/^(.*?)\s*\(([^)]*)\)\s*$/);
    const nombre = up(m ? m[1] : t);
    const nif = up(m ? m[2] : '').replace(/^S\/N$/, '');
    const all = st().records || [];
    const r = all.find((x) => nif && up(x.nif) === nif && x.codigoContable) ||
      all.find((x) => up(x.proveedor) === nombre && x.codigoContable && (!delegacion || up(x.delegacion) === up(delegacion))) ||
      all.find((x) => up(x.proveedor) === nombre && x.codigoContable);
    return { nombre, nif, codigo: r ? String(r.codigoContable).trim() : '' };
  };

  // ------------------------------------------------------------------ opciones para cubrir antes de sacar la ficha
  const CAPACIDADES = ['HASTA 4 M3', '4 A 8 M3', '8 A 12 M3', '12 A 20 M3', 'MÁS DE 20 M3'];
  const opcionesMesPublicacion = () => {
    const d = new Date();
    const out = [];
    for (let i = 0; i <= 14; i++) {
      const x = new Date(d.getFullYear(), d.getMonth() + i, 1);
      out.push(`${MESES[x.getMonth()]} - ${x.getFullYear()}`);
    }
    return out;
  };
  /** Por defecto: dos meses después del fin del contrato (o de hoy si ya pasó). */
  const mesPublicacionPorDefecto = (finISO) => {
    const hoy = new Date();
    let base = /^\d{4}-\d{2}/.test(String(finISO || '')) ? new Date(Number(finISO.slice(0, 4)), Number(finISO.slice(5, 7)) - 1, 1) : hoy;
    if (base < new Date(hoy.getFullYear(), hoy.getMonth(), 1)) base = hoy;
    const x = new Date(base.getFullYear(), base.getMonth() + 2, 1);
    return `${MESES[x.getMonth()]} - ${x.getFullYear()}`;
  };
  const ultimoValor = (campo, delegacion) => {
    const all = (st().records || []).filter((r) => r.fichaMJ && r.fichaMJ[campo]);
    const mismos = all.filter((r) => up(r.delegacion) === up(delegacion));
    const lista = (mismos.length ? mismos : all).sort((a, b) => String(b.fichaMJ.fecha || '').localeCompare(String(a.fichaMJ.fecha || '')));
    return lista.length ? lista[0].fichaMJ[campo] : '';
  };
  const valoresUsados = (campo) => Array.from(new Set((st().records || []).map((r) => r.fichaMJ && r.fichaMJ[campo]).filter(Boolean)));

  // ------------------------------------------------------------------ construir la ficha
  const getRec = () => {
    const id = document.getElementById('mj-record-id')?.value;
    return (st().records || []).find((r) => String(r.id) === String(id)) || null;
  };
  const val = (id) => document.getElementById(id)?.value ?? '';

  const leerFormulario = (rec) => {
    const f = { ...(rec.fichaMJ || {}) };
    f.vehiculos = val('ficha-vehiculos') || f.vehiculos || '1';
    f.capacidad = up(val('ficha-capacidad') || f.capacidad || '');
    f.sda = up(val('ficha-sda') || f.sda || '');
    f.fechaPublicacion = val('ficha-publicacion') || f.fechaPublicacion || '';
    f.tarifaTexto = val('ficha-tarifa-texto');
    f.rutas = up(val('ficha-rutas') || f.rutas || '');
    f.tradeTexto = up(val('ficha-trade-texto') || f.tradeTexto || '');
    f.homologado = f.homologado || {};
    [1, 2, 3].forEach((n) => { const el = document.getElementById(`ficha-homol-${n}`); if (el) f.homologado[n] = el.value; });
    return f;
  };

  const construir = (rec, f) => {
    const ref = contratoReferido(rec) || rec;
    const trade = esTrade(rec);
    const actual = datosProveedor(`${ref.proveedor || ''} (${ref.nif || ''})`, rec.delegacion) || { nombre: up(ref.proveedor), codigo: ref.codigoContable || '' };
    const codActual = ref.codigoContable || actual.codigo || '';
    const rutas = f.rutas || rutasDelExpediente(rec, ref.expediente).join('-') || up(rec.codigoRuta);
    const plazo = val('mj-plazo-ejecucion-select') || rec.plazoEjecucionMJ || '3_MESES';
    const mp = String(rec.prorroga || ref.prorroga || '').match(/\+\s*(\d+)/);
    // TRADE: esquema 6+6
    const k5 = trade ? 6 : (rec.cmGenerador && rec.cmGenerador.K5) || (plazo.startsWith('1') ? 1 : 3);
    const k6 = trade ? 6 : (rec.cmGenerador && rec.cmGenerador.K6) || (mp ? Number(mp[1]) : 3);
    const importe = val('mj-importe-input') || rec.importeMJManual || '';
    const conMod = up(val('mj-modificacion-tarifa-select') || rec.cambioTarifas).includes('CON');
    const tarifa = conMod
      ? (f.tarifaTexto || `Con modificación tarifaria: ${val('mj-motivos-tarifa-input') || rec.motivosTarifaMJ || ''}`).trim()
      : 'Sin modificación tarifaria sobre la situación actual';

    const propuestos = trade ? [] : [1, 2, 3].map((n) => {
      const txt = val(`mj-prov${n}-custom`) || (n === 1 ? `${rec.proveedor} (${rec.nif || ''})` : rec[`mjProv${n}`]);
      const p = datosProveedor(txt, rec.delegacion);
      if (!p || !p.nombre) return null;
      const clave = claveProv(p.nif, p.nombre);
      const emailInput = document.getElementById(`ficha-email-${n}`);
      const email = (emailInput && emailInput.value.trim()) || (emails && emails[clave]) || '';
      return { n, ...p, clave, email, homologado: (f.homologado && f.homologado[n]) || 'PROVEEDOR HOMOLOGADO' };
    }).filter(Boolean);

    // Fila de la tabla: el contrato caducado (con las fechas del contrato original si es una prórroga)
    const fila = { ...ref };
    const orig = fechasContratoOriginal(ref);
    if (orig) { fila.fechaContrato = orig.fechaContrato; fila.fechaInicioServicio = orig.fechaInicioServicio; }
    const cols = window.CEX.OFFICIAL_18_COLUMNS || [];
    const celda = (c) => {
      if (c.key === 'codigoRuta') return rutas;
      if (c.key === 'precioLicitacion' || c.key === 'valorEstimado') return fmtImporteTabla(fila[c.key]);
      if (c.key === 'fechaContrato' || c.key === 'fechaInicioServicio' || c.key === 'finContrato') return fmtFecha(fila[c.key]);
      if (c.key === 'gestionDelegacion' && window.CEX.gestionExport) return window.CEX.gestionExport(fila);
      const v = fila[c.key];
      return v === undefined || v === null ? '' : String(v);
    };

    return {
      trade,
      tradeTexto: trade ? (f.tradeTexto || textoTradePorDefecto(rec)) : '',
      proveedorActual: `${codActual ? codActual + ' – ' : ''}${up(ref.proveedor)}`,
      expediente: up(ref.expediente),
      rutas,
      duracion: duracionTxt(k5, k6),
      importe: importe ? `${fmtEsMiles(importe)} €` : '',
      tarifa,
      vehiculos: `${f.vehiculos || '1'}${f.capacidad ? ` ( CAPACIDAD : ${f.capacidad} )` : ''}`,
      sda: f.sda,
      publicacion: f.fechaPublicacion,
      propuestos,
      columnas: cols.map((c) => c.name),
      fila: cols.map((c) => ({ key: c.key, v: celda(c) }))
    };
  };

  // HTML con estilos en línea: se pega igual en Outlook / Word
  const F = 'font-family:Calibri,Arial,sans-serif;font-size:11pt;color:#000;';
  const htmlFicha = (d) => {
    const b = (t) => `<b>${esc(t)}</b>`;
    const amar = (t) => `<span style="background:#FFFF00;">${esc(t)}</span>`;
    const lin = (lab, valor, negritaValor = false) => `<div style="${F}">${b(lab)} ${negritaValor ? `<b>${valor}</b>` : valor}</div>`;
    const th = 'background:#0070C0;color:#fff;font-weight:bold;border:1px solid #fff;padding:4px 6px;text-align:center;font-size:9pt;font-family:Calibri,Arial,sans-serif;';
    const td = 'border:1px solid #000;padding:4px 6px;text-align:center;font-size:9pt;font-family:Calibri,Arial,sans-serif;color:#000;background:#fff;';
    return `
<div style="${F}">
${lin('Proveedor actual:', esc(d.proveedorActual))}
${d.trade ? `<div style="${F}">${b(d.tradeTexto)}</div>` : ''}
${lin('Expediente actual:', esc(d.expediente), true)}
${lin('Rutas afectadas:', amar(d.rutas))}
${lin('Duración del contrato propuesto:', esc(d.duracion))}
${lin('Importe Licitación:', esc(d.importe), true)}
<div style="${F}">${b(d.tarifa)}</div>
<div style="${F}">${b(`Vehículos para la prestación del servicio : ${d.vehiculos}`)}</div>
${d.trade ? '' : `<div style="${F}">${b(`El SDA donde se publicara : ${d.sda}`)}</div>
${lin('La fecha estimada de publicación o el horizonte temporal previsto:', esc(d.publicacion))}
<br>
<div style="${F}">${b('PROVEEDORES PROPUESTOS :')}</div>
${d.propuestos.map((p) => `<div style="${F}"><b>${esc([p.codigo, p.nombre].filter(Boolean).join(' '))}</b>${p.email ? ` (<a href="mailto:${esc(p.email)}">${esc(p.email)}</a>)` : ''} <b>${esc(p.homologado)}</b></div>`).join('\n')}`}
<br>
<table style="border-collapse:collapse;">
<tr>${d.columnas.map((c) => `<th style="${th}">${esc(c)}</th>`).join('')}</tr>
<tr>${d.fila.map((c) => `<td style="${td}">${c.key === 'codigoRuta' ? amar(c.v) : esc(c.v)}</td>`).join('')}</tr>
</table>
</div>`;
  };

  const textoPlano = (d) => [
    `Proveedor actual: ${d.proveedorActual}`,
    ...(d.trade ? [d.tradeTexto] : []),
    `Expediente actual: ${d.expediente}`,
    `Rutas afectadas: ${d.rutas}`,
    `Duración del contrato propuesto: ${d.duracion}`,
    `Importe Licitación: ${d.importe}`,
    d.tarifa,
    `Vehículos para la prestación del servicio : ${d.vehiculos}`,
    ...(d.trade ? [] : [
      `El SDA donde se publicara : ${d.sda}`,
      `La fecha estimada de publicación o el horizonte temporal previsto: ${d.publicacion}`,
      '',
      'PROVEEDORES PROPUESTOS :',
      ...d.propuestos.map((p) => `${[p.codigo, p.nombre].filter(Boolean).join(' ')}${p.email ? ` (${p.email})` : ''} ${p.homologado}`)
    ]),
    '',
    d.columnas.join('\t'),
    d.fila.map((c) => c.v).join('\t')
  ].join('\n');

  const copiar = async (html, texto) => {
    try {
      if (navigator.clipboard && window.ClipboardItem) {
        await navigator.clipboard.write([new ClipboardItem({ 'text/html': new Blob([html], { type: 'text/html' }), 'text/plain': new Blob([texto], { type: 'text/plain' }) })]);
        return true;
      }
    } catch (e) {}
    // Plan B: copiar seleccionando el contenido
    const div = document.createElement('div');
    div.contentEditable = 'true';
    div.style.cssText = 'position:absolute;left:-99999px;top:0;';
    div.innerHTML = html;
    document.body.appendChild(div);
    const range = document.createRange();
    range.selectNodeContents(div);
    const sel = window.getSelection();
    sel.removeAllRanges();
    sel.addRange(range);
    let ok = false;
    try { ok = document.execCommand('copy'); } catch (e) {}
    sel.removeAllRanges();
    div.remove();
    return ok;
  };

  // ------------------------------------------------------------------ interfaz
  const inputCls = 'w-full px-2.5 py-2 rounded-xl border-2 border-slate-300 font-black text-[#002E6D] bg-white';
  const lblCls = 'block font-black uppercase text-[#002E6D] text-[10px] mb-0.5';

  const htmlCaja = () => `
    <div id="mj-ficha-box" class="hidden p-4 rounded-2xl bg-sky-50/70 border-2 border-sky-500 space-y-3">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div>
          <span class="inline-block px-2 py-0.5 rounded-md bg-sky-700 text-white text-[10px] font-black uppercase">MJ nuevas y TRADE • se crea sola</span>
          <h4 class="text-xs font-black text-sky-950 uppercase mt-1">7º Ficha del expediente para el correo (copiar y pegar)</h4>
          <p class="text-[11px] text-sky-900 font-semibold">Cubre estas opciones antes de sacar la ficha. El resto sale de la MJ y del expediente.</p>
        </div>
        <div class="flex flex-wrap gap-2">
          <button type="button" id="ficha-copiar" class="px-4 py-2.5 rounded-xl bg-sky-700 hover:bg-sky-800 text-white font-black text-xs uppercase shadow cursor-pointer">📋 Copiar ficha</button>
          <button type="button" id="ficha-copiar-tabla" class="px-3 py-2.5 rounded-xl bg-white hover:bg-sky-50 border-2 border-sky-700 text-sky-800 font-black text-xs uppercase cursor-pointer">📋 Copiar solo la tabla</button>
        </div>
      </div>
      <div class="grid grid-cols-2 sm:grid-cols-4 gap-2">
        <div>
          <label class="${lblCls}">Nº de vehículos</label>
          <select id="ficha-vehiculos" class="${inputCls}">${[1, 2, 3, 4, 5, 6].map((n) => `<option value="${n}">${n}</option>`).join('')}</select>
        </div>
        <div>
          <label class="${lblCls}">Capacidad</label>
          <input id="ficha-capacidad" list="ficha-capacidad-list" placeholder="Elige o escribe" class="${inputCls} uppercase" />
          <datalist id="ficha-capacidad-list"></datalist>
        </div>
        <div data-no-trade>
          <label class="${lblCls}">SDA donde se publicará</label>
          <input id="ficha-sda" list="ficha-sda-list" placeholder="Ej: CO20240017" class="${inputCls} font-mono uppercase" />
          <datalist id="ficha-sda-list"></datalist>
        </div>
        <div data-no-trade>
          <label class="${lblCls}">Fecha estimada de publicación</label>
          <input id="ficha-publicacion" list="ficha-publicacion-list" class="${inputCls}" />
          <datalist id="ficha-publicacion-list"></datalist>
        </div>
        <div data-solo-trade class="hidden col-span-2 sm:col-span-2">
          <label class="${lblCls}">Línea TRADE (debajo del proveedor actual)</label>
          <input id="ficha-trade-texto" class="${inputCls} uppercase" placeholder="TRADE MAYOR DE 60 AÑOS" />
        </div>
        <div class="col-span-2 sm:col-span-4">
          <label class="${lblCls}">Rutas afectadas (todas las del expediente, separadas por guion)</label>
          <input id="ficha-rutas" class="${inputCls} font-mono uppercase" />
        </div>
        <div id="ficha-tarifa-wrap" class="hidden col-span-2 sm:col-span-4">
          <label class="${lblCls}">Modificación tarifaria (texto que sale en la ficha)</label>
          <textarea id="ficha-tarifa-texto" rows="2" class="${inputCls}" placeholder="Ej: Con modificación tarifaria: subida del fijo día de 95,50 € a 102,00 €"></textarea>
        </div>
      </div>
      <div id="ficha-proveedores" data-no-trade class="grid grid-cols-1 gap-2"></div>
      <div class="p-3 rounded-xl bg-white border border-sky-200 overflow-x-auto">
        <div id="ficha-preview" class="min-w-[640px]"></div>
      </div>
    </div>`;

  let pintando = false;

  const pintarProveedores = (rec) => {
    const box = document.getElementById('ficha-proveedores');
    if (!box) return;
    const f = rec.fichaMJ || {};
    const filas = [1, 2, 3].map((n) => {
      const txt = val(`mj-prov${n}-custom`) || (n === 1 ? `${rec.proveedor} (${rec.nif || ''})` : rec[`mjProv${n}`]);
      const p = datosProveedor(txt, rec.delegacion);
      if (!p || !p.nombre) return '';
      const clave = claveProv(p.nif, p.nombre);
      const email = (emails && emails[clave]) || '';
      const hom = (f.homologado && f.homologado[n]) || 'PROVEEDOR HOMOLOGADO';
      return `
        <div class="grid grid-cols-1 sm:grid-cols-12 gap-2 items-end">
          <div class="sm:col-span-5 text-[11px] font-black text-[#002E6D]">${n}º ${esc([p.codigo, p.nombre].filter(Boolean).join(' '))}${p.codigo ? '' : ' <span class="text-amber-700">(sin código contable)</span>'}</div>
          <div class="sm:col-span-4"><input type="email" id="ficha-email-${n}" data-clave="${esc(clave)}" value="${esc(email)}" placeholder="correo@proveedor.com" class="${inputCls} font-mono text-[11px]" /></div>
          <div class="sm:col-span-3"><select id="ficha-homol-${n}" class="${inputCls} text-[11px]">
            ${['PROVEEDOR HOMOLOGADO', 'PROVEEDOR NO HOMOLOGADO', 'PENDIENTE DE HOMOLOGAR'].map((o) => `<option ${o === hom ? 'selected' : ''}>${o}</option>`).join('')}
          </select></div>
        </div>`;
    });
    box.innerHTML = `<div class="${lblCls}">Proveedores propuestos (sale de la parte manual C) • el correo se guarda para las próximas MJ</div>` + filas.join('');
  };

  const actualizar = () => {
    if (pintando) return;
    const box = document.getElementById('mj-ficha-box');
    const rec = getRec();
    if (!box || !rec || box.classList.contains('hidden')) return;
    const trade = esTrade(rec);
    box.querySelectorAll('[data-no-trade]').forEach((el) => el.classList.toggle('hidden', trade));
    box.querySelectorAll('[data-solo-trade]').forEach((el) => el.classList.toggle('hidden', !trade));
    const conMod = up(val('mj-modificacion-tarifa-select')).includes('CON');
    document.getElementById('ficha-tarifa-wrap')?.classList.toggle('hidden', !conMod);
    const ta = document.getElementById('ficha-tarifa-texto');
    if (ta && conMod && !ta.value.trim()) ta.value = `Con modificación tarifaria: ${val('mj-motivos-tarifa-input')}`.trim();
    const f = leerFormulario(rec);
    rec.fichaMJ = { ...f, fecha: (rec.fichaMJ && rec.fichaMJ.fecha) || new Date().toISOString() };
    const d = construir(rec, f);
    const prev = document.getElementById('ficha-preview');
    if (prev) prev.innerHTML = htmlFicha(d);
    return d;
  };

  const cargar = async () => {
    const rec = getRec();
    const box = document.getElementById('mj-ficha-box');
    if (!rec || !box) return;
    pintando = true;
    await cargarEmails();
    const f = rec.fichaMJ || {};
    const ref = contratoReferido(rec) || rec;
    const setv = (id, v) => { const el = document.getElementById(id); if (el) el.value = v === undefined || v === null ? '' : v; };
    setv('ficha-vehiculos', f.vehiculos || '1');
    setv('ficha-capacidad', f.capacidad || ultimoValor('capacidad', rec.delegacion) || '');
    setv('ficha-sda', f.sda || ultimoValor('sda', rec.delegacion) || '');
    setv('ficha-publicacion', f.fechaPublicacion || mesPublicacionPorDefecto(ref.finContrato));
    setv('ficha-rutas', rutasDelExpediente(rec, ref.expediente).join('-'));
    setv('ficha-tarifa-texto', f.tarifaTexto || '');
    setv('ficha-trade-texto', f.tradeTexto || textoTradePorDefecto(rec));
    const dl = (id, arr) => { const el = document.getElementById(id); if (el) el.innerHTML = arr.map((x) => `<option value="${esc(x)}"></option>`).join(''); };
    dl('ficha-capacidad-list', Array.from(new Set([...CAPACIDADES, ...valoresUsados('capacidad')])));
    dl('ficha-sda-list', valoresUsados('sda'));
    dl('ficha-publicacion-list', opcionesMesPublicacion());
    pintarProveedores(rec);
    pintando = false;
    actualizar();
  };

  const guardar = async () => {
    const rec = getRec();
    if (!rec) return;
    actualizar();
    [1, 2, 3].forEach((n) => {
      const el = document.getElementById(`ficha-email-${n}`);
      if (el && el.dataset.clave && el.value.trim() && (!emails || emails[el.dataset.clave] !== el.value.trim())) guardarEmail(el.dataset.clave, el.value.trim());
    });
    if (window.CEX.saveRecordToDB) await window.CEX.saveRecordToDB(rec, false);
  };

  const onCopiar = async (soloTabla) => {
    const d = actualizar();
    if (!d) return;
    const faltan = [];
    if (!d.importe) faltan.push('Valor en Euros');
    if (!d.sda && !d.trade) faltan.push('SDA');
    if (!document.getElementById('ficha-capacidad')?.value) faltan.push('capacidad');
    let html = htmlFicha(d);
    let texto = textoPlano(d);
    if (soloTabla) {
      html = html.slice(html.indexOf('<table'), html.indexOf('</table>') + 8);
      texto = d.columnas.join('\t') + '\n' + d.fila.map((c) => c.v).join('\t');
    }
    const ok = await copiar(html, texto);
    await guardar();
    toast(ok ? `📋 ${soloTabla ? 'Tabla copiada' : 'Ficha copiada'}: pégala en el correo${faltan.length ? ` (falta: ${faltan.join(', ')})` : ''}` : '⚠️ No se ha podido copiar: selecciona la ficha y cópiala a mano');
  };

  const sincronizarVisibilidad = () => {
    const box = document.getElementById('mj-ficha-box');
    const excel = document.getElementById('mj-excel-upload-container');
    if (!box || !excel) return;
    const ver = !excel.classList.contains('hidden');
    const estaba = !box.classList.contains('hidden');
    box.classList.toggle('hidden', !ver);
    if (ver && !estaba) cargar();
  };

  const montar = () => {
    const prov = document.getElementById('mj-3-proveedores-box');
    if (!prov) return false;
    if (document.getElementById('mj-ficha-box')) return true;
    prov.insertAdjacentHTML('afterend', htmlCaja());
    const box = document.getElementById('mj-ficha-box');
    box.addEventListener('input', (e) => { if (e.target.id && e.target.id.startsWith('ficha-')) actualizar(); });
    box.addEventListener('change', (e) => {
      if (e.target.id && e.target.id.startsWith('ficha-email-') && e.target.dataset.clave) guardarEmail(e.target.dataset.clave, e.target.value.trim());
      actualizar();
    });
    document.getElementById('ficha-copiar')?.addEventListener('click', () => onCopiar(false));
    document.getElementById('ficha-copiar-tabla')?.addEventListener('click', () => onCopiar(true));
    // Cualquier cambio en la MJ (importe, tarifas, plazo, proveedores…) actualiza la ficha
    const form = document.getElementById('form-mj');
    if (form) {
      ['input', 'change'].forEach((ev) => form.addEventListener(ev, (e) => {
        if (e.target.id && e.target.id.startsWith('ficha-')) return;
        if (e.target.id && /^mj-prov\d-(custom|select)$/.test(e.target.id)) { const r = getRec(); if (r) pintarProveedores(r); }
        actualizar();
      }));
    }
    // Al sacar la MJ (visor) la ficha queda guardada en el expediente
    document.getElementById('btn-open-word-mj')?.addEventListener('click', () => { if (!box.classList.contains('hidden')) guardar(); });
    // Se enseña en MJ nuevas y TRADE (igual que el 5º paso del Excel); en prórrogas no
    if (window.MutationObserver) {
      const excel = document.getElementById('mj-excel-upload-container');
      if (excel) new MutationObserver(sincronizarVisibilidad).observe(excel, { attributes: true, attributeFilter: ['class'] });
      const modal = document.getElementById('modal-mj');
      if (modal) {
        let abierto = !modal.classList.contains('hidden');
        new MutationObserver(() => {
          const ahora = !modal.classList.contains('hidden');
          if (ahora && !abierto) setTimeout(() => { sincronizarVisibilidad(); if (!box.classList.contains('hidden')) cargar(); }, 0);
          abierto = ahora;
        }).observe(modal, { attributes: true, attributeFilter: ['class'] });
      }
    }
    sincronizarVisibilidad();
    return true;
  };

  const intentar = (n) => { if (!montar() && n > 0) setTimeout(() => intentar(n - 1), 500); };
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', () => intentar(20));
  else intentar(20);

  Object.assign(window.CEX, {
    rutasDelExpediente,
    fechasContratoOriginal,
    construirFichaMJ: (rec) => construir(rec, rec.fichaMJ || {}),
    _ficha: { htmlFicha, textoPlano, datosProveedor, mesPublicacionPorDefecto, contratoReferido }
  });
})();
