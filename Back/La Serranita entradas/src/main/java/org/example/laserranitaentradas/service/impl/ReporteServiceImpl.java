package org.example.laserranitaentradas.service.impl;

import org.example.laserranitaentradas.model.dto.AfluenciaDiariaDTO;
import org.example.laserranitaentradas.model.dto.AnticipadasPorPagoDTO;
import org.example.laserranitaentradas.model.dto.AnticipacionCompraDTO;
import org.example.laserranitaentradas.model.dto.CajaResumenReporteDTO;
import org.example.laserranitaentradas.model.dto.CompraCanceladaDTO;
import org.example.laserranitaentradas.model.dto.ComprasPorEstadoDTO;
import org.example.laserranitaentradas.model.dto.DesgloseTipoEntradaDTO;
import org.example.laserranitaentradas.model.dto.IngresoPorTipoDTO;
import org.example.laserranitaentradas.model.dto.RecaudacionPorFormaPagoDTO;
import org.example.laserranitaentradas.model.dto.ReporteResumenDTO;
import org.example.laserranitaentradas.model.dto.TipoListadoCompra;
import org.example.laserranitaentradas.model.dto.UsoCuponDTO;
import org.example.laserranitaentradas.model.dto.UsoPromocionDTO;
import org.example.laserranitaentradas.model.dto.VentaArticuloVarioDTO;
import org.example.laserranitaentradas.model.dto.VentasDolaresDTO;
import org.example.laserranitaentradas.model.dto.IngresosPorHoraDTO;
import org.example.laserranitaentradas.model.dto.VentasPorHoraDTO;
import org.example.laserranitaentradas.model.dto.VentasPorOrigenDTO;
import org.example.laserranitaentradas.model.entity.ArticuloVario;
import org.example.laserranitaentradas.model.entity.Caja;
import org.example.laserranitaentradas.model.entity.Compra;
import org.example.laserranitaentradas.model.entity.CompraDetalle;
import org.example.laserranitaentradas.model.entity.AplicacionDescuento;
import org.example.laserranitaentradas.model.entity.Cupon;
import org.example.laserranitaentradas.model.entity.EstadoCompra;
import org.example.laserranitaentradas.model.entity.FormaPago;
import org.example.laserranitaentradas.model.entity.Promocion;
import org.example.laserranitaentradas.model.entity.Tipo;
import org.example.laserranitaentradas.model.entity.TipoEntrada;
import org.example.laserranitaentradas.model.entity.TipoMovimientoCaja;
import org.example.laserranitaentradas.model.entity.AjusteCaja;
import org.example.laserranitaentradas.repository.AjusteCajaRepository;
import org.example.laserranitaentradas.repository.CajaRepository;
import org.example.laserranitaentradas.repository.CompraRepository;
import org.example.laserranitaentradas.repository.RetiroCajaRepository;
import org.example.laserranitaentradas.repository.TipoEntradaRepository;
import org.example.laserranitaentradas.service.CajaService;
import org.example.laserranitaentradas.service.CalculoPrecioService;
import org.example.laserranitaentradas.service.ReporteService;
import org.example.laserranitaentradas.model.entity.EstadoFactura;
import org.example.laserranitaentradas.repository.FacturaRepository;
import org.example.laserranitaentradas.service.afip.WsfeService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ReporteServiceImpl implements ReporteService {

    /** Lo efectivamente cobrado: reservas en efectivo pendientes de cobro no cuentan como recaudación. */
    private static final Set<EstadoCompra> ESTADOS_COBRADOS =
            EnumSet.of(EstadoCompra.APROBADO, EstadoCompra.USADO, EstadoCompra.VENDIDO_EN_PUERTA);
    /** Para afluencia también cuenta lo reservado en efectivo sin cobrar. */
    private static final Set<EstadoCompra> ESTADOS_VENDIDOS =
            EnumSet.of(EstadoCompra.APROBADO, EstadoCompra.USADO, EstadoCompra.RESERVADO_EFECTIVO, EstadoCompra.VENDIDO_EN_PUERTA);
    /** Gente que realmente entró: el check-in por DNI y la venta en puerta valen igual. */
    private static final Set<EstadoCompra> ESTADOS_INGRESADOS =
            EnumSet.of(EstadoCompra.USADO, EstadoCompra.VENDIDO_EN_PUERTA);

    /** Tramos del histograma de anticipación (entre compra y uso), en orden. Los de horas son del mismo día. */
    private static final String[] TRAMOS_ANTICIPACION =
            {"Menos de 1 h", "1 a 2 h", "2 a 4 h", "Más de 4 h", "1 a 2 días", "3 a 7 días", "8 a 14 días", "15 a 30 días", "Más de 30 días"};

    private static int tramoAnticipacion(LocalDateTime compra, LocalDateTime uso) {
        long dias = ChronoUnit.DAYS.between(compra.toLocalDate(), uso.toLocalDate());
        if (dias <= 0) {
            long minutos = ChronoUnit.MINUTES.between(compra, uso);
            if (minutos < 60) return 0;
            if (minutos < 120) return 1;
            if (minutos < 240) return 2;
            return 3;
        }
        if (dias <= 2) return 4;
        if (dias <= 7) return 5;
        if (dias <= 14) return 6;
        if (dias <= 30) return 7;
        return 8;
    }

    /** Día y hora: el gráfico por hora se filtra por día de semana en el front. */
    private record ClaveHora(DayOfWeek dia, int hora) {}

    /**
     * El nombre del lote (o el código si es individual) más el descuento: "La Voz · 20%", "NUEVAWEB ·
     * $17.500".
     */
    private static String etiquetaCupon(Cupon cupon) {
        String valor = "Cupón";
        if (cupon.getPorcentajeDescuento() != null && cupon.getPorcentajeDescuento().compareTo(BigDecimal.ZERO) > 0) {
            valor = cupon.getPorcentajeDescuento().stripTrailingZeros().toPlainString() + "%";
        } else if (cupon.getMontoDescuento() != null && cupon.getMontoDescuento().compareTo(BigDecimal.ZERO) > 0) {
            String monto = "$" + cupon.getMontoDescuento().stripTrailingZeros().toPlainString();
            valor = cupon.getAplicaPor() == AplicacionDescuento.ENTRADA ? monto + " por entrada"
                    : cupon.getAplicaPor() == AplicacionDescuento.PRECIO_ENTRADA ? "entrada a " + monto
                    : monto;
        }
        String origen = cupon.getFamiliaCupon() != null ? cupon.getFamiliaCupon().getNombre() : cupon.getCodigo();
        return origen == null ? valor : origen + " · " + valor;
    }

    /** Entrada que suma en los conteos: con precio, o cualquiera si se incluyen las gratis. */
    private static boolean cuentaEntrada(TipoEntrada tipo, boolean incluirGratis) {
        return tipo != null && tipo.getTipo() == Tipo.ENTRADA
                && (incluirGratis || (tipo.getPrecio() != null && tipo.getPrecio().compareTo(BigDecimal.ZERO) > 0));
    }

    private final CompraRepository compraRepository;
    private final TipoEntradaRepository tipoEntradaRepository;
    private final CajaRepository cajaRepository;
    private final RetiroCajaRepository retiroCajaRepository;
    private final CajaService cajaService;
    private final CalculoPrecioService calculoPrecioService;
    private final FacturaRepository facturaRepository;
    private final AjusteCajaRepository ajusteCajaRepository;

    public ReporteServiceImpl(CompraRepository compraRepository, TipoEntradaRepository tipoEntradaRepository,
                              CajaRepository cajaRepository, RetiroCajaRepository retiroCajaRepository,
                              CajaService cajaService, CalculoPrecioService calculoPrecioService,
                              FacturaRepository facturaRepository, AjusteCajaRepository ajusteCajaRepository) {
        this.compraRepository = compraRepository;
        this.tipoEntradaRepository = tipoEntradaRepository;
        this.cajaRepository = cajaRepository;
        this.retiroCajaRepository = retiroCajaRepository;
        this.cajaService = cajaService;
        this.calculoPrecioService = calculoPrecioService;
        this.facturaRepository = facturaRepository;
        this.ajusteCajaRepository = ajusteCajaRepository;
    }

    @Override
    public ReporteResumenDTO generarResumen(LocalDate desde, LocalDate hasta, boolean incluirGratis) {
        if (desde == null || hasta == null || hasta.isBefore(desde)) {
            throw new IllegalArgumentException("El rango de fechas es inválido");
        }

        // Cada métrica va a su fecha:
        // - Recaudación: día de cobro (MP = fechaPago, o creación si falta; el resto = fechaValidacion).
        // - Ingresos y afluencia real: fechaValidacion.
        // - Demanda (reservado para el día): fechaVisita.
        // Un regalo pagado en enero y canjeado en marzo: la plata en enero, el visitante en marzo.
        LocalDateTime desdeDt = desde.atStartOfDay();
        LocalDateTime hastaDt = hasta.plusDays(1).atStartOfDay();
        List<Compra> compras = compraRepository.findParaReporte(desde, hasta, desdeDt, hastaDt);

        // Las ventas de cajas deshabilitadas no cuentan en nada. Las online tienen caja null.
        Set<Long> cajasDeshabilitadas = new HashSet<>(cajaRepository.findIdsDeshabilitadas());

        BigDecimal recaudacionTotal = BigDecimal.ZERO;
        long cantidadCompras = 0;
        long entradasVendidasBoleteria = 0;
        long entradasVendidasAnticipada = 0;
        long comprasConEntradasBoleteria = 0;
        long comprasConEntradasAnticipada = 0;
        BigDecimal montoComprasConEntradas = BigDecimal.ZERO;

        Map<LocalDate, Long> vendidosAnticipadaPorDia = new HashMap<>();
        Map<LocalDate, Long> validadosAnticipadaPorDia = new HashMap<>();
        Map<LocalDate, Long> vendidosBoleteriaPorDia = new HashMap<>();
        Map<LocalDate, Long> compradosAnticipadaPorDia = new HashMap<>();

        // Histograma de anticipación (días entre compra y uso) y uso de cupones por valor.
        long[] anticipacionPorTramo = new long[TRAMOS_ANTICIPACION.length];
        Map<String, Long> cantidadPorCupon = new LinkedHashMap<>();
        Map<String, BigDecimal> descuentoPorCupon = new LinkedHashMap<>();

        // Ingresos reales por tipo, por fecha de validación.
        Map<Long, String> nombreTipoIngresado = new HashMap<>();
        Map<Long, Long> ingresadosPuertaPorTipo = new HashMap<>();
        Map<Long, Long> ingresadosAnticipadaPorTipo = new HashMap<>();

        Map<Long, TipoEntrada> tiposPorId = new HashMap<>();
        Map<Long, Long> cantidadAnticipadaPorTipo = new HashMap<>();
        Map<Long, BigDecimal> montoAnticipadaPorTipo = new HashMap<>();
        Map<Long, Long> cantidadBoleteriaPorTipo = new HashMap<>();
        Map<Long, BigDecimal> montoBoleteriaPorTipo = new HashMap<>();

        Map<Long, TipoEntrada> extrasPorId = new HashMap<>();
        Map<Long, Long> cantidadAnticipadaPorExtra = new HashMap<>();
        Map<Long, BigDecimal> montoAnticipadaPorExtra = new HashMap<>();
        Map<Long, Long> cantidadBoleteriaPorExtra = new HashMap<>();
        Map<Long, BigDecimal> montoBoleteriaPorExtra = new HashMap<>();

        Map<FormaPago, Long> cantidadPorFormaPago = new EnumMap<>(FormaPago.class);
        Map<FormaPago, BigDecimal> montoPorFormaPago = new EnumMap<>(FormaPago.class);

        Map<EstadoCompra, Long> cantidadPorEstado = new EnumMap<>(EstadoCompra.class);
        for (EstadoCompra estado : EstadoCompra.values()) {
            cantidadPorEstado.put(estado, 0L);
        }

        List<CompraCanceladaDTO> cancelaciones = new ArrayList<>();

        Map<ClaveHora, Long> cantidadComprasAnticipadaPorHora = new HashMap<>();
        Map<ClaveHora, Long> cantidadPasesAnticipadaPorHora = new HashMap<>();
        Map<ClaveHora, Long> cantidadComprasBoleteriaPorHora = new HashMap<>();
        Map<ClaveHora, Long> cantidadPasesBoleteriaPorHora = new HashMap<>();
        long[] comprasIngresadasPorHora = new long[24 * TRAMOS_POR_HORA];
        long[] entradasIngresadasPorHora = new long[24 * TRAMOS_POR_HORA];

        Map<TipoListadoCompra, Long> cantidadPorOrigen = new EnumMap<>(TipoListadoCompra.class);
        Map<TipoListadoCompra, BigDecimal> montoPorOrigen = new EnumMap<>(TipoListadoCompra.class);
        // Anticipadas por cómo se pagaron: [compras, entradas] y monto, por clave.
        Map<String, long[]> anticipadasPorPago = new LinkedHashMap<>();
        Map<String, BigDecimal> montoAnticipadasPorPago = new LinkedHashMap<>();
        for (String clave : List.of(ANT_ONLINE, ANT_AL_LLEGAR, ANT_SIN_COBRAR)) {
            anticipadasPorPago.put(clave, new long[2]);
            montoAnticipadasPorPago.put(clave, BigDecimal.ZERO);
        }
        BigDecimal totalDescuentos = BigDecimal.ZERO;
        long cantidadComprasConDescuento = 0;
        /** Gente que entró: venta en puerta + anticipadas validadas. */
        long personasIngresadas = 0;
        long entradasCobradasParque = 0;
        long entradasCobradasWeb = 0;

        Map<Long, ArticuloVario> articulosPorId = new HashMap<>();
        Map<Long, Long> cantidadPorArticulo = new HashMap<>();
        Map<Long, BigDecimal> montoPorArticulo = new HashMap<>();
        long cantidadArticulosSinCatalogo = 0;
        BigDecimal montoArticulosSinCatalogo = BigDecimal.ZERO;

        Map<Long, Promocion> promocionesPorId = new HashMap<>();
        Map<Long, Long> cantidadPorPromocion = new HashMap<>();
        Map<Long, BigDecimal> descuentoPorPromocion = new HashMap<>();

        long cantidadVentasDolares = 0;
        BigDecimal totalDolaresRecibidos = BigDecimal.ZERO;
        BigDecimal totalEquivalenteArsDolares = BigDecimal.ZERO;
        BigDecimal sumaCotizacionPonderada = BigDecimal.ZERO;

        for (Compra compra : compras) {
            Caja cajaCompra = compra.getCaja();
            if (cajaCompra != null && cajasDeshabilitadas.contains(cajaCompra.getId())) {
                continue;
            }

            boolean esMercadoPago = compra.getFormaPago() == FormaPago.MERCADO_PAGO;
            // La venta de puerta es lo único que nunca fue una reserva anticipada.
            boolean esBoleteria = compra.getEstado() == EstadoCompra.VENDIDO_EN_PUERTA;

            LocalDateTime momentoPagoOnline = compra.getFechaPago() != null ? compra.getFechaPago() : compra.getFechaCreacion();
            LocalDate diaCobro = esMercadoPago
                    ? momentoPagoOnline.toLocalDate()
                    : (compra.getFechaValidacion() != null ? compra.getFechaValidacion().toLocalDate() : null);
            boolean cuentaRecaudacion = enRango(diaCobro, desde, hasta)
                    && ESTADOS_COBRADOS.contains(compra.getEstado());

            LocalDate diaIngreso = compra.getFechaValidacion() != null
                    ? compra.getFechaValidacion().toLocalDate() : null;
            boolean cuentaIngreso = enRango(diaIngreso, desde, hasta)
                    && ESTADOS_INGRESADOS.contains(compra.getEstado());

            // Demanda: pases reservados para venir ese día. Un regalo no tiene día elegido.
            boolean cuentaDemanda = enRango(compra.getFechaVisita(), desde, hasta)
                    && ESTADOS_VENDIDOS.contains(compra.getEstado());

            // Ritmo de venta anticipada: la reserva se GENERÓ ese día (por fechaCreacion).
            boolean cuentaCompra = enRango(compra.getFechaCreacion().toLocalDate(), desde, hasta)
                    && ESTADOS_VENDIDOS.contains(compra.getEstado());

            // Las que no son venta (pendientes, canceladas, reembolsadas) no entran arriba: van por su día de
            // creación o de visita.
            boolean cuentaEstado = cuentaRecaudacion || cuentaIngreso || cuentaDemanda || cuentaCompra
                    || (!ESTADOS_VENDIDOS.contains(compra.getEstado())
                        && (enRango(compra.getFechaCreacion().toLocalDate(), desde, hasta)
                            || enRango(compra.getFechaVisita(), desde, hasta)));

            if (!cuentaEstado) {
                // El prefiltro la trajo por una fecha que en realidad cae fuera del rango exacto.
                continue;
            }

            cantidadPorEstado.merge(compra.getEstado(), 1L, Long::sum);
            if (compra.getEstado() == EstadoCompra.CANCELADO) {
                cancelaciones.add(new CompraCanceladaDTO(compra.getCodigoReserva(), compra.getFechaCreacion(),
                        compra.getFechaCancelacion(), compra.getFormaPago(), compra.getMontoTotal(),
                        compra.getMotivoCancelacion(), compra.getDetalleCancelacion(), compra.getCanceladaPor()));
            }

            long pasesEntrada = compra.getDetalles().stream()
                    .filter(d -> cuentaEntrada(d.getTipoEntrada(), incluirGratis))
                    .mapToLong(CompraDetalle::getCantidad)
                    .sum();

            // Reservada para pagar al llegar, todavía sin cobrar: va por el día de visita.
            if (compra.getEstado() == EstadoCompra.RESERVADO_EFECTIVO && enRango(compra.getFechaVisita(), desde, hasta)) {
                sumarAnticipada(anticipadasPorPago, montoAnticipadasPorPago, ANT_SIN_COBRAR, pasesEntrada, compra.getMontoTotal());
            }

            if (cuentaRecaudacion) {
                recaudacionTotal = recaudacionTotal.add(compra.getMontoTotal());
                cantidadCompras++;
                if (pasesEntrada > 0) {
                    montoComprasConEntradas = montoComprasConEntradas.add(compra.getMontoTotal());
                    if (esBoleteria) {
                        comprasConEntradasBoleteria++;
                    } else {
                        comprasConEntradasAnticipada++;
                    }
                }
                if (esMercadoPago) {
                    entradasCobradasWeb += pasesEntrada;
                } else {
                    entradasCobradasParque += pasesEntrada;
                }
                if (compra.getDescuentoAplicado() != null && compra.getDescuentoAplicado().compareTo(BigDecimal.ZERO) > 0) {
                    totalDescuentos = totalDescuentos.add(compra.getDescuentoAplicado());
                    cantidadComprasConDescuento++;
                }
                // Pago mixto: aporta a las dos formas, cada una con su parte.
                cantidadPorFormaPago.merge(compra.getFormaPago(), 1L, Long::sum);
                montoPorFormaPago.merge(compra.getFormaPago(), compra.montoPorForma(compra.getFormaPago()), BigDecimal::add);
                // Tarjeta + tarjeta: montoPorForma ya devolvió las dos partes juntas (y es una compra).
                if (compra.getFormaPagoSecundaria() != null && compra.getFormaPagoSecundaria() != compra.getFormaPago()) {
                    cantidadPorFormaPago.merge(compra.getFormaPagoSecundaria(), 1L, Long::sum);
                    montoPorFormaPago.merge(compra.getFormaPagoSecundaria(),
                            compra.montoPorForma(compra.getFormaPagoSecundaria()), BigDecimal::add);
                }

                if (compra.getPromocion() != null) {
                    Promocion promo = compra.getPromocion();
                    promocionesPorId.putIfAbsent(promo.getId(), promo);
                    cantidadPorPromocion.merge(promo.getId(), 1L, Long::sum);
                    BigDecimal descuentoPromo = compra.getDescuentoAplicado() != null ? compra.getDescuentoAplicado() : BigDecimal.ZERO;
                    descuentoPorPromocion.merge(promo.getId(), descuentoPromo, BigDecimal::add);
                }

                if (compra.getCupon() != null) {
                    String etiquetaCupon = etiquetaCupon(compra.getCupon());
                    cantidadPorCupon.merge(etiquetaCupon, 1L, Long::sum);
                    BigDecimal descuentoCupon = compra.getDescuentoAplicado() != null ? compra.getDescuentoAplicado() : BigDecimal.ZERO;
                    descuentoPorCupon.merge(etiquetaCupon, descuentoCupon, BigDecimal::add);
                }
                if (compra.getDolaresRecibidos() != null) {
                    cantidadVentasDolares++;
                    totalDolaresRecibidos = totalDolaresRecibidos.add(compra.getDolaresRecibidos());
                    totalEquivalenteArsDolares = totalEquivalenteArsDolares.add(compra.getMontoTotal());
                    if (compra.getCotizacionDolar() != null) {
                        sumaCotizacionPonderada = sumaCotizacionPonderada.add(
                                compra.getCotizacionDolar().multiply(compra.getDolaresRecibidos()));
                    }
                }

                TipoListadoCompra origen = esBoleteria ? TipoListadoCompra.BOLETERIA : TipoListadoCompra.ANTICIPADA;
                cantidadPorOrigen.merge(origen, 1L, Long::sum);
                montoPorOrigen.merge(origen, compra.getMontoTotal(), BigDecimal::add);
                if (!esBoleteria && compra.getFormaPago() != FormaPago.RESERVA_ADMIN) {
                    sumarAnticipada(anticipadasPorPago, montoAnticipadasPorPago, esMercadoPago ? ANT_ONLINE : ANT_AL_LLEGAR,
                            pasesEntrada, compra.getMontoTotal());
                }

                // Hora del cobro: para MP la del pago, para el resto la del cobro en puerta.
                LocalDateTime momentoCobro = esMercadoPago ? momentoPagoOnline : compra.getFechaValidacion();
                ClaveHora claveHora = new ClaveHora(momentoCobro.getDayOfWeek(), momentoCobro.getHour());
                if (esBoleteria) {
                    cantidadComprasBoleteriaPorHora.merge(claveHora, 1L, Long::sum);
                    cantidadPasesBoleteriaPorHora.merge(claveHora, pasesEntrada, Long::sum);
                } else {
                    cantidadComprasAnticipadaPorHora.merge(claveHora, 1L, Long::sum);
                    cantidadPasesAnticipadaPorHora.merge(claveHora, pasesEntrada, Long::sum);
                }

                // Bruto de cada línea con el precio de grupo aplicado. Sirve para repartir descuentoAplicado
                // proporcionalmente, así el desglose suma exactamente montoTotal.
                List<CompraDetalle> detallesCompra = compra.getDetalles();
                List<BigDecimal> brutoPorLinea = new ArrayList<>(detallesCompra.size());
                BigDecimal brutoCompra = BigDecimal.ZERO;
                for (CompraDetalle detalle : detallesCompra) {
                    BigDecimal bruto = detalle.getTipoEntrada() != null
                            ? (detalle.getPrecioUnitario() != null
                                    ? calculoPrecioService.calcularTotal(
                                            detalle.getTipoEntrada(), detalle.getCantidad(), FormaPago.paraPrecio(compra.getFormaPago(), compra.getFormaPagoSecundaria()),
                                            detalle.getPrecioUnitario())
                                    : calculoPrecioService.calcularTotal(
                                            detalle.getTipoEntrada(), detalle.getCantidad(), FormaPago.paraPrecio(compra.getFormaPago(), compra.getFormaPagoSecundaria())))
                            : (detalle.getPrecioUnitario() != null
                                    ? detalle.getPrecioUnitario().multiply(BigDecimal.valueOf(detalle.getCantidad()))
                                    : BigDecimal.ZERO);
                    brutoPorLinea.add(bruto);
                    brutoCompra = brutoCompra.add(bruto);
                }

                for (int i = 0; i < detallesCompra.size(); i++) {
                    CompraDetalle detalle = detallesCompra.get(i);
                    BigDecimal monto = brutoCompra.compareTo(BigDecimal.ZERO) > 0
                            ? brutoPorLinea.get(i).multiply(compra.getMontoTotal())
                                    .divide(brutoCompra, 2, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO;

                    // Los artículos varios no tienen tipoEntrada: van a su propio reporte.
                    if (detalle.getTipoEntrada() == null) {
                        if (detalle.getArticuloVario() != null) {
                            ArticuloVario articulo = detalle.getArticuloVario();
                            articulosPorId.putIfAbsent(articulo.getId(), articulo);
                            cantidadPorArticulo.merge(articulo.getId(), (long) detalle.getCantidad(), Long::sum);
                            montoPorArticulo.merge(articulo.getId(), monto, BigDecimal::add);
                        } else {
                            // Línea suelta que el cajero tipeó sin cargarla al catálogo (descripcionLibre).
                            cantidadArticulosSinCatalogo += detalle.getCantidad();
                            montoArticulosSinCatalogo = montoArticulosSinCatalogo.add(monto);
                        }
                        continue;
                    }
                    TipoEntrada tipo = detalle.getTipoEntrada();
                    if (tipo.getTipo() == Tipo.ENTRADA) {
                        tiposPorId.putIfAbsent(tipo.getId(), tipo);
                        if (esBoleteria) {
                            cantidadBoleteriaPorTipo.merge(tipo.getId(), (long) detalle.getCantidad(), Long::sum);
                            montoBoleteriaPorTipo.merge(tipo.getId(), monto, BigDecimal::add);
                            if (cuentaEntrada(tipo, incluirGratis)) {
                                entradasVendidasBoleteria += detalle.getCantidad();
                            }
                        } else {
                            cantidadAnticipadaPorTipo.merge(tipo.getId(), (long) detalle.getCantidad(), Long::sum);
                            montoAnticipadaPorTipo.merge(tipo.getId(), monto, BigDecimal::add);
                            if (cuentaEntrada(tipo, incluirGratis)) {
                                entradasVendidasAnticipada += detalle.getCantidad();
                            }
                        }
                    } else {
                        extrasPorId.putIfAbsent(tipo.getId(), tipo);
                        if (esBoleteria) {
                            cantidadBoleteriaPorExtra.merge(tipo.getId(), (long) detalle.getCantidad(), Long::sum);
                            montoBoleteriaPorExtra.merge(tipo.getId(), monto, BigDecimal::add);
                        } else {
                            cantidadAnticipadaPorExtra.merge(tipo.getId(), (long) detalle.getCantidad(), Long::sum);
                            montoAnticipadaPorExtra.merge(tipo.getId(), monto, BigDecimal::add);
                        }
                    }
                }
            }

            // "Reservado para ese día": pases de anticipadas por su día de visita elegido.
            if (cuentaDemanda && !esBoleteria) {
                vendidosAnticipadaPorDia.merge(compra.getFechaVisita(), pasesEntrada, Long::sum);
            }

            // "Comprado ese día": pases de anticipadas por el día que se generó la reserva.
            if (cuentaCompra && !esBoleteria) {
                compradosAnticipadaPorDia.merge(compra.getFechaCreacion().toLocalDate(), pasesEntrada, Long::sum);
            }

            // Ingreso real: la persona cruzó la puerta ese día (por fechaValidacion).
            if (cuentaIngreso) {
                Map<Long, Long> ingresadosPorTipoDestino = esBoleteria
                        ? ingresadosPuertaPorTipo : ingresadosAnticipadaPorTipo;
                for (CompraDetalle detalle : compra.getDetalles()) {
                    TipoEntrada tipoDetalle = detalle.getTipoEntrada();
                    if (tipoDetalle == null || tipoDetalle.getTipo() != Tipo.ENTRADA) {
                        continue;
                    }
                    nombreTipoIngresado.putIfAbsent(tipoDetalle.getId(), tipoDetalle.getNombre());
                    ingresadosPorTipoDestino.merge(tipoDetalle.getId(), (long) detalle.getCantidadPresente(), Long::sum);
                }
                // Los ausentes de una anticipada no cruzaron la puerta.
                long pasesIngresados = compra.getDetalles().stream()
                        .filter(d -> cuentaEntrada(d.getTipoEntrada(), incluirGratis))
                        .mapToLong(CompraDetalle::getCantidadPresente)
                        .sum();
                if (esBoleteria) {
                    vendidosBoleteriaPorDia.merge(diaIngreso, pasesIngresados, Long::sum);
                } else {
                    validadosAnticipadaPorDia.merge(diaIngreso, pasesIngresados, Long::sum);
                    // Anticipación: cuánto antes se compró esta anticipada que se está usando.
                    anticipacionPorTramo[tramoAnticipacion(compra.getFechaCreacion(), compra.getFechaValidacion())] += pasesIngresados;
                }
                personasIngresadas += pasesIngresados;
                if (pasesIngresados > 0) {
                    LocalDateTime momentoIngreso = compra.getFechaValidacion();
                    int tramo = momentoIngreso.getHour() * TRAMOS_POR_HORA + momentoIngreso.getMinute() / MINUTOS_TRAMO_INGRESOS;
                    comprasIngresadasPorHora[tramo]++;
                    entradasIngresadasPorHora[tramo] += pasesIngresados;
                }
            }
        }

        // Los tipos activos se listan aunque no hayan vendido, para que el desglose no cambie de forma.
        for (TipoEntrada tipo : tipoEntradaRepository.findAll()) {
            if (!tipo.getActivo()) {
                continue;
            }
            if (tipo.getTipo() == Tipo.ENTRADA) {
                tiposPorId.putIfAbsent(tipo.getId(), tipo);
                cantidadAnticipadaPorTipo.putIfAbsent(tipo.getId(), 0L);
                montoAnticipadaPorTipo.putIfAbsent(tipo.getId(), BigDecimal.ZERO);
                cantidadBoleteriaPorTipo.putIfAbsent(tipo.getId(), 0L);
                montoBoleteriaPorTipo.putIfAbsent(tipo.getId(), BigDecimal.ZERO);
            } else {
                extrasPorId.putIfAbsent(tipo.getId(), tipo);
                cantidadAnticipadaPorExtra.putIfAbsent(tipo.getId(), 0L);
                montoAnticipadaPorExtra.putIfAbsent(tipo.getId(), BigDecimal.ZERO);
                cantidadBoleteriaPorExtra.putIfAbsent(tipo.getId(), 0L);
                montoBoleteriaPorExtra.putIfAbsent(tipo.getId(), BigDecimal.ZERO);
            }
        }

        List<AfluenciaDiariaDTO> afluenciaDiaria = new ArrayList<>();
        for (LocalDate fecha = desde; !fecha.isAfter(hasta); fecha = fecha.plusDays(1)) {
            afluenciaDiaria.add(new AfluenciaDiariaDTO(
                    fecha,
                    vendidosAnticipadaPorDia.getOrDefault(fecha, 0L),
                    validadosAnticipadaPorDia.getOrDefault(fecha, 0L),
                    vendidosBoleteriaPorDia.getOrDefault(fecha, 0L),
                    compradosAnticipadaPorDia.getOrDefault(fecha, 0L)));
        }

        List<AnticipacionCompraDTO> anticipacionCompra = new ArrayList<>();
        for (int i = 0; i < TRAMOS_ANTICIPACION.length; i++) {
            anticipacionCompra.add(new AnticipacionCompraDTO(TRAMOS_ANTICIPACION[i], anticipacionPorTramo[i]));
        }

        List<UsoCuponDTO> usoCupones = cantidadPorCupon.entrySet().stream()
                .map(e -> new UsoCuponDTO(e.getKey(), e.getValue(),
                        descuentoPorCupon.getOrDefault(e.getKey(), BigDecimal.ZERO)))
                .sorted((a, b) -> Long.compare(b.getCantidad(), a.getCantidad()))
                .toList();

        List<DesgloseTipoEntradaDTO> desglosePorTipo = ordenarPorNombre(tiposPorId,
                cantidadAnticipadaPorTipo, montoAnticipadaPorTipo, cantidadBoleteriaPorTipo, montoBoleteriaPorTipo);
        List<DesgloseTipoEntradaDTO> desgloseExtras = ordenarPorNombre(extrasPorId,
                cantidadAnticipadaPorExtra, montoAnticipadaPorExtra, cantidadBoleteriaPorExtra, montoBoleteriaPorExtra);

        // Los ajustes de caja corrigen la torta por forma de pago. Van al día de apertura de la caja y no
        // cuentan los de cajas deshabilitadas. La recaudación total no cambia.
        for (AjusteCaja ajuste : ajusteCajaRepository.findAllDeCajasAbiertasEntre(desdeDt, hastaDt)) {
            if (cajasDeshabilitadas.contains(ajuste.getCaja().getId())) continue;
            // lineas tiene las cantidades de UNA venta; tiposPorId sólo guarda pases de ingreso.
            long pasesAjuste = 0;
            for (Map.Entry<Long, Integer> linea : ajuste.getLineas().entrySet()) {
                if (cuentaEntrada(tiposPorId.get(linea.getKey()), incluirGratis)) {
                    pasesAjuste += (long) ajuste.getCantidadVentas() * linea.getValue();
                }
            }
            if (ajuste.getFormaOrigen() != null) {
                montoPorFormaPago.merge(ajuste.getFormaOrigen(), ajuste.getMonto().negate(), BigDecimal::add);
                cantidadPorFormaPago.merge(ajuste.getFormaOrigen(), (long) -ajuste.getCantidadVentas(), Long::sum);
                if (ajuste.getFormaOrigen() == FormaPago.MERCADO_PAGO) {
                    entradasCobradasWeb -= pasesAjuste;
                } else {
                    entradasCobradasParque -= pasesAjuste;
                }
            }
            if (ajuste.getFormaDestino() != null) {
                montoPorFormaPago.merge(ajuste.getFormaDestino(), ajuste.getMonto(), BigDecimal::add);
                cantidadPorFormaPago.merge(ajuste.getFormaDestino(), (long) ajuste.getCantidadVentas(), Long::sum);
                if (ajuste.getFormaDestino() == FormaPago.MERCADO_PAGO) {
                    entradasCobradasWeb += pasesAjuste;
                } else {
                    entradasCobradasParque += pasesAjuste;
                }
            }
        }

        List<RecaudacionPorFormaPagoDTO> recaudacionPorFormaPago = new ArrayList<>();
        for (FormaPago formaPago : FormaPago.values()) {
            // Nunca negativo: un ajuste de una venta fuera del rango podría restar de más.
            recaudacionPorFormaPago.add(new RecaudacionPorFormaPagoDTO(
                    formaPago,
                    formaPago.getDescripcion(),
                    Math.max(0L, cantidadPorFormaPago.getOrDefault(formaPago, 0L)),
                    montoPorFormaPago.getOrDefault(formaPago, BigDecimal.ZERO).max(BigDecimal.ZERO)));
        }

        List<ComprasPorEstadoDTO> comprasPorEstado = new ArrayList<>();
        for (EstadoCompra estado : EstadoCompra.values()) {
            comprasPorEstado.add(new ComprasPorEstadoDTO(estado, cantidadPorEstado.get(estado)));
        }

        // Siempre las 168 combinaciones: el front suma las horas de los días tildados.
        List<VentasPorHoraDTO> ventasPorHora = new ArrayList<>();
        for (DayOfWeek dia : DayOfWeek.values()) {
            for (int hora = 0; hora < 24; hora++) {
                ClaveHora clave = new ClaveHora(dia, hora);
                ventasPorHora.add(new VentasPorHoraDTO(dia, hora,
                        cantidadComprasAnticipadaPorHora.getOrDefault(clave, 0L),
                        cantidadPasesAnticipadaPorHora.getOrDefault(clave, 0L),
                        cantidadComprasBoleteriaPorHora.getOrDefault(clave, 0L),
                        cantidadPasesBoleteriaPorHora.getOrDefault(clave, 0L)));
            }
        }

        List<IngresosPorHoraDTO> ingresosPorHora = new ArrayList<>();
        for (int tramo = 0; tramo < comprasIngresadasPorHora.length; tramo++) {
            ingresosPorHora.add(new IngresosPorHoraDTO(tramo / TRAMOS_POR_HORA, (tramo % TRAMOS_POR_HORA) * MINUTOS_TRAMO_INGRESOS,
                    comprasIngresadasPorHora[tramo], entradasIngresadasPorHora[tramo]));
        }

        List<VentasPorOrigenDTO> ventasPorOrigen = new ArrayList<>();
        for (TipoListadoCompra origen : TipoListadoCompra.values()) {
            ventasPorOrigen.add(new VentasPorOrigenDTO(
                    origen,
                    origen == TipoListadoCompra.BOLETERIA ? "Boletería (venta de puerta)" : "Reserva anticipada",
                    cantidadPorOrigen.getOrDefault(origen, 0L),
                    montoPorOrigen.getOrDefault(origen, BigDecimal.ZERO)));
        }

        // Las cajas van por el día de apertura, que es el de sus ventas.
        List<Caja> cajasCerradas = cajaRepository.findAllByFechaAperturaBetweenAndFechaCierreIsNotNullOrderByFechaAperturaDesc(
                desde.atStartOfDay(), hasta.atTime(LocalTime.MAX));

        List<CajaResumenReporteDTO> cajas = new ArrayList<>();
        BigDecimal totalRetirosCajas = BigDecimal.ZERO;
        BigDecimal totalFaltantesCajas = BigDecimal.ZERO;
        BigDecimal totalSobrantesCajas = BigDecimal.ZERO;

        List<Long> idsHabilitadas = cajasCerradas.stream()
                .filter(Caja::estaHabilitada)
                .map(Caja::getId)
                .toList();
        Map<Long, BigDecimal> difPosnetPorCaja = cajaService.diferenciaPosnetPorCaja(idsHabilitadas);
        Map<Long, BigDecimal> retirosPorCaja = netoRetirosPorCaja(idsHabilitadas);

        for (Caja caja : cajasCerradas) {
            // Deshabilitada: fuera de la sección cajas y sus totales.
            if (!caja.estaHabilitada()) {
                continue;
            }
            BigDecimal retirosCaja = retirosPorCaja.getOrDefault(caja.getId(), BigDecimal.ZERO);
            totalRetirosCajas = totalRetirosCajas.add(retirosCaja);

            // Sin control no hay conteo: el posnet daría todo como faltante.
            boolean sinControl = Boolean.TRUE.equals(caja.getControlOmitido());
            BigDecimal diferencia = sinControl || caja.getDiferencia() == null ? BigDecimal.ZERO : caja.getDiferencia();
            BigDecimal diferenciaPosnet = sinControl ? BigDecimal.ZERO
                    : difPosnetPorCaja.getOrDefault(caja.getId(), BigDecimal.ZERO);
            // Neto de efectivo + tarjeta/QR: la plata en otra forma de pago no falta.
            BigDecimal neto = diferencia.add(diferenciaPosnet);
            if (neto.signum() < 0) {
                totalFaltantesCajas = totalFaltantesCajas.add(neto.negate());
            } else {
                totalSobrantesCajas = totalSobrantesCajas.add(neto);
            }

            cajas.add(new CajaResumenReporteDTO(
                    caja.getId(),
                    caja.getUsuario().getNombre() + " " + caja.getUsuario().getApellido(),
                    caja.getFechaApertura(),
                    caja.getFechaCierre(),
                    caja.getMontoInicial(),
                    retirosCaja,
                    caja.getMontoEsperado(),
                    caja.getMontoContado(),
                    diferencia,
                    diferenciaPosnet,
                    caja.getControlOmitido(),
                    null,
                    null));
        }

        List<VentaArticuloVarioDTO> ventasArticulosVarios = new ArrayList<>(articulosPorId.values().stream()
                .sorted((a, b) -> a.getNombre().compareToIgnoreCase(b.getNombre()))
                .map(articulo -> new VentaArticuloVarioDTO(articulo.getId(), articulo.getNombre(),
                        cantidadPorArticulo.get(articulo.getId()), montoPorArticulo.get(articulo.getId())))
                .toList());
        if (cantidadArticulosSinCatalogo > 0) {
            ventasArticulosVarios.add(new VentaArticuloVarioDTO(
                    null, "Sin catálogo (texto libre)", cantidadArticulosSinCatalogo, montoArticulosSinCatalogo));
        }

        List<UsoPromocionDTO> usoPromociones = promocionesPorId.values().stream()
                .sorted((a, b) -> a.getNombre().compareToIgnoreCase(b.getNombre()))
                .map(promo -> new UsoPromocionDTO(promo.getId(), promo.getNombre(),
                        cantidadPorPromocion.get(promo.getId()), descuentoPorPromocion.get(promo.getId())))
                .toList();

        VentasDolaresDTO ventasDolares = new VentasDolaresDTO(
                cantidadVentasDolares,
                totalDolaresRecibidos,
                totalEquivalenteArsDolares,
                totalDolaresRecibidos.compareTo(BigDecimal.ZERO) > 0
                        ? sumaCotizacionPonderada.divide(totalDolaresRecibidos, 2, RoundingMode.HALF_UP)
                        : null);

        List<IngresoPorTipoDTO> ingresosPorTipo = nombreTipoIngresado.entrySet().stream()
                .map(e -> new IngresoPorTipoDTO(
                        e.getKey(),
                        e.getValue(),
                        ingresadosPuertaPorTipo.getOrDefault(e.getKey(), 0L),
                        ingresadosAnticipadaPorTipo.getOrDefault(e.getKey(), 0L)))
                .sorted((a, b) -> a.getNombre().compareToIgnoreCase(b.getNombre()))
                .toList();

        // Por fecha de emisión, aunque la caja se haya deshabilitado: el comprobante existe igual.
        BigDecimal totalFacturado = BigDecimal.ZERO;
        long cantidadFacturas = 0;
        long cantidadNotasCredito = 0;
        for (Object[] fila : facturaRepository.totalesEmitidosEntre(EstadoFactura.EMITIDA, desde, hasta)) {
            int tipo = ((Number) fila[0]).intValue();
            long cantidad = ((Number) fila[1]).longValue();
            BigDecimal suma = new BigDecimal(fila[2].toString());
            if (WsfeService.esFactura(tipo)) {
                totalFacturado = totalFacturado.add(suma);
                cantidadFacturas += cantidad;
            } else if (WsfeService.esNotaDeCredito(tipo)) {
                totalFacturado = totalFacturado.subtract(suma);
                cantidadNotasCredito += cantidad;
            }
        }

        return new ReporteResumenDTO(desde, hasta, recaudacionTotal, cantidadCompras, personasIngresadas, afluenciaDiaria,
                desglosePorTipo, recaudacionPorFormaPago, comprasPorEstado, desgloseExtras, ventasPorHora,
                ventasPorOrigen, totalDescuentos, cantidadComprasConDescuento,
                cajas, totalRetirosCajas, totalFaltantesCajas, totalSobrantesCajas,
                ventasArticulosVarios, usoPromociones, ventasDolares, ingresosPorTipo, entradasVendidasBoleteria, entradasVendidasAnticipada,
                anticipacionCompra, usoCupones, totalFacturado, cantidadFacturas, cantidadNotasCredito,
                cancelaciones.stream()
                        .sorted(Comparator.comparing(CompraCanceladaDTO::getFechaCreacion).reversed())
                        .toList(),
                entradasCobradasParque, entradasCobradasWeb,
                anticipadasPorPago.entrySet().stream()
                        .map(e -> new AnticipadasPorPagoDTO(e.getKey(), ETIQUETAS_ANTICIPADAS.get(e.getKey()),
                                e.getValue()[0], e.getValue()[1], montoAnticipadasPorPago.get(e.getKey())))
                        .toList(),
                ingresosPorHora, comprasConEntradasBoleteria, comprasConEntradasAnticipada, montoComprasConEntradas);
    }

    private static final int MINUTOS_TRAMO_INGRESOS = 15;
    private static final int TRAMOS_POR_HORA = 60 / MINUTOS_TRAMO_INGRESOS;

    private static final String ANT_ONLINE = "ONLINE";
    private static final String ANT_AL_LLEGAR = "AL_LLEGAR";
    private static final String ANT_SIN_COBRAR = "SIN_COBRAR";
    private static final Map<String, String> ETIQUETAS_ANTICIPADAS = Map.of(
            ANT_ONLINE, "Pagadas online (Mercado Pago)",
            ANT_AL_LLEGAR, "Pagadas al llegar",
            ANT_SIN_COBRAR, "Reservadas para pagar al llegar, sin cobrar");

    private static void sumarAnticipada(Map<String, long[]> cantidades, Map<String, BigDecimal> montos, String clave,
                                        long entradas, BigDecimal monto) {
        long[] c = cantidades.get(clave);
        c[0]++;
        c[1] += entradas;
        montos.merge(clave, monto, BigDecimal::add);
    }

    /** true si `fecha` (puede ser null) cae dentro de [desde, hasta], ambos inclusive. */
    private static boolean enRango(LocalDate fecha, LocalDate desde, LocalDate hasta) {
        return fecha != null && !fecha.isBefore(desde) && !fecha.isAfter(hasta);
    }

    /** Neto de retiros por caja (RETIRO suma, APORTE resta), en una sola consulta agrupada. */
    private Map<Long, BigDecimal> netoRetirosPorCaja(List<Long> cajaIds) {
        Map<Long, BigDecimal> resultado = new HashMap<>();
        if (cajaIds.isEmpty()) {
            return resultado;
        }
        for (Object[] fila : retiroCajaRepository.netoRetirosPorCaja(cajaIds, TipoMovimientoCaja.APORTE)) {
            if (fila[0] == null) continue;
            resultado.put(((Number) fila[0]).longValue(),
                    fila[1] == null ? BigDecimal.ZERO : new BigDecimal(fila[1].toString()));
        }
        return resultado;
    }

    private List<DesgloseTipoEntradaDTO> ordenarPorNombre(Map<Long, TipoEntrada> tiposPorId,
                                                           Map<Long, Long> cantidadAnticipadaPorTipo,
                                                           Map<Long, BigDecimal> montoAnticipadaPorTipo,
                                                           Map<Long, Long> cantidadBoleteriaPorTipo,
                                                           Map<Long, BigDecimal> montoBoleteriaPorTipo) {
        // getOrDefault: un tipo inactivo vendido en el período puede no tener las cuatro entradas.
        return tiposPorId.values().stream()
                .sorted((a, b) -> a.getNombre().compareToIgnoreCase(b.getNombre()))
                .map(tipo -> new DesgloseTipoEntradaDTO(
                        tipo.getId(),
                        tipo.getNombre(),
                        cantidadAnticipadaPorTipo.getOrDefault(tipo.getId(), 0L),
                        montoAnticipadaPorTipo.getOrDefault(tipo.getId(), BigDecimal.ZERO),
                        cantidadBoleteriaPorTipo.getOrDefault(tipo.getId(), 0L),
                        montoBoleteriaPorTipo.getOrDefault(tipo.getId(), BigDecimal.ZERO)))
                .toList();
    }
}
