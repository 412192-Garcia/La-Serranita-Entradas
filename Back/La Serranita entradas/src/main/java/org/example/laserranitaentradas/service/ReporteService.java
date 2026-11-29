package org.example.laserranitaentradas.service;

import org.example.laserranitaentradas.model.dto.ReporteResumenDTO;

import java.time.LocalDate;

public interface ReporteService {
    /** Resumen del rango [desde, hasta]. Sin incluirGratis no se cuentan las entradas de tipos sin precio. */
    ReporteResumenDTO generarResumen(LocalDate desde, LocalDate hasta, boolean incluirGratis);
}
