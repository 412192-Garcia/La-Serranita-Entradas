package org.example.laserranitaentradas.model.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

/** Gente que entró al parque en cada tramo de 15 minutos, por hora de validación. Sin ausentes. */
@Data
@AllArgsConstructor
public class IngresosPorHoraDTO {
    private int hora;
    /** Inicio del tramo: 0, 15, 30 o 45. */
    private int minuto;
    private long cantidadCompras;
    private long cantidadEntradas;
}
