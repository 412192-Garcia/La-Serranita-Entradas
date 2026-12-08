import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { etiquetaFormaPago } from '../models/forma-pago';
import { FormaPagoPos } from '../models/compra';
import { Pagina } from './boleteria.service';
import { CorreccionVenta } from '../models/factura';

export type TipoMovimientoCaja = 'RETIRO' | 'APORTE';

export type TipoMovimientoEntradas = 'INGRESO' | 'RETIRO';

export interface RetiroCaja {
  id: number;
  monto: number;
  motivo: string;
  tipo: TipoMovimientoCaja;
  fecha: string;
}

export interface ConteoDenominacion {
  denominacion: number;
  cantidad: number;
}

export type FormaPagoPosnet = 'TARJETA' | 'MERCADO_PAGO_QR';

export interface CierrePosnet {
  id: number;
  /** Null = cargado combinado (Tarjeta+QR juntos, sin distinguir). */
  formaPago: FormaPagoPosnet | null;
  monto: number;
  nota: string | null;
  fecha: string;
}

export interface IngresoEntradas {
  id: number;
  cantidad: number;
  motivo: string | null;
  tipo: TipoMovimientoEntradas;
  fecha: string;
}

/** Una línea de entrada paga de una venta (para el modo revisión del cierre). */
export interface SegmentoEntrada {
  tipoEntradaId: number;
  tipoNombre: string;
  cantidad: number;
  /** Parte del monto de la compra atribuida a esta línea. */
  monto: number;
  /** Descuento con el que se cobró: uno de los dos, o ninguno. `descuentoPorcentaje` si fue
   * promo de %, `descuentoMonto` si fue promo de monto fijo o descuento manual. */
  descuentoPorcentaje: number | null;
  descuentoMonto: number | null;
}

export interface OperacionCaja {
  tipo: 'VENTA' | 'ANTICIPADA_VALIDADA' | 'RETIRO' | 'APORTE' | 'INGRESO_ENTRADAS' | 'RETIRO_ENTRADAS';
  fecha: string;
  /** Null en los ingresos de entradas físicas: no mueven plata. En una ANTICIPADA_VALIDADA es el
   * valor de la entrada, informativo — esa plata no la cobró esta caja, no suma a ningún total. */
  monto: number | null;
  /** Sólo en ventas: parte del monto que son artículos varios (no entradas). 0/ausente si la venta es sólo entradas. */
  montoArticulos?: number | null;
  /** Sólo en ventas: una entrada por cada línea de entrada paga (tipo + cantidad + su parte del monto). */
  segmentosEntrada?: SegmentoEntrada[] | null;
  /** Sólo en ventas: true si se cobró en efectivo-dólares. Ese monto no se puede reubicar entre formas de pago. */
  pagoEnDolares?: boolean | null;
  formaPago: string | null;
  /** Sólo ventas con pago mixto. */
  formaPagoSecundaria?: string | null;
  detalle: string;
  /** Sólo en ventas: id de la Compra, para poder cancelarla o editarla. Null en retiros/ingresos. */
  compraId: number | null;
  /** Sólo en tipo VENTA: true si es una anticipada (reserva) que se cobró en esta caja — a
   * diferencia de ANTICIPADA_VALIDADA, esta plata sí es de la caja (cuenta en los totales),
   * sólo cambia la etiqueta para no confundirla con una venta de puerta. */
  anticipada?: boolean | null;
}

/** Pago mixto: "Efectivo + QR". */
export function etiquetaFormaDeVenta(op: OperacionCaja): string {
  const secundaria = op.formaPagoSecundaria;
  return etiquetaFormaPago(op.formaPago) + (secundaria ? ' + ' + etiquetaFormaPago(secundaria) : '');
}

/** Nombre corto para mostrar en el detalle de caja: la forma de pago cruda del backend es un enum, no algo para mostrar tal cual. */
export function etiquetaTipoOperacion(op: OperacionCaja): string {
  if (op.tipo === 'VENTA') return etiquetaFormaDeVenta(op) + (op.anticipada ? ' (anticipada)' : '');
  if (op.tipo === 'ANTICIPADA_VALIDADA') return 'Anticipada validada';
  if (op.tipo === 'INGRESO_ENTRADAS') return 'Ingreso entradas';
  if (op.tipo === 'RETIRO_ENTRADAS') return 'Retiro entradas';
  if (op.tipo === 'APORTE') return 'Aporte';
  return 'Retiro';
}

/**
 * Mientras la caja está ABIERTA, el backend manda todos los totales "esperados" (efectivo,
 * tarjeta, QR, entradas físicas) y el detalle de operaciones en null a propósito: si el
 * boletero pudiera verlos antes de cerrar, el cierre dejaría de ser un control real. Recién
 * llegan completos en la respuesta del cierre.
 */
export interface Caja {
  id: number;
  estado: 'ABIERTA' | 'CERRADA';
  fechaApertura: string;
  montoInicial: number;
  fechaCierre: string | null;
  totalVentasEfectivo: number | null;
  totalRetiros: number;
  efectivoEsperado: number | null;
  montoContado: number | null;
  diferencia: number | null;
  /** Total en billetes chicos cargado de una vez; ya está incluido en montoContado. Null hasta el cierre. */
  cambioContado: number | null;
  retiros: RetiroCaja[];

  conteoEfectivo: ConteoDenominacion[];
  /** Billetes con los que arrancó la caja. Vacío en cajas viejas. */
  conteoApertura?: ConteoDenominacion[];
  cambioApertura?: number | null;

  totalVentasTarjeta: number | null;
  totalVentasQr: number | null;
  totalCerradoTarjeta: number | null;
  totalCerradoQr: number | null;
  diferenciaTarjeta: number | null;
  diferenciaQr: number | null;
  /** Si el cierre se cargó combinado (Tarjeta+QR juntos), estos tres reemplazan a los de arriba; si no, quedan null. */
  totalVentasPosnet: number | null;
  totalCerradoPosnet: number | null;
  diferenciaPosnet: number | null;
  cierresPosnet: CierrePosnet[];

  entradasFisicasInicial: number | null;
  entradasFisicasRestantes: number | null;
  entradasFisicasEsperadas: number | null;
  diferenciaEntradas: number | null;
  /** Anticipadas (compradas online) que este boletero validó en su turno y a las que igual se
   * les entregó talonario físico (ya restadas de entradasFisicasEsperadas). Null hasta el cierre. */
  entradasAnticipadasEntregadas: number | null;
  totalIngresosEntradas: number;
  ingresosEntradas: IngresoEntradas[];

  operaciones: OperacionCaja[] | null;

  /** Ajustes manuales de la repartición por forma de pago (traspasos que cargó un admin). Vacío si no se ajustó nada. Los esperados/diferencias de arriba ya vienen con esto aplicado. */
  ajustes: AjusteCaja[];

  /** Unidades de tipos de entrada con precio > 0 (excluye las gratis, los extras y los
   * artículos): venta de puerta + anticipadas cobradas acá + anticipadas validadas sin cobro.
   * Null hasta el cierre. */
  totalEntradasPagas: number | null;
  /** De totalEntradasPagas, cuántas son anticipadas (reservas) cobradas en esta caja. Null hasta el cierre. */
  entradasPagasAnticipadas: number | null;
  /** De totalEntradasPagas, cuántas son anticipadas validadas SIN cobrar nada acá (ya estaban
   * pagas online). El resto (totalEntradasPagas − estas dos) es venta de puerta. Null hasta el cierre. */
  entradasPagasValidadas: number | null;
  entradasVendidasPorTipo: EntradasPorTipo[] | null;

  /**
   * Si hubo o no alguna venta pagada en dólares (sigue siendo un cobro en efectivo, sólo
   * cambia la moneda física). A diferencia de los totales, esto se expone aunque la caja
   * siga ABIERTA (es sólo un booleano, no un monto).
   */
  huboVentaDolares: boolean;
  /** Dólares esperados según lo que entró de cada venta en dólares. Null hasta el cierre. */
  dolaresEsperado: number | null;
  /** Dólares que el boletero contó al cerrar. Null si esta caja no tuvo ventas en dólares. */
  dolaresContado: number | null;
  diferenciaDolares: number | null;

  /** false = un admin la deshabilitó: no figura en ningún listado ni en el reporte, y sus ventas no cuentan. Irreversible. */
  habilitada: boolean;
  /** true = se abrió con "vender sin control de caja" (sólo ADMIN vendiendo él mismo): sin
   * conteo de apertura ni de cierre, se cierra sola a fin de día. */
  controlOmitido: boolean | null;
  /** Facturado ante ARCA por las ventas de esta caja: Facturas B emitidas − notas de crédito
   * emitidas. Null mientras sigue ABIERTA. */
  totalFacturado: number | null;
  /** Facturas B de esta caja que todavía esperan CAE (pendientes o con error): no están en
   * totalFacturado. Null mientras sigue ABIERTA. */
  facturasSinEmitir: number | null;
  montoSinEmitir: number | null;
}

export interface EntradasPorTipo {
  nombreTipo: string;
  cantidad: number;
}

/**
 * Un ajuste manual de la repartición por forma de pago de un cierre ya hecho. Según qué formas
 * vengan: origen + destino = reubicar; sólo origen = quitar (se registró de más); sólo destino
 * = agregar (se cobró y no se registró).
 */
export interface AjusteCaja {
  id: number;
  formaOrigen: FormaPagoPos | null;
  formaDestino: FormaPagoPos | null;
  monto: number;
  cantidadVentas: number;
  /** Firma del grupo ("2x Pase General"), la nota del ajuste libre, o null. */
  detalle: string | null;
  nota: string | null;
  fecha: string;
  /** Username del admin que lo cargó. */
  usuario: string | null;
  /** Composición de una venta del ajuste: tipoEntradaId → cantidad de pases. */
  lineas?: Record<number, number>;
}

/** Lo que el front manda para crear un ajuste. */
export interface AjusteCajaInput {
  formaOrigen: FormaPagoPos | null;
  formaDestino: FormaPagoPos | null;
  monto: number;
  cantidadVentas: number;
  detalle: string | null;
  comprasMovidas: number[];
  nota?: string | null;
  /** Composición de una venta del ajuste: tipoEntradaId → cantidad de pases. Vacío para montos sueltos. */
  lineas: Record<number, number>;
}

export interface CierrePosnetInput {
  /** Null = combinado (Tarjeta+QR juntos, sin distinguir). */
  formaPago: FormaPagoPosnet | null;
  monto: number;
  nota?: string | null;
}

/** Una caja abierta ahora mismo, para el dashboard de hoy del admin. */
/** Una caja abierta el día que se mira en Hoy, siga abierta o no. */
export interface CajaDelDia {
  id: number;
  usuarioNombre: string;
  fechaApertura: string;
  /** Null = sigue abierta. */
  fechaCierre: string | null;
  montoInicial: number;
  totalVendido: number;
  totalEntradasPagas: number;
  /** Abierta: lo que debería haber ahora. Cerrada: lo contado al cerrar. */
  efectivoEnCaja: number | null;
  /** Efectivo + posnet: positivo sobró, negativo faltó. Null si sigue abierta o es sin control. */
  diferencia: number | null;
  controlOmitido: boolean | null;
  /** Lo cobrado con tarjeta y QR que quedó sin facturar. 0 o null = nada. */
  faltaFacturar: number | null;
  /** true = el admin ya lo vio: no se marca. */
  faltaFacturarVisto: boolean | null;
}

export interface CajaAbierta {
  id: number;
  usuarioNombre: string;
  fechaApertura: string;
  montoInicial: number;
  /** Vendido hasta el momento (efectivo + tarjeta + QR), en vivo. */
  totalVendido: number;
  /** Entradas vendidas de tipos con precio > 0 (excluye gratis, extras y artículos). */
  totalEntradasPagas: number;
  /** Efectivo que debería haber ahora: inicial + ventas en efectivo - retiros + aportes. */
  efectivoEnCaja: number;
  /** true = se abrió con "vender sin control de caja" (sólo ADMIN vendiendo él mismo). */
  controlOmitido: boolean | null;
}

/** Detalle de una caja todavía abierta (ADMIN) — ver obtenerOperaciones. */
export interface CajaDetalleAbierta {
  operaciones: OperacionCaja[];
  totalVentasEfectivo: number;
  totalVentasTarjeta: number;
  totalVentasQr: number;
  /** Unidades de tipos con precio > 0 (excluye gratis, extras y artículos): venta de puerta +
   * anticipadas cobradas acá + anticipadas validadas sin cobro. */
  totalEntradasPagas: number;
  /** De totalEntradasPagas, cuántas son anticipadas (reservas) cobradas en esta caja. */
  entradasPagasAnticipadas: number;
  /** De totalEntradasPagas, cuántas son anticipadas validadas SIN cobrar nada acá. El resto
   * (totalEntradasPagas − estas dos) es venta de puerta. */
  entradasPagasValidadas: number;
  entradasVendidasPorTipo: EntradasPorTipo[];
  huboVentaDolares: boolean;
  /** Anticipadas (compradas online) que este boletero validó en su turno y a las que igual se
   * les entregó talonario físico (ya restadas de entradasFisicasRestantes). */
  entradasAnticipadasEntregadas: number;
  /** Inicial + ingresos − retiros − ya cortadas vendiendo (incluidas las anticipadas validadas): cuántas le quedan al boletero en el talonario. Null si esta caja no tiene un inicial cargado. */
  entradasFisicasRestantes: number | null;
  /** Facturado hasta ahora (Facturas B con CAE − notas de crédito con CAE). */
  totalFacturado: number;
  /** Facturas B que todavía esperan CAE (pendientes o con error), y cuánto suman. */
  facturasSinEmitir: number;
  montoSinEmitir: number;
}

/** Una caja ya cerrada, para el listado paginado de "Cajas cerradas" (ver obtenerCajasCerradas). */
export interface CajaCerrada {
  id: number;
  usuarioNombre: string;
  fechaApertura: string;
  fechaCierre: string;
  montoInicial: number;
  totalRetiros: number;
  montoEsperado: number;
  montoContado: number;
  /** Sólo efectivo: montoContado − montoEsperado. */
  diferencia: number;
  /** Tarjeta + QR combinados: lo cerrado en el/los posnet − lo vendido con tarjeta y QR. 0 si no hubo posnet. */
  diferenciaPosnet: number;
  /** true = se abrió con "vender sin control de caja": diferencia $0 siempre, no es un cierre real. */
  controlOmitido: boolean | null;
  /** Lo cobrado con tarjeta y QR que quedó sin facturar. 0 o null = nada. */
  faltaFacturar: number | null;
  /** true = el admin ya lo vio: no se marca. */
  faltaFacturarVisto: boolean | null;
}

/** Página de "Cajas cerradas": mismas propiedades que Pagina<T>. */
export type CajasCerradasResponse = Pagina<CajaCerrada>;

@Injectable({
  providedIn: 'root',
})
export class CajaService {
  private http = inject(HttpClient);
  private cajaUrl = `${environment.apiBase}/interno/caja`;

  /** La caja abierta del boletero autenticado, o null si no tiene ninguna en curso. */
  getActual(): Observable<Caja | null> {
    return this.http.get<Caja | null>(`${this.cajaUrl}/actual`);
  }

  abrir(
    montoInicial: number,
    entradasFisicasInicial: number,
    conteoEfectivo: ConteoDenominacion[] = [],
    cambioApertura: number | null = null
  ): Observable<Caja> {
    return this.http.post<Caja>(`${this.cajaUrl}/abrir`, { montoInicial, entradasFisicasInicial, conteoEfectivo, cambioApertura });
  }

  /** Abre una caja sin pedir el conteo inicial: sólo para cuando el propio ADMIN va a vender
   * sin pasar por la apertura formal. Se cierra sola a fin de día. */
  abrirSinControl(): Observable<Caja> {
    return this.http.post<Caja>(`${this.cajaUrl}/abrir-sin-control`, {});
  }

  /** Cierra ya mismo una caja "sin control" (abrirSinControl), sin pedir ningún conteo — lo
   * mismo que hace solo el job de medianoche, pero a pedido del admin en vez de esperar. */
  cerrarSinControl(cajaId: number): Observable<Caja> {
    return this.http.post<Caja>(`${this.cajaUrl}/${cajaId}/cerrar-sin-control`, {});
  }

  /** idempotencyKey/fechaOriginal/esReintentoEncolado sólo los manda la cola offline del POS
   * (ver OperacionesPendientesService). cajaId es la caja propia del boletero en ese momento:
   * no se usa para resolver dónde aplicar el movimiento (eso lo sigue derivando el backend del
   * usuario autenticado), sólo queda guardado en el rechazo si esto se rechaza, para saber
   * exactamente qué caja reabrir y reintentar. */
  registrarRetiro(
    monto: number,
    motivo: string,
    tipo: TipoMovimientoCaja,
    idempotencyKey?: string,
    fechaOriginal?: string,
    esReintentoEncolado?: boolean,
    cajaId?: number
  ): Observable<Caja> {
    return this.http.post<Caja>(`${this.cajaUrl}/retiros`, { monto, motivo, tipo, idempotencyKey, fechaOriginal, esReintentoEncolado, cajaId });
  }

  /** Igual que registrarRetiro, pero un ADMIN cargándolo en la caja de OTRO usuario (ej. mientras la está cerrando). */
  registrarRetiroComoAdmin(cajaId: number, monto: number, motivo: string, tipo: TipoMovimientoCaja): Observable<Caja> {
    return this.http.post<Caja>(`${this.cajaUrl}/${cajaId}/retiros`, { monto, motivo, tipo });
  }

  registrarIngresoEntradas(
    cantidad: number,
    tipo: TipoMovimientoEntradas,
    motivo?: string,
    idempotencyKey?: string,
    fechaOriginal?: string,
    esReintentoEncolado?: boolean,
    cajaId?: number
  ): Observable<Caja> {
    return this.http.post<Caja>(`${this.cajaUrl}/ingresos-entradas`, { cantidad, tipo, motivo, idempotencyKey, fechaOriginal, esReintentoEncolado, cajaId });
  }

  /** Igual que registrarIngresoEntradas, pero un ADMIN cargándolo en la caja de OTRO usuario por id. */
  registrarIngresoEntradasComoAdmin(cajaId: number, cantidad: number, motivo: string | undefined, tipo: TipoMovimientoEntradas): Observable<Caja> {
    return this.http.post<Caja>(`${this.cajaUrl}/${cajaId}/ingresos-entradas`, { cantidad, motivo, tipo });
  }

  /** Cerrar caja es ADMIN-only (ya no self-service): cierra la caja de cualquier usuario por id. */
  cerrarComoAdmin(
    cajaId: number,
    conteoEfectivo: ConteoDenominacion[],
    cierresPosnet: CierrePosnetInput[],
    entradasFisicasRestantes: number,
    cambioContado: number | null,
    dolaresContado: number | null
  ): Observable<Caja> {
    return this.http.post<Caja>(`${this.cajaUrl}/${cajaId}/cerrar`, {
      conteoEfectivo,
      cierresPosnet,
      entradasFisicasRestantes,
      cambioContado,
      dolaresContado,
    });
  }

  /** Detalle completo de cualquier caja (ADMIN), sin importar quién la abrió. */
  obtenerDetalle(cajaId: number): Observable<Caja> {
    return this.http.get<Caja>(`${this.cajaUrl}/${cajaId}/detalle`);
  }

  /** Todas las cajas abiertas ahora mismo (ADMIN), para el dashboard de hoy. */
  obtenerCajasDelDia(fecha: string): Observable<CajaDelDia[]> {
    return this.http.get<CajaDelDia[]>(`${this.cajaUrl}/dia`, { params: { fecha } });
  }

  obtenerCajasAbiertas(): Observable<CajaAbierta[]> {
    return this.http.get<CajaAbierta[]>(`${this.cajaUrl}/abiertas`);
  }

  /** Lo que corrigió el boletero en sus ventas (ADMIN), para el resumen del cierre. */
  obtenerCorrecciones(cajaId: number): Observable<CorreccionVenta[]> {
    return this.http.get<CorreccionVenta[]>(`${this.cajaUrl}/${cajaId}/correcciones`);
  }

  /** Ventas, retiros/aportes e ingresos de entradas de una caja, más un resumen de lo vendido
   * (ADMIN) — a diferencia de obtenerDetalle, funciona con la caja todavía abierta. */
  obtenerOperaciones(cajaId: number): Observable<CajaDetalleAbierta> {
    return this.http.get<CajaDetalleAbierta>(`${this.cajaUrl}/${cajaId}/operaciones`);
  }

  /** Cajas cerradas dentro del rango, paginadas y opcionalmente filtradas por boletero (ADMIN):
   * soporta boleteros con meses de turnos sin traerlos todos de una. ordenarPor admite cualquier
   * campo de CajaCerrada salvo "totalRetiros" (no es una columna propia de Caja). */
  obtenerCajasCerradas(
    usuarioNombre: string | null,
    ordenarPor: string,
    direccion: 'ASC' | 'DESC',
    page: number,
    size: number
  ): Observable<CajasCerradasResponse> {
    let params = new HttpParams()
      .set('ordenarPor', ordenarPor)
      .set('direccion', direccion)
      .set('page', page)
      .set('size', size);
    if (usuarioNombre) params = params.set('usuarioNombre', usuarioNombre);
    return this.http.get<CajasCerradasResponse>(`${this.cajaUrl}/cerradas`, { params });
  }

  /** Nombres de los boleteros con al menos una caja cerrada, para los chips de filtro de "Cajas cerradas". */
  obtenerBoleterosConCajasCerradas(): Observable<string[]> {
    return this.http.get<string[]>(`${this.cajaUrl}/cerradas/boleteros`);
  }

  /** Deshace un ajuste manual y devuelve la caja recalculada sin él. ADMIN-only. */
  eliminarAjuste(cajaId: number, ajusteId: number): Observable<Caja> {
    return this.http.delete<Caja>(`${this.cajaUrl}/${cajaId}/ajustes/${ajusteId}`);
  }

  /** Deshabilita una caja cerrada: desaparece de listados y reportes, y sus ventas dejan de contar.
   * Irreversible desde la app. ADMIN-only. Devuelve la caja con habilitada=false. */
  /** Da por visto lo que falta facturar (o lo vuelve a marcar en rojo). */
  marcarFaltaFacturarVisto(cajaId: number, visto: boolean): Observable<void> {
    return this.http.put<void>(`${this.cajaUrl}/${cajaId}/falta-facturar-visto`, null, { params: { visto } });
  }

  deshabilitarCaja(cajaId: number): Observable<Caja> {
    return this.http.post<Caja>(`${this.cajaUrl}/${cajaId}/deshabilitar`, {});
  }

  /**
   * Corrige una caja cerrada en una sola pasada atómica: reescribe el recuento
   * (efectivo/posnet/entradas/dólares) y, si vienen, registra traspasos de monto entre
   * efectivo/tarjeta/QR (cada uno como un AjusteCaja aparte, sin tocar las compras). ADMIN-only,
   * cualquier caja cerrada. Devuelve la caja con los esperados/diferencias ya recalculados.
   */
  corregirCaja(
    cajaId: number,
    payload: {
      conteoEfectivo: ConteoDenominacion[];
      cierresPosnet: CierrePosnetInput[];
      entradasFisicasRestantes: number;
      cambioContado: number | null;
      dolaresContado: number | null;
      ajustes: AjusteCajaInput[];
    }
  ): Observable<Caja> {
    return this.http.put<Caja>(`${this.cajaUrl}/${cajaId}/correccion`, payload);
  }
}
