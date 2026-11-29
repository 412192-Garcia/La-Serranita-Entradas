package org.example.laserranitaentradas.service.impresion;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.example.laserranitaentradas.service.factura.ComprobanteFactura;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/** Ticket de la factura en ESC/POS. Mismo contenido que el PDF ({@link ComprobanteFactura}). */
@Component
public class TicketEscPosGenerator {

    private static final byte ESC = 0x1B;
    private static final byte GS = 0x1D;
    /** Página de códigos 850 (Multilingual Latin I): tiene ñ y vocales con tilde. */
    private static final int CODEPAGE_PC850 = 2;
    private static final Charset CHARSET = Charset.forName("IBM850");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    @Value("${impresion.nombre-parque:Parque Recreativo La Serranita}")
    private String nombreParque = "Parque Recreativo La Serranita";

    /** Caracteres por línea con la fuente A: 48 en papel de 80 mm, 32 en 58 mm. */
    @Value("${impresion.columnas:48}")
    private int columnas = 48;

    /**
     * "nativo" (default): la ticketera dibuja el QR (GS ( k), con la SOL 802 sale más nítido. "imagen":
     * raster (GS v 0), para ticketeras sin comando de QR.
     */
    @Value("${impresion.qr-modo:nativo}")
    private String qrModo = "nativo";

    /** Puntos por cuadradito del QR (1 a 16). El QR de ARCA es muy denso (57×57): con 6 mide ~43 mm. */
    @Value("${impresion.qr-puntos-por-modulo:6}")
    private int puntosPorModulo = 6;

    public byte[] generar(ComprobanteFactura c) {
        Ticket t = new Ticket();
        t.comando(ESC, '@');                       // reset
        t.comando(ESC, 't', CODEPAGE_PC850);

        t.centro().negrita(true).linea(c.razonSocial()).negrita(false);
        t.linea(c.domicilio());
        t.linea("CUIT: " + c.cuitFormateado());
        t.linea("Ingresos Brutos: " + c.ingresosBrutos());
        t.linea("Inicio de Actividades: " + c.inicioActividades());
        t.linea("Responsable Inscripto");
        t.separador();

        t.grande(true).negrita(true).linea(c.titulo()).negrita(false).grande(false);
        t.linea(c.codigoOriginal());
        t.linea(String.format("Pto Vta: %04d   Nro: %08d", c.puntoVenta(), c.numero()));
        t.separador();

        t.izquierda();
        // Una factura manual no tiene reserva.
        t.fila("Fecha: " + c.fechaYHora(), c.referencia());
        if (c.receptor() != null) {
            t.linea("Cliente: " + c.receptor().razonSocial());
            t.linea("CUIT: " + c.receptor().cuitFormateado());
            t.linea("Domicilio: " + c.receptor().domicilio());
            t.linea("Cond. IVA: " + c.receptor().condicionIva());
        } else {
            t.linea("Cliente: Consumidor Final");
            t.linea("Cond. IVA: Consumidor Final");
        }
        t.linea("Cond. Venta: Contado");
        if (c.atendidoPor() != null) t.linea("Atendido por: " + c.atendidoPor());
        if (c.comprobanteAsociado() != null) {
            t.negrita(true).linea("Asociado: " + c.comprobanteAsociado()).negrita(false);
        }
        t.separador();

        boolean conSubtotales = c.items().stream().allMatch(i -> i.subtotal() != null);
        t.negrita(true);
        if (conSubtotales) t.fila("CANT DESCRIPCIÓN", "IMPORTE");
        else t.linea("CANT DESCRIPCIÓN");
        t.negrita(false);
        for (ComprobanteFactura.Item item : c.items()) {
            String texto = item.esDescuento() ? item.descripcion() : item.cantidad() + "x " + item.descripcion();
            if (conSubtotales) t.fila(texto, pesos(item.subtotal()));
            else t.linea(texto);
        }
        t.separador();

        if (c.esA()) {
            // Factura A: IVA discriminado. La leyenda de la Ley 27.743 es sólo para consumidor final.
            t.fila("Subtotal neto gravado:", pesos(c.neto()));
            t.fila("IVA 21%:", pesos(c.ivaContenido()));
            t.negrita(true).fila("TOTAL:", pesos(c.total())).negrita(false);
            t.separador();
        } else {
            t.negrita(true).fila("TOTAL:", pesos(c.total())).negrita(false);
            t.separador();

            t.centro();
            t.linea("Régimen de Transparencia Fiscal");
            t.linea("al Consumidor - Ley 27.743");
            t.izquierda();
            t.fila("IVA Contenido:", pesos(c.ivaContenido()));
            t.separador();
        }

        t.linea("CAE: " + c.cae());
        t.linea("Vto. CAE: " + c.caeVencimiento().format(FECHA));

        if (c.qrUrl() != null) {
            t.centro();
            t.saltos(1);
            if ("imagen".equalsIgnoreCase(qrModo)) t.qrImagen(c.qrUrl());
            else t.qrNativo(c.qrUrl());
            t.saltos(1);
        }
        t.centro().linea("Comprobante Autorizado");

        t.comando(ESC, 'd', 4);                    // avanzar papel hasta pasar la cuchilla
        t.comando(GS, 'V', 66, 0);                 // corte parcial
        return t.bytes();
    }

    /** Lo que lleva el papel de un voucher. */
    public record DatosVoucher(String titulo, String valor, String detalle, String titular, String codigo,
                               String reserva, LocalDateTime fecha, String entregadoPor) {}

    /** Icono "hamburger" de Lucide, 64×64 puntos en blanco y negro. */
    static final BufferedImage HAMBURGUESA = cargarIcono("/impresion/hamburguesa.png");

    private static BufferedImage cargarIcono(String ruta) {
        try (InputStream in = TicketEscPosGenerator.class.getResourceAsStream(ruta)) {
            return in == null ? null : ImageIO.read(in);
        } catch (IOException e) {
            return null;
        }
    }

    /** Voucher de un extra o de la cantina: no es comprobante fiscal. */
    public byte[] generarVoucher(DatosVoucher v, boolean conIcono) {
        Ticket t = new Ticket();
        t.comando(ESC, '@');
        t.comando(ESC, 't', CODEPAGE_PC850);

        t.centro().negrita(true).linea(nombreParque.toUpperCase()).negrita(false);
        t.saltos(1);
        if (conIcono && HAMBURGUESA != null) t.icono(HAMBURGUESA);
        t.tamano(2, 2).negrita(true).linea(v.titulo()).negrita(false).tamano(1, 1);
        t.saltos(1);

        t.linea("═".repeat(columnas));
        int ancho = v.valor().length() * 3 <= columnas ? 3 : v.valor().length() * 2 <= columnas ? 2 : 1;
        t.tamano(ancho, Math.max(2, ancho)).negrita(true).linea(v.valor()).negrita(false).tamano(1, 1);
        if (v.detalle() != null) {
            for (String renglon : v.detalle().split("\n")) t.lineaPartida(renglon);
        }
        t.linea("═".repeat(columnas));

        if (v.titular() != null && !v.titular().isBlank()) {
            t.saltos(1);
            t.linea("A nombre de");
            t.tamano(1, 2).negrita(true).linea(v.titular()).negrita(false).tamano(1, 1);
        }
        t.saltos(1);

        t.izquierda();
        if (v.reserva() != null) t.fila("Voucher  " + v.codigo(), "Reserva  " + v.reserva());
        else t.linea("Voucher  " + v.codigo());
        t.linea("Emitido  " + v.fecha().format(FECHA_HORA));
        if (v.entregadoPor() != null) t.linea("Entregó  " + v.entregadoPor());
        t.separador();

        t.centro().negrita(true).linea("Válido sólo el " + v.fecha().format(FECHA)).negrita(false);
        t.linea("No válido como factura");

        t.comando(ESC, 'd', 4);
        t.comando(GS, 'V', 66, 0);
        return t.bytes();
    }

    private static String pesos(BigDecimal monto) {
        return NumberFormat.getCurrencyInstance(new Locale("es", "AR")).format(monto).replace(' ', ' ');
    }

    /** Acumula los bytes del ticket con una API chica, para que generar() se lea como el ticket. */
    private class Ticket {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        void comando(int... bytes) {
            for (int b : bytes) out.write(b);
        }

        Ticket centro() { comando(ESC, 'a', 1); return this; }

        Ticket izquierda() { comando(ESC, 'a', 0); return this; }

        Ticket negrita(boolean si) { comando(ESC, 'E', si ? 1 : 0); return this; }

        /** Doble alto y doble ancho. */
        Ticket grande(boolean si) { comando(GS, '!', si ? 0x11 : 0x00); return this; }

        /** Multiplicadores de ancho y alto (1 a 8). */
        Ticket tamano(int ancho, int alto) { comando(GS, '!', ((ancho - 1) << 4) | (alto - 1)); return this; }

        Ticket linea(String texto) {
            out.writeBytes((texto == null ? "" : texto).getBytes(CHARSET));
            out.write('\n');
            return this;
        }

        /** Corta en palabras enteras para no dejar una sola suelta en el renglón siguiente. */
        Ticket lineaPartida(String texto) {
            StringBuilder renglon = new StringBuilder();
            for (String palabra : texto.split(" ")) {
                if (!renglon.isEmpty() && renglon.length() + 1 + palabra.length() > columnas) {
                    linea(renglon.toString());
                    renglon.setLength(0);
                }
                if (!renglon.isEmpty()) renglon.append(' ');
                renglon.append(palabra);
            }
            return linea(renglon.toString());
        }

        /** Texto a la izquierda y valor a la derecha, ocupando el ancho del papel. */
        Ticket fila(String izquierda, String derecha) {
            int espacios = columnas - izquierda.length() - derecha.length();
            if (espacios < 1) {
                return linea(izquierda).linea(" ".repeat(Math.max(0, columnas - derecha.length())) + derecha);
            }
            return linea(izquierda + " ".repeat(espacios) + derecha);
        }

        Ticket separador() { return linea("-".repeat(columnas)); }

        void saltos(int n) { comando(ESC, 'd', n); }

        /** GS ( k, modelo 2, corrección L (más corrección = más cuadraditos). */
        void qrNativo(String contenido) {
            byte[] datos = contenido.getBytes(StandardCharsets.US_ASCII);
            int modulo = Math.max(1, Math.min(16, puntosPorModulo));
            comando(GS, '(', 'k', 4, 0, 49, 65, 50, 0);          // modelo 2
            comando(GS, '(', 'k', 3, 0, 49, 67, modulo);         // tamaño del cuadradito
            comando(GS, '(', 'k', 3, 0, 49, 69, 48);             // corrección L
            int largo = datos.length + 3;
            comando(GS, '(', 'k', largo & 0xFF, (largo >> 8) & 0xFF, 49, 80, 48);
            out.writeBytes(datos);                               // guardar los datos
            comando(GS, '(', 'k', 3, 0, 49, 81, 48);             // imprimir
            out.write('\n');
        }

        /** GS v 0, 1 bit por punto, con margen de 4 cuadraditos para que el celular lo encuentre. */
        void qrImagen(String contenido) {
            BitMatrix m;
            try {
                m = new QRCodeWriter().encode(contenido, BarcodeFormat.QR_CODE, 0, 0, Map.of(EncodeHintType.MARGIN, 4));
            } catch (Exception e) {
                throw new IllegalStateException("No se pudo generar el QR del ticket", e);
            }
            raster(m.getWidth() * puntosPorModulo, m.getHeight() * puntosPorModulo,
                    (x, y) -> m.get(x / puntosPorModulo, y / puntosPorModulo));
        }

        void icono(BufferedImage img) {
            raster(img.getWidth(), img.getHeight(), (x, y) -> (img.getRGB(x, y) & 0xFF) < 128);
        }

        /** GS v 0, 1 bit por punto. */
        private void raster(int ancho, int alto, java.util.function.BiPredicate<Integer, Integer> negro) {
            int bytesPorFila = (ancho + 7) / 8;
            comando(GS, 'v', '0', 0, bytesPorFila & 0xFF, (bytesPorFila >> 8) & 0xFF, alto & 0xFF, (alto >> 8) & 0xFF);
            for (int y = 0; y < alto; y++) {
                for (int bx = 0; bx < bytesPorFila; bx++) {
                    int b = 0;
                    for (int bit = 0; bit < 8; bit++) {
                        int x = bx * 8 + bit;
                        if (x < ancho && negro.test(x, y)) {
                            b |= 0x80 >> bit;
                        }
                    }
                    out.write(b);
                }
            }
            out.write('\n');
        }

        byte[] bytes() { return out.toByteArray(); }
    }
}
