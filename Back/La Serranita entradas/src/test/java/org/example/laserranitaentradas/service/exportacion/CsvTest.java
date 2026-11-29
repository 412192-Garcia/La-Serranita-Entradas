package org.example.laserranitaentradas.service.exportacion;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class CsvTest {

    @Test
    void formatoParaExcelEnEspanol() {
        String csv = new Csv("Nombre", "Total", "Fecha", "Hora")
                .fila("Ana", new BigDecimal("1234.5"), LocalDate.of(2026, 11, 3), LocalDateTime.of(2026, 11, 3, 9, 5))
                .toString();

        assertThat(csv).isEqualTo("﻿Nombre;Total;Fecha;Hora\r\nAna;1234,50;03/11/2026;03/11/2026 09:05\r\n");
    }

    @Test
    void comillasSiHaySeparadorYNadaDeFormulas() {
        String csv = new Csv("A", "B", "C", "D", "E").fila("Pérez; Juan", "dice \"hola\"", "=HYPERLINK(\"x\")", "+54 9 351 555-1234", null).toString();

        assertThat(csv).endsWith("\"Pérez; Juan\";\"dice \"\"hola\"\"\";\"'=HYPERLINK(\"\"x\"\")\";+54 9 351 555-1234;\r\n");
    }
}
