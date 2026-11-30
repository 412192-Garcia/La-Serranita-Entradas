package org.example.laserranitaentradas.model.dto;

import org.example.laserranitaentradas.model.entity.FormaPago;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Lo facturado en un período, por fecha de emisión, y las ventas con tarjeta o QR que no tienen factura.
 *
 * @param cobradoPosnet lo cobrado con tarjeta y QR en las cajas durante el período
 * @param cobradoEfectivo lo cobrado en efectivo en las cajas durante el período
 * @param efectivoFacturado de lo cobrado en efectivo, lo que tiene factura
 * @param sinFacturar ventas sin factura, de la más nueva a la más vieja
 */
public record FacturadoDTO(
        Origen boleteria,
        Origen online,
        Origen manual,
        long cantidadNotasCredito,
        BigDecimal totalNotasCredito,
        BigDecimal cobradoPosnet,
        BigDecimal cobradoEfectivo,
        BigDecimal efectivoFacturado,
        List<VentaSinFactura> sinFacturar
) {
    /** Facturas emitidas, y su total ya con las notas de crédito restadas. */
    public record Origen(long cantidad, BigDecimal total) {}

    /** `monto` es la parte con tarjeta y QR: en un pago mixto puede ser menos que el total. */
    public record VentaSinFactura(Long compraId, String codigo, LocalDateTime fecha, String boletero, FormaPago formaPago,
                                  FormaPago formaPagoSecundaria, BigDecimal total, BigDecimal monto) {}
}
