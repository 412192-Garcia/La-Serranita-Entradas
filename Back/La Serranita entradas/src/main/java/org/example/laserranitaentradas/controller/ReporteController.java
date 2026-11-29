package org.example.laserranitaentradas.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.example.laserranitaentradas.model.dto.ReporteResumenDTO;
import org.example.laserranitaentradas.service.ReporteService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import org.example.laserranitaentradas.model.dto.ComprasSinCompletarDTO;
import org.example.laserranitaentradas.service.impl.ComprasSinCompletarService;

@RestController
@RequestMapping("/api/reportes")
@Tag(name = "Reportes", description = "Métricas de recaudación, afluencia y ventas por tipo de entrada (solo ADMIN)")
public class ReporteController {

    private final ReporteService reporteService;
    private final ComprasSinCompletarService comprasSinCompletarService;

    public ReporteController(ReporteService reporteService, ComprasSinCompletarService comprasSinCompletarService) {
        this.reporteService = reporteService;
        this.comprasSinCompletarService = comprasSinCompletarService;
    }

    @GetMapping("/compras-sin-completar")
    @Operation(summary = "Compras online empezadas y qué pasó con cada una",
            description = "Pagadas, abandonadas, rechazadas (con la respuesta de Mercado Pago) y pendientes, por fecha de creación")
    public ResponseEntity<ComprasSinCompletarDTO> comprasSinCompletar(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return ResponseEntity.ok(comprasSinCompletarService.generar(desde, hasta));
    }

    @GetMapping("/resumen")
    @Operation(summary = "Resumen de reportes para un rango de fechas",
            description = "Recaudación total, afluencia diaria (vendidas vs. validadas por DNI) y desglose por tipo de entrada, filtrado por fecha de visita")
    public ResponseEntity<ReporteResumenDTO> resumen(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Parameter(description = "Fecha de visita desde (YYYY-MM-DD, inclusive)") LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Parameter(description = "Fecha de visita hasta (YYYY-MM-DD, inclusive)") LocalDate hasta,
            @RequestParam(defaultValue = "false") @Parameter(description = "Contar también las entradas gratis") boolean incluirGratis) {
        return ResponseEntity.ok(reporteService.generarResumen(desde, hasta, incluirGratis));
    }
}
