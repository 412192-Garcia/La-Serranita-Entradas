package org.example.laserranitaentradas.service.impl;

import org.example.laserranitaentradas.model.dto.AfluenciaDiariaDTO;
import org.example.laserranitaentradas.model.dto.AnticipacionCompraDTO;
import org.example.laserranitaentradas.model.dto.RecaudacionPorFormaPagoDTO;
import org.example.laserranitaentradas.model.dto.ReporteResumenDTO;
import org.example.laserranitaentradas.model.dto.VentasPorHoraDTO;
import org.example.laserranitaentradas.model.entity.Caja;
import org.example.laserranitaentradas.model.entity.Compra;
import org.example.laserranitaentradas.model.entity.Cupon;
import org.example.laserranitaentradas.model.entity.FamiliaCupon;
import org.example.laserranitaentradas.model.entity.CompraDetalle;
import org.example.laserranitaentradas.model.entity.EstadoCompra;
import org.example.laserranitaentradas.model.entity.FormaPago;
import org.example.laserranitaentradas.model.entity.Tipo;
import org.example.laserranitaentradas.model.entity.TipoEntrada;
import org.example.laserranitaentradas.repository.CajaRepository;
import org.example.laserranitaentradas.repository.CompraRepository;
import org.example.laserranitaentradas.repository.RetiroCajaRepository;
import org.example.laserranitaentradas.repository.TipoEntradaRepository;
import org.example.laserranitaentradas.service.CajaService;
import org.example.laserranitaentradas.service.CalculoPrecioService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Cada métrica va a su fecha: recaudación al día de cobro, afluencia a la validación, demanda a la visita.
 * Estos tests cubren fechas en meses distintos y las cajas deshabilitadas.
 */
@ExtendWith(MockitoExtension.class)
class ReporteServiceImplTest {

    @Mock private org.example.laserranitaentradas.repository.AjusteCajaRepository ajusteCajaRepository;
    @Mock private CompraRepository compraRepository;
    @Mock private TipoEntradaRepository tipoEntradaRepository;
    @Mock private CajaRepository cajaRepository;
    @Mock private RetiroCajaRepository retiroCajaRepository;
    @Mock private CajaService cajaService;
    @Mock private CalculoPrecioService calculoPrecioService;
    @Mock private org.example.laserranitaentradas.repository.FacturaRepository facturaRepository;

    private ReporteServiceImpl service;

    private static final LocalDate DIA = LocalDate.of(2026, 8, 15);
    private static final LocalDate ENERO = LocalDate.of(2026, 1, 10);
    private static final LocalDate MARZO = LocalDate.of(2026, 3, 20);

    @BeforeEach
    void setUp() {
        service = new ReporteServiceImpl(compraRepository, tipoEntradaRepository, cajaRepository, retiroCajaRepository,
                cajaService, calculoPrecioService, facturaRepository, ajusteCajaRepository);
        lenient().when(tipoEntradaRepository.findAll()).thenReturn(List.of());
        lenient().when(cajaRepository.findAllByFechaAperturaBetweenAndFechaCierreIsNotNullOrderByFechaAperturaDesc(any(), any())).thenReturn(List.of());
        lenient().when(cajaRepository.findIdsDeshabilitadas()).thenReturn(List.of());
        lenient().when(cajaService.diferenciaPosnetPorCaja(any())).thenReturn(java.util.Map.of());
        // Sin precio de grupo salvo que el test lo pise. El guard tipo == null evita un NPE cuando otro stub
        // del mismo método se registra después.
        lenient().when(calculoPrecioService.calcularTotal(any(), anyInt(), any()))
                .thenAnswer(inv -> {
                    TipoEntrada tipo = inv.getArgument(0);
                    int cantidad = inv.getArgument(1);
                    return tipo != null ? tipo.getPrecio().multiply(BigDecimal.valueOf(cantidad)) : BigDecimal.ZERO;
                });
    }

    @Test
    void generarResumen_compraDeCajaDeshabilitada_noSumaEnRecaudacionNiFormasDePago() {
        Caja cajaDeshabilitada = new Caja();
        cajaDeshabilitada.setId(99L);

        Compra deTurnoDeshabilitado = ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        deTurnoDeshabilitado.setCaja(cajaDeshabilitada);
        Compra online = mpAprobada("7000", DIA, DIA); // sin caja

        when(cajaRepository.findIdsDeshabilitadas()).thenReturn(List.of(99L));
        stubReporte(deTurnoDeshabilitado, online);

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getRecaudacionTotal()).isEqualByComparingTo("7000");
        assertThat(resumen.getCantidadCompras()).isEqualTo(1);
        assertThat(montoDe(resumen, FormaPago.EFECTIVO_BOLETERIA)).isEqualByComparingTo("0");
        assertThat(montoDe(resumen, FormaPago.MERCADO_PAGO)).isEqualByComparingTo("7000");
    }

    @Test
    void generarResumen_pagoMixtoConDosTarjetas_cuentaElTotalUnaSolaVezEnTarjeta() {
        Compra dosTarjetas = ventaPuerta("10000", FormaPago.TARJETA, DIA);
        dosTarjetas.setFormaPagoSecundaria(FormaPago.TARJETA);
        dosTarjetas.setMontoFormaPagoSecundaria(new BigDecimal("4000"));
        stubReporte(dosTarjetas);

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getRecaudacionTotal()).isEqualByComparingTo("10000");
        assertThat(montoDe(resumen, FormaPago.TARJETA)).isEqualByComparingTo("10000");
    }

    @Test
    void generarResumen_sinCajasDeshabilitadas_todasLasComprasCuentan() {
        Caja cajaHabilitada = new Caja();
        cajaHabilitada.setId(5L);

        Compra puerta = ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        puerta.setCaja(cajaHabilitada);
        Compra online = mpAprobada("7000", DIA, DIA);

        stubReporte(puerta, online);

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getRecaudacionTotal()).isEqualByComparingTo("17000");
        assertThat(resumen.getCantidadCompras()).isEqualTo(2);
    }

    @Test
    void generarResumen_preventaMercadoPago_recaudacionEnElMesDeCompraNoEnElDeLaVisita() {
        // Pagó por Mercado Pago en enero para visitar (y validar) en marzo.
        Compra preventa = mpUsada("12000", ENERO, MARZO, MARZO.atTime(11, 0));

        stubReporte(preventa);

        ReporteResumenDTO enero = service.generarResumen(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), false);
        assertThat(enero.getRecaudacionTotal()).isEqualByComparingTo("12000");
        assertThat(enero.getPersonasIngresadas()).isZero();

        stubReporte(preventa);
        ReporteResumenDTO marzo = service.generarResumen(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31), false);
        assertThat(marzo.getRecaudacionTotal()).isEqualByComparingTo("0");
        assertThat(marzo.getPersonasIngresadas()).isEqualTo(2);
        assertThat(pasesValidados(marzo, MARZO)).isEqualTo(2);
        assertThat(pasesReservados(marzo, MARZO)).isEqualTo(2);
    }

    @Test
    void generarResumen_reservaEfectivoValidadaOtroDia_plataEIngresoVanAlDiaQueVino_demandaAlQueReservo() {
        LocalDate sabado = LocalDate.of(2026, 3, 7);
        LocalDate domingo = LocalDate.of(2026, 3, 8);
        // Reservó para el sábado, pagó y entró el domingo.
        Compra reserva = efectivoUsada("9000", sabado, domingo.atTime(15, 0));

        stubReporte(reserva);
        ReporteResumenDTO soloSabado = service.generarResumen(sabado, sabado, false);
        assertThat(soloSabado.getRecaudacionTotal()).isEqualByComparingTo("0");
        assertThat(soloSabado.getPersonasIngresadas()).isZero();
        assertThat(pasesReservados(soloSabado, sabado)).isEqualTo(2);
        assertThat(pasesValidados(soloSabado, sabado)).isZero();

        stubReporte(reserva);
        ReporteResumenDTO soloDomingo = service.generarResumen(domingo, domingo, false);
        assertThat(soloDomingo.getRecaudacionTotal()).isEqualByComparingTo("9000");
        assertThat(soloDomingo.getPersonasIngresadas()).isEqualTo(2);
        assertThat(pasesReservados(soloDomingo, domingo)).isZero();
        assertThat(pasesValidados(soloDomingo, domingo)).isEqualTo(2);
    }

    @Test
    void generarResumen_ajusteDeCaja_reubicaEntreFormasDePago_sinCambiarElTotal() {
        Compra efectivo = ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        stubReporte(efectivo);
        // En el cierre se corrigió: esos $10.000 en realidad fueron con tarjeta.
        var caja = org.example.laserranitaentradas.model.entity.Caja.builder().id(5L).build();
        var ajuste = org.example.laserranitaentradas.model.entity.AjusteCaja.builder().caja(caja)
                .formaOrigen(FormaPago.EFECTIVO_BOLETERIA).formaDestino(FormaPago.TARJETA)
                .monto(new BigDecimal("10000")).cantidadVentas(1).build();
        when(ajusteCajaRepository.findAllDeCajasAbiertasEntre(any(), any())).thenReturn(List.of(ajuste));

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(montoForma(resumen, FormaPago.EFECTIVO_BOLETERIA)).isEqualByComparingTo("0");
        assertThat(montoForma(resumen, FormaPago.TARJETA)).isEqualByComparingTo("10000");
        assertThat(resumen.getRecaudacionTotal()).isEqualByComparingTo("10000");
    }

    @Test
    void generarResumen_entradasCobradas_siguenALaPlataDeCadaCanal() {
        Compra puerta = ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        Compra reservaCobradaHoy = efectivoUsada("9000", DIA.minusDays(1), DIA.atTime(10, 0));
        Compra online = mpAprobada("7000", DIA.minusDays(3), DIA.plusDays(7));
        online.setFechaPago(DIA.atTime(9, 0));
        Compra onlineDeOtroDia = mpUsada("7000", DIA.minusDays(3), DIA, DIA.atTime(11, 0));
        Compra reservaSinCobrar = base("9000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.RESERVADO_EFECTIVO);
        reservaSinCobrar.setFechaCreacion(DIA.atTime(8, 0));
        reservaSinCobrar.setFechaVisita(DIA.plusDays(7));
        stubReporte(puerta, reservaCobradaHoy, online, onlineDeOtroDia, reservaSinCobrar);

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getEntradasCobradasParque()).isEqualTo(4);
        assertThat(resumen.getEntradasCobradasWeb()).isEqualTo(2);
    }

    @Test
    void generarResumen_entradasGratis_noCuentanEnLasPagasPeroSiEnElTotal() {
        Compra puerta = ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        Compra anticipada = mpUsada("9000", DIA, DIA, DIA.atTime(11, 0));
        for (Compra compra : List.of(puerta, anticipada)) {
            CompraDetalle gratis = new CompraDetalle();
            gratis.setCompra(compra);
            gratis.setTipoEntrada(TipoEntrada.builder().id(77L).nombre("Menor").tipo(Tipo.ENTRADA)
                    .precio(BigDecimal.ZERO).build());
            gratis.setCantidad(3);
            List<CompraDetalle> detalles = new ArrayList<>(compra.getDetalles());
            detalles.add(gratis);
            compra.setDetalles(detalles);
        }
        stubReporte(puerta, anticipada);

        ReporteResumenDTO pagas = service.generarResumen(DIA, DIA, false);
        stubReporte(puerta, anticipada);
        ReporteResumenDTO todas = service.generarResumen(DIA, DIA, true);

        AfluenciaDiariaDTO diaPagas = afluencia(pagas, DIA);
        AfluenciaDiariaDTO diaTodas = afluencia(todas, DIA);
        assertThat(diaPagas.getPasesVendidosBoleteria()).isEqualTo(diaTodas.getPasesVendidosBoleteria() - 3).isPositive();
        assertThat(diaPagas.getPasesValidadosAnticipada()).isEqualTo(diaTodas.getPasesValidadosAnticipada() - 3).isPositive();
        assertThat(diaPagas.getPasesVendidosAnticipada()).isEqualTo(diaTodas.getPasesVendidosAnticipada() - 3).isPositive();
        assertThat(diaPagas.getPasesCompradosAnticipada()).isEqualTo(diaTodas.getPasesCompradosAnticipada() - 3).isPositive();
        assertThat(pagas.getPersonasIngresadas()).isEqualTo(todas.getPersonasIngresadas() - 6);
        assertThat(pagas.getEntradasCobradasParque()).isEqualTo(todas.getEntradasCobradasParque() - 3);
        assertThat(pagas.getEntradasCobradasWeb()).isEqualTo(todas.getEntradasCobradasWeb() - 3);
        assertThat(pagas.getEntradasVendidasBoleteria()).isEqualTo(todas.getEntradasVendidasBoleteria() - 3);
        assertThat(pagas.getEntradasVendidasAnticipada()).isEqualTo(todas.getEntradasVendidasAnticipada() - 3);
        assertThat(pagas.getDesglosePorTipo()).isEqualTo(todas.getDesglosePorTipo());
        assertThat(pagas.getIngresosPorTipo()).extracting("nombre").contains("Menor");
        assertThat(pagas.getRecaudacionTotal()).isEqualByComparingTo(todas.getRecaudacionTotal());
    }

    @Test
    void generarResumen_entradasCobradas_aplicanLosAjustesDeCaja() {
        stubReporte(ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA), ventaPuerta("10000", FormaPago.TARJETA, DIA));
        var caja = Caja.builder().id(5L).build();
        var quitaUnaVenta = org.example.laserranitaentradas.model.entity.AjusteCaja.builder().caja(caja)
                .formaOrigen(FormaPago.EFECTIVO_BOLETERIA)
                .monto(new BigDecimal("10000")).cantidadVentas(1).lineas(java.util.Map.of(1L, 2)).build();
        var mueveUnaVenta = org.example.laserranitaentradas.model.entity.AjusteCaja.builder().caja(caja)
                .formaOrigen(FormaPago.TARJETA).formaDestino(FormaPago.EFECTIVO_BOLETERIA)
                .monto(new BigDecimal("10000")).cantidadVentas(1).lineas(java.util.Map.of(1L, 2)).build();
        when(ajusteCajaRepository.findAllDeCajasAbiertasEntre(any(), any())).thenReturn(List.of(quitaUnaVenta, mueveUnaVenta));

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getEntradasCobradasParque()).isEqualTo(2);
    }

    private static BigDecimal montoForma(ReporteResumenDTO r, FormaPago forma) {
        return r.getRecaudacionPorFormaPago().stream().filter(f -> f.getFormaPago() == forma).findFirst().orElseThrow().getMonto();
    }

    @Test
    void generarResumen_mercadoPago_recaudacionAlDiaDelPago_noAlDeLaCompra() {
        // Checkout armado un día y pagado al siguiente: la plata entró el día del pago.
        Compra pagadaAlOtroDia = mpAprobada("8000", DIA.minusDays(1), DIA.plusDays(3));
        pagadaAlOtroDia.setFechaPago(DIA.atTime(0, 10));

        stubReporte(pagadaAlOtroDia);

        assertThat(service.generarResumen(DIA, DIA, false).getRecaudacionTotal()).isEqualByComparingTo("8000");
        assertThat(service.generarResumen(DIA.minusDays(1), DIA.minusDays(1), false).getRecaudacionTotal()).isEqualByComparingTo("0");
    }

    @Test
    void generarResumen_comprasPorEstado_incluyeCanceladasReembolsadasYPendientes_sinSumarPlata() {
        Compra cancelada = mpAprobada("5000", DIA, DIA.plusDays(5));
        cancelada.setEstado(EstadoCompra.CANCELADO);
        Compra reembolsada = mpAprobada("7000", DIA.minusDays(10), DIA);
        reembolsada.setEstado(EstadoCompra.REEMBOLSADA);
        Compra pendiente = mpAprobada("3000", DIA, DIA.plusDays(2));
        pendiente.setEstado(EstadoCompra.PENDIENTE_PAGO);
        Compra pagada = mpAprobada("9000", DIA, DIA.plusDays(2));

        stubReporte(cancelada, reembolsada, pendiente, pagada);

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);
        java.util.Map<EstadoCompra, Long> porEstado = resumen.getComprasPorEstado().stream()
                .collect(java.util.stream.Collectors.toMap(
                        org.example.laserranitaentradas.model.dto.ComprasPorEstadoDTO::getEstado,
                        org.example.laserranitaentradas.model.dto.ComprasPorEstadoDTO::getCantidad));
        // Creada en el rango (cancelada, pendiente) o con la visita en el rango (reembolsada).
        assertThat(porEstado.get(EstadoCompra.CANCELADO)).isEqualTo(1);
        assertThat(porEstado.get(EstadoCompra.REEMBOLSADA)).isEqualTo(1);
        assertThat(porEstado.get(EstadoCompra.PENDIENTE_PAGO)).isEqualTo(1);
        assertThat(porEstado.get(EstadoCompra.APROBADO)).isEqualTo(1);
        // Pero la plata sigue siendo sólo la de la compra pagada.
        assertThat(resumen.getRecaudacionTotal()).isEqualByComparingTo("9000");
    }

    @Test
    void generarResumen_reservaEfectivoNoShow_cuentaComoDemandaPeroNoComoIngresoNiRecaudacion() {
        Compra noShow = new Compra();
        noShow.setMontoTotal(new BigDecimal("9000"));
        noShow.setFormaPago(FormaPago.EFECTIVO_BOLETERIA);
        noShow.setEstado(EstadoCompra.RESERVADO_EFECTIVO);
        noShow.setDescuentoAplicado(BigDecimal.ZERO);
        noShow.setDetalles(new ArrayList<>(List.of(detalleEntrada(2))));
        noShow.setFechaVisita(DIA);
        noShow.setFechaCreacion(DIA.minusDays(3).atTime(10, 0));

        stubReporte(noShow);

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);
        assertThat(resumen.getRecaudacionTotal()).isEqualByComparingTo("0");
        assertThat(resumen.getPersonasIngresadas()).isZero();
        assertThat(pasesReservados(resumen, DIA)).isEqualTo(2);
    }

    @Test
    void generarResumen_regalo_recaudacionAlDiaDeCompra_ingresoAlDiaDeCanje() {
        // Regalo: sin fechaVisita nunca. Comprado por MP en enero, canjeado en marzo.
        Compra regalo = mpUsada("8000", ENERO, null, MARZO.atTime(16, 0));

        stubReporte(regalo);
        ReporteResumenDTO enero = service.generarResumen(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), false);
        assertThat(enero.getRecaudacionTotal()).isEqualByComparingTo("8000");
        assertThat(enero.getPersonasIngresadas()).isZero();

        stubReporte(regalo);
        ReporteResumenDTO marzo = service.generarResumen(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31), false);
        assertThat(marzo.getRecaudacionTotal()).isEqualByComparingTo("0");
        assertThat(marzo.getPersonasIngresadas()).isEqualTo(2);
        assertThat(pasesValidados(marzo, MARZO)).isEqualTo(2);
        // El regalo no reservó un día: no aporta a la demanda.
        assertThat(pasesReservados(marzo, MARZO)).isZero();
    }

    @Test
    void generarResumen_anticipacionDelMismoDia_sePartePorHoras() {
        // Compradas a las 12.
        stubReporte(mpUsada("5000", DIA, DIA, DIA.atTime(11, 0)),
                mpUsada("5000", DIA, DIA, DIA.atTime(13, 0)),
                mpUsada("5000", DIA, DIA, DIA.atTime(14, 0)),
                mpUsada("5000", DIA, DIA, DIA.atTime(15, 59)),
                mpUsada("5000", DIA, DIA, DIA.atTime(16, 0)),
                mpUsada("5000", DIA.minusDays(1), DIA, DIA.atTime(9, 0)));

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getAnticipacionCompra()).extracting(AnticipacionCompraDTO::getCantidad)
                .containsExactly(2L, 2L, 4L, 2L, 2L, 0L, 0L, 0L, 0L);
    }

    @Test
    void generarResumen_anticipacionDeCompra_caeEnElTramoDeDiasEntreCompraYUso() {
        // Comprada el 10/8, usada el 15/8: 5 días de antelación -> tramo "3 a 7 días".
        Compra cincoDias = mpUsada("5000", DIA.minusDays(5), DIA, DIA.atTime(11, 0));
        // Comprada y usada el mismo día a los pocos minutos -> tramo "Menos de 1 h".
        Compra mismoDia = mpUsada("5000", DIA, DIA, DIA.atTime(12, 59));
        // 40 días -> "Más de 30 días".
        Compra cuarentaDias = mpUsada("5000", DIA.minusDays(40), DIA, DIA.atTime(13, 0));

        stubReporte(cincoDias, mismoDia, cuarentaDias);
        ReporteResumenDTO resumen = service.generarResumen(DIA.minusDays(60), DIA, false);

        // Cada compra trae 2 pases (ver base()).
        assertThat(anticipacion(resumen, "Menos de 1 h")).isEqualTo(2);
        assertThat(anticipacion(resumen, "3 a 7 días")).isEqualTo(2);
        assertThat(anticipacion(resumen, "Más de 30 días")).isEqualTo(2);
        assertThat(anticipacion(resumen, "1 a 2 días")).isZero();
        assertThat(anticipacion(resumen, "8 a 14 días")).isZero();
        assertThat(anticipacion(resumen, "15 a 30 días")).isZero();
    }

    @Test
    void generarResumen_anticipacion_soloCuentaLasQueSeUsaron() {
        // Reservada pero nunca validada: no entró nadie, así que no hay antelación que medir.
        Compra sinUsar = mpAprobada("5000", DIA.minusDays(5), DIA);

        stubReporte(sinUsar);
        ReporteResumenDTO resumen = service.generarResumen(DIA.minusDays(60), DIA, false);

        assertThat(resumen.getAnticipacionCompra()).allSatisfy(t -> assertThat(t.getCantidad()).isZero());
    }

    @Test
    void generarResumen_pasesComprados_vanAlDiaQueSeGeneroLaReserva_yLaVentaDePuertaNoCuenta() {
        // Reserva generada en enero para venir en marzo: el "ritmo de venta" es de enero.
        Compra anticipada = mpAprobada("5000", ENERO, MARZO);
        // La venta de puerta nunca fue una anticipada: no aporta a esta serie.
        Compra puerta = ventaPuerta("3000", FormaPago.EFECTIVO_BOLETERIA, ENERO);

        stubReporte(anticipada, puerta);
        ReporteResumenDTO resumen = service.generarResumen(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31), false);

        assertThat(pasesComprados(resumen, ENERO)).isEqualTo(2);
        // En marzo se la espera (demanda), pero no se compró nada ese día.
        assertThat(pasesComprados(resumen, MARZO)).isZero();
        assertThat(pasesReservados(resumen, MARZO)).isEqualTo(2);
    }

    @Test
    void generarResumen_descuentoDePromocion_noSeReportaComoUsoDeCupon() {
        // Una promo de puerta también tiene descuentoAplicado: el desglose por cupón tiene que quedar vacío.
        Compra conPromo = ventaPuerta("3000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        conPromo.setDescuentoAplicado(new BigDecimal("500"));

        stubReporte(conPromo);
        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getUsoCupones()).isEmpty();
        // El total general de descuentos sí lo incluye: son cosas distintas a propósito.
        assertThat(resumen.getTotalDescuentos()).isEqualByComparingTo("500");
    }

    @Test
    void generarResumen_compraConCupon_seDesglosaPorEtiquetaDeCupon() {
        Cupon cupon = new Cupon();
        cupon.setId(7L);
        cupon.setCodigo("VERANO");
        cupon.setPorcentajeDescuento(new BigDecimal("15"));
        Compra conCupon = ventaPuerta("3000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        conCupon.setDescuentoAplicado(new BigDecimal("450"));
        conCupon.setCupon(cupon);

        stubReporte(conCupon);
        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getUsoCupones()).singleElement().satisfies(u -> {
            assertThat(u.getEtiqueta()).isEqualTo("VERANO · 15%");
            assertThat(u.getCantidad()).isEqualTo(1);
            assertThat(u.getMontoDescontado()).isEqualByComparingTo("450");
        });
    }

    @Test
    void generarResumen_cuponesDeUnLote_seAgrupanPorNombreDelLote() {
        FamiliaCupon lote = new FamiliaCupon();
        lote.setNombre("La Voz");
        Cupon a = new Cupon();
        a.setId(1L);
        a.setCodigo("LAVOZAAA");
        a.setPorcentajeDescuento(new BigDecimal("20"));
        a.setFamiliaCupon(lote);
        Cupon b = new Cupon();
        b.setId(2L);
        b.setCodigo("LAVOZBBB");
        b.setPorcentajeDescuento(new BigDecimal("20"));
        b.setFamiliaCupon(lote);
        Compra c1 = ventaPuerta("3000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        c1.setDescuentoAplicado(new BigDecimal("600"));
        c1.setCupon(a);
        Compra c2 = ventaPuerta("4000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        c2.setDescuentoAplicado(new BigDecimal("800"));
        c2.setCupon(b);

        stubReporte(c1, c2);
        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getUsoCupones()).singleElement().satisfies(u -> {
            assertThat(u.getEtiqueta()).isEqualTo("La Voz · 20%");
            assertThat(u.getCantidad()).isEqualTo(2);
            assertThat(u.getMontoDescontado()).isEqualByComparingTo("1400");
        });
    }

    @Test
    void generarResumen_ventaConPrecioPorGrupoYDescuentoManual_desgloseUsaElMontoRealmenteCobrado() {
        // 4 pases con escalón: 16000 en vez de 18000 de lista, menos 500 manual = 15500.
        when(calculoPrecioService.calcularTotal(any(TipoEntrada.class), eq(4), eq(FormaPago.EFECTIVO_BOLETERIA)))
                .thenReturn(new BigDecimal("16000"));

        Compra venta = ventaPuerta("15500", FormaPago.EFECTIVO_BOLETERIA, DIA);
        venta.setDetalles(new ArrayList<>(List.of(detalleEntrada(4))));
        venta.setDescuentoAplicado(new BigDecimal("500"));

        stubReporte(venta);
        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        // El desglose tiene que coincidir con lo cobrado.
        assertThat(resumen.getDesglosePorTipo()).singleElement().satisfies(fila ->
                assertThat(fila.getMontoBoleteria()).isEqualByComparingTo("15500"));
        assertThat(resumen.getRecaudacionTotal()).isEqualByComparingTo("15500");
    }

    @Test
    void generarResumen_ventasPorHora_devuelveGrillaCompletaYAgrupaPorDiaYHora() {
        // Sábado (DIA) 14:30hs: venta de puerta — la hora de cobro es la de validación.
        Compra puerta = ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        puerta.setFechaCreacion(DIA.atTime(14, 30));
        puerta.setFechaValidacion(DIA.atTime(14, 30));
        // Viernes 20:15 por MP: la hora es la de la compra, no la de la visita.
        Compra anticipada = mpAprobada("5000", MARZO, MARZO.plusDays(10));
        anticipada.setFechaCreacion(MARZO.atTime(20, 15));

        stubReporte(puerta, anticipada);
        ReporteResumenDTO resumen = service.generarResumen(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), false);

        // Las 168 combinaciones (7 días x 24 horas) siempre están, haya o no ventas en cada una.
        assertThat(resumen.getVentasPorHora()).hasSize(7 * 24);

        VentasPorHoraDTO slotPuerta = slotHora(resumen, DIA.getDayOfWeek(), 14);
        assertThat(slotPuerta.getCantidadComprasBoleteria()).isEqualTo(1);
        assertThat(slotPuerta.getCantidadPasesBoleteria()).isEqualTo(2);
        assertThat(slotPuerta.getCantidadComprasAnticipada()).isZero();

        VentasPorHoraDTO slotAnticipada = slotHora(resumen, MARZO.getDayOfWeek(), 20);
        assertThat(slotAnticipada.getCantidadComprasAnticipada()).isEqualTo(1);
        assertThat(slotAnticipada.getCantidadPasesAnticipada()).isEqualTo(2);
        assertThat(slotAnticipada.getCantidadComprasBoleteria()).isZero();

        // El total de cada serie coincide con lo cargado.
        assertThat(resumen.getVentasPorHora().stream().mapToLong(VentasPorHoraDTO::getCantidadComprasBoleteria).sum())
                .isEqualTo(1);
        assertThat(resumen.getVentasPorHora().stream().mapToLong(VentasPorHoraDTO::getCantidadComprasAnticipada).sum())
                .isEqualTo(1);
    }

    @Test
    void generarResumen_ingresosPorHora_vaPorHoraDeValidacionYSinAusentes() {
        // Pagada online a las 20 del día anterior, entró a las 11: cuenta a las 11.
        Compra online = mpUsada("7000", DIA.minusDays(1), DIA, DIA.atTime(11, 40));
        online.setFechaCreacion(DIA.minusDays(1).atTime(20, 0));
        Compra puerta = ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        puerta.setFechaValidacion(DIA.atTime(15, 5));
        // De 2 entró 1.
        Compra conAusente = efectivoUsada("5000", DIA, DIA.atTime(15, 30));
        conAusente.getDetalles().get(0).setCantidadAusente(1);
        // Nadie entró: no suma ni compra ni entradas.
        Compra todosAusentes = efectivoUsada("5000", DIA, DIA.atTime(16, 0));
        todosAusentes.getDetalles().get(0).setCantidadAusente(2);
        stubReporte(online, puerta, conAusente, todosAusentes);

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        // Tramos de 15 minutos: índice = hora * 4 + minuto / 15.
        assertThat(resumen.getIngresosPorHora()).hasSize(96);
        assertThat(resumen.getIngresosPorHora().get(11 * 4 + 2)).extracting(i -> i.getHora(), i -> i.getMinuto(),
                        i -> i.getCantidadCompras(), i -> i.getCantidadEntradas())
                .containsExactly(11, 30, 1L, 2L);
        assertThat(resumen.getIngresosPorHora().get(15 * 4)).extracting(i -> i.getCantidadCompras(), i -> i.getCantidadEntradas())
                .containsExactly(1L, 2L);
        assertThat(resumen.getIngresosPorHora().get(15 * 4 + 2)).extracting(i -> i.getCantidadCompras(), i -> i.getCantidadEntradas())
                .containsExactly(1L, 1L);
        assertThat(resumen.getIngresosPorHora().get(16 * 4).getCantidadCompras()).isZero();
        assertThat(resumen.getIngresosPorHora().get(20 * 4).getCantidadEntradas()).isZero();
        assertThat(resumen.getIngresosPorHora().stream().mapToLong(i -> i.getCantidadEntradas()).sum())
                .isEqualTo(resumen.getPersonasIngresadas());
    }

    // ---------- helpers ----------

    private void stubReporte(Compra... compras) {
        when(compraRepository.findParaReporte(any(), any(), any(), any())).thenReturn(List.of(compras));
    }

    private static TipoEntrada tipoEntrada() {
        TipoEntrada t = new TipoEntrada();
        t.setId(1L);
        t.setNombre("General");
        t.setTipo(Tipo.ENTRADA);
        t.setPrecio(new BigDecimal("4500"));
        return t;
    }

    @Test
    void generarResumen_anticipadasPorPago_separaOnlineAlLlegarYSinCobrar() {
        Compra online = mpAprobada("7000", DIA, DIA);
        Compra alLlegar = efectivoUsada("5000", DIA, DIA.atTime(11, 0));
        Compra sinCobrar = base("3000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.RESERVADO_EFECTIVO);
        sinCobrar.setFechaCreacion(DIA.minusDays(2).atTime(9, 0));
        sinCobrar.setFechaVisita(DIA);
        Compra puerta = ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        stubReporte(online, alLlegar, sinCobrar, puerta);

        ReporteResumenDTO resumen = service.generarResumen(DIA, DIA, false);

        assertThat(resumen.getAnticipadasPorPago()).extracting(a -> a.getClave(), a -> a.getCantidad(), a -> a.getEntradas())
                .containsExactly(tuple("ONLINE", 1L, 2L), tuple("AL_LLEGAR", 1L, 2L), tuple("SIN_COBRAR", 1L, 2L));
        assertThat(resumen.getAnticipadasPorPago().get(1).getMonto()).isEqualByComparingTo("5000");
    }

    @Test
    void generarResumen_comprasConEntradas_noCuentaLasQueNoTienenEntradas() {
        Compra online = mpAprobada("7000", DIA, DIA);
        Compra puerta = ventaPuerta("10000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        Compra soloArticulos = ventaPuerta("3000", FormaPago.EFECTIVO_BOLETERIA, DIA);
        CompraDetalle articulo = new CompraDetalle();
        articulo.setCantidad(1);
        articulo.setPrecioUnitario(new BigDecimal("3000"));
        soloArticulos.setDetalles(new ArrayList<>(List.of(articulo)));
        Compra soloGratis = ventaPuerta("0", FormaPago.EFECTIVO_BOLETERIA, DIA);
        soloGratis.getDetalles().get(0).getTipoEntrada().setPrecio(BigDecimal.ZERO);
        stubReporte(online, puerta, soloArticulos, soloGratis);

        ReporteResumenDTO pagas = service.generarResumen(DIA, DIA, false);
        assertThat(pagas.getComprasConEntradasAnticipada()).isEqualTo(1);
        assertThat(pagas.getComprasConEntradasBoleteria()).isEqualTo(1);
        assertThat(pagas.getMontoComprasConEntradas()).isEqualByComparingTo("17000");

        ReporteResumenDTO conGratis = service.generarResumen(DIA, DIA, true);
        assertThat(conGratis.getComprasConEntradasBoleteria()).isEqualTo(2);
    }

    private static CompraDetalle detalleEntrada(int cantidad) {
        CompraDetalle d = new CompraDetalle();
        d.setTipoEntrada(tipoEntrada());
        d.setCantidad(cantidad);
        return d;
    }

    private static Compra base(String monto, FormaPago formaPago, EstadoCompra estado) {
        Compra c = new Compra();
        c.setMontoTotal(new BigDecimal(monto));
        c.setFormaPago(formaPago);
        c.setEstado(estado);
        c.setDescuentoAplicado(BigDecimal.ZERO);
        c.setDetalles(new ArrayList<>(List.of(detalleEntrada(2))));
        return c;
    }

    /** Venta de puerta: compra = visita = validación, todo el mismo día. */
    private static Compra ventaPuerta(String monto, FormaPago formaPago, LocalDate dia) {
        Compra c = base(monto, formaPago, EstadoCompra.VENDIDO_EN_PUERTA);
        c.setFechaVisita(dia);
        c.setFechaCreacion(dia.atTime(13, 0));
        c.setFechaValidacion(dia.atTime(13, 0));
        return c;
    }

    private static Compra mpAprobada(String monto, LocalDate compra, LocalDate visita) {
        Compra c = base(monto, FormaPago.MERCADO_PAGO, EstadoCompra.APROBADO);
        c.setFechaCreacion(compra.atTime(12, 0));
        c.setFechaVisita(visita);
        return c;
    }

    private static Compra mpUsada(String monto, LocalDate compra, LocalDate visita, LocalDateTime validacion) {
        Compra c = base(monto, FormaPago.MERCADO_PAGO, EstadoCompra.USADO);
        c.setFechaCreacion(compra.atTime(12, 0));
        c.setFechaVisita(visita);
        c.setFechaValidacion(validacion);
        return c;
    }

    private static Compra efectivoUsada(String monto, LocalDate visita, LocalDateTime validacion) {
        Compra c = base(monto, FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.USADO);
        c.setFechaCreacion(visita.minusDays(5).atTime(9, 0));
        c.setFechaVisita(visita);
        c.setFechaValidacion(validacion);
        return c;
    }

    private static BigDecimal montoDe(ReporteResumenDTO resumen, FormaPago formaPago) {
        return resumen.getRecaudacionPorFormaPago().stream()
                .filter(r -> r.getFormaPago() == formaPago)
                .map(RecaudacionPorFormaPagoDTO::getMonto)
                .findFirst()
                .orElseThrow();
    }

    private static long pasesValidados(ReporteResumenDTO resumen, LocalDate dia) {
        return afluencia(resumen, dia).getPasesValidadosAnticipada();
    }

    private static long pasesReservados(ReporteResumenDTO resumen, LocalDate dia) {
        return afluencia(resumen, dia).getPasesVendidosAnticipada();
    }

    private static long pasesComprados(ReporteResumenDTO resumen, LocalDate dia) {
        return afluencia(resumen, dia).getPasesCompradosAnticipada();
    }

    private static long anticipacion(ReporteResumenDTO resumen, String tramo) {
        return resumen.getAnticipacionCompra().stream()
                .filter(a -> a.getEtiqueta().equals(tramo))
                .mapToLong(AnticipacionCompraDTO::getCantidad)
                .findFirst()
                .orElseThrow();
    }

    private static VentasPorHoraDTO slotHora(ReporteResumenDTO resumen, DayOfWeek dia, int hora) {
        return resumen.getVentasPorHora().stream()
                .filter(v -> v.getDiaSemana() == dia && v.getHora() == hora)
                .findFirst()
                .orElseThrow();
    }

    private static AfluenciaDiariaDTO afluencia(ReporteResumenDTO resumen, LocalDate dia) {
        return resumen.getAfluenciaDiaria().stream()
                .filter(a -> a.getFecha().equals(dia))
                .findFirst()
                .orElseThrow();
    }
}
