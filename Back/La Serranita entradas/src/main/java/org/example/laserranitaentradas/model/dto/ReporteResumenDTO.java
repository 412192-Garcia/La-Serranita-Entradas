package org.example.laserranitaentradas.model.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
@AllArgsConstructor
public class ReporteResumenDTO {
    private LocalDate desde;
    private LocalDate hasta;
    /** Suma de montoTotal de las compras aprobadas o usadas en el rango: lo efectivamente cobrado. */
    private BigDecimal recaudacionTotal;
    private long cantidadCompras;
    /** Entradas que cruzaron la puerta: venta en puerta + anticipadas validadas. */
    private long personasIngresadas;
    private List<AfluenciaDiariaDTO> afluenciaDiaria;
    /** Siempre con las gratis. */
    private List<DesgloseTipoEntradaDTO> desglosePorTipo;
    private List<RecaudacionPorFormaPagoDTO> recaudacionPorFormaPago;
    private List<ComprasPorEstadoDTO> comprasPorEstado;
    /** Extras (ej. almuerzo), separado del desglose de pases de ingreso. */
    private List<DesgloseTipoEntradaDTO> desgloseExtras;
    /** Distribución horaria (0-23) de las compras cobradas, para ver a qué hora se compra más. */
    private List<VentasPorHoraDTO> ventasPorHora;

    /** Cuánto se cobró en la puerta (POS) contra reservas anticipadas. */
    private List<VentasPorOrigenDTO> ventasPorOrigen;
    /** Suma de descuentoAplicado (cupones) de las compras cobradas en el rango. */
    private BigDecimal totalDescuentos;
    private long cantidadComprasConDescuento;

    /** Cajas (turnos) cerradas en el rango, filtradas por fechaCierre — no por fechaVisita. */
    private List<CajaResumenReporteDTO> cajas;
    private BigDecimal totalRetirosCajas;
    /** Suma de las diferencias negativas, en valor absoluto: plata que faltó al cerrar. */
    private BigDecimal totalFaltantesCajas;
    /** Suma de las diferencias positivas: plata de más al cerrar. */
    private BigDecimal totalSobrantesCajas;

    /** Ventas de artículos varios (souvenirs, etc.), por artículo. Antes quedaban fuera de todo reporte. */
    private List<VentaArticuloVarioDTO> ventasArticulosVarios;
    /** Uso de promos de venta en puerta, por promo. */
    private List<UsoPromocionDTO> usoPromociones;
    /** Ventas cobradas en efectivo-dólares en el rango. */
    private VentasDolaresDTO ventasDolares;

    /** Ingresos reales por tipo (siempre con las gratis), por fecha de validación, separados en puerta y anticipada. */
    private List<IngresoPorTipoDTO> ingresosPorTipo;

    /** Entradas cobradas en el rango, vendidas en la puerta y anticipadas. */
    private long entradasVendidasBoleteria;
    private long entradasVendidasAnticipada;

    /** Histograma de anticipación: días entre compra y uso de las anticipadas usadas en el rango. */
    private List<AnticipacionCompraDTO> anticipacionCompra;

    /** Cupones aplicados en el rango, agrupados por su valor de descuento. */
    private List<UsoCuponDTO> usoCupones;

    /** Facturas B con CAE − NC con CAE, por fecha de emisión. No toda venta se factura. */
    private BigDecimal totalFacturado;
    private long cantidadFacturas;
    private long cantidadNotasCredito;

    /** Canceladas del rango con su motivo, las más recientes primero. */
    private List<CompraCanceladaDTO> cancelaciones;

    /** Entradas de lo cobrado en el rango sin Mercado Pago, con los ajustes de caja. */
    private long entradasCobradasParque;
    /** Entradas de lo cobrado en el rango por Mercado Pago. */
    private long entradasCobradasWeb;

    /** Anticipadas pagadas online, pagadas al llegar y reservadas para pagar al llegar sin cobrar. */
    private List<AnticipadasPorPagoDTO> anticipadasPorPago;

    /** Las 24 horas del día con la gente que entró en cada una, sumando todo el rango. */
    private List<IngresosPorHoraDTO> ingresosPorHora;

    /** Compras cobradas con al menos una entrada contada: base de los promedios por compra. */
    private long comprasConEntradasBoleteria;
    private long comprasConEntradasAnticipada;
    /** Lo cobrado en esas compras, con extras y artículos. */
    private BigDecimal montoComprasConEntradas;
}
