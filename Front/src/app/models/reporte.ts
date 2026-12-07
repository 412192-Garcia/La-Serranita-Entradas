import { FormaPagoType } from './compra';

export interface AfluenciaDiaria {
  fecha: string;
  /** Demanda: pases reservados para venir ese día (por fecha de visita), estén validados o no. */
  pasesVendidosAnticipada: number;
  /** Ingreso real de anticipadas y regalos ese día (por fecha de validación — puede no coincidir
   * con el día reservado si el cliente vino otro día). */
  pasesValidadosAnticipada: number;
  /** Vendido directamente en la puerta (POS) ese día: ingresa en el momento. */
  pasesVendidosBoleteria: number;
  /** Pases de anticipada comprados ese día (por fecha de creación), para venir cualquier otro día. */
  pasesCompradosAnticipada: number;
}

/** Un tramo del histograma de anticipación: días entre compra y uso de las anticipadas usadas en el rango. */
export interface AnticipacionCompra {
  etiqueta: string;
  cantidad: number;
}

/** Cupones aplicados en el rango, agrupados por el valor del descuento del cupón. */
export interface UsoCupon {
  etiqueta: string;
  cantidad: number;
  montoDescontado: number;
}

export interface DesgloseTipoEntrada {
  tipoEntradaId: number;
  nombre: string;
  cantidadAnticipada: number;
  montoAnticipada: number;
  cantidadBoleteria: number;
  montoBoleteria: number;
}

/** Personas que cruzaron la puerta por tipo de entrada, por fecha de validación (no de cobro).
 * Siempre trae las gratis. Una anticipada pre-pagada aparece el día que se usó. */
export interface IngresoPorTipo {
  tipoEntradaId: number;
  nombre: string;
  /** Entraron con una venta de puerta de este tipo. */
  enPuerta: number;
  /** Entraron validando una reserva anticipada de este tipo. */
  conAnticipada: number;
}

export interface RecaudacionPorFormaPago {
  formaPago: FormaPagoType;
  etiqueta: string;
  cantidad: number;
  monto: number;
}

export interface ComprasPorEstado {
  estado: 'PENDIENTE_PAGO' | 'RESERVADO_EFECTIVO' | 'APROBADO' | 'USADO' | 'CANCELADO' | 'VENDIDO_EN_PUERTA' | 'REEMBOLSADA';
  cantidad: number;
}

export type MotivoCancelacion = 'CHECKOUT_ABANDONADO' | 'PAGO_RECHAZADO' | 'PAGO_NO_INICIADO' | 'ANULADA_EN_CAJA' | 'RESERVA_CANCELADA';

/** Una compra cancelada del rango, con el motivo (Reportes > Cancelaciones). */
export interface CompraCancelada {
  codigoReserva: string;
  fechaCreacion: string;
  /** Null en las canceladas antes de que se guardara el motivo. */
  fechaCancelacion: string | null;
  formaPago: string;
  montoTotal: number;
  /** Null si no quedó registrado. */
  motivo: MotivoCancelacion | null;
  /** Qué pasó: lo que escribió quien la anuló, o lo que contestó Mercado Pago en cada intento. */
  detalle: string | null;
  canceladaPor: string | null;
}

export type DiaSemana = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY';

/** Grilla completa de 7 días x 24 horas (siempre 168 filas, haya habido ventas o no en cada
 * combinación): permite filtrar "Compras por hora del día" por día de semana sin volver a
 * pedirle nada al back, ver reportes.ts. */
export interface VentasPorHora {
  diaSemana: DiaSemana;
  hora: number;
  cantidadComprasAnticipada: number;
  cantidadPasesAnticipada: number;
  cantidadComprasBoleteria: number;
  cantidadPasesBoleteria: number;
}

/** Gente que entró en cada tramo de 15 minutos, por hora de validación. */
export interface IngresosPorHora {
  hora: number;
  /** Inicio del tramo: 0, 15, 30 o 45. */
  minuto: number;
  cantidadCompras: number;
  cantidadEntradas: number;
}

/** BOLETERIA = venta de puerta (POS); ANTICIPADA = pagada online o reservada de antemano. */
export interface VentasPorOrigen {
  origen: 'BOLETERIA' | 'ANTICIPADA';
  etiqueta: string;
  cantidad: number;
  monto: number;
}

/** Un turno de caja ya cerrado, tal como lo ve el admin en Reportes. */
export interface CajaResumen {
  id: number;
  usuarioNombre: string;
  fechaApertura: string;
  fechaCierre: string;
  montoInicial: number;
  totalRetiros: number;
  montoEsperado: number;
  montoContado: number;
  /** montoContado − montoEsperado: positivo es sobrante, negativo es faltante. Sólo efectivo. */
  diferencia: number;
  /** Tarjeta + QR combinados: lo cerrado en el/los posnet − lo vendido con tarjeta y QR. 0 si no hubo posnet. */
  diferenciaPosnet: number;
  /** true = se abrió con "vender sin control de caja": diferencia $0 siempre, no es un cierre real. */
  controlOmitido: boolean | null;
}

/** articuloVarioId null = líneas sin catálogo (descripción libre tipeada en el POS). */
export interface VentaArticuloVario {
  articuloVarioId: number | null;
  nombre: string;
  cantidad: number;
  monto: number;
}

/** Sólo cuenta ventas hechas después de que se empezó a guardar la promo usada en la compra. */
export interface UsoPromocion {
  promocionId: number;
  nombre: string;
  cantidadVentas: number;
  totalDescontado: number;
}

export interface VentasDolares {
  cantidadVentas: number;
  totalDolaresRecibidos: number;
  /** Suma de montoTotal (en pesos) de esas ventas. */
  totalEquivalenteArs: number;
  /** Promedio ponderado por dólares recibidos. Null si no hubo ventas en dólares en el rango. */
  cotizacionPromedio: number | null;
}

/** Anticipadas según cómo se pagaron. */
export interface AnticipadasPorPago {
  clave: 'ONLINE' | 'AL_LLEGAR' | 'SIN_COBRAR';
  etiqueta: string;
  cantidad: number;
  entradas: number;
  monto: number;
}

export interface ReporteResumen {
  desde: string;
  hasta: string;
  recaudacionTotal: number;
  cantidadCompras: number;
  /** Entradas que cruzaron la puerta: venta en puerta + anticipadas validadas. */
  personasIngresadas: number;
  afluenciaDiaria: AfluenciaDiaria[];
  desglosePorTipo: DesgloseTipoEntrada[];
  recaudacionPorFormaPago: RecaudacionPorFormaPago[];
  comprasPorEstado: ComprasPorEstado[];
  desgloseExtras: DesgloseTipoEntrada[];
  ventasPorHora: VentasPorHora[];
  ingresosPorHora: IngresosPorHora[];
  ventasPorOrigen: VentasPorOrigen[];
  /** Suma de descuentoAplicado (cupones) de las compras cobradas en el rango. */
  totalDescuentos: number;
  cantidadComprasConDescuento: number;
  cajas: CajaResumen[];
  totalRetirosCajas: number;
  totalFaltantesCajas: number;
  totalSobrantesCajas: number;
  ventasArticulosVarios: VentaArticuloVario[];
  usoPromociones: UsoPromocion[];
  ventasDolares: VentasDolares;
  /** Ingresos reales por tipo (gente que cruzó la puerta hoy), separados en puerta vs anticipada. */
  ingresosPorTipo: IngresoPorTipo[];
  /** Entradas cobradas en el rango, vendidas en la puerta y anticipadas. */
  entradasVendidasBoleteria: number;
  entradasVendidasAnticipada: number;
  /** Compras cobradas con al menos una entrada contada: base de los promedios por compra. */
  comprasConEntradasBoleteria: number;
  comprasConEntradasAnticipada: number;
  /** Lo cobrado en esas compras, con extras y artículos. */
  montoComprasConEntradas: number;
  /** Entradas de lo cobrado en el rango sin Mercado Pago, con los ajustes de caja. */
  entradasCobradasParque: number;
  /** Entradas de lo cobrado en el rango por Mercado Pago. */
  entradasCobradasWeb: number;
  anticipadasPorPago: AnticipadasPorPago[];
  /** Histograma: con cuántos días de anticipación se compraron las anticipadas usadas en el rango. */
  anticipacionCompra: AnticipacionCompra[];
  /** Cupones aplicados en el rango, por valor de descuento, ordenados de más a menos usado. */
  usoCupones: UsoCupon[];
  /** Facturado ante ARCA en el rango (por fecha de emisión): Facturas B con CAE − notas de
   * crédito con CAE. No es lo mismo que recaudacionTotal: no toda venta se factura. */
  totalFacturado: number;
  cantidadFacturas: number;
  cantidadNotasCredito: number;
  /** Canceladas del rango con su motivo, las más recientes primero. */
  cancelaciones: CompraCancelada[];
}

/** Compras online (Mercado Pago) empezadas en el rango y qué pasó con cada una. */
export interface ComprasSinCompletar {
  iniciadas: number;
  pagadas: number;
  abandonadas: number;
  rechazadas: number;
  noIniciadas: number;
  pendientes: number;
  otras: number;
  noRecuperadas: number;
  montoNoRecuperado: number;
  pasosAbandonadas: { texto: string; cantidad: number }[];
  motivosRechazo: { texto: string; cantidad: number }[];
  porDispositivo: GrupoConversion[];
  porOrigen: GrupoConversion[];
  perfilPagadas: PerfilCompras;
  perfilSinCompletar: PerfilCompras;
  porDia: { fecha: string; iniciadas: number; pagadas: number }[];
  intentos: IntentoSinCompletar[];
}

export interface IntentoSinCompletar {
  id: number;
  codigoReserva: string;
  fechaCreacion: string;
  fechaVisita: string | null;
  monto: number;
  entradas: number;
  estado: string;
  motivo: string | null;
  detalle: string | null;
  nombre: string | null;
  email: string | null;
  telefono: string | null;
  dispositivo: string | null;
  origen: string;
  pasos: string[];
  compraPosterior: string | null;
}

export interface GrupoConversion {
  nombre: string;
  iniciadas: number;
  pagadas: number;
}

/** Cómo son las compras de un grupo (pagadas o sin completar), para compararlas. */
export interface PerfilCompras {
  cantidad: number;
  entradasPromedio: number;
  montoPromedio: number;
  diasAnticipacionPromedio: number;
  porcentajeConCupon: number;
  porcentajeRegalo: number;
}
