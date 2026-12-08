package org.example.laserranitaentradas.service.impl;

import org.example.laserranitaentradas.model.dto.CajaResponseDTO;
import org.example.laserranitaentradas.model.dto.CierrePosnetRequestDTO;
import org.example.laserranitaentradas.model.dto.ConteoDenominacionDTO;
import org.example.laserranitaentradas.model.dto.AjusteCajaRequestDTO;
import org.example.laserranitaentradas.model.entity.AjusteCaja;
import org.example.laserranitaentradas.model.entity.Caja;
import org.example.laserranitaentradas.model.entity.CierrePosnet;
import org.example.laserranitaentradas.model.entity.Compra;
import org.example.laserranitaentradas.model.entity.CompraDetalle;
import org.example.laserranitaentradas.model.entity.EstadoCompra;
import org.example.laserranitaentradas.model.entity.FormaPago;
import org.example.laserranitaentradas.model.entity.IngresoEntradas;
import org.example.laserranitaentradas.model.entity.RetiroCaja;
import org.example.laserranitaentradas.model.entity.Tipo;
import org.example.laserranitaentradas.model.entity.TipoEntrada;
import org.example.laserranitaentradas.model.entity.TipoMovimientoCaja;
import org.example.laserranitaentradas.model.entity.TipoMovimientoEntradas;
import org.example.laserranitaentradas.model.entity.Usuario;
import org.example.laserranitaentradas.repository.AjusteCajaRepository;
import org.example.laserranitaentradas.repository.CajaRepository;
import org.example.laserranitaentradas.repository.CierrePosnetRepository;
import org.example.laserranitaentradas.repository.CompraRepository;
import org.example.laserranitaentradas.repository.FacturaRepository;
import org.example.laserranitaentradas.repository.IngresoEntradasRepository;
import org.example.laserranitaentradas.repository.RetiroCajaRepository;
import org.example.laserranitaentradas.service.TipoEntradaService;
import org.example.laserranitaentradas.service.UsuarioService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cálculo del esperado y las diferencias de caja: qué cuenta como efectivo en el cajón, conteo por
 * denominación, tarjeta/QR contra posnet, entradas físicas y validaciones de apertura y cierre.
 */
@ExtendWith(MockitoExtension.class)
class CajaServiceImplTest {

    @Mock private CajaRepository cajaRepository;
    @Mock private RetiroCajaRepository retiroCajaRepository;
    @Mock private CierrePosnetRepository cierrePosnetRepository;
    @Mock private IngresoEntradasRepository ingresoEntradasRepository;
    @Mock private CompraRepository compraRepository;
    @Mock private AjusteCajaRepository ajusteCajaRepository;
    @Mock private FacturaRepository facturaRepository;
    @Mock private TipoEntradaService tipoEntradaService;
    @Mock private UsuarioService usuarioService;

    private CajaServiceImpl service;

    private static final Long USUARIO_ID = 2L;

    // ---------- Listado paginado de cajas cerradas (sin filtro de fechas) ----------

    private Pageable paginaPedida(String ordenarPor, String direccion, int size) {
        when(cajaRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());
        service.getCajasCerradas(null, ordenarPor, direccion, 0, size);
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(cajaRepository).findAll(any(Specification.class), captor.capture());
        return captor.getValue();
    }

    @Test
    void elListadoDeCerradasOrdenaPorElDiaDeAperturaSiElCampoNoEsValido() {
        // El día de una caja es el de su apertura: una atrasada la cierra un admin días después.
        Sort.Order orden = paginaPedida("campoQueNoExiste", "DESC", 20).getSort().getOrderFor("fechaApertura");

        assertThat(orden).isNotNull();
        assertThat(orden.getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void elListadoDeCerradasRespetaElOrdenPorDiaAscendente() {
        Sort.Order orden = paginaPedida("fechaApertura", "ASC", 20).getSort().getOrderFor("fechaApertura");

        assertThat(orden).isNotNull();
        assertThat(orden.getDirection()).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    void elListadoDeCerradasTopeaElTamanioDePagina() {
        assertThat(paginaPedida("fechaApertura", "DESC", 5000).getPageSize()).isEqualTo(100);
    }

    @Test
    void losBoleterosDelFiltroSalenDelRepositorioSinRangoDeFechas() {
        when(cajaRepository.findNombresBoleterosConCajasCerradas()).thenReturn(List.of("Ana Paz", "Luis Gómez"));

        assertThat(service.getBoleterosConCajasCerradas()).containsExactly("Ana Paz", "Luis Gómez");
    }

    @BeforeEach
    void setUp() {
        service = new CajaServiceImpl(cajaRepository, retiroCajaRepository, cierrePosnetRepository, ingresoEntradasRepository, compraRepository, ajusteCajaRepository, facturaRepository, tipoEntradaService, usuarioService);
        lenient().when(ajusteCajaRepository.findAllByCajaIdOrderByFechaAsc(any())).thenReturn(List.of());
        lenient().when(tipoEntradaService.getAll()).thenReturn(List.of());
    }

    @Test
    void abrir_conMontoNegativo_rechaza() {
        assertThatThrownBy(() -> service.abrir(USUARIO_ID, new BigDecimal("-100"), 50))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ConteoDenominacionDTO billetes(int denominacion, int cantidad) {
        ConteoDenominacionDTO c = new ConteoDenominacionDTO();
        c.setDenominacion(denominacion);
        c.setCantidad(cantidad);
        return c;
    }

    @Test
    void abrir_conBilletes_losGuardaYLosDevuelve() {
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of());
        when(usuarioService.obtenerUsuarioPorId(USUARIO_ID)).thenReturn(Optional.of(new Usuario()));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        CajaResponseDTO dto = service.abrir(USUARIO_ID, new BigDecimal("4300"), 50,
                List.of(billetes(1000, 4), billetes(200, 0)), new BigDecimal("300"));

        assertThat(dto.getConteoApertura()).hasSize(1);
        assertThat(dto.getConteoApertura().get(0).getCantidad()).isEqualTo(4);
        assertThat(dto.getCambioApertura()).isEqualByComparingTo("300");
    }

    @Test
    void abrir_conBilletesQueNoSumanElMonto_rechaza() {
        assertThatThrownBy(() -> service.abrir(USUARIO_ID, new BigDecimal("5000"), 50,
                List.of(billetes(1000, 4)), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void abrir_sinEntradasFisicasIniciales_rechaza() {
        assertThatThrownBy(() -> service.abrir(USUARIO_ID, new BigDecimal("5000"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void abrir_conCajaYaAbiertaParaEseUsuario_rechaza() {
        Caja cajaDeHoy = new Caja();
        cajaDeHoy.setFechaApertura(LocalDateTime.now());
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID))
                .thenReturn(List.of(cajaDeHoy));

        assertThatThrownBy(() -> service.abrir(USUARIO_ID, new BigDecimal("5000"), 50))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void abrir_conSoloCajaDeUnDiaAnteriorSinCerrar_permiteAbrirUnaNueva() {
        Caja cajaVieja = cajaAbierta(1L, "5000", 50);
        cajaVieja.setFechaApertura(LocalDateTime.now().minusDays(1));
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaVieja));
        when(usuarioService.obtenerUsuarioPorId(USUARIO_ID)).thenReturn(Optional.of(new Usuario()));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        service.abrir(USUARIO_ID, new BigDecimal("3000"), 20);

        verify(cajaRepository).save(any(Caja.class));
    }

    @Test
    void getActual_conSoloCajaAbiertaDeUnDiaAnterior_devuelveNull() {
        Caja cajaVieja = cajaAbierta(1L, "5000", 50);
        cajaVieja.setFechaApertura(LocalDateTime.now().minusDays(1));
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaVieja));

        assertThat(service.getActual(USUARIO_ID)).isNull();
    }

    @Test
    void getAbiertaOrThrow_conSoloCajaAbiertaDeUnDiaAnterior_lanza() {
        Caja cajaVieja = cajaAbierta(1L, "5000", 50);
        cajaVieja.setFechaApertura(LocalDateTime.now().minusDays(1));
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaVieja));

        assertThatThrownBy(() -> service.getAbiertaOrThrow(USUARIO_ID))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void abrir_casoNormal_creaLaCajaConElMontoInicialYLasEntradasFisicas() {
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of());
        when(usuarioService.obtenerUsuarioPorId(USUARIO_ID)).thenReturn(Optional.of(new Usuario()));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(any())).thenReturn(List.of());

        service.abrir(USUARIO_ID, new BigDecimal("5000"), 50);

        ArgumentCaptor<Caja> captor = ArgumentCaptor.forClass(Caja.class);
        verify(cajaRepository).save(captor.capture());
        assertThat(captor.getValue().getMontoInicial()).isEqualByComparingTo("5000");
        assertThat(captor.getValue().getEntradasFisicasInicial()).isEqualTo(50);
        assertThat(captor.getValue().getFechaCierre()).isNull();
    }

    @Test
    void cerrarSinControlPorId_deUnaCajaNormalAtrasada_laPasaASinControlSinDiferenciaYConCierreDeAhora() {
        // Quedó abierta el domingo y el sábado ya no se tiene el conteo: se cierra sin inventar números.
        Caja caja = cajaAbierta(5L, "5000", 50);
        caja.setFechaApertura(LocalDateTime.now().minusDays(6));
        when(cajaRepository.findById(5L)).thenReturn(Optional.of(caja));
        when(compraRepository.findAllByCajaId(5L)).thenReturn(List.of());
        lenient().when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(any())).thenReturn(List.of());
        LocalDateTime antes = LocalDateTime.now();

        service.cerrarSinControlPorId(5L);

        assertThat(caja.getControlOmitido()).isTrue();
        assertThat(caja.getDiferencia()).isEqualByComparingTo("0");
        assertThat(caja.getMontoContado()).isEqualByComparingTo(caja.getMontoEsperado());
        assertThat(caja.getEntradasFisicasRestantes()).isNull();
        // La fecha de cierre es el momento real del cierre; el día del turno sigue siendo la apertura.
        assertThat(caja.getFechaCierre()).isAfterOrEqualTo(antes);
        verify(cajaRepository).save(caja);
    }

    @Test
    void registrarRetiro_conMontoCero_rechaza() {
        assertThatThrownBy(() -> service.registrarRetiro(USUARIO_ID, BigDecimal.ZERO, "motivo", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void registrarRetiro_conMotivoVacio_rechaza() {
        assertThatThrownBy(() -> service.registrarRetiro(USUARIO_ID, new BigDecimal("1000"), "   ", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void registrarRetiroComoAdmin_enCajaAjena_laRegistraSinChequearDueno() {
        Caja cajaDeOtro = cajaAbierta(7L, "5000", 50);
        cajaDeOtro.setUsuario(usuarioConId(99L));
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaDeOtro));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());

        service.registrarRetiroComoAdmin(7L, new BigDecimal("2000"), "motivo", TipoMovimientoCaja.RETIRO);

        ArgumentCaptor<RetiroCaja> captor = ArgumentCaptor.forClass(RetiroCaja.class);
        verify(retiroCajaRepository).save(captor.capture());
        assertThat(captor.getValue().getCaja()).isEqualTo(cajaDeOtro);
    }

    @Test
    void registrarRetiroComoAdmin_enCajaYaCerrada_rechaza() {
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, 99L);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));

        assertThatThrownBy(() -> service.registrarRetiroComoAdmin(7L, new BigDecimal("2000"), "motivo", TipoMovimientoCaja.RETIRO))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void registrarRetiroComoAdmin_deCajaInexistente_rechaza() {
        when(cajaRepository.findById(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.registrarRetiroComoAdmin(7L, new BigDecimal("2000"), "motivo", TipoMovimientoCaja.RETIRO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void registrarIngresoEntradas_conCantidadCero_rechaza() {
        assertThatThrownBy(() -> service.registrarIngresoEntradas(USUARIO_ID, 0, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void registrarIngresoEntradas_retiroSinMotivo_seGuardaIgual() {
        // El motivo es opcional en un retiro de entradas (en uno de efectivo es obligatorio).
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());

        service.registrarIngresoEntradas(USUARIO_ID, 10, null, TipoMovimientoEntradas.RETIRO, null, null);

        ArgumentCaptor<IngresoEntradas> captor = ArgumentCaptor.forClass(IngresoEntradas.class);
        verify(ingresoEntradasRepository).save(captor.capture());
        assertThat(captor.getValue().getTipo()).isEqualTo(TipoMovimientoEntradas.RETIRO);
        assertThat(captor.getValue().getMotivo()).isNull();
    }

    @Test
    void registrarIngresoEntradas_retiroMayorAlStockActual_seGuardaIgual() {
        // El servidor no bloquea un retiro que deja el conteo en negativo: el front ya pidió confirmación.
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());

        service.registrarIngresoEntradas(USUARIO_ID, 51, null, TipoMovimientoEntradas.RETIRO, null, null);

        ArgumentCaptor<IngresoEntradas> captor = ArgumentCaptor.forClass(IngresoEntradas.class);
        verify(ingresoEntradasRepository).save(captor.capture());
        assertThat(captor.getValue().getCantidad()).isEqualTo(51);
    }

    @Test
    void cerrar_conDenominacionInvalida_rechaza() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));

        assertThatThrownBy(() -> service.cerrar(USUARIO_ID, List.of(conteo(300, 2)), List.of(), 50, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cerrar_sinEntradasFisicasFinal_rechaza() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));

        assertThatThrownBy(() -> service.cerrar(USUARIO_ID, List.of(conteo(1000, 5)), List.of(), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cerrar_conCierreDePosnetDeFormaPagoInvalida_rechaza() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));

        CierrePosnetRequestDTO cierreInvalido = new CierrePosnetRequestDTO();
        cierreInvalido.setFormaPago(FormaPago.EFECTIVO_BOLETERIA);
        cierreInvalido.setMonto(new BigDecimal("1000"));

        assertThatThrownBy(() -> service.cerrar(USUARIO_ID, List.of(), List.of(cierreInvalido), 50, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cerrar_calculaMontoContadoComoLaSumaDeDenominacionPorCantidad() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));

        Compra efectivoValida = compraConMontoFormaEstado("68600", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA);
        Compra efectivoCancelada = compraConMontoFormaEstado("34300", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.CANCELADO);
        Compra tarjeta = compraConMontoFormaEstado("102900", FormaPago.TARJETA, EstadoCompra.VENDIDO_EN_PUERTA);
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(efectivoValida, efectivoCancelada, tarjeta));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        // 736 billetes de 100 = 73600
        service.cerrar(USUARIO_ID, List.of(conteo(100, 736)), List.of(), 50, null, null);

        // esperado = 5000 (inicial) + 68600 (única venta efectivo no cancelada) - 0 (retiros) = 73600
        assertThat(cajaAbierta.getMontoEsperado()).isEqualByComparingTo("73600");
        assertThat(cajaAbierta.getMontoContado()).isEqualByComparingTo("73600");
        assertThat(cajaAbierta.getDiferencia()).isEqualByComparingTo("0");
        assertThat(cajaAbierta.getFechaCierre()).isNotNull();
    }

    @Test
    void cerrar_sumaElCambioContadoAlMontoContado() {
        // El boletero no cuenta los billetes chicos uno por uno, carga el total directo.
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        // 10 billetes de 1000 = 10000, más 1500 de cambio = 11500
        var respuesta = service.cerrar(USUARIO_ID, List.of(conteo(1000, 10)), List.of(), 50, new BigDecimal("1500"), null);

        assertThat(respuesta.getMontoContado()).isEqualByComparingTo("11500");
        assertThat(respuesta.getCambioContado()).isEqualByComparingTo("1500");
    }

    @Test
    void cerrar_restaLosRetirosDelMontoEsperado() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraConMontoFormaEstado("68600", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA)));

        var retiro = new org.example.laserranitaentradas.model.entity.RetiroCaja();
        retiro.setMonto(new BigDecimal("10000"));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of(retiro));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        // 600 billetes de 100 = 60000
        service.cerrar(USUARIO_ID, List.of(conteo(100, 600)), List.of(), 50, null, null);

        // esperado = 5000 + 68600 - 10000 = 63600; diferencia = 60000 - 63600 = -3600 (faltante)
        assertThat(cajaAbierta.getMontoEsperado()).isEqualByComparingTo("63600");
        assertThat(cajaAbierta.getDiferencia()).isEqualByComparingTo("-3600");
    }

    @Test
    void cerrar_sumaLosAportesAlMontoEsperadoEnVezDeRestarlos() {
        // Un aporte suma al esperado.
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraConMontoFormaEstado("68600", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA)));

        var retiro = new RetiroCaja();
        retiro.setMonto(new BigDecimal("10000"));
        retiro.setTipo(TipoMovimientoCaja.RETIRO);
        var aporte = new RetiroCaja();
        aporte.setMonto(new BigDecimal("3000"));
        aporte.setTipo(TipoMovimientoCaja.APORTE);
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of(retiro, aporte));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        service.cerrar(USUARIO_ID, List.of(), List.of(), 50, null, null);

        // esperado = 5000 + 68600 - 10000 (retiro) + 3000 (aporte) = 66600
        assertThat(cajaAbierta.getMontoEsperado()).isEqualByComparingTo("66600");
    }

    @Test
    void registrarRetiro_guardaElTipoIndicado() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());

        service.registrarRetiro(USUARIO_ID, new BigDecimal("2000"), "vuelto extra", TipoMovimientoCaja.APORTE, null, null);

        ArgumentCaptor<RetiroCaja> captor = ArgumentCaptor.forClass(RetiroCaja.class);
        verify(retiroCajaRepository).save(captor.capture());
        assertThat(captor.getValue().getTipo()).isEqualTo(TipoMovimientoCaja.APORTE);
    }

    @Test
    void registrarRetiro_sinTipo_guardaComoRetiro() {
        // Compatibilidad: si no se manda tipo, se asume RETIRO (comportamiento de siempre).
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());

        service.registrarRetiro(USUARIO_ID, new BigDecimal("2000"), "motivo", null, null, null);

        ArgumentCaptor<RetiroCaja> captor = ArgumentCaptor.forClass(RetiroCaja.class);
        verify(retiroCajaRepository).save(captor.capture());
        assertThat(captor.getValue().getTipo()).isEqualTo(TipoMovimientoCaja.RETIRO);
    }

    @Test
    void registrarRetiro_conClaveYaProcesada_noDuplicaYDevuelveLoGuardado() {
        // La operación se guardó pero se perdió la respuesta: el reintento con la misma clave no duplica.
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        RetiroCaja yaGuardado = RetiroCaja.builder()
                .caja(cajaAbierta)
                .monto(new BigDecimal("2000"))
                .motivo("resguardo")
                .tipo(TipoMovimientoCaja.RETIRO)
                .fecha(LocalDateTime.now())
                .idempotencyKey("clave-1")
                .build();
        when(retiroCajaRepository.findByIdempotencyKey("clave-1")).thenReturn(Optional.of(yaGuardado));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of(yaGuardado));
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());

        CajaResponseDTO dto = service.registrarRetiro(USUARIO_ID, new BigDecimal("2000"), "resguardo",
                TipoMovimientoCaja.RETIRO, "clave-1", null);

        assertThat(dto.getId()).isEqualTo(7L);
        verify(retiroCajaRepository, never()).save(any());
    }

    @Test
    void registrarRetiro_conFechaOriginal_guardaEsaFechaYNoLaDeSincronizacion() {
        // Hecho a las 14:00 sin señal y sincronizado a las 18:00: queda a las 14:00.
        LocalDateTime cuandoPasoDeVerdad = LocalDateTime.of(2026, 8, 10, 14, 0);
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(retiroCajaRepository.findByIdempotencyKey("clave-2")).thenReturn(Optional.empty());
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());

        service.registrarRetiro(USUARIO_ID, new BigDecimal("2000"), "resguardo", TipoMovimientoCaja.RETIRO,
                "clave-2", cuandoPasoDeVerdad);

        ArgumentCaptor<RetiroCaja> captor = ArgumentCaptor.forClass(RetiroCaja.class);
        verify(retiroCajaRepository).save(captor.capture());
        assertThat(captor.getValue().getFecha()).isEqualTo(cuandoPasoDeVerdad);
        assertThat(captor.getValue().getIdempotencyKey()).isEqualTo("clave-2");
    }

    @Test
    void registrarIngresoEntradas_conClaveYaProcesada_noDuplica() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        IngresoEntradas yaGuardado = IngresoEntradas.builder()
                .caja(cajaAbierta)
                .cantidad(20)
                .fecha(LocalDateTime.now())
                .idempotencyKey("clave-3")
                .build();
        when(ingresoEntradasRepository.findByIdempotencyKey("clave-3")).thenReturn(Optional.of(yaGuardado));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of(yaGuardado));

        CajaResponseDTO dto = service.registrarIngresoEntradas(USUARIO_ID, 20, null, null, "clave-3", null);

        assertThat(dto.getId()).isEqualTo(7L);
        verify(ingresoEntradasRepository, never()).save(any());
    }

    @Test
    void cerrar_sumaVariosCierresDePosnetDelMismoTipo_yCalculaLaDiferenciaContraLoVendido() {
        // Simula el posnet reiniciado a mitad de turno: dos cierres de TARJETA que se suman.
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraConMontoFormaEstado("40000", FormaPago.TARJETA, EstadoCompra.VENDIDO_EN_PUERTA),
                compraConMontoFormaEstado("15000", FormaPago.MERCADO_PAGO_QR, EstadoCompra.VENDIDO_EN_PUERTA)));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        CierrePosnet mitad1 = cierrePosnet(FormaPago.TARJETA, "25000");
        CierrePosnet mitad2 = cierrePosnet(FormaPago.TARJETA, "16000");
        CierrePosnet qr = cierrePosnet(FormaPago.MERCADO_PAGO_QR, "15000");
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of(mitad1, mitad2, qr));

        CierrePosnetRequestDTO reqMitad1 = cierreRequest(FormaPago.TARJETA, "25000");
        CierrePosnetRequestDTO reqMitad2 = cierreRequest(FormaPago.TARJETA, "16000");
        CierrePosnetRequestDTO reqQr = cierreRequest(FormaPago.MERCADO_PAGO_QR, "15000");

        var respuesta = service.cerrar(USUARIO_ID, List.of(), List.of(reqMitad1, reqMitad2, reqQr), 50, null, null);

        assertThat(respuesta.getTotalVentasTarjeta()).isEqualByComparingTo("40000");
        assertThat(respuesta.getTotalCerradoTarjeta()).isEqualByComparingTo("41000");
        assertThat(respuesta.getDiferenciaTarjeta()).isEqualByComparingTo("1000");
        assertThat(respuesta.getTotalVentasQr()).isEqualByComparingTo("15000");
        assertThat(respuesta.getTotalCerradoQr()).isEqualByComparingTo("15000");
        assertThat(respuesta.getDiferenciaQr()).isEqualByComparingTo("0");
    }

    @Test
    void cerrar_conCierresPosnetCombinadosYSeparados_rechaza() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));

        CierrePosnetRequestDTO separado = cierreRequest(FormaPago.TARJETA, "1000");
        CierrePosnetRequestDTO combinado = new CierrePosnetRequestDTO();
        combinado.setMonto(new BigDecimal("2000"));

        assertThatThrownBy(() -> service.cerrar(USUARIO_ID, List.of(), List.of(separado, combinado), 50, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cerrar_conCierrePosnetCombinado_sumaTarjetaYQrJuntosParaLoContadoPeroMandaLasVentasPorSeparado() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraConMontoFormaEstado("40000", FormaPago.TARJETA, EstadoCompra.VENDIDO_EN_PUERTA),
                compraConMontoFormaEstado("15000", FormaPago.MERCADO_PAGO_QR, EstadoCompra.VENDIDO_EN_PUERTA)));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        CierrePosnet combinado = CierrePosnet.builder().formaPago(null).monto(new BigDecimal("54000")).build();
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of(combinado));

        CierrePosnetRequestDTO reqCombinado = new CierrePosnetRequestDTO();
        reqCombinado.setMonto(new BigDecimal("54000"));

        var respuesta = service.cerrar(USUARIO_ID, List.of(), List.of(reqCombinado), 50, null, null);

        assertThat(respuesta.getTotalVentasPosnet()).isEqualByComparingTo("55000");
        assertThat(respuesta.getTotalCerradoPosnet()).isEqualByComparingTo("54000");
        assertThat(respuesta.getDiferenciaPosnet()).isEqualByComparingTo("-1000");
        // Lo vendido con cada forma se manda siempre (el detalle de venta sí las distingue)...
        assertThat(respuesta.getTotalVentasTarjeta()).isEqualByComparingTo("40000");
        assertThat(respuesta.getTotalVentasQr()).isEqualByComparingTo("15000");
        // ...pero lo contado sigue combinado, no repartido.
        assertThat(respuesta.getTotalCerradoTarjeta()).isNull();
        assertThat(respuesta.getTotalCerradoQr()).isNull();
    }

    @Test
    void cerrar_calculaLasEntradasRestantesEsperadas_soloContandoLosTiposQueEntreganEntrada() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 100);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));

        TipoEntrada general = new TipoEntrada();
        general.setEntregaEntrada(true);
        TipoEntrada menor = new TipoEntrada();
        menor.setEntregaEntrada(false);

        CompraDetalle detalleGeneral = new CompraDetalle();
        detalleGeneral.setTipoEntrada(general);
        detalleGeneral.setCantidad(25);
        CompraDetalle detalleMenor = new CompraDetalle();
        detalleMenor.setTipoEntrada(menor);
        detalleMenor.setCantidad(10);

        Compra compra = compraConMontoFormaEstado("50000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA);
        compra.setDetalles(List.of(detalleGeneral, detalleMenor));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(compra));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        // El boletero contó 70 entradas todavía en el talonario.
        var respuesta = service.cerrar(USUARIO_ID, List.of(conteo(1000, 55)), List.of(), 70, null, null);

        // esperadas que queden = 100 (inicial) − 25 (entregadas; el menor no consume talonario) = 75
        assertThat(respuesta.getEntradasFisicasEsperadas()).isEqualTo(75);
        // 70 (restantes reales) − 75 (esperadas) = −5: faltan 5 en el talonario (se cortaron de más).
        assertThat(respuesta.getDiferenciaEntradas()).isEqualTo(-5);
    }

    @Test
    void cerrar_lasEntradasRestantesEsperadasCuentanLosIngresosDeTalonario() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 100);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));

        TipoEntrada general = new TipoEntrada();
        general.setEntregaEntrada(true);
        CompraDetalle detalleGeneral = new CompraDetalle();
        detalleGeneral.setTipoEntrada(general);
        detalleGeneral.setCantidad(30);

        Compra compra = compraConMontoFormaEstado("50000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA);
        compra.setDetalles(List.of(detalleGeneral));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(compra));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());
        IngresoEntradas reposicion = new IngresoEntradas();
        reposicion.setCantidad(40);
        reposicion.setTipo(TipoMovimientoEntradas.INGRESO);
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of(reposicion));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        var respuesta = service.cerrar(USUARIO_ID, List.of(conteo(1000, 60)), List.of(), 110, null, null);

        // esperadas = 100 (inicial) + 40 (repuestas a mitad de turno) − 30 (entregadas) = 110; cerró justo.
        assertThat(respuesta.getEntradasFisicasEsperadas()).isEqualTo(110);
        assertThat(respuesta.getDiferenciaEntradas()).isEqualTo(0);
    }

    @Test
    void cerrar_conCajaSinEntradasFisicasInicialCargada_noCalculaEsperadasNiDiferencia() {
        // Sin inicial: sólo se guardan las restantes, sin esperadas ni diferencia.
        Caja cajaVieja = cajaAbierta(7L, "5000", null);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaVieja));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        var respuesta = service.cerrar(USUARIO_ID, List.of(), List.of(), 30, null, null);

        assertThat(respuesta.getEntradasFisicasRestantes()).isEqualTo(30);
        assertThat(respuesta.getEntradasFisicasEsperadas()).isNull();
        assertThat(respuesta.getDiferenciaEntradas()).isNull();
    }

    @Test
    void cerrar_cuentaLasEntradasVendidasPorTipo_ignorandoExtrasYCompraCancelada() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));

        TipoEntrada general = new TipoEntrada();
        general.setNombre("General");
        general.setPrecio(new BigDecimal("15000"));
        general.setTipo(org.example.laserranitaentradas.model.entity.Tipo.ENTRADA);
        TipoEntrada nino = new TipoEntrada();
        nino.setNombre("Niño");
        nino.setPrecio(BigDecimal.ZERO);
        nino.setTipo(org.example.laserranitaentradas.model.entity.Tipo.ENTRADA);
        TipoEntrada almuerzo = new TipoEntrada();
        almuerzo.setNombre("Almuerzo");
        almuerzo.setPrecio(new BigDecimal("8000"));
        almuerzo.setTipo(org.example.laserranitaentradas.model.entity.Tipo.EXTRA);

        CompraDetalle detalleGeneral = new CompraDetalle();
        detalleGeneral.setTipoEntrada(general);
        detalleGeneral.setCantidad(3);
        CompraDetalle detalleNino = new CompraDetalle();
        detalleNino.setTipoEntrada(nino);
        detalleNino.setCantidad(2);
        CompraDetalle detalleAlmuerzo = new CompraDetalle();
        detalleAlmuerzo.setTipoEntrada(almuerzo);
        detalleAlmuerzo.setCantidad(5);

        Compra ventaValida = compraConMontoFormaEstado("50000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA);
        ventaValida.setDetalles(List.of(detalleGeneral, detalleNino, detalleAlmuerzo));

        CompraDetalle detalleGeneralCancelado = new CompraDetalle();
        detalleGeneralCancelado.setTipoEntrada(general);
        detalleGeneralCancelado.setCantidad(10);
        Compra ventaCancelada = compraConMontoFormaEstado("100000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.CANCELADO);
        ventaCancelada.setDetalles(List.of(detalleGeneralCancelado));

        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(ventaValida, ventaCancelada));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        var respuesta = service.cerrar(USUARIO_ID, List.of(conteo(1000, 50)), List.of(), 50, null, null);

        // Sólo ENTRADA con precio > 0: General x3. Niño (precio 0) y Almuerzo (EXTRA) no.
        assertThat(respuesta.getTotalEntradasPagas()).isEqualTo(3);
        assertThat(respuesta.getEntradasVendidasPorTipo()).hasSize(2);
        assertThat(respuesta.getEntradasVendidasPorTipo())
                .anySatisfy(e -> {
                    assertThat(e.getNombreTipo()).isEqualTo("General");
                    assertThat(e.getCantidad()).isEqualTo(3);
                });
    }

    @Test
    void getActual_conVentaEnDolares_exponeHuboVentaDolaresAunqueLaCajaSigaAbierta() {
        // Es un booleano: se ve con la caja abierta.
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(2L)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraDolares("50000", "1200", "50", EstadoCompra.VENDIDO_EN_PUERTA)));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());

        var respuesta = service.getActual(2L);

        assertThat(respuesta.getHuboVentaDolares()).isTrue();
        // Sigue ABIERTA: los montos esperados siguen ocultos, dólares esperado incluido.
        assertThat(respuesta.getDolaresEsperado()).isNull();
    }

    @Test
    void getActual_sinVentaEnDolares_huboVentaDolaresEsFalse() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(2L)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraConMontoFormaEstado("50000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA)));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(ingresoEntradasRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());

        var respuesta = service.getActual(2L);

        assertThat(respuesta.getHuboVentaDolares()).isFalse();
    }

    @Test
    void cerrar_conVentaEnDolares_sinDolaresContado_rechaza() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraDolares("50000", "1200", "60", EstadoCompra.VENDIDO_EN_PUERTA)));

        assertThatThrownBy(() -> service.cerrar(USUARIO_ID, List.of(), List.of(), 50, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cerrar_conVentasEnDolares_sumaLosDolaresRecibidosYRestaElVueltoDelEfectivoEsperado() {
        // En dólares no entran pesos y sale el vuelto: totalVentasEfectivo suma el precio, efectivoEsperado
        // no.
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));

        // Venta en pesos: entran 3000 pesos limpios.
        Compra ventaPesos = compraConMontoFormaEstado("3000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA);
        // Total 1000, entrega 2 dólares a 1000 = 2000, vuelto 1000 pesos.
        Compra ventaDolares = compraDolares("1000", "1000", "2", EstadoCompra.VENDIDO_EN_PUERTA);
        // Cancelada: no debe contar ni para el esperado en pesos ni en dólares.
        Compra ventaCancelada = compraDolares("5000", "1000", "10", EstadoCompra.CANCELADO);

        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(ventaPesos, ventaDolares, ventaCancelada));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        // El boletero contó 3 dólares físicos (1 de más).
        var respuesta = service.cerrar(USUARIO_ID, List.of(), List.of(), 50, null, new BigDecimal("3"));

        assertThat(respuesta.getTotalVentasEfectivo()).isEqualByComparingTo("4000"); // 3000 + 1000, revenue de lista
        assertThat(respuesta.getEfectivoEsperado()).isEqualByComparingTo("7000"); // 5000 + 3000 (pesos) - 1000 (vuelto)
        assertThat(respuesta.getDolaresEsperado()).isEqualByComparingTo("2");
        assertThat(respuesta.getDolaresContado()).isEqualByComparingTo("3");
        assertThat(respuesta.getDiferenciaDolares()).isEqualByComparingTo("1");
    }

    @Test
    void cerrar_cajaSinVentasEnDolares_noExigeNiExponeDolaresContado() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50);
        when(cajaRepository.findAllByUsuarioIdAndFechaCierreIsNull(USUARIO_ID)).thenReturn(List.of(cajaAbierta));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        var respuesta = service.cerrar(USUARIO_ID, List.of(), List.of(), 50, null, null);

        assertThat(respuesta.getHuboVentaDolares()).isFalse();
        assertThat(respuesta.getDolaresContado()).isNull();
        assertThat(respuesta.getDolaresEsperado()).isNull();
        assertThat(respuesta.getDiferenciaDolares()).isNull();
    }

    @Test
    void cerrarComoAdmin_enCajaAjena_laCierraSinChequearDueno() {
        Caja cajaDeOtro = cajaAbierta(7L, "5000", 50);
        cajaDeOtro.setUsuario(usuarioConId(99L));
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaDeOtro));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        var respuesta = service.cerrarComoAdmin(7L, List.of(), List.of(), 30, null, null);

        assertThat(respuesta.getEstado()).isEqualTo("CERRADA");
        assertThat(cajaDeOtro.getUsuario().getId()).isEqualTo(99L);
    }

    @Test
    void cerrarComoAdmin_deCajaYaCerrada_rechaza() {
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, 99L);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));

        assertThatThrownBy(() -> service.cerrarComoAdmin(7L, List.of(), List.of(), 30, null, null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void cerrarComoAdmin_deCajaInexistente_rechaza() {
        when(cajaRepository.findById(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cerrarComoAdmin(7L, List.of(), List.of(), 30, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void corregirCaja_deOtroUsuario_permite() {
        // corregirCaja no valida dueño: el control es de SecurityConfig.
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, 99L);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        var respuesta = service.corregirCaja(7L, List.of(conteo(100, 1)), List.of(), 50, null, null, List.of());

        assertThat(respuesta.getId()).isEqualTo(7L);
    }

    @Test
    void corregirCaja_deCajaTodaviaAbierta_rechaza() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50); // sin fechaCierre
        cajaAbierta.setUsuario(usuarioConId(USUARIO_ID));
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaAbierta));

        assertThatThrownBy(() -> service.corregirCaja(7L, List.of(conteo(100, 1)), List.of(), 50, null, null, List.of()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void corregirCaja_deCajaInexistente_rechaza() {
        when(cajaRepository.findById(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.corregirCaja(7L, List.of(), List.of(), 50, null, null, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void corregirCaja_recalculaMontoContadoYReemplazaLosCierresDePosnet() {
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, USUARIO_ID);
        cajaCerrada.setMontoContado(new BigDecimal("999")); // valor viejo, mal cargado
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        // Corrección: eran 500 billetes de 100 (no 999 como había quedado mal cargado antes).
        var respuesta = service.corregirCaja(7L, List.of(conteo(100, 500)), List.of(), 40, null, null, List.of());

        assertThat(respuesta.getMontoContado()).isEqualByComparingTo("50000");
        verify(cierrePosnetRepository).deleteAllByCajaId(7L);
    }

    @Test
    void reabrir_conCajaCerrada_leSacaLaFechaDeCierreYLaGuarda() {
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, USUARIO_ID);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        Caja resultado = service.reabrir(7L);

        assertThat(resultado.getFechaCierre()).isNull();
        verify(cajaRepository).save(cajaCerrada);
    }

    @Test
    void reabrir_deCajaInexistente_rechaza() {
        when(cajaRepository.findById(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.reabrir(7L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reabrir_deCajaTodaviaAbierta_rechaza() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50); // sin fechaCierre
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaAbierta));

        assertThatThrownBy(() -> service.reabrir(7L)).isInstanceOf(IllegalStateException.class);
        verify(cajaRepository, never()).save(any());
    }

    @Test
    void reabrir_deCajaDeshabilitada_rechaza() {
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, USUARIO_ID);
        cajaCerrada.setHabilitada(false);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));

        assertThatThrownBy(() -> service.reabrir(7L)).isInstanceOf(IllegalStateException.class);
        verify(cajaRepository, never()).save(any());
    }

    @Test
    void deshabilitarCaja_cajaCerradaYHabilitada_marcaHabilitadaEnFalseYDevuelveElDto() {
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, USUARIO_ID);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));

        CajaResponseDTO dto = service.deshabilitarCaja(7L);

        ArgumentCaptor<Caja> captor = ArgumentCaptor.forClass(Caja.class);
        verify(cajaRepository).save(captor.capture());
        assertThat(captor.getValue().getHabilitada()).isFalse();
        assertThat(dto.getHabilitada()).isFalse();
    }

    @Test
    void deshabilitarCaja_cajaTodaviaAbierta_rechaza() {
        Caja cajaAbierta = cajaAbierta(7L, "5000", 50); // sin fechaCierre
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaAbierta));

        assertThatThrownBy(() -> service.deshabilitarCaja(7L)).isInstanceOf(IllegalStateException.class);
        verify(cajaRepository, never()).save(any());
    }

    @Test
    void deshabilitarCaja_cajaYaDeshabilitada_rechaza() {
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, USUARIO_ID);
        cajaCerrada.setHabilitada(false);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));

        assertThatThrownBy(() -> service.deshabilitarCaja(7L)).isInstanceOf(IllegalStateException.class);
        verify(cajaRepository, never()).save(any());
    }

    @Test
    void recerrarConElUltimoConteo_reutilizaElConteoYaGuardadoEnLaCaja() {
        // Caja recién reabierta: fechaCierre null, conteo intacto.
        Caja cajaReabierta = cajaAbierta(7L, "5000", 50);
        cajaReabierta.setUsuario(usuarioConId(USUARIO_ID));
        cajaReabierta.setEntradasFisicasRestantes(40);
        cajaReabierta.getConteoEfectivo().add(new org.example.laserranitaentradas.model.entity.ConteoDenominacion(100, 500));
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaReabierta));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());

        var respuesta = service.recerrarConElUltimoConteo(7L);

        verify(cierrePosnetRepository).deleteAllByCajaId(7L);
        assertThat(respuesta.getEstado()).isEqualTo("CERRADA");
        assertThat(respuesta.getMontoContado()).isEqualByComparingTo("50000");
    }

    @Test
    void recerrarConElUltimoConteo_deCajaInexistente_rechaza() {
        when(cajaRepository.findById(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.recerrarConElUltimoConteo(7L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void recerrarConElUltimoConteo_deCajaYaCerrada_rechaza() {
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, USUARIO_ID);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));

        assertThatThrownBy(() -> service.recerrarConElUltimoConteo(7L)).isInstanceOf(IllegalStateException.class);
        verify(cierrePosnetRepository, never()).deleteAllByCajaId(any());
    }

    @Test
    void getDetalle_deCajaInexistente_rechaza() {
        when(cajaRepository.findById(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getDetalle(7L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void getDetalle_devuelveLaCajaSinImportarQuienLaAbrio() {
        // getDetalle no valida dueño.
        Caja cajaCerrada = cajaCerradaDeUsuario(7L, 99L);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(cajaCerrada));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of());
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());

        var respuesta = service.getDetalle(7L);

        assertThat(respuesta.getId()).isEqualTo(7L);
        assertThat(respuesta.getEstado()).isEqualTo("CERRADA");
    }

    @Test
    void getCajasDelDia_abiertasYCerradas_sinDeshabilitadas() {
        Usuario usuario = new Usuario();
        usuario.setNombre("Marta");
        usuario.setApellido("Gómez");
        Caja cerrada = cajaAbierta(7L, "5000", 10);
        cerrada.setUsuario(usuario);
        cerrada.setDiferencia(new BigDecimal("-200"));
        Caja deshabilitada = cajaAbierta(8L, "5000", 10);
        deshabilitada.setUsuario(usuario);
        deshabilitada.setHabilitada(false);
        java.time.LocalDate dia = java.time.LocalDate.of(2026, 8, 15);
        cerrada.setFechaCierre(dia.atTime(18, 0));
        cerrada.setMontoContado(new BigDecimal("4800"));
        Caja abierta = cajaAbierta(9L, "5000", 10);
        abierta.setUsuario(usuario);
        when(compraRepository.findAllByCajaId(9L)).thenReturn(List.of());
        when(cajaRepository.findAllByFechaAperturaBetweenOrderByFechaAperturaDesc(
                dia.atStartOfDay(), dia.atTime(java.time.LocalTime.MAX))).thenReturn(List.of(cerrada, deshabilitada, abierta));
        Compra venta = compraConMontoFormaEstado("15000", FormaPago.TARJETA, EstadoCompra.VENDIDO_EN_PUERTA);
        venta.setDetalles(List.of());
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(venta));
        when(cierrePosnetRepository.sumMontoPorCaja(List.of(7L, 9L)))
                .thenReturn(List.<Object[]>of(new Object[]{7L, new BigDecimal("500")}));

        var respuesta = service.getCajasDelDia(dia);

        assertThat(respuesta).extracting("id").containsExactly(7L, 9L);
        assertThat(respuesta.get(0)).satisfies(c -> {
            assertThat(c.getEfectivoEnCaja()).isEqualByComparingTo("4800");
            assertThat(c.getTotalVendido()).isEqualByComparingTo("15000");
            assertThat(c.getDiferencia()).isEqualByComparingTo("300");
        });
        assertThat(respuesta.get(1)).satisfies(c -> {
            assertThat(c.getFechaCierre()).isNull();
            assertThat(c.getEfectivoEnCaja()).isEqualByComparingTo("5000");
            assertThat(c.getDiferencia()).isNull();
        });
    }

    @Test
    void getCajasAbiertas_devuelveSoloLasQueSiguenAbiertas_deCualquierUsuario() {
        Usuario usuario1 = new Usuario();
        usuario1.setNombre("Marta");
        usuario1.setApellido("Gómez");
        Caja abierta1 = cajaAbierta(7L, "5000", 10);
        abierta1.setUsuario(usuario1);

        Usuario usuario2 = new Usuario();
        usuario2.setNombre("Juan");
        usuario2.setApellido("Pérez");
        Caja abierta2 = cajaAbierta(8L, "3000", 20);
        abierta2.setUsuario(usuario2);

        when(cajaRepository.findAllByFechaCierreIsNullOrderByFechaAperturaAsc()).thenReturn(List.of(abierta1, abierta2));

        TipoEntrada general = new TipoEntrada();
        general.setNombre("General");
        general.setPrecio(new BigDecimal("10000"));
        general.setTipo(org.example.laserranitaentradas.model.entity.Tipo.ENTRADA);
        CompraDetalle detalle = new CompraDetalle();
        detalle.setTipoEntrada(general);
        detalle.setCantidad(4);

        Compra ventaEfectivo = compraConMontoFormaEstado("40000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA);
        ventaEfectivo.setDetalles(List.of(detalle));
        Compra ventaTarjeta = compraConMontoFormaEstado("15000", FormaPago.TARJETA, EstadoCompra.VENDIDO_EN_PUERTA);
        ventaTarjeta.setDetalles(List.of());
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(ventaEfectivo, ventaTarjeta));
        when(compraRepository.findAllByCajaId(8L)).thenReturn(List.of());

        var retiro = new RetiroCaja();
        retiro.setMonto(new BigDecimal("10000"));
        retiro.setTipo(TipoMovimientoCaja.RETIRO);
        var aporte = new RetiroCaja();
        aporte.setMonto(new BigDecimal("3000"));
        aporte.setTipo(TipoMovimientoCaja.APORTE);
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of(retiro, aporte));

        var respuesta = service.getCajasAbiertas();

        assertThat(respuesta).hasSize(2);
        assertThat(respuesta).anySatisfy(c -> {
            assertThat(c.getUsuarioNombre()).isEqualTo("Marta Gómez");
            assertThat(c.getMontoInicial()).isEqualByComparingTo("5000");
            assertThat(c.getTotalVendido()).isEqualByComparingTo("55000");
            assertThat(c.getTotalEntradasPagas()).isEqualTo(4);
            // 5000 + 40000 en efectivo (la tarjeta no cuenta) - 10000 + 3000
            assertThat(c.getEfectivoEnCaja()).isEqualByComparingTo("38000");
        });
        assertThat(respuesta).anySatisfy(c -> {
            assertThat(c.getUsuarioNombre()).isEqualTo("Juan Pérez");
            assertThat(c.getTotalVendido()).isEqualByComparingTo("0");
            assertThat(c.getTotalEntradasPagas()).isEqualTo(0);
            assertThat(c.getEfectivoEnCaja()).isEqualByComparingTo("3000");
        });
    }

    @Test
    void corregirCaja_traspasaMontoEntreFormasDePagoYRecalculaLaDiferenciaDeEfectivo() {
        Caja caja = cajaCerradaDeUsuario(7L, USUARIO_ID);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(caja));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraConMontoFormaEstado("58600", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA),
                compraConMontoFormaEstado("10000", FormaPago.TARJETA, EstadoCompra.VENDIDO_EN_PUERTA)));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of(cierrePosnet(FormaPago.TARJETA, "10000")));

        List<AjusteCaja> guardados = new ArrayList<>();
        when(ajusteCajaRepository.save(any(AjusteCaja.class))).thenAnswer(inv -> {
            AjusteCaja a = inv.getArgument(0);
            guardados.add(a);
            return a;
        });
        when(ajusteCajaRepository.findAllByCajaIdOrderByFechaAsc(any())).thenAnswer(inv -> List.copyOf(guardados));

        // La cajera cobró una venta de 10000 en efectivo pero tocó "tarjeta": traspaso TARJETA -> EFECTIVO.
        AjusteCajaRequestDTO req = new AjusteCajaRequestDTO();
        req.setFormaOrigen(FormaPago.TARJETA);
        req.setFormaDestino(FormaPago.EFECTIVO_BOLETERIA);
        req.setMonto(new BigDecimal("10000"));
        req.setCantidadVentas(1);
        req.setDetalle("1x Pase General");

        // contó 68600 de verdad en el cajón (686 billetes de 100).
        var respuesta = service.corregirCaja(7L, List.of(conteo(100, 686)), List.of(), 40, null, null, List.of(req));

        // esperado efectivo = 5000 (inicial) + 58600 (ventas efectivo) + 10000 (ajuste entrante) = 73600
        assertThat(caja.getMontoEsperado()).isEqualByComparingTo("73600");
        // contado 68600 - esperado 73600 = -5000 (ahora falta, antes cerraba)
        assertThat(caja.getDiferencia()).isEqualByComparingTo("-5000");
        // Tarjeta: 10000 vendido − 10000 traspasado = 0, contra 10000 de cierre: sobran 10000.
        assertThat(respuesta.getTotalVentasTarjeta()).isEqualByComparingTo("0");
        assertThat(respuesta.getDiferenciaTarjeta()).isEqualByComparingTo("10000");
        assertThat(respuesta.getAjustes()).hasSize(1);
        assertThat(respuesta.getAjustes().get(0).getFormaOrigen()).isEqualTo(FormaPago.TARJETA);
        assertThat(respuesta.getAjustes().get(0).getFormaDestino()).isEqualTo(FormaPago.EFECTIVO_BOLETERIA);
    }

    @Test
    void corregirCaja_agregarVentasRecalculaElUsoDeEntradas() {
        Caja caja = cajaCerradaDeUsuario(7L, USUARIO_ID);
        caja.setMontoContado(new BigDecimal("50000"));
        caja.setEntradasFisicasInicial(100);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(caja));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of()); // base de entradas = 0
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());

        TipoEntrada general = new TipoEntrada();
        general.setId(1L);
        general.setNombre("General");
        general.setTipo(Tipo.ENTRADA);
        general.setPrecio(new BigDecimal("34300"));
        general.setEntregaEntrada(true);
        when(tipoEntradaService.getAll()).thenReturn(List.of(general));

        List<AjusteCaja> guardados = new ArrayList<>();
        when(ajusteCajaRepository.save(any(AjusteCaja.class))).thenAnswer(inv -> {
            guardados.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        when(ajusteCajaRepository.findAllByCajaIdOrderByFechaAsc(any())).thenAnswer(inv -> List.copyOf(guardados));

        // Agregar 2 ventas de "3x General" a efectivo → +6 pases que entregan entrada.
        AjusteCajaRequestDTO req = new AjusteCajaRequestDTO();
        req.setFormaDestino(FormaPago.EFECTIVO_BOLETERIA);
        req.setMonto(new BigDecimal("200000"));
        req.setCantidadVentas(2);
        req.setDetalle("3x General");
        req.setLineas(Map.of(1L, 3));

        // El boletero contó 30 entradas todavía en el talonario.
        var respuesta = service.corregirCaja(7L, List.of(conteo(100, 500)), List.of(), 30, null, null, List.of(req));

        // esperadas que queden = 100 (inicial) − 6 (entregadas por el ajuste) = 94
        assertThat(respuesta.getEntradasFisicasEsperadas()).isEqualTo(94);
        assertThat(respuesta.getDiferenciaEntradas()).isEqualTo(30 - 94);   // restantes − esperadas
        assertThat(respuesta.getTotalEntradasPagas()).isEqualTo(6);
        assertThat(respuesta.getEntradasVendidasPorTipo())
                .anySatisfy(e -> {
                    assertThat(e.getNombreTipo()).isEqualTo("General");
                    assertThat(e.getCantidad()).isEqualTo(6);
                });
    }

    @Test
    void corregirCaja_soloDestino_agregaMontoAlEsperadoDeEsaForma() {
        Caja caja = cajaCerradaDeUsuario(7L, USUARIO_ID);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(caja));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraConMontoFormaEstado("50000", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA)));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());

        List<AjusteCaja> guardados = new ArrayList<>();
        when(ajusteCajaRepository.save(any(AjusteCaja.class))).thenAnswer(inv -> {
            AjusteCaja a = inv.getArgument(0);
            guardados.add(a);
            return a;
        });
        when(ajusteCajaRepository.findAllByCajaIdOrderByFechaAsc(any())).thenAnswer(inv -> List.copyOf(guardados));

        // Se cobraron 10000 en efectivo que la cajera nunca registró: agregar 10000 a EFECTIVO.
        AjusteCajaRequestDTO req = new AjusteCajaRequestDTO();
        req.setFormaOrigen(null);
        req.setFormaDestino(FormaPago.EFECTIVO_BOLETERIA);
        req.setMonto(new BigDecimal("10000"));
        req.setDetalle("cobro sin registrar");

        // contó 60000 de verdad (600 billetes de 100).
        var respuesta = service.corregirCaja(7L, List.of(conteo(100, 600)), List.of(), 0, null, null, List.of(req));

        // 5000 inicial + 50000 venta + 10000 agregado = 65000; contado 60000: −5000.
        assertThat(caja.getMontoEsperado()).isEqualByComparingTo("65000");
        assertThat(caja.getDiferencia()).isEqualByComparingTo("-5000");
        assertThat(respuesta.getAjustes().get(0).getFormaOrigen()).isNull();
        assertThat(respuesta.getAjustes().get(0).getFormaDestino()).isEqualTo(FormaPago.EFECTIVO_BOLETERIA);
    }

    @Test
    void corregirCaja_ajusteSinNingunaForma_rechaza() {
        Caja caja = cajaCerradaDeUsuario(7L, USUARIO_ID);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(caja));

        AjusteCajaRequestDTO req = new AjusteCajaRequestDTO();
        req.setMonto(new BigDecimal("500"));

        assertThatThrownBy(() -> service.corregirCaja(7L, List.of(conteo(100, 10)), List.of(), 0, null, null, List.of(req)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(ajusteCajaRepository, never()).save(any());
    }

    @Test
    void corregirCaja_ajusteConMismaFormaDeOrigenYDestino_rechaza() {
        Caja caja = cajaCerradaDeUsuario(7L, USUARIO_ID);
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(caja));

        AjusteCajaRequestDTO req = new AjusteCajaRequestDTO();
        req.setFormaOrigen(FormaPago.TARJETA);
        req.setFormaDestino(FormaPago.TARJETA);
        req.setMonto(new BigDecimal("500"));

        assertThatThrownBy(() -> service.corregirCaja(7L, List.of(conteo(100, 10)), List.of(), 0, null, null, List.of(req)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(ajusteCajaRepository, never()).save(any());
    }

    @Test
    void corregirCaja_conAjusteSobreCajaTodaviaAbierta_rechaza() {
        Caja caja = cajaAbierta(7L, "5000", 50); // sin fechaCierre
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(caja));

        AjusteCajaRequestDTO req = new AjusteCajaRequestDTO();
        req.setFormaOrigen(FormaPago.TARJETA);
        req.setFormaDestino(FormaPago.EFECTIVO_BOLETERIA);
        req.setMonto(new BigDecimal("500"));

        assertThatThrownBy(() -> service.corregirCaja(7L, List.of(conteo(100, 10)), List.of(), 0, null, null, List.of(req)))
                .isInstanceOf(IllegalStateException.class);
        verify(ajusteCajaRepository, never()).save(any());
    }

    @Test
    void eliminarAjuste_borraLaFilaYVuelveLaDiferenciaAlEstadoOriginal() {
        Caja caja = cajaCerradaDeUsuario(7L, USUARIO_ID);
        caja.setMontoContado(new BigDecimal("68600"));
        when(cajaRepository.findById(7L)).thenReturn(Optional.of(caja));
        when(cajaRepository.save(any(Caja.class))).thenAnswer(inv -> inv.getArgument(0));
        when(compraRepository.findAllByCajaId(7L)).thenReturn(List.of(
                compraConMontoFormaEstado("68600", FormaPago.EFECTIVO_BOLETERIA, EstadoCompra.VENDIDO_EN_PUERTA)));
        when(retiroCajaRepository.findAllByCajaIdOrderByFechaAsc(7L)).thenReturn(List.of());
        when(cierrePosnetRepository.findAllByCajaIdOrderByIdAsc(7L)).thenReturn(List.of());

        AjusteCaja ajuste = AjusteCaja.builder()
                .id(3L).caja(caja)
                .formaOrigen(FormaPago.EFECTIVO_BOLETERIA).formaDestino(FormaPago.TARJETA)
                .monto(new BigDecimal("10000")).cantidadVentas(1)
                .comprasMovidas(new ArrayList<>())
                .build();
        List<AjusteCaja> guardados = new ArrayList<>(List.of(ajuste));
        when(ajusteCajaRepository.findByIdAndCajaId(3L, 7L)).thenReturn(Optional.of(ajuste));
        doAnswer(inv -> { guardados.remove(inv.getArgument(0)); return null; })
                .when(ajusteCajaRepository).delete(any(AjusteCaja.class));
        when(ajusteCajaRepository.findAllByCajaIdOrderByFechaAsc(any())).thenAnswer(inv -> List.copyOf(guardados));

        var respuesta = service.eliminarAjuste(7L, 3L);

        // Sin el ajuste borrado: esperado = 5000 + 68600 = 73600; diferencia −5000.
        assertThat(caja.getMontoEsperado()).isEqualByComparingTo("73600");
        assertThat(caja.getDiferencia()).isEqualByComparingTo("-5000");
        assertThat(respuesta.getAjustes()).isEmpty();
        verify(ajusteCajaRepository).delete(ajuste);
    }

    private Usuario usuarioConId(Long id) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        return usuario;
    }

    private Caja cajaCerradaDeUsuario(Long id, Long usuarioId) {
        Caja caja = cajaAbierta(id, "5000", 50);
        caja.setUsuario(usuarioConId(usuarioId));
        caja.setFechaCierre(java.time.LocalDateTime.now());
        return caja;
    }

    private Caja cajaAbierta(Long id, String montoInicial, Integer entradasFisicasInicial) {
        Caja caja = new Caja();
        caja.setId(id);
        caja.setMontoInicial(new BigDecimal(montoInicial));
        caja.setEntradasFisicasInicial(entradasFisicasInicial);
        caja.setFechaApertura(LocalDateTime.now()); // para que cuente como "de hoy" (ver getCajaOperativaHoy)
        // Nunca null en la entidad real: toDto lo usa para las anticipadas validadas.
        caja.setUsuario(usuarioConId(1L));
        return caja;
    }

    private ConteoDenominacionDTO conteo(int denominacion, int cantidad) {
        ConteoDenominacionDTO dto = new ConteoDenominacionDTO();
        dto.setDenominacion(denominacion);
        dto.setCantidad(cantidad);
        return dto;
    }

    private CierrePosnetRequestDTO cierreRequest(FormaPago formaPago, String monto) {
        CierrePosnetRequestDTO dto = new CierrePosnetRequestDTO();
        dto.setFormaPago(formaPago);
        dto.setMonto(new BigDecimal(monto));
        return dto;
    }

    private CierrePosnet cierrePosnet(FormaPago formaPago, String monto) {
        return CierrePosnet.builder().formaPago(formaPago).monto(new BigDecimal(monto)).build();
    }

    private Compra compraConMontoFormaEstado(String monto, FormaPago formaPago, EstadoCompra estado) {
        Compra compra = new Compra();
        compra.setMontoTotal(new BigDecimal(monto));
        compra.setFormaPago(formaPago);
        compra.setEstado(estado);
        compra.setDetalles(List.of());
        compra.setFechaCreacion(java.time.LocalDateTime.now());
        return compra;
    }

    /** Venta en efectivo pagada en dólares: sigue siendo EFECTIVO_BOLETERIA, sólo cambia la moneda física. */
    private Compra compraDolares(String monto, String cotizacion, String dolaresRecibidos, EstadoCompra estado) {
        Compra compra = compraConMontoFormaEstado(monto, FormaPago.EFECTIVO_BOLETERIA, estado);
        compra.setCotizacionDolar(new BigDecimal(cotizacion));
        compra.setDolaresRecibidos(new BigDecimal(dolaresRecibidos));
        return compra;
    }
}
