package org.example.laserranitaentradas.model.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Una caja abierta el día que el admin está mirando en Hoy, siga abierta o no. */
@Data
@Builder
public class CajaDelDiaDTO {
    private Long id;
    private String usuarioNombre;
    private LocalDateTime fechaApertura;
    /** Null = sigue abierta. */
    private LocalDateTime fechaCierre;
    private BigDecimal montoInicial;
    /** Efectivo + tarjeta + QR. */
    private BigDecimal totalVendido;
    /** Unidades vendidas de tipos con precio > 0. */
    private Integer totalEntradasPagas;
    /** Abierta: lo que debería haber ahora. Cerrada: lo contado al cerrar. */
    private BigDecimal efectivoEnCaja;
    /** Efectivo + posnet: positivo sobró, negativo faltó. Null si sigue abierta o es sin control. */
    private BigDecimal diferencia;
    private Boolean controlOmitido;
    /** Lo cobrado con tarjeta y QR que quedó sin facturar. 0 = nada. Null si sigue abierta. */
    private BigDecimal faltaFacturar;
    /** true = el admin ya lo vio y no quiere que siga en rojo. */
    private Boolean faltaFacturarVisto;
}
