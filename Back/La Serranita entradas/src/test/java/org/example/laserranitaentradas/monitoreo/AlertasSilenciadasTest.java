package org.example.laserranitaentradas.monitoreo;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.example.laserranitaentradas.model.dto.EstadoSistemaDTO;
import org.example.laserranitaentradas.model.entity.Modulo;
import org.example.laserranitaentradas.repository.EstadoAlertaRepository;
import org.example.laserranitaentradas.service.ModulosService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AlertasSilenciadasTest {

    private final EstadoSistemaService estado = mock(EstadoSistemaService.class);
    private final EstadoAlertaRepository repository = mock(EstadoAlertaRepository.class);
    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final ModulosService modulos = mock(ModulosService.class);
    private AlertasService alertas;

    @BeforeEach
    void setUp() {
        alertas = new AlertasService(estado, repository, mailSender, mock(EstadoMails.class), mock(DataSource.class), modulos);
        ReflectionTestUtils.setField(alertas, "destinatarios", "soporte@example.com");
        ReflectionTestUtils.setField(alertas, "remitente", "reservas@example.com");
        ReflectionTestUtils.setField(alertas, "urlApp", "");
        ReflectionTestUtils.setField(alertas, "avisarArranque", true);
        ReflectionTestUtils.setField(alertas, "horasRecordatorio", 24L);
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
        when(repository.findAll()).thenReturn(List.of());
        when(estado.estado()).thenReturn(new EstadoSistemaDTO(LocalDateTime.now(), List.of(
                new EstadoSistemaDTO.Tarjeta("backups", "Backups", "ALERTA", "Viejo", List.of(), null)), false));
    }

    @Test
    void apagadas_noMandaNadaYAlPrenderAvisaLoQueSigueEnRojo() {
        alertas.alArrancar();
        alertas.revisar();
        verify(mailSender, never()).send(any(MimeMessage.class));
        verify(repository, never()).save(any());

        when(modulos.activo(Modulo.MAILS_ALERTA)).thenReturn(true);
        alertas.revisar();
        verify(mailSender).send(any(MimeMessage.class));
        verify(repository).save(any());
    }

    @Test
    void prendidas_avisaElArranque() {
        when(modulos.activo(Modulo.MAILS_ALERTA)).thenReturn(true);
        alertas.alArrancar();
        verify(mailSender).send(any(MimeMessage.class));
    }
}
