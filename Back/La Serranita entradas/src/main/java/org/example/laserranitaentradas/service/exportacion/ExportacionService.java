package org.example.laserranitaentradas.service.exportacion;

import org.example.laserranitaentradas.model.dto.BusquedaComprasFiltroDTO;
import org.example.laserranitaentradas.model.entity.AplicacionDescuento;
import org.example.laserranitaentradas.model.entity.Cliente;
import org.example.laserranitaentradas.model.entity.Compra;
import org.example.laserranitaentradas.model.entity.CompraDetalle;
import org.example.laserranitaentradas.model.entity.Cupon;
import org.example.laserranitaentradas.model.entity.EstadoCompra;
import org.example.laserranitaentradas.model.entity.FamiliaCupon;
import org.example.laserranitaentradas.model.entity.FormaPago;
import org.example.laserranitaentradas.model.entity.Tipo;
import org.example.laserranitaentradas.repository.CompraRepository;
import org.example.laserranitaentradas.repository.FamiliaCuponRepository;
import org.example.laserranitaentradas.service.CompraService;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Planillas CSV para descargar desde el módulo interno (ADMIN). */
@Service
@Transactional(readOnly = true)
public class ExportacionService {

    /** Estados en los que la compra está cobrada. */
    private static final Set<EstadoCompra> PAGADAS = Set.of(EstadoCompra.APROBADO, EstadoCompra.USADO, EstadoCompra.VENDIDO_EN_PUERTA);

    private final FamiliaCuponRepository familiaCuponRepository;
    private final CompraRepository compraRepository;
    private final CompraService compraService;

    public ExportacionService(FamiliaCuponRepository familiaCuponRepository, CompraRepository compraRepository,
                              CompraService compraService) {
        this.familiaCuponRepository = familiaCuponRepository;
        this.compraRepository = compraRepository;
        this.compraService = compraService;
    }

    public record Archivo(String nombre, byte[] contenido) {}

    public Archivo loteCupones(Long familiaId) {
        FamiliaCupon familia = familiaCuponRepository.findById(familiaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe ese lote de cupones."));
        Map<Long, List<String>> comprasPorCupon = new HashMap<>();
        for (Object[] fila : compraRepository.comprasConCuponDeFamilia(familiaId)) {
            if (fila[2] == EstadoCompra.CANCELADO) continue;
            comprasPorCupon.computeIfAbsent((Long) fila[0], k -> new ArrayList<>()).add((String) fila[1]);
        }
        LocalDate hoy = LocalDate.now();
        Csv csv = new Csv("Código", "Estado", "Descuento", "Usos", "Usos máximos", "Vale desde", "Vence", "Compras");
        List<Cupon> cupones = new ArrayList<>(familia.getCupones());
        cupones.sort(Comparator.comparing(Cupon::getCodigo));
        for (Cupon c : cupones) {
            csv.fila(
                    c.getCodigo(),
                    estadoCupon(c, hoy),
                    descuento(c),
                    c.getUsosActuales(),
                    c.getUsosMaximos() != null ? c.getUsosMaximos() : "Sin límite",
                    c.getFechaDesde(),
                    c.getFechaExpiracion() != null ? c.getFechaExpiracion() : "Sin vencimiento",
                    String.join(", ", comprasPorCupon.getOrDefault(c.getId(), List.of())));
        }
        return new Archivo("cupones-" + nombreArchivo(familia.getPrefijo()) + ".csv", csv.bytes());
    }

    public Archivo compras(BusquedaComprasFiltroDTO filtro) {
        Csv csv = new Csv("Código", "Día de visita", "Fecha de compra", "Estado", "Forma de pago", "Nombre", "Apellido",
                "DNI", "Email", "Teléfono", "Localidad", "Fecha de nacimiento", "Edad", "Personas", "Detalle", "Descuento", "Cupón", "Promoción",
                "Total", "Fecha de pago", "Ingresó", "Validó", "Regalo para", "Email del regalo", "DNI del regalo");
        for (Compra c : comprasDelFiltro(filtro)) {
            Cliente cl = c.getCliente();
            csv.fila(
                    c.getCodigoReserva(),
                    c.getFechaVisita() != null ? c.getFechaVisita() : "Sin fecha",
                    c.getFechaCreacion(),
                    estado(c.getEstado()),
                    formaPago(c),
                    cl != null ? cl.getNombre() : null,
                    cl != null ? cl.getApellido() : null,
                    cl != null ? cl.getDni() : null,
                    c.getContactEmail(),
                    c.getContactPhone(),
                    cl != null ? cl.getLocalidad() : null,
                    cl != null ? cl.getFechaNacimiento() : null,
                    cl != null ? cl.getEdad() : null,
                    personas(c),
                    detalle(c),
                    c.getDescuentoAplicado(),
                    c.getCupon() != null ? c.getCupon().getCodigo() : null,
                    c.getPromocion() != null ? c.getPromocion().getNombre() : null,
                    c.getMontoTotal(),
                    c.getFechaPago(),
                    c.getFechaValidacion(),
                    c.getUsuarioValidador() != null ? c.getUsuarioValidador().getUsername() : null,
                    c.getReceptorNombre(),
                    c.getReceptorEmail(),
                    c.getReceptorDni());
        }
        return new Archivo("compras-" + LocalDate.now() + ".csv", csv.bytes());
    }

    /** Una fila por cliente, con lo que compró dentro del filtro. Las ventas de puerta no tienen cliente. */
    public Archivo clientes(BusquedaComprasFiltroDTO filtro) {
        Map<Long, List<Compra>> porCliente = new LinkedHashMap<>();
        for (Compra c : comprasDelFiltro(filtro)) {
            if (c.getCliente() == null) continue;
            porCliente.computeIfAbsent(c.getCliente().getId(), k -> new ArrayList<>()).add(c);
        }
        Csv csv = new Csv("Nombre", "Apellido", "DNI", "Email", "Teléfono", "Localidad", "Fecha de nacimiento", "Edad", "Compras",
                "Personas", "Total pagado", "Primera compra", "Última compra", "Última visita");
        porCliente.values().stream()
                .sorted(Comparator.comparing((List<Compra> l) -> textoOrden(l.get(0).getCliente().getApellido()))
                        .thenComparing(l -> textoOrden(l.get(0).getCliente().getNombre())))
                .forEach(compras -> {
                    Cliente cl = compras.get(0).getCliente();
                    // El contacto más nuevo es el que más probablemente siga andando.
                    List<Compra> recientes = compras.stream()
                            .sorted(Comparator.comparing(Compra::getFechaCreacion, Comparator.nullsFirst(Comparator.reverseOrder())))
                            .toList();
                    csv.fila(
                            cl.getNombre(),
                            cl.getApellido(),
                            cl.getDni(),
                            recientes.stream().map(Compra::getContactEmail).filter(ExportacionService::conTexto).findFirst().orElse(null),
                            recientes.stream().map(Compra::getContactPhone).filter(ExportacionService::conTexto).findFirst().orElse(null),
                            cl.getLocalidad(),
                            cl.getFechaNacimiento(),
                            cl.getEdad(),
                            compras.size(),
                            compras.stream().mapToInt(ExportacionService::personas).sum(),
                            compras.stream().filter(c -> PAGADAS.contains(c.getEstado()))
                                    .map(Compra::getMontoTotal).reduce(BigDecimal.ZERO, BigDecimal::add),
                            compras.stream().map(Compra::getFechaCreacion).filter(java.util.Objects::nonNull)
                                    .min(Comparator.naturalOrder()).map(LocalDateTime::toLocalDate).orElse(null),
                            compras.stream().map(Compra::getFechaCreacion).filter(java.util.Objects::nonNull)
                                    .max(Comparator.naturalOrder()).map(LocalDateTime::toLocalDate).orElse(null),
                            compras.stream().map(Compra::getFechaVisita).filter(java.util.Objects::nonNull)
                                    .max(Comparator.naturalOrder()).orElse(null));
                });
        return new Archivo("clientes-" + LocalDate.now() + ".csv", csv.bytes());
    }

    private List<Compra> comprasDelFiltro(BusquedaComprasFiltroDTO filtro) {
        // Postgres deja los regalos (sin fecha) al final.
        return compraService.buscarTodas(filtro, Sort.by(Sort.Order.asc("fechaVisita"), Sort.Order.asc("codigoReserva")));
    }

    private static String estadoCupon(Cupon c, LocalDate hoy) {
        if (!Boolean.TRUE.equals(c.getActivo())) return "Desactivado";
        if (c.getFechaExpiracion() != null && c.getFechaExpiracion().isBefore(hoy)) return "Vencido";
        if (c.getUsosMaximos() != null && c.getUsosActuales() >= c.getUsosMaximos()) return "Usado";
        if (c.getFechaDesde() != null && c.getFechaDesde().isAfter(hoy)) return "Todavía no vale";
        return "Disponible";
    }

    private static String descuento(Cupon c) {
        if (c.getPorcentajeDescuento() != null && c.getPorcentajeDescuento().signum() > 0) {
            return c.getPorcentajeDescuento().stripTrailingZeros().toPlainString() + "%";
        }
        if (c.getMontoDescuento() == null) return null;
        String monto = "$" + c.getMontoDescuento().stripTrailingZeros().toPlainString();
        if (c.getAplicaPor() == AplicacionDescuento.PRECIO_ENTRADA) return "Entrada a " + monto;
        if (c.getAplicaPor() == AplicacionDescuento.ENTRADA) return monto + " menos por entrada";
        return monto + " menos";
    }

    private static String estado(EstadoCompra estado) {
        if (estado == null) return null;
        return switch (estado) {
            case PENDIENTE_PAGO -> "Pago pendiente";
            case RESERVADO_EFECTIVO -> "A cobrar en caja";
            case APROBADO -> "Pagada online";
            case USADO -> "Ya utilizada";
            case CANCELADO -> "Cancelada";
            case VENDIDO_EN_PUERTA -> "Venta en puerta";
            case REEMBOLSADA -> "Reembolsada";
        };
    }

    private static String formaPago(Compra c) {
        FormaPago principal = c.getFormaPago();
        if (principal == null) return null;
        return c.getFormaPagoSecundaria() != null
                ? principal.getDescripcion() + " + " + c.getFormaPagoSecundaria().getDescripcion()
                : principal.getDescripcion();
    }

    /** Entradas (sin extras ni artículos). */
    private static int personas(Compra c) {
        if (c.getDetalles() == null) return 0;
        return c.getDetalles().stream()
                .filter(d -> d.getTipoEntrada() != null && d.getTipoEntrada().getTipo() == Tipo.ENTRADA)
                .mapToInt(CompraDetalle::getCantidad)
                .sum();
    }

    /** "2 Adulto, 1 Menor, 1 Gaseosa". */
    private static String detalle(Compra c) {
        if (c.getDetalles() == null) return null;
        return c.getDetalles().stream()
                .map(d -> d.getCantidad() + " " + nombreLinea(d))
                .collect(Collectors.joining(", "));
    }

    private static String nombreLinea(CompraDetalle d) {
        if (d.getTipoEntrada() != null) return d.getTipoEntrada().getNombre();
        if (d.getArticuloVario() != null) return d.getArticuloVario().getNombre();
        return d.getDescripcionLibre() != null ? d.getDescripcionLibre() : "Artículo";
    }

    private static boolean conTexto(String s) {
        return s != null && !s.isBlank();
    }

    private static String textoOrden(String s) {
        return s == null ? "" : s.toLowerCase();
    }

    private static String nombreArchivo(String texto) {
        String limpio = texto == null ? "" : texto.replaceAll("[^A-Za-z0-9_-]", "");
        return limpio.isEmpty() ? "lote" : limpio;
    }
}
