package org.example.laserranitaentradas.service.exportacion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

/** CSV para Excel en español: separador ;, coma decimal y BOM para las tildes. */
public final class Csv {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    /** Un teléfono o número con signo no es una fórmula. */
    private static final Pattern NUMERO_CON_SIGNO = Pattern.compile("[+-][\\d\\s().-]*");

    private final StringBuilder texto = new StringBuilder("﻿");

    public Csv(String... encabezados) {
        fila((Object[]) encabezados);
    }

    public Csv fila(Object... valores) {
        for (int i = 0; i < valores.length; i++) {
            if (i > 0) texto.append(';');
            texto.append(celda(valores[i]));
        }
        texto.append("\r\n");
        return this;
    }

    public byte[] bytes() {
        return texto.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Override
    public String toString() {
        return texto.toString();
    }

    private static String celda(Object valor) {
        if (valor == null) return "";
        if (valor instanceof BigDecimal importe) return importe.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
        if (valor instanceof LocalDateTime fechaHora) return fechaHora.format(FECHA_HORA);
        if (valor instanceof LocalDate fecha) return fecha.format(FECHA);
        if (valor instanceof Boolean b) return b ? "Sí" : "No";
        String s = valor.toString();
        // Que Excel no ejecute como fórmula lo que escribió un cliente.
        if (!s.isEmpty() && "=@+-".indexOf(s.charAt(0)) >= 0 && !NUMERO_CON_SIGNO.matcher(s).matches()) {
            s = "'" + s;
        }
        if (s.indexOf(';') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            s = '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }
}
