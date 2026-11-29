import { Component, ElementRef, OnDestroy, OnInit, computed, effect, inject, signal, viewChild } from '@angular/core';
import { DatePipe, DecimalPipe, NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Chart, ChartOptions, registerables } from 'chart.js';
import { ReporteService } from '../services/reporte.service';
import { FacturaService } from '../services/factura.service';
import { AfluenciaDiaria, CompraCancelada, ComprasPorEstado, MotivoCancelacion, DiaSemana, RecaudacionPorFormaPago, ReporteResumen, VentasPorOrigen, AnticipadasPorPago, ComprasSinCompletar, IntentoSinCompletar } from '../models/reporte';
import { CabeceraInterna } from '../shared/cabecera-interna/cabecera-interna';
import { FiltroRangoFechas } from '../shared/filtro-rango-fechas/filtro-rango-fechas';
import { aFechaISO, restarUnAnio } from '../shared/fecha.util';
import { PesosPipe } from '../shared/pesos.pipe';
import { TourStep } from '../shared/tour/tour';
import { PlegableCelular } from '../shared/plegable-celular.directive';

/** Accesos rápidos de fecha en celular. "otro" muestra el formulario de fechas. */
type RangoRapido = 'hoy' | '7' | '30' | 'mes' | 'otro';

/** Cada pestaña (Resumen/Comparación) tiene su propio recorrido, igual que en Configuración:
 * son bloques de contenido distintos y no tiene sentido un único tutorial para las dos. */
const PASOS_RESUMEN: TourStep[] = [
  {
    selector: '[data-tour="filtro-fechas-reportes"]',
    alternativo: '[data-tour="rangos-rapidos"]',
    titulo: 'Elegí el rango',
    texto: 'Elegí el rango de fechas y tocá Aplicar para traer los números de ese período. Con "Incluir gratis" se cuentan también las entradas sin cargo.',
  },
  {
    selector: '[data-tour="kpis-reportes"]',
    titulo: 'Números principales',
    texto: 'Lo recaudado, separado en anticipadas y puerta, las entradas vendidas y el promedio por compra.',
  },
  {
    selector: '[data-tour="graficos-reportes"]',
    titulo: 'Gráficos y desgloses',
    texto: 'Más abajo, los gráficos con el detalle.',
  },
  {
    selector: '[data-tour="ranking-boleteros"]',
    alternativo: '[data-tour="kpis-reportes"]',
    titulo: 'Ranking de boleteros',
    texto: 'Lo de cada boletero en el período: turnos, ventas en efectivo, retiros y diferencias de caja.',
  },
];

const PASOS_COMPARACION: TourStep[] = [
  {
    selector: '[data-tour="comparar-periodos"]',
    titulo: 'Comparar períodos',
    texto: 'Agregá los períodos que quieras comparar, ponele un nombre a cada uno y tocá Comparar. Con "Hoy y ayer" comparás el día de hoy en un toque.',
  },
  {
    selector: '[data-tour="ingresos-por-hora"]',
    alternativo: '[data-tour="comparar-periodos"]',
    titulo: 'Ingresos por hora',
    texto: 'Cuánta gente fue entrando en cada hora. En Acumulado ves cuántos llevaba cada período a esa hora.',
  },
];

/** Un período elegido a mano para la pestaña "Comparación": no se asume "un año antes" a
 * ciegas porque fechas móviles (Semana Santa, feriados largos) no caen el mismo día todos los
 * años — el admin define desde/hasta libremente, y puede agregar tantos como quiera. */
interface PeriodoComparacion {
  etiqueta: string;
  desde: string;
  hasta: string;
  resumen: ReporteResumen | null;
}

Chart.register(...registerables);

/** Colores por estado, coherentes con los badges de Boletería (verde = ok, ámbar = pendiente, gris = inactivo). */
const COLOR_POR_ESTADO: Record<ComprasPorEstado['estado'], string> = {
  APROBADO: '#39a935',
  USADO: '#1f6b1c',
  VENDIDO_EN_PUERTA: '#4a7fc9',
  RESERVADO_EFECTIVO: '#e0a72e',
  PENDIENTE_PAGO: '#9aa0a6',
  CANCELADO: '#c94f4f',
  REEMBOLSADA: '#8a3a3a',
};

/** Un color por forma de pago: si no fueran fijos, agregar una nueva correría toda la paleta. */
const COLOR_POR_FORMA_PAGO: Record<RecaudacionPorFormaPago['formaPago'], string> = {
  MERCADO_PAGO: '#39a935',
  EFECTIVO_BOLETERIA: '#e0a72e',
  TARJETA: '#4a7fc9',
  MERCADO_PAGO_QR: '#7a5bc9',
  RESERVA_ADMIN: '#c96bb0',
  SIN_COBRO: '#8c8c8c',
};

const ETIQUETA_POR_MOTIVO: Record<MotivoCancelacion, string> = {
  CHECKOUT_ABANDONADO: 'Abrió el checkout y no intentó pagar',
  PAGO_RECHAZADO: 'Intentó pagar y Mercado Pago no lo aprobó',
  PAGO_NO_INICIADO: 'Falló al iniciar el pago',
  ANULADA_EN_CAJA: 'Anulada en caja',
  RESERVA_CANCELADA: 'Reserva generada cancelada',
};

const ETIQUETA_POR_ESTADO: Record<ComprasPorEstado['estado'], string> = {
  APROBADO: 'Pagada online',
  USADO: 'Ya utilizada',
  VENDIDO_EN_PUERTA: 'Vendida en puerta',
  RESERVADO_EFECTIVO: 'A cobrar en caja',
  PENDIENTE_PAGO: 'Pago pendiente',
  CANCELADO: 'Cancelada',
  REEMBOLSADA: 'Reembolsada',
};

/** Boletería (venta de puerta) en azul, para que combine con su badge en Boletería/POS. */
const COLOR_POR_ORIGEN: Record<VentasPorOrigen['origen'], string> = {
  BOLETERIA: '#4a7fc9',
  ANTICIPADA: '#39a935',
};

/** Los tipos de entrada no son un set fijo (el admin los crea en Configuración → Catálogo), así
 * que el gráfico de comparación por tipo los colorea ciclando esta paleta en vez de un mapeo
 * fijo por nombre. */
const PALETA_TIPOS = ['#39a935', '#4a7fc9', '#e0a72e', '#7a5bc9', '#c94f4f', '#1f6b1c', '#8a3a3a', '#9aa0a6'];

/** Sólo para el filtro de "Ventas por hora del día": es el único gráfico del resumen que se
 * filtra por día de semana (los demás ya tienen su propia atribución por fecha, ver
 * ReporteServiceImpl). Lunes primero, como en el calendario del resto de la app. */
const DIAS_SEMANA: { valor: DiaSemana; etiqueta: string }[] = [
  { valor: 'MONDAY', etiqueta: 'Lun' },
  { valor: 'TUESDAY', etiqueta: 'Mar' },
  { valor: 'WEDNESDAY', etiqueta: 'Mié' },
  { valor: 'THURSDAY', etiqueta: 'Jue' },
  { valor: 'FRIDAY', etiqueta: 'Vie' },
  { valor: 'SATURDAY', etiqueta: 'Sáb' },
  { valor: 'SUNDAY', etiqueta: 'Dom' },
];

/** Qué cuentan los gráficos por hora: compras (grupos) o entradas (personas). */
type MedidaHora = 'compras' | 'entradas';

const OPCIONES_MEDIDA_HORA: { valor: MedidaHora; etiqueta: string }[] = [
  { valor: 'compras', etiqueta: 'Compras' },
  { valor: 'entradas', etiqueta: 'Entradas' },
];

/** Cómo se agrupa el gráfico de "Afluencia diaria" cuando el rango es muy largo para ver un
 * día por barra. */
type PeriodoAgrupacion = 'dia' | 'semana' | 'mes';

@Component({
  selector: 'app-configuracion-reportes',
  imports: [FormsModule, PesosPipe, DecimalPipe, DatePipe, NgTemplateOutlet, CabeceraInterna, FiltroRangoFechas, PlegableCelular],
  templateUrl: './reportes.html',
  styleUrls: ['../configuracion/configuracion-shared.css', './reportes.css'],
})
export class ConfiguracionReportes implements OnInit, OnDestroy {
  private reporteService = inject(ReporteService);
  private readonly facturacionHabilitada = inject(FacturaService).habilitada;

  /** El KPI "Facturado" va con la facturación prendida, o si en el rango igual hubo comprobantes. */
  mostrarFacturado(r: ReporteResumen): boolean {
    return this.facturacionHabilitada() || r.cantidadFacturas > 0 || r.cantidadNotasCredito > 0;
  }

  /** Queries de señal (no `@ViewChild` de decorador): todos estos canvases viven dentro de
   * bloques `@if` (pestañas Resumen / Comparación) que Angular destruye y recrea al cambiar de
   * pestaña. Leer una `viewChild()` dentro de un `effect()` la registra como dependencia
   * reactiva, así que el efecto se vuelve a ejecutar solo cuando el canvas reaparece — con
   * `@ViewChild` clásico eso no pasaba (la query no forma parte del grafo reactivo) y volver a
   * una pestaña ya cargada dejaba los gráficos en blanco. */
  private afluenciaCanvas = viewChild<ElementRef<HTMLCanvasElement>>('afluenciaCanvas');
  private anticipacionCanvas = viewChild<ElementRef<HTMLCanvasElement>>('anticipacionCanvas');
  private cuponesCanvas = viewChild<ElementRef<HTMLCanvasElement>>('cuponesCanvas');
  private desgloseCanvas = viewChild<ElementRef<HTMLCanvasElement>>('desgloseCanvas');
  private formaPagoCanvas = viewChild<ElementRef<HTMLCanvasElement>>('formaPagoCanvas');
  private estadoCanvas = viewChild<ElementRef<HTMLCanvasElement>>('estadoCanvas');
  private extrasCanvas = viewChild<ElementRef<HTMLCanvasElement>>('extrasCanvas');
  private horaCanvas = viewChild<ElementRef<HTMLCanvasElement>>('horaCanvas');
  private origenCanvas = viewChild<ElementRef<HTMLCanvasElement>>('origenCanvas');
  private articulosVariosCanvas = viewChild<ElementRef<HTMLCanvasElement>>('articulosVariosCanvas');
  private comparacionRecaudacionCanvas = viewChild<ElementRef<HTMLCanvasElement>>('comparacionRecaudacionCanvas');
  private comparacionPersonasCanvas = viewChild<ElementRef<HTMLCanvasElement>>('comparacionPersonasCanvas');
  private comparacionTiposCanvas = viewChild<ElementRef<HTMLCanvasElement>>('comparacionTiposCanvas');
  private comparacionIngresosCanvas = viewChild<ElementRef<HTMLCanvasElement>>('comparacionIngresosCanvas');
  private afluenciaChart: Chart | null = null;
  private anticipacionChart: Chart | null = null;
  private cuponesChart: Chart | null = null;
  private desgloseChart: Chart | null = null;
  private formaPagoChart: Chart | null = null;
  private estadoChart: Chart | null = null;
  private extrasChart: Chart | null = null;
  private horaChart: Chart | null = null;
  private origenChart: Chart | null = null;
  private articulosVariosChart: Chart | null = null;
  private comparacionRecaudacionChart: Chart | null = null;
  private comparacionPersonasChart: Chart | null = null;
  private comparacionTiposChart: Chart | null = null;
  private comparacionIngresosChart: Chart | null = null;

  private readonly hoy = new Date();
  desde = signal(aFechaISO(new Date(this.hoy.getFullYear(), this.hoy.getMonth(), this.hoy.getDate() - 29)));
  hasta = signal(aFechaISO(this.hoy));

  readonly rangosRapidos: { valor: RangoRapido; etiqueta: string }[] = [
    { valor: 'hoy', etiqueta: 'Hoy' },
    { valor: '7', etiqueta: '7 días' },
    { valor: '30', etiqueta: '30 días' },
    { valor: 'mes', etiqueta: 'Este mes' },
    { valor: 'otro', etiqueta: 'Otras' },
  ];
  rangoRapido = signal<RangoRapido>('30');

  elegirRangoRapido(rango: RangoRapido): void {
    this.rangoRapido.set(rango);
    if (rango === 'otro') return;
    const hoy = new Date();
    const inicio = {
      hoy,
      '7': new Date(hoy.getFullYear(), hoy.getMonth(), hoy.getDate() - 6),
      '30': new Date(hoy.getFullYear(), hoy.getMonth(), hoy.getDate() - 29),
      mes: new Date(hoy.getFullYear(), hoy.getMonth(), 1),
    }[rango];
    this.desde.set(aFechaISO(inicio));
    this.hasta.set(aFechaISO(hoy));
    this.cargar();
  }

  cargando = signal(false);
  error = signal<string | null>(null);
  resumen = signal<ReporteResumen | null>(null);
  /** Compras online empezadas en el rango y qué pasó con las que no se pagaron. */
  sinCompletar = signal<ComprasSinCompletar | null>(null);
  verDetalleSinCompletar = signal(false);
  verIntentos = signal(false);

  porcentaje(parte: number, total: number): string {
    return total === 0 ? '—' : Math.round((parte / total) * 100) + '%';
  }

  /** Qué pasó con un intento, en criollo. */
  queFalloIntento(i: IntentoSinCompletar): string {
    if (i.estado === 'PENDIENTE_PAGO') return 'Esperando el pago';
    switch (i.motivo) {
      case 'CHECKOUT_ABANDONADO': return 'Abrió el pago y no lo intentó';
      case 'PAGO_RECHAZADO': return 'Pago rechazado';
      case 'PAGO_NO_INICIADO': return 'No se pudo generar el pago';
      default: return 'Cancelada';
    }
  }

  vista = signal<'resumen' | 'comparacion'>('resumen');
  pasosTutorial = computed(() => (this.vista() === 'resumen' ? PASOS_RESUMEN : PASOS_COMPARACION));

  /** Filtro sólo de "Ventas por hora del día" (ver DIAS_SEMANA): arranca con los 7 tildados,
   * y no dispara ningún pedido nuevo al back — el resumen ya trae la grilla completa 7x24
   * (VentasPorHora.diaSemana), así que tocar un día sólo reprocesa este gráfico en el cliente. */
  readonly diasSemanaOpciones = DIAS_SEMANA;
  readonly opcionesMedidaHora = OPCIONES_MEDIDA_HORA;
  medidaHora = signal<MedidaHora>('compras');
  diasSemanaSeleccionados = signal<Set<DiaSemana>>(new Set(DIAS_SEMANA.map((d) => d.valor)));

  toggleDiaSemana(dia: DiaSemana): void {
    this.diasSemanaSeleccionados.update((actuales) => {
      const nuevos = new Set(actuales);
      if (nuevos.has(dia)) {
        // Al menos uno tildado siempre: si se pudieran destildar todos, el gráfico quedaría
        // vacío sin ninguna pista de por qué (parece roto, no "sin selección").
        if (nuevos.size > 1) nuevos.delete(dia);
      } else {
        nuevos.add(dia);
      }
      return nuevos;
    });
  }

  /** "Afluencia diaria" es el único gráfico con una fila por día: en un rango de varios meses
   * quedan demasiadas barras para leer nada. Es una opción a activar (arranca en "Día", como
   * siempre), no automática — el admin decide cuándo agrupar. Sin pedirle nada nuevo al back:
   * afluenciaDiaria ya trae los 4 números por día, esto sólo los suma por semana/mes. */
  readonly opcionesAgrupacionAfluencia: { valor: PeriodoAgrupacion; etiqueta: string }[] = [
    { valor: 'dia', etiqueta: 'Día' },
    { valor: 'semana', etiqueta: 'Semana' },
    { valor: 'mes', etiqueta: 'Mes' },
  ];
  agrupacionAfluencia = signal<PeriodoAgrupacion>('dia');

  readonly opcionesGratis = [
    { valor: false, etiqueta: 'Sólo pagas' },
    { valor: true, etiqueta: 'Incluir gratis' },
  ];
  /** Vale para las dos pestañas. */
  incluirGratis = signal(false);

  elegirGratis(valor: boolean): void {
    if (valor === this.incluirGratis()) return;
    this.incluirGratis.set(valor);
    this.cargar();
    if (this.huboComparacion()) this.compararPeriodos();
  }

  /* La tarjeta "Cupones aplicados" mostraba totalDescuentos / cantidadComprasConDescuento, que
     el backend acumula para CUALQUIER descuento: también las promociones de puerta y los
     descuentos manuales. En un rango con una promo y ningún cupón, el número de arriba daba
     distinto de cero y la tabla de abajo decía "No se aplicó ningún cupón en el rango": se
     contradecían solos. Se suma usoCupones, que ya viene desglosado por cupón — una compra
     tiene a lo sumo un cupón, así que no hay doble conteo. */
  cuponesDescontado = computed(() =>
    (this.resumen()?.usoCupones ?? []).reduce((total, c) => total + c.montoDescontado, 0),
  );
  cuponesCompras = computed(() =>
    (this.resumen()?.usoCupones ?? []).reduce((total, c) => total + c.cantidad, 0),
  );

  /** Cancelaciones agrupadas por motivo, de la que más se repite a la que menos. */
  cancelacionesPorMotivo = computed(() => {
    const grupos = new Map<string, { etiqueta: string; cantidad: number; monto: number }>();
    for (const c of this.resumen()?.cancelaciones ?? []) {
      const etiqueta = this.etiquetaMotivo(c);
      const g = grupos.get(etiqueta) ?? { etiqueta, cantidad: 0, monto: 0 };
      g.cantidad++;
      g.monto += c.montoTotal;
      grupos.set(etiqueta, g);
    }
    return [...grupos.values()].sort((a, b) => b.cantidad - a.cantidad);
  });
  verDetalleCancelaciones = signal(false);

  /** Arranca con el rango principal y ese mismo rango un año antes, como punto de partida
   * cómodo: el admin corrige las fechas de cualquier fila (o agrega más) antes de comparar. */
  periodos = signal<PeriodoComparacion[]>([
    { etiqueta: 'Período actual', desde: this.desde(), hasta: this.hasta(), resumen: null },
    { etiqueta: 'Período anterior', desde: restarUnAnio(this.desde()), hasta: restarUnAnio(this.hasta()), resumen: null },
  ]);
  comparando = signal(false);
  huboComparacion = computed(() => this.periodos().some((p) => p.resumen !== null));

  /** "Ingresos por hora" de Comparación: acumulado deja leer "a las 15 llevaban X". */
  medidaIngresos = signal<MedidaHora>('entradas');
  modoIngresos = signal<'hora' | 'acumulado'>('acumulado');
  readonly opcionesModoIngresos: { valor: 'hora' | 'acumulado'; etiqueta: string }[] = [
    { valor: 'acumulado', etiqueta: 'Acumulado' },
    { valor: 'hora', etiqueta: 'Por hora' },
  ];

  constructor() {
    // effect (no el callback del http.subscribe) porque los canvases de ambas pestañas se
    // destruyen y recrean cada vez que @if (vista() === ...) cambia: si sólo se renderizara una
    // vez al llegar la respuesta HTTP, volver a una pestaña ya cargada mostraría el canvas vacío.
    effect(() => {
      if (this.vista() === 'resumen') {
        const r = this.resumen();
        if (r) this.renderGraficos(r);
      }
    });

    // Aparte del effect de arriba: tildar/destildar un día de semana no debería redibujar los
    // otros diez gráficos del resumen (parpadeo de balde), así que el gráfico de hora vive en su
    // propio effect — sólo éste depende de diasSemanaSeleccionados().
    effect(() => {
      if (this.vista() === 'resumen') {
        const r = this.resumen();
        if (r) this.renderGraficoHora(r);
      }
    });

    // Mismo criterio: cambiar la agrupación de "Afluencia diaria" no debería redibujar el resto
    // de los gráficos, así que vive en su propio effect — sólo éste depende de agrupacionAfluencia().
    effect(() => {
      if (this.vista() === 'resumen') {
        const r = this.resumen();
        if (r) this.renderGraficoAfluencia(r);
      }
    });

    effect(() => {
      if (this.huboComparacion()) {
        this.renderGraficoComparacion(this.periodos());
      }
    });

    effect(() => {
      if (this.huboComparacion()) {
        this.renderGraficoIngresosComparacion(this.periodos());
      }
    });
  }

  ngOnInit(): void {
    this.cargar();
  }

  ngOnDestroy(): void {
    this.afluenciaChart?.destroy();
    this.anticipacionChart?.destroy();
    this.cuponesChart?.destroy();
    this.desgloseChart?.destroy();
    this.formaPagoChart?.destroy();
    this.estadoChart?.destroy();
    this.extrasChart?.destroy();
    this.horaChart?.destroy();
    this.origenChart?.destroy();
    this.articulosVariosChart?.destroy();
    this.comparacionRecaudacionChart?.destroy();
    this.comparacionPersonasChart?.destroy();
    this.comparacionTiposChart?.destroy();
    this.comparacionIngresosChart?.destroy();
  }

  /** Plata de las anticipadas según cómo se pagaron. */
  montoAnticipadas(r: ReporteResumen, clave: AnticipadasPorPago['clave']): number {
    return r.anticipadasPorPago?.find((a) => a.clave === clave)?.monto ?? 0;
  }

  /** Plata cobrada para el origen dado (BOLETERIA = venta en puerta, ANTICIPADA = reservas); null si no hay datos. */
  recaudacionPorOrigen(r: ReporteResumen, origen: VentasPorOrigen['origen']): number | null {
    return r.ventasPorOrigen.find((o) => o.origen === origen)?.monto ?? null;
  }

  /** Qué fracción del total de anticipadas usadas cae en este tramo de antelación. "—" si no hubo. */
  porcentajeAnticipacion(r: ReporteResumen, cantidad: number): string {
    const total = r.anticipacionCompra.reduce((acc, a) => acc + a.cantidad, 0);
    if (total === 0) return '—';
    return Math.round((cantidad / total) * 100) + '%';
  }

  /** Unidades de entrada (tipo ENTRADA) vendidas y cobradas en el rango, separadas por origen. */
  entradasVendidas(r: ReporteResumen): { total: number; anticipada: number; boleteria: number } {
    const anticipada = r.entradasVendidasAnticipada;
    const boleteria = r.entradasVendidasBoleteria;
    return { total: anticipada + boleteria, anticipada, boleteria };
  }

  /** Promedios por compra; null si no hubo compras con entradas. */
  promedioCompra(r: ReporteResumen): {
    entradas: number | null;
    anticipada: number | null;
    boleteria: number | null;
    monto: number | null;
  } {
    const dividir = (total: number, compras: number) => (compras > 0 ? total / compras : null);
    const compras = r.comprasConEntradasAnticipada + r.comprasConEntradasBoleteria;
    return {
      entradas: dividir(r.entradasVendidasAnticipada + r.entradasVendidasBoleteria, compras),
      anticipada: dividir(r.entradasVendidasAnticipada, r.comprasConEntradasAnticipada),
      boleteria: dividir(r.entradasVendidasBoleteria, r.comprasConEntradasBoleteria),
      monto: dividir(r.montoComprasConEntradas, compras),
    };
  }

  /** Desempeño acumulado por boletero, sobre las cajas cerradas del rango: turnos, efectivo vendido,
   * retiros y las diferencias de efectivo y de Tarjeta+QR por separado (juntarlas escondería un
   * faltante contra un sobrante). El efectivo vendido es lo esperado menos el fondo inicial, más
   * lo retirado: lo que entró por ventas en efectivo. Las cajas "sin control" suman turnos y
   * ventas pero no diferencias (no hubo conteo); turnosControlados = 0 → las diferencias van con guion. */
  rankingBoleteros(r: ReporteResumen): {
    nombre: string;
    turnos: number;
    turnosControlados: number;
    efectivoVendido: number;
    retiros: number;
    diferencia: number;
    diferenciaPosnet: number;
  }[] {
    const porBoletero = new Map<
      string,
      {
        turnos: number;
        turnosControlados: number;
        efectivoVendido: number;
        retiros: number;
        diferencia: number;
        diferenciaPosnet: number;
      }
    >();
    for (const c of r.cajas) {
      const acumulado =
        porBoletero.get(c.usuarioNombre) ??
        { turnos: 0, turnosControlados: 0, efectivoVendido: 0, retiros: 0, diferencia: 0, diferenciaPosnet: 0 };
      acumulado.turnos += 1;
      acumulado.efectivoVendido += c.montoEsperado - c.montoInicial + c.totalRetiros;
      acumulado.retiros += c.totalRetiros;
      if (!c.controlOmitido) {
        acumulado.turnosControlados += 1;
        acumulado.diferencia += c.diferencia;
        acumulado.diferenciaPosnet += c.diferenciaPosnet ?? 0;
      }
      porBoletero.set(c.usuarioNombre, acumulado);
    }
    return [...porBoletero.entries()]
      .map(([nombre, datos]) => ({ nombre, ...datos }))
      .sort((a, b) => b.efectivoVendido - a.efectivoVendido);
  }

  /** Rojo si faltó plata, verde si sobró o cerró justo. Sirve para cualquier diferencia (efectivo o posnet). */
  claseDiferencia(valor: number): string {
    if (valor < 0) return 'diferencia-faltante';
    if (valor > 0) return 'diferencia-sobrante';
    return 'diferencia-exacta';
  }

  etiquetaMotivo(c: CompraCancelada): string {
    if (!c.motivo) return 'Sin motivo registrado';
    // Las de antes de anotar el motivo las completó el backfill sin fecha de cancelación: de esas
    // no se sabe si intentó pagar, así que no se las junta con las que seguro no lo intentaron.
    if (c.motivo === 'CHECKOUT_ABANDONADO' && !c.fechaCancelacion) return 'Checkout de Mercado Pago sin pagar (sin detalle)';
    return ETIQUETA_POR_MOTIVO[c.motivo];
  }

  etiquetaEstado(estado: ComprasPorEstado['estado']): string {
    return ETIQUETA_POR_ESTADO[estado];
  }

  cargar(): void {
    this.cargando.set(true);
    this.error.set(null);
    this.reporteService.getComprasSinCompletar(this.desde(), this.hasta()).subscribe({
      next: (s) => this.sinCompletar.set(s),
      error: (err) => {
        console.error('Error al cargar las compras sin completar:', err);
        this.sinCompletar.set(null);
      },
    });
    this.reporteService.getResumen(this.desde(), this.hasta(), this.incluirGratis()).subscribe({
      next: (r) => {
        this.resumen.set(r);
        this.cargando.set(false);
      },
      error: (err) => {
        console.error('Error al cargar el reporte:', err);
        this.error.set('No se pudo cargar el reporte.');
        this.cargando.set(false);
      },
    });
  }

  /** Hoy contra otro día (ayer o el mismo día de la semana pasada), y compara de una. */
  compararHoyCon(diasAtras: number): void {
    const hoy = new Date();
    const otro = new Date(hoy.getFullYear(), hoy.getMonth(), hoy.getDate() - diasAtras);
    const hoyISO = aFechaISO(hoy);
    const otroISO = aFechaISO(otro);
    this.periodos.set([
      { etiqueta: 'Hoy', desde: hoyISO, hasta: hoyISO, resumen: null },
      { etiqueta: diasAtras === 1 ? 'Ayer' : 'Hace una semana', desde: otroISO, hasta: otroISO, resumen: null },
    ]);
    this.compararPeriodos();
  }

  agregarPeriodo(): void {
    this.periodos.update((ps) => [...ps, { etiqueta: '', desde: '', hasta: '', resumen: null }]);
  }

  quitarPeriodo(index: number): void {
    this.periodos.update((ps) => ps.filter((_, i) => i !== index));
  }

  actualizarPeriodo(index: number, campo: 'etiqueta' | 'desde' | 'hasta', valor: string): void {
    this.periodos.update((ps) => ps.map((p, i) => (i === index ? { ...p, [campo]: valor } : p)));
  }

  /** Pide el resumen de cada período por separado (no todo-o-nada): si uno falla, los demás
   * igual se muestran en la tabla. */
  compararPeriodos(): void {
    const filas = this.periodos();
    const conFechas = filas.filter((p) => p.desde && p.hasta);
    if (conFechas.length === 0) return;

    this.comparando.set(true);
    let pendientes = conFechas.length;
    const terminoUno = () => {
      pendientes--;
      if (pendientes === 0) this.comparando.set(false);
    };

    filas.forEach((p, i) => {
      if (!p.desde || !p.hasta) return;
      this.reporteService.getResumen(p.desde, p.hasta, this.incluirGratis()).subscribe({
        next: (r) => {
          this.periodos.update((ps) => ps.map((x, xi) => (xi === i ? { ...x, resumen: r } : x)));
          terminoUno();
        },
        error: (err) => {
          console.error('Error al cargar el período de comparación:', err);
          terminoUno();
        },
      });
    });
  }

  /** Dos gráficos chicos (plata y gente no comparten escala, no tiene sentido un solo eje):
   * uno agrupa recaudación total/anticipada/en puerta por período, el otro personas ingresadas. */
  private renderGraficoComparacion(periodos: PeriodoComparacion[]): void {
    const conDatos = periodos.filter((p): p is PeriodoComparacion & { resumen: ReporteResumen } => p.resumen !== null);
    const etiquetas = conDatos.map((p) => p.etiqueta || `${p.desde} → ${p.hasta}`);

    if (this.comparacionRecaudacionCanvas()) {
      this.comparacionRecaudacionChart?.destroy();
      this.comparacionRecaudacionChart = new Chart(this.comparacionRecaudacionCanvas()!.nativeElement, {
        type: 'bar',
        data: {
          labels: etiquetas,
          datasets: [
            { label: 'Recaudación total', data: conDatos.map((p) => p.resumen.recaudacionTotal), backgroundColor: '#39a935' },
            { label: 'Anticipada', data: conDatos.map((p) => this.recaudacionPorOrigen(p.resumen, 'ANTICIPADA') ?? 0), backgroundColor: '#4a7fc9' },
            { label: 'En puerta', data: conDatos.map((p) => this.recaudacionPorOrigen(p.resumen, 'BOLETERIA') ?? 0), backgroundColor: '#e0a72e' },
          ],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          scales: { y: { beginAtZero: true, ticks: { precision: 0 } } },
        },
      });
    }

    if (this.comparacionPersonasCanvas()) {
      this.comparacionPersonasChart?.destroy();
      this.comparacionPersonasChart = new Chart(this.comparacionPersonasCanvas()!.nativeElement, {
        type: 'bar',
        data: {
          labels: etiquetas,
          datasets: [{ label: 'Entradas que ingresaron', data: conDatos.map((p) => p.resumen.personasIngresadas), backgroundColor: '#7a5bc9' }],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          scales: { y: { beginAtZero: true, ticks: { precision: 0 } } },
        },
      });
    }

    if (this.comparacionTiposCanvas()) {
      // Todos los nombres de tipo que aparecen en CUALQUIERA de los períodos comparados (no
      // sólo el primero): si un tipo se dio de baja o se creó entre medio, igual aparece.
      const nombresTipo = [...new Set(conDatos.flatMap((p) => p.resumen.desglosePorTipo.map((t) => t.nombre)))];
      this.comparacionTiposChart?.destroy();
      this.comparacionTiposChart = new Chart(this.comparacionTiposCanvas()!.nativeElement, {
        type: 'bar',
        data: {
          labels: etiquetas,
          datasets: nombresTipo.map((nombre, i) => ({
            label: nombre,
            data: conDatos.map((p) => {
              const t = p.resumen.desglosePorTipo.find((x) => x.nombre === nombre);
              return t ? t.cantidadAnticipada + t.cantidadBoleteria : 0;
            }),
            backgroundColor: PALETA_TIPOS[i % PALETA_TIPOS.length],
          })),
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          scales: { y: { beginAtZero: true, ticks: { precision: 0 } } },
        },
      });
    }
  }

  /** Acumulado: una línea por período, cortada en su última hora con ingresos (así "hoy" no
   * sigue plano hasta las 23 h). Por hora: barras. El eje va de la primera a la última hora con datos. */
  private renderGraficoIngresosComparacion(periodos: PeriodoComparacion[]): void {
    if (!this.comparacionIngresosCanvas()) return;

    const conDatos = periodos.filter((p): p is PeriodoComparacion & { resumen: ReporteResumen } => p.resumen !== null);
    const entradas = this.medidaIngresos() === 'entradas';
    const acumulado = this.modoIngresos() === 'acumulado';

    const series = conDatos.map((p) => {
      const porHora = Array.from({ length: 24 }, () => 0);
      for (const fila of p.resumen.ingresosPorHora ?? []) {
        porHora[fila.hora] = entradas ? fila.cantidadEntradas : fila.cantidadCompras;
      }
      return { etiqueta: p.etiqueta || `${p.desde} → ${p.hasta}`, porHora };
    });

    const horasConDatos = series.flatMap((s) => s.porHora.flatMap((v, h) => (v > 0 ? [h] : [])));
    const primera = horasConDatos.length ? Math.min(...horasConDatos) : 8;
    const ultima = horasConDatos.length ? Math.max(...horasConDatos) : 20;
    const horas = Array.from({ length: ultima - primera + 1 }, (_, i) => primera + i);

    this.comparacionIngresosChart?.destroy();
    this.comparacionIngresosChart = new Chart(this.comparacionIngresosCanvas()!.nativeElement, {
      type: acumulado ? 'line' : 'bar',
      data: {
        labels: horas.map((h) => `${String(h).padStart(2, '0')}h`),
        datasets: series.map((s, i) => {
          const ultimaPropia = s.porHora.reduce((u, v, h) => (v > 0 ? h : u), -1);
          let suma = 0;
          const data = horas.map((h) => {
            suma += s.porHora[h];
            if (h > ultimaPropia) return null;
            return acumulado ? suma : s.porHora[h];
          });
          const color = PALETA_TIPOS[i % PALETA_TIPOS.length];
          return { label: s.etiqueta, data, borderColor: color, backgroundColor: color, cubicInterpolationMode: 'monotone' as const, pointRadius: 3 };
        }),
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        interaction: { mode: 'index', intersect: false },
        scales: { y: { beginAtZero: true, ticks: { precision: 0 } } },
      },
    });
  }

  /* La leyenda de las tortas va a la derecha para aprovechar el ancho sobrante y dejar la
     torta más grande, pero en teléfono no hay ancho que sobre: las etiquetas largas
     ("Efectivo en Boletería", "Boletería (venta de puerta)") se dibujaban cortadas contra el
     borde del canvas, sin puntos suspensivos ni nada que avisara que faltaba texto. Chart.js
     no entiende de media queries, así que la posición se decide acá y se rehace en onResize
     (que también cubre el giro de pantalla). El umbral es por ancho de canvas, no de
     ventana: es lo que realmente determina si la leyenda entra al costado. */
  private posicionLeyendaTorta(anchoCanvas: number): 'right' | 'bottom' {
    return anchoCanvas >= 520 ? 'right' : 'bottom';
  }

  private opcionesTorta(): ChartOptions<'doughnut'> {
    return {
      responsive: true,
      maintainAspectRatio: false,
      plugins: { legend: { position: this.posicionLeyendaTorta(window.innerWidth) } },
      onResize: (chart, tamanio) => {
        const posicion = this.posicionLeyendaTorta(tamanio.width);
        // El guard es lo que evita el bucle: update() vuelve a disparar onResize.
        if (chart.options.plugins?.legend && chart.options.plugins.legend.position !== posicion) {
          chart.options.plugins.legend.position = posicion;
          chart.update('none');
        }
      },
    };
  }

  private renderGraficos(r: ReporteResumen): void {
    if (this.anticipacionCanvas()) {
      this.anticipacionChart?.destroy();
      this.anticipacionChart = new Chart(this.anticipacionCanvas()!.nativeElement, {
        type: 'bar',
        data: {
          labels: r.anticipacionCompra.map((a) => a.etiqueta),
          datasets: [{ label: 'Pases', data: r.anticipacionCompra.map((a) => a.cantidad), backgroundColor: '#7a5bc9' }],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          plugins: { legend: { display: false } },
          scales: { y: { beginAtZero: true, ticks: { precision: 0 } } },
        },
      });
    }

    /* Los tres gráficos cuyo canvas es condicional (cupones, extras, artículos varios) se
       destruyen ANTES de preguntar si el canvas existe: si el rango nuevo no tiene datos, el
       @if saca el canvas del DOM y el destroy de adentro del if nunca corría, así que la
       instancia vieja quedaba viva con su ResizeObserver sobre un canvas ya desprendido hasta
       que se saliera de la pantalla. Los demás gráficos no lo necesitan porque su canvas
       siempre está en el DOM. */
    this.cuponesChart?.destroy();
    this.cuponesChart = null;
    if (this.cuponesCanvas()) {
      this.cuponesChart = new Chart(this.cuponesCanvas()!.nativeElement, {
        type: 'bar',
        data: {
          labels: r.usoCupones.map((c) => c.etiqueta),
          datasets: [{ label: 'Compras', data: r.usoCupones.map((c) => c.cantidad), backgroundColor: '#e0a72e', maxBarThickness: 48 }],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          indexAxis: 'y',
          plugins: { legend: { display: false } },
          scales: { x: { beginAtZero: true, ticks: { precision: 0 } } },
        },
      });
    }

    if (this.desgloseCanvas()) {
      this.desgloseChart?.destroy();
      this.desgloseChart = new Chart(this.desgloseCanvas()!.nativeElement, {
        type: 'bar',
        data: {
          labels: r.desglosePorTipo.map((t) => t.nombre),
          datasets: [
            { label: 'Anticipada', data: r.desglosePorTipo.map((t) => t.cantidadAnticipada), backgroundColor: '#39a935' },
            { label: 'Boletería', data: r.desglosePorTipo.map((t) => t.cantidadBoleteria), backgroundColor: '#4a7fc9' },
          ],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          indexAxis: 'y',
          scales: { x: { stacked: true, beginAtZero: true, ticks: { precision: 0 } }, y: { stacked: true } },
        },
      });
    }

    if (this.formaPagoCanvas()) {
      this.formaPagoChart?.destroy();
      this.formaPagoChart = new Chart(this.formaPagoCanvas()!.nativeElement, {
        type: 'doughnut',
        data: {
          labels: r.recaudacionPorFormaPago.map((f) => f.etiqueta),
          datasets: [{
            data: r.recaudacionPorFormaPago.map((f) => f.monto),
            backgroundColor: r.recaudacionPorFormaPago.map((f) => COLOR_POR_FORMA_PAGO[f.formaPago] ?? '#9aa0a6'),
          }],
        },
        options: this.opcionesTorta(),
      });
    }

    if (this.estadoCanvas()) {
      this.estadoChart?.destroy();
      this.estadoChart = new Chart(this.estadoCanvas()!.nativeElement, {
        type: 'doughnut',
        data: {
          labels: r.comprasPorEstado.map((e) => this.etiquetaEstado(e.estado)),
          datasets: [{
            data: r.comprasPorEstado.map((e) => e.cantidad),
            backgroundColor: r.comprasPorEstado.map((e) => COLOR_POR_ESTADO[e.estado]),
          }],
        },
        options: this.opcionesTorta(),
      });
    }

    this.extrasChart?.destroy();
    this.extrasChart = null;
    if (this.extrasCanvas()) {
      this.extrasChart = new Chart(this.extrasCanvas()!.nativeElement, {
        type: 'bar',
        data: {
          labels: r.desgloseExtras.map((t) => t.nombre),
          // Los extras (ej. almuerzo) sólo se venden en la compra anticipada: en boletería/POS no se ofrecen.
          datasets: [{ label: 'Unidades vendidas', data: r.desgloseExtras.map((t) => t.cantidadAnticipada), backgroundColor: '#39a935', maxBarThickness: 48 }],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          indexAxis: 'y',
          scales: { x: { beginAtZero: true, ticks: { precision: 0 } } },
        },
      });
    }

    if (this.origenCanvas()) {
      this.origenChart?.destroy();
      this.origenChart = new Chart(this.origenCanvas()!.nativeElement, {
        type: 'doughnut',
        data: {
          labels: ['Venta en puerta', 'Anticipadas online', 'Anticipadas al llegar'],
          datasets: [{
            data: [
              this.recaudacionPorOrigen(r, 'BOLETERIA') ?? 0,
              this.montoAnticipadas(r, 'ONLINE'),
              this.montoAnticipadas(r, 'AL_LLEGAR'),
            ],
            backgroundColor: [COLOR_POR_ORIGEN.BOLETERIA, COLOR_POR_ORIGEN.ANTICIPADA, '#8fd18c'],
          }],
        },
        options: this.opcionesTorta(),
      });
    }

    this.articulosVariosChart?.destroy();
    this.articulosVariosChart = null;
    if (this.articulosVariosCanvas()) {
      this.articulosVariosChart = new Chart(this.articulosVariosCanvas()!.nativeElement, {
        type: 'bar',
        data: {
          labels: r.ventasArticulosVarios.map((a) => a.nombre),
          // maxBarThickness: con un solo artículo la barra se repartía toda la altura de la
          // banda y se veía como un bloque de color macizo, no como un gráfico.
          datasets: [{ label: 'Unidades vendidas', data: r.ventasArticulosVarios.map((a) => a.cantidad), backgroundColor: '#e0a72e', maxBarThickness: 48 }],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          indexAxis: 'y',
          scales: { x: { beginAtZero: true, ticks: { precision: 0 } } },
        },
      });
    }
  }

  /** Suma r.ventasPorHora (grilla de 168 filas: 7 días x 24 horas) sólo para los días tildados,
   * en las 24 horas de un día — es lo único que hace falta para que el filtro de día de semana
   * reprocese este gráfico sin volver a pedirle nada al back. */
  private renderGraficoHora(r: ReporteResumen): void {
    if (!this.horaCanvas()) return;

    const seleccionados = this.diasSemanaSeleccionados();
    const entradas = this.medidaHora() === 'entradas';
    const porHora = Array.from({ length: 24 }, (_, hora) => ({ hora, anticipada: 0, boleteria: 0 }));
    for (const fila of r.ventasPorHora) {
      if (!seleccionados.has(fila.diaSemana)) continue;
      porHora[fila.hora].anticipada += entradas ? fila.cantidadPasesAnticipada : fila.cantidadComprasAnticipada;
      porHora[fila.hora].boleteria += entradas ? fila.cantidadPasesBoleteria : fila.cantidadComprasBoleteria;
    }

    this.horaChart?.destroy();
    this.horaChart = new Chart(this.horaCanvas()!.nativeElement, {
      type: 'bar',
      data: {
        labels: porHora.map((h) => `${String(h.hora).padStart(2, '0')}h`),
        datasets: [
          { label: 'Anticipada', data: porHora.map((h) => h.anticipada), backgroundColor: '#39a935' },
          { label: 'Boletería', data: porHora.map((h) => h.boleteria), backgroundColor: '#4a7fc9' },
        ],
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        scales: { x: { stacked: true }, y: { stacked: true, beginAtZero: true, ticks: { precision: 0 } } },
      },
    });
  }

  /** "Afluencia diaria" con la agrupación elegida (ver agrupacionAfluencia): en "Día" es
   * exactamente lo de antes, y en "Semana"/"Mes" suma los mismos 4 números por período —
   * sin pedirle nada nuevo al back, afluenciaDiaria ya trae todo lo necesario. */
  private renderGraficoAfluencia(r: ReporteResumen): void {
    if (!this.afluenciaCanvas()) return;

    const datos = this.agruparAfluencia(r.afluenciaDiaria, this.agrupacionAfluencia());

    this.afluenciaChart?.destroy();
    this.afluenciaChart = new Chart(this.afluenciaCanvas()!.nativeElement, {
      type: 'bar',
      data: {
        labels: datos.map((d) => d.etiqueta),
        datasets: [
          { label: 'Reservado para ese día', data: datos.map((d) => d.pasesVendidosAnticipada), backgroundColor: '#39a935' },
          { label: 'Ingresos de anticipada/regalo ese día', data: datos.map((d) => d.pasesValidadosAnticipada), backgroundColor: '#1f6b1c' },
          { label: 'Venta de puerta ese día', data: datos.map((d) => d.pasesVendidosBoleteria), backgroundColor: '#4a7fc9' },
          // Ritmo de venta anticipada (cuándo se compró, no cuándo se usa): línea encima de las barras.
          { type: 'line', label: 'Anticipadas compradas ese día', data: datos.map((d) => d.pasesCompradosAnticipada), borderColor: '#c96bb0', backgroundColor: '#c96bb0', tension: 0.3, pointRadius: 2 },
        ],
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        scales: { y: { beginAtZero: true, ticks: { precision: 0 } } },
        // En celular las referencias van abajo y chicas: arriba le comían medio gráfico.
        plugins: window.innerWidth <= 600
          ? { legend: { position: 'bottom', labels: { boxWidth: 10, padding: 8, font: { size: 11 } } } }
          : {},
      },
    });
  }

  /** En "Día" pasa los datos tal cual. En "Semana"/"Mes" suma los 4 números de cada fila que
   * cae en el mismo período — la clave decide el orden (cronológico) y la etiqueta es lo que
   * se ve en el eje. Semana = lunes de esa semana (mismo criterio "lunes primero" que el resto
   * de la app); mes = "Ene 2026". */
  private agruparAfluencia(datos: AfluenciaDiaria[], modo: PeriodoAgrupacion): (AfluenciaDiaria & { etiqueta: string })[] {
    if (modo === 'dia') {
      return datos.map((d) => ({ ...d, etiqueta: d.fecha.slice(5) }));
    }

    const acumulado = new Map<string, AfluenciaDiaria & { etiqueta: string }>();
    for (const d of datos) {
      const { clave, etiqueta } = this.claveYEtiquetaPeriodo(d.fecha, modo);
      const actual = acumulado.get(clave) ?? {
        fecha: clave,
        etiqueta,
        pasesVendidosAnticipada: 0,
        pasesValidadosAnticipada: 0,
        pasesVendidosBoleteria: 0,
        pasesCompradosAnticipada: 0,
      };
      actual.pasesVendidosAnticipada += d.pasesVendidosAnticipada;
      actual.pasesValidadosAnticipada += d.pasesValidadosAnticipada;
      actual.pasesVendidosBoleteria += d.pasesVendidosBoleteria;
      actual.pasesCompradosAnticipada += d.pasesCompradosAnticipada;
      acumulado.set(clave, actual);
    }
    return [...acumulado.values()].sort((a, b) => a.fecha.localeCompare(b.fecha));
  }

  /** clave = para ordenar y para agrupar (dos fechas del mismo período dan la misma clave);
   * etiqueta = lo que se muestra en el gráfico. */
  private claveYEtiquetaPeriodo(fechaISO: string, modo: 'semana' | 'mes'): { clave: string; etiqueta: string } {
    const [anio, mes, dia] = fechaISO.split('-').map(Number);
    const fecha = new Date(anio, mes - 1, dia);

    if (modo === 'mes') {
      const clave = `${anio}-${String(mes).padStart(2, '0')}`;
      const etiqueta = fecha.toLocaleDateString('es-AR', { month: 'short', year: 'numeric' });
      return { clave, etiqueta };
    }

    // Semana: el lunes de esa semana, tanto para la clave (ordena bien) como para la etiqueta.
    const diaSemanaJs = fecha.getDay(); // 0 = domingo … 6 = sábado
    const offsetHastaLunes = diaSemanaJs === 0 ? 6 : diaSemanaJs - 1;
    const lunes = new Date(fecha);
    lunes.setDate(fecha.getDate() - offsetHastaLunes);
    const clave = aFechaISO(lunes);
    return { clave, etiqueta: `Sem. ${clave.slice(5)}` };
  }
}
