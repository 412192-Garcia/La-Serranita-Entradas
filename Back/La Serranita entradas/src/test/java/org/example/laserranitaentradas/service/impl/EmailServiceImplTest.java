package org.example.laserranitaentradas.service.impl;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.example.laserranitaentradas.model.entity.Compra;
import org.example.laserranitaentradas.model.entity.EstadoCompra;
import org.example.laserranitaentradas.repository.CompraRepository;
import org.example.laserranitaentradas.service.RechazoOperacionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Los envíos son @Async y nadie mira: si fallan, tienen que quedar en rechazos. */
@ExtendWith(MockitoExtension.class)
class EmailServiceImplTest {

    @Mock private JavaMailSender mailSender;
    @Mock private CompraRepository compraRepository;
    @Mock private RechazoOperacionService rechazoService;
    @Mock private org.example.laserranitaentradas.repository.FacturaRepository facturaRepository;
    @Mock private org.example.laserranitaentradas.service.factura.ComprobanteFacturaService comprobanteFacturaService;
    @Mock private org.example.laserranitaentradas.service.factura.FacturaPdfGenerator facturaPdfGenerator;
    @Mock private CasillaFacturas casillaFacturas;

    private EmailServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new EmailServiceImpl(mailSender, compraRepository, rechazoService,
                facturaRepository, comprobanteFacturaService, facturaPdfGenerator, casillaFacturas,
                new org.example.laserranitaentradas.monitoreo.EstadoMails());
        // lenient: sólo los tests de factura usan la casilla de facturas.
        org.mockito.Mockito.lenient().when(casillaFacturas.sender()).thenReturn(mailSender);
        org.mockito.Mockito.lenient().when(casillaFacturas.direccion()).thenReturn("facturas@laserranita.com");
        // Sin contexto de Spring no hay @Value: sin esto setFrom(null) tira NPE.
        ReflectionTestUtils.setField(service, "remitente", "no-reply@laserranita.com");
        ReflectionTestUtils.setField(service, "esperasReintentoMs", new long[]{0, 0});
    }

    @Test
    void servidorCortaLaConexion_reintentaYElMailSale() {
        Compra compra = Compra.builder().id(42L).codigoReserva("260820-1").contactEmail("cliente@mail.com")
                .montoTotal(BigDecimal.TEN).estado(EstadoCompra.APROBADO).fechaVisita(LocalDate.now()).build();
        when(compraRepository.findById(42L)).thenReturn(Optional.of(compra));
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
        doThrow(new MailSendException("[EOF]")).doNothing().when(mailSender).send(any(MimeMessage.class));

        service.enviarComprobanteCompra(42L);

        verify(mailSender, org.mockito.Mockito.times(2)).send(any(MimeMessage.class));
        verifyNoInteractions(rechazoService);
    }

    @Test
    void direccionRechazadaConUn5xx_noReintenta() throws Exception {
        Compra compra = Compra.builder().id(42L).codigoReserva("260820-1").contactEmail("cliente@mail.com")
                .montoTotal(BigDecimal.TEN).estado(EstadoCompra.APROBADO).fechaVisita(LocalDate.now()).build();
        when(compraRepository.findById(42L)).thenReturn(Optional.of(compra));
        MimeMessage mensaje = new MimeMessage((Session) null);
        when(mailSender.createMimeMessage()).thenReturn(mensaje);
        var rechazo = new org.eclipse.angus.mail.smtp.SMTPAddressFailedException(
                new jakarta.mail.internet.InternetAddress("cliente@mail.com"), "RCPT TO", 550, "user unknown");
        doThrow(new MailSendException(Map.of(mensaje, rechazo))).when(mailSender).send(any(MimeMessage.class));

        service.enviarComprobanteCompra(42L);

        verify(mailSender, org.mockito.Mockito.times(1)).send(any(MimeMessage.class));
        verify(rechazoService).registrar(eq("COMPROBANTE_EMAIL"), any(), any(), isNull());
    }

    @Test
    void enviarComprobanteCompra_fallaElEnvio_registraRechazoParaElAdmin() {
        Compra compra = Compra.builder()
                .id(42L)
                .codigoReserva("260820-1")
                .contactEmail("cliente@mail.com")
                .montoTotal(BigDecimal.TEN)
                .estado(EstadoCompra.APROBADO)
                .fechaVisita(LocalDate.now())
                .build();
        when(compraRepository.findById(42L)).thenReturn(Optional.of(compra));
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
        doThrow(new MailSendException("SMTP caído")).when(mailSender).send(any(MimeMessage.class));

        service.enviarComprobanteCompra(42L);

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<String> motivoCaptor = ArgumentCaptor.forClass(String.class);
        verify(rechazoService).registrar(eq("COMPROBANTE_EMAIL"), payloadCaptor.capture(), motivoCaptor.capture(), isNull());

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) payloadCaptor.getValue();
        assertThat(payload).containsEntry("compraId", 42L);
        assertThat(payload).containsEntry("codigoReserva", "260820-1");
        assertThat(payload).containsEntry("email", "cliente@mail.com");
        assertThat(payload).containsEntry("tipoEmail", "comprobante de compra");
        assertThat(motivoCaptor.getValue()).contains("comprobante de compra");
    }

    @Test
    void enviarComprobanteCompra_envioExitoso_noRegistraNadaParaElAdmin() {
        Compra compra = Compra.builder()
                .id(42L)
                .codigoReserva("260820-1")
                .contactEmail("cliente@mail.com")
                .montoTotal(BigDecimal.TEN)
                .estado(EstadoCompra.APROBADO)
                .fechaVisita(LocalDate.now())
                .build();
        when(compraRepository.findById(42L)).thenReturn(Optional.of(compra));
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));

        service.enviarComprobanteCompra(42L);

        verifyNoInteractions(rechazoService);
    }

    @Test
    void comprobanteConFactura_unSoloMailConElPdfAdjuntoYLaFacturaQuedaEnviada() throws Exception {
        Compra compra = Compra.builder()
                .id(42L)
                .codigoReserva("260820-1")
                .contactEmail("cliente@mail.com")
                .montoTotal(BigDecimal.TEN)
                .estado(EstadoCompra.APROBADO)
                .fechaVisita(LocalDate.now())
                .build();
        when(compraRepository.findById(42L)).thenReturn(Optional.of(compra));
        when(comprobanteFacturaService.armar(5L)).thenReturn(comprobante());
        when(facturaPdfGenerator.generar(any())).thenReturn("%PDF-1.4".getBytes());
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));

        service.enviarComprobanteCompraConFactura(42L, 5L);

        org.mockito.ArgumentCaptor<MimeMessage> captor = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, org.mockito.Mockito.times(1)).send(captor.capture());
        MimeMessage m = captor.getValue();
        m.saveChanges();
        assertThat(m.getSubject()).contains("Compra confirmada");
        java.io.ByteArrayOutputStream crudo = new java.io.ByteArrayOutputStream();
        m.writeTo(crudo);
        assertThat(crudo.toString()).contains("Factura-B-0037-00000021.pdf");
        verify(facturaRepository).marcarMailEnviadoA(eq(5L), eq("cliente@mail.com"), any());
    }

    @Test
    void enviarAvisoRegalo_fallaElEnvio_registraRechazoConElDestinatarioDelRegalo() {
        Compra compra = Compra.builder()
                .id(7L)
                .codigoReserva("REGALO-3")
                .receptorEmail("regalo@mail.com")
                .receptorNombre("Ana")
                .receptorDni("11111111")
                .montoTotal(BigDecimal.TEN)
                .estado(EstadoCompra.APROBADO)
                .fechaVisita(null)
                .build();
        when(compraRepository.findById(7L)).thenReturn(Optional.of(compra));
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
        doThrow(new MailSendException("SMTP caído")).when(mailSender).send(any(MimeMessage.class));

        service.enviarAvisoRegalo(7L);

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(rechazoService).registrar(eq("COMPROBANTE_EMAIL"), payloadCaptor.capture(), any(), isNull());

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) payloadCaptor.getValue();
        assertThat(payload).containsEntry("email", "regalo@mail.com");
        assertThat(payload).containsEntry("tipoEmail", "aviso de regalo");
    }

    @Test
    void enviarComprobanteCompra_sinEmailDeContacto_noIntentaEnviarNiRegistrarNada() {
        Compra compra = Compra.builder()
                .id(1L)
                .codigoReserva("REGALO-1")
                .contactEmail(null)
                .montoTotal(BigDecimal.TEN)
                .estado(EstadoCompra.APROBADO)
                .build();
        when(compraRepository.findById(1L)).thenReturn(Optional.of(compra));

        service.enviarComprobanteCompra(1L);

        verifyNoInteractions(rechazoService);
        verifyNoInteractions(mailSender);
    }

    @Test
    void reservaGeneradaSinFecha_mandaElComprobanteDeReservaYNoElDeRegalo() throws Exception {
        Compra compra = Compra.builder()
                .id(3L)
                .codigoReserva("RESERVA-4")
                .contactEmail("titular@mail.com")
                .cliente(org.example.laserranitaentradas.model.entity.Cliente.builder()
                        .nombre("Juan").apellido("Pérez").dni("30111222").build())
                .montoTotal(BigDecimal.ZERO)
                .estado(EstadoCompra.APROBADO)
                .formaPago(org.example.laserranitaentradas.model.entity.FormaPago.RESERVA_ADMIN)
                .fechaVisita(null)
                .build();
        when(compraRepository.findById(3L)).thenReturn(Optional.of(compra));
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));

        service.enviarComprobanteCompra(3L);

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        MimeMessage m = captor.getValue();
        m.saveChanges();
        assertThat(m.getSubject()).contains("Reserva confirmada").doesNotContain("regalo");
        String html = textoHtml(m);
        assertThat(html).contains("Reserva confirmada").contains("Cualquier día").contains("Juan Pérez")
                .doesNotContain("REGALO ENVIADO").doesNotContain("Pago confirmado");
    }

    /** El HTML del mail, buscándolo dentro de las partes que arma MimeMessageHelper. */
    private static String textoHtml(jakarta.mail.Part parte) throws Exception {
        if (parte.isMimeType("text/html")) return (String) parte.getContent();
        if (parte.getContent() instanceof jakarta.mail.Multipart multi) {
            for (int i = 0; i < multi.getCount(); i++) {
                String html = textoHtml(multi.getBodyPart(i));
                if (html != null) return html;
            }
        }
        return null;
    }

    // ---------- Factura ----------

    private org.example.laserranitaentradas.service.factura.ComprobanteFactura comprobante() {
        return new org.example.laserranitaentradas.service.factura.ComprobanteFactura(
                "PARQUE", "RUTA 5", "20409378472", "1", "30/11/2020", 37, 21L, java.time.LocalDate.now(),
                "260930-6", java.util.List.of(), new java.math.BigDecimal("2500"), new java.math.BigDecimal("433.88"),
                "86390938715788", java.time.LocalDate.now().plusDays(10), "https://www.afip.gob.ar/fe/qr/?p=x", 6, null);
    }

    private org.example.laserranitaentradas.model.entity.Factura facturaMail() {
        return org.example.laserranitaentradas.model.entity.Factura.builder()
                .id(5L).email("cliente@mail.com")
                .compra(Compra.builder().id(9L).build())
                .build();
    }

    @Test
    void enviarFactura_mandaElPdfAdjuntoYMarcaElEnvio() throws Exception {
        var factura = facturaMail();
        when(facturaRepository.findById(5L)).thenReturn(Optional.of(factura));
        when(comprobanteFacturaService.armar(5L)).thenReturn(comprobante());
        when(facturaPdfGenerator.generar(any())).thenReturn("%PDF-1.4".getBytes());
        when(mailSender.createMimeMessage()).thenReturn(new jakarta.mail.internet.MimeMessage((jakarta.mail.Session) null));

        service.enviarFactura(5L);

        org.mockito.ArgumentCaptor<jakarta.mail.internet.MimeMessage> captor =
                org.mockito.ArgumentCaptor.forClass(jakarta.mail.internet.MimeMessage.class);
        verify(mailSender).send(captor.capture());
        assertThat(captor.getValue().getSubject()).contains("0037-00000021");
        verify(facturaRepository).marcarMailEnviado(eq(5L), any());
        verify(rechazoService, never()).registrar(any(), any(), any(), any());
    }

    @Test
    void enviarFacturaA_otroEmail_loMandaAEseYGuardaEmailYHoraJuntos() throws Exception {
        when(facturaRepository.findById(5L)).thenReturn(Optional.of(facturaMail()));
        when(comprobanteFacturaService.armar(5L)).thenReturn(comprobante());
        when(facturaPdfGenerator.generar(any())).thenReturn("%PDF-1.4".getBytes());
        when(mailSender.createMimeMessage()).thenReturn(new jakarta.mail.internet.MimeMessage((jakarta.mail.Session) null));

        service.enviarFacturaA(5L, " otro@mail.com ");

        org.mockito.ArgumentCaptor<jakarta.mail.internet.MimeMessage> captor =
                org.mockito.ArgumentCaptor.forClass(jakarta.mail.internet.MimeMessage.class);
        verify(mailSender).send(captor.capture());
        assertThat(captor.getValue().getAllRecipients()[0].toString()).isEqualTo("otro@mail.com");
        // Sale de la casilla de facturas, no de la general (reservas).
        assertThat(captor.getValue().getFrom()[0].toString()).contains("facturas@laserranita.com");
        verify(facturaRepository).marcarMailEnviadoA(eq(5L), eq("otro@mail.com"), any());
        verify(facturaRepository, never()).marcarMailEnviado(any(), any());
    }

    @Test
    void enviarFacturaA_siFallaElEnvio_noCambiaElEmailGuardado() {
        when(facturaRepository.findById(5L)).thenReturn(Optional.of(facturaMail()));
        when(comprobanteFacturaService.armar(5L)).thenReturn(comprobante());
        when(facturaPdfGenerator.generar(any())).thenReturn("%PDF-1.4".getBytes());
        when(mailSender.createMimeMessage()).thenReturn(new jakarta.mail.internet.MimeMessage((jakarta.mail.Session) null));
        org.mockito.Mockito.doThrow(new org.springframework.mail.MailSendException("SMTP caído"))
                .when(mailSender).send(any(jakarta.mail.internet.MimeMessage.class));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.enviarFacturaA(5L, "otro@mail.com"))
                .isInstanceOf(org.springframework.mail.MailSendException.class);
        verify(facturaRepository, never()).marcarMailEnviadoA(any(), any(), any());
    }

    @Test
    void enviarFactura_ventaCanceladaMientrasTanto_noLaManda() {
        var factura = facturaMail();
        factura.setAnulacionPedida(true);
        when(facturaRepository.findById(5L)).thenReturn(Optional.of(factura));

        service.enviarFactura(5L);

        verify(mailSender, never()).send(any(jakarta.mail.internet.MimeMessage.class));
        verify(facturaRepository, never()).marcarMailEnviado(any(), any());
    }

    @Test
    void enviarFactura_fallaElEnvio_registraRechazoFacturaEmail() {
        when(facturaRepository.findById(5L)).thenReturn(Optional.of(facturaMail()));
        when(comprobanteFacturaService.armar(5L)).thenReturn(comprobante());
        when(facturaPdfGenerator.generar(any())).thenReturn("%PDF-1.4".getBytes());
        when(mailSender.createMimeMessage()).thenReturn(new jakarta.mail.internet.MimeMessage((jakarta.mail.Session) null));
        doThrow(new org.springframework.mail.MailSendException("SMTP caído")).when(mailSender).send(any(jakarta.mail.internet.MimeMessage.class));

        service.enviarFactura(5L);

        verify(rechazoService).registrar(eq("FACTURA_EMAIL"), any(), any(), any());
    }
}
