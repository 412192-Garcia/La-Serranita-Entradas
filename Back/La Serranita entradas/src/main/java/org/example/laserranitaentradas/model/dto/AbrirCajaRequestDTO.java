package org.example.laserranitaentradas.model.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class AbrirCajaRequestDTO {
    private BigDecimal montoInicial;
    /** Con cuántas entradas físicas (talonario) arranca el boletero el turno. */
    private Integer entradasFisicasInicial;
    /** Billetes contados al abrir; con cambioApertura tienen que sumar montoInicial. */
    private List<ConteoDenominacionDTO> conteoEfectivo;
    private BigDecimal cambioApertura;
}
