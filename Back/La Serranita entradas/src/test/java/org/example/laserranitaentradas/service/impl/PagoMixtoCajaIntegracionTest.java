package org.example.laserranitaentradas.service.impl;

import org.example.laserranitaentradas.model.entity.*;
import org.example.laserranitaentradas.repository.*;
import org.example.laserranitaentradas.model.dto.FacturadoDTO;
import org.example.laserranitaentradas.service.CajaService;
import org.example.laserranitaentradas.service.factura.VentasFacturasService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Diferencia de posnet y falta de facturar con pagos mixtos: son consultas, hace falta la base. */
@SpringBootTest
@Transactional
class PagoMixtoCajaIntegracionTest {

    @Autowired private CajaService cajaService;
    @Autowired private VentasFacturasService ventasFacturasService;
    @Autowired private CajaRepository cajaRepository;
    @Autowired private CompraRepository compraRepository;
    @Autowired private FacturaRepository facturaRepository;
    @Autowired private CierrePosnetRepository cierrePosnetRepository;
    @Autowired private UsuarioRepository usuarioRepository;

    private Caja caja;
    private int codigo;

    @BeforeEach
    void caja() {
        caja = nuevaCaja(LocalDateTime.of(2030, 1, 10, 9, 0));
    }

    private Caja nuevaCaja(LocalDateTime apertura) {
        return cajaRepository.save(Caja.builder().usuario(usuarioRepository.findAll().get(0))
                .fechaApertura(apertura).fechaCierre(apertura.plusHours(8)).montoInicial(BigDecimal.ZERO).build());
    }

    private Compra venta(Caja en, String total, FormaPago forma, FormaPago secundaria, String parteSecundaria) {
        return compraRepository.save(Compra.builder().codigoReserva("MIX-" + codigo++).caja(en)
                .estado(EstadoCompra.VENDIDO_EN_PUERTA).fechaValidacion(en.getFechaApertura().plusHours(1)).formaPago(forma).montoTotal(new BigDecimal(total))
                .formaPagoSecundaria(secundaria).detalles(new java.util.ArrayList<>())
                .montoFormaPagoSecundaria(parteSecundaria == null ? null : new BigDecimal(parteSecundaria)).build());
    }

    private int numero = 1;

    private void factura(Compra compra, int tipo, EstadoFactura estado) {
        facturaRepository.save(Factura.builder().compra(compra).tipoComprobante(tipo).estado(estado).puntoVenta(1)
                .destino(DestinoFactura.IMPRIMIR).importeTotal(compra == null ? new BigDecimal("5000") : compra.getMontoTotal())
                .numero(estado == EstadoFactura.EMITIDA ? (long) numero++ : null).fechaEmision(caja.getFechaApertura().toLocalDate())
                .importeNeto(BigDecimal.ONE).importeIva(BigDecimal.ONE).concepto(1).build());
    }

    private BigDecimal falta(Caja de) {
        return cajaService.faltaFacturarPorCaja(List.of(de)).getOrDefault(de.getId(), BigDecimal.ZERO);
    }

    @Test
    void laDiferenciaDePosnetCuentaSoloLaParteDeTarjetaOQr() {
        venta(caja, "255500", FormaPago.TARJETA, null, null);
        venta(caja, "73000", FormaPago.EFECTIVO_BOLETERIA, FormaPago.MERCADO_PAGO_QR, "51000");
        venta(caja, "40000", FormaPago.TARJETA, FormaPago.EFECTIVO_BOLETERIA, "10000");
        venta(caja, "20000", FormaPago.TARJETA, FormaPago.TARJETA, "5000");
        venta(caja, "99000", FormaPago.EFECTIVO_BOLETERIA, null, null);
        cierrePosnetRepository.save(CierrePosnet.builder().caja(caja).monto(new BigDecimal("356500"))
                .fecha(caja.getFechaCierre()).build());

        assertThat(cajaService.diferenciaPosnetPorCaja(List.of(caja.getId())).get(caja.getId())).isEqualByComparingTo("0");
    }

    @Test
    void faltaFacturarNoSumaElEfectivoDelMixto() {
        factura(venta(caja, "255500", FormaPago.TARJETA, null, null), 6, EstadoFactura.EMITIDA);
        Compra mixta = venta(caja, "73000", FormaPago.EFECTIVO_BOLETERIA, FormaPago.MERCADO_PAGO_QR, "51000");

        assertThat(falta(caja)).isEqualByComparingTo("51000");

        factura(mixta, 6, EstadoFactura.PENDIENTE);
        assertThat(falta(caja)).isEqualByComparingTo("0");
    }

    @Test
    void unaNotaDeCreditoVuelveADejarFalta_yLasAnuladasNoCuentan() {
        Compra venta = venta(caja, "30000", FormaPago.TARJETA, null, null);
        factura(venta, 6, EstadoFactura.EMITIDA);
        factura(venta, 8, EstadoFactura.EMITIDA);
        factura(venta, 6, EstadoFactura.ANULADA);

        assertThat(falta(caja)).isEqualByComparingTo("30000");
    }

    @Test
    void facturadoDelPeriodo_porOrigenYConLasVentasSinFactura() {
        factura(venta(caja, "100000", FormaPago.TARJETA, null, null), 6, EstadoFactura.EMITIDA);
        factura(venta(caja, "40000", FormaPago.EFECTIVO_BOLETERIA, null, null), 6, EstadoFactura.EMITIDA);
        Compra mixta = venta(caja, "73000", FormaPago.EFECTIVO_BOLETERIA, FormaPago.MERCADO_PAGO_QR, "51000");
        venta(caja, "9000", FormaPago.EFECTIVO_BOLETERIA, null, null);
        Compra anulada = venta(caja, "30000", FormaPago.MERCADO_PAGO_QR, null, null);
        factura(anulada, 6, EstadoFactura.EMITIDA);
        facturaRepository.findAll().stream().filter(f -> f.getCompra() == anulada).forEach(f -> f.setAnulacionPedida(true));
        factura(anulada, 8, EstadoFactura.EMITIDA);
        factura(null, 6, EstadoFactura.EMITIDA);
        venta(nuevaCaja(LocalDateTime.of(2030, 1, 11, 9, 0)), "1000", FormaPago.TARJETA, null, null);

        LocalDate dia = LocalDate.of(2030, 1, 10);
        FacturadoDTO f = ventasFacturasService.facturado(dia, dia);

        assertThat(f.boleteria().cantidad()).isEqualTo(3);
        assertThat(f.boleteria().total()).isEqualByComparingTo("140000");
        assertThat(f.manual().total()).isEqualByComparingTo("5000");
        assertThat(f.online().cantidad()).isZero();
        assertThat(f.cantidadNotasCredito()).isEqualTo(1);
        assertThat(f.cobradoPosnet()).isEqualByComparingTo("181000");
        assertThat(f.cobradoEfectivo()).isEqualByComparingTo("71000");
        assertThat(f.efectivoFacturado()).isEqualByComparingTo("40000");
        assertThat(f.sinFacturar()).extracting(FacturadoDTO.VentaSinFactura::compraId)
                .containsExactlyInAnyOrder(mixta.getId(), anulada.getId());
        assertThat(f.sinFacturar()).filteredOn(v -> v.compraId().equals(mixta.getId())).singleElement()
                .satisfies(v -> assertThat(v.monto()).isEqualByComparingTo("51000"));
    }

    private Boolean vistoEnHoy() {
        return cajaService.getCajasDelDia(caja.getFechaApertura().toLocalDate()).stream()
                .filter(c -> c.getId().equals(caja.getId())).findFirst().orElseThrow().getFaltaFacturarVisto();
    }

    @Test
    void faltaFacturarVisto_seApagaHastaQueCambieElMonto() {
        factura(venta(caja, "10000", FormaPago.TARJETA, null, null), 6, EstadoFactura.EMITIDA);
        venta(caja, "30000", FormaPago.TARJETA, null, null);
        assertThat(vistoEnHoy()).isFalse();

        cajaService.marcarFaltaFacturarVisto(caja.getId(), true);
        assertThat(vistoEnHoy()).isTrue();

        venta(caja, "5000", FormaPago.MERCADO_PAGO_QR, null, null);
        assertThat(vistoEnHoy()).isFalse();

        cajaService.marcarFaltaFacturarVisto(caja.getId(), true);
        cajaService.marcarFaltaFacturarVisto(caja.getId(), false);
        assertThat(vistoEnHoy()).isFalse();
    }

    @Test
    void lasCajasDeAntesDeEmpezarAFacturarNoSeMarcan() {
        Caja vieja = nuevaCaja(LocalDateTime.of(2029, 1, 10, 9, 0));
        venta(vieja, "30000", FormaPago.TARJETA, null, null);
        assertThat(falta(vieja)).isEqualByComparingTo("0");

        factura(venta(caja, "10000", FormaPago.TARJETA, null, null), 6, EstadoFactura.EMITIDA);
        assertThat(falta(vieja)).isEqualByComparingTo("0");
    }
}
