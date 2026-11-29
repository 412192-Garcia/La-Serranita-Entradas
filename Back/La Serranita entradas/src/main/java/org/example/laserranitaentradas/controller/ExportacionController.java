package org.example.laserranitaentradas.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.example.laserranitaentradas.model.dto.BusquedaComprasFiltroDTO;
import org.example.laserranitaentradas.model.dto.TipoListadoCompra;
import org.example.laserranitaentradas.model.entity.EstadoCompra;
import org.example.laserranitaentradas.model.entity.FormaPago;
import org.example.laserranitaentradas.service.exportacion.ExportacionService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/interno/exportar")
@Tag(name = "Exportación", description = "Planillas CSV para Excel (ADMIN)")
public class ExportacionController {

    private final ExportacionService exportacionService;

    public ExportacionController(ExportacionService exportacionService) {
        this.exportacionService = exportacionService;
    }

    @GetMapping(value = "/lotes-cupones/{id}", produces = "text/csv")
    @Operation(summary = "Cupones de un lote, con su estado y las compras que los usaron")
    public ResponseEntity<byte[]> loteCupones(@PathVariable Long id) {
        return descarga(exportacionService.loteCupones(id));
    }

    @GetMapping(value = "/compras", produces = "text/csv")
    @Operation(summary = "Compras con los filtros de /api/compras/buscar, sin paginar")
    public ResponseEntity<byte[]> compras(
            @RequestParam(required = false) String texto,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaDesde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaHasta,
            @RequestParam(required = false) TipoListadoCompra tipo,
            @RequestParam(required = false) List<EstadoCompra> estados,
            @RequestParam(required = false) FormaPago formaPago,
            @RequestParam(required = false) String cupon) {
        return descarga(exportacionService.compras(
                new BusquedaComprasFiltroDTO(texto, fecha, fechaDesde, fechaHasta, null, tipo, estados, formaPago, cupon)));
    }

    @GetMapping(value = "/clientes", produces = "text/csv")
    @Operation(summary = "Una fila por cliente de las compras que matchean los filtros")
    public ResponseEntity<byte[]> clientes(
            @RequestParam(required = false) String texto,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaDesde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaHasta,
            @RequestParam(required = false) TipoListadoCompra tipo,
            @RequestParam(required = false) List<EstadoCompra> estados,
            @RequestParam(required = false) FormaPago formaPago,
            @RequestParam(required = false) String cupon) {
        return descarga(exportacionService.clientes(
                new BusquedaComprasFiltroDTO(texto, fecha, fechaDesde, fechaHasta, null, tipo, estados, formaPago, cupon)));
    }

    private static ResponseEntity<byte[]> descarga(ExportacionService.Archivo archivo) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + archivo.nombre() + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(archivo.contenido());
    }
}
