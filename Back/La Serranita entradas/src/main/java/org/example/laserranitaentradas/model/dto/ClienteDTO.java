package org.example.laserranitaentradas.model.dto;

import lombok.Data;

import java.time.LocalDate;

@Data
public class ClienteDTO {
    String dni;
    String nombre;
    String apellido;
    String email;
    String telefono;
    /** Opcional. */
    LocalDate fechaNacimiento;
    /** Opcional. */
    String localidad;
}

