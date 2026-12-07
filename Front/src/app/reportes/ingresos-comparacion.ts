import { IngresosPorHora } from '../models/reporte';

/** Tramos de "Ingresos por hora" (los arma el backend). */
const MINUTOS_TRAMO = 15;
const TRAMOS_POR_HORA = 60 / MINUTOS_TRAMO;

export interface SerieIngresos {
  etiqueta: string;
  filas: IngresosPorHora[];
}

export interface DatosIngresos {
  etiquetas: string[];
  series: { etiqueta: string; data: (number | null)[] }[];
}

/** "10:15" para el borde de tramo n (contado desde las 00:00). */
function etiquetaHoraMinuto(borde: number): string {
  const minutos = borde * MINUTOS_TRAMO;
  return `${String(Math.floor(minutos / 60)).padStart(2, '0')}:${String(minutos % 60).padStart(2, '0')}`;
}

/**
 * Acumulado: un punto cada 15 min con cuántos habían entrado a esa hora; arranca en 0 en la hora en
 * punto del primer ingreso y cada serie se corta tras su último tramo con ingresos. Por hora: total
 * de cada hora, de la primera a la última con datos.
 */
export function armarIngresosComparacion(entrada: SerieIngresos[], entradas: boolean, acumulado: boolean): DatosIngresos {
  const series = entrada.map((s) => {
    const porTramo = Array.from({ length: 24 * TRAMOS_POR_HORA }, () => 0);
    for (const fila of s.filas) {
      porTramo[fila.hora * TRAMOS_POR_HORA + Math.floor((fila.minuto ?? 0) / MINUTOS_TRAMO)] +=
        entradas ? fila.cantidadEntradas : fila.cantidadCompras;
    }
    const ultimoTramo = porTramo.reduce((u, v, t) => (v > 0 ? t : u), -1);
    return { etiqueta: s.etiqueta, porTramo, ultimoTramo };
  });

  const tramosConDatos = series.flatMap((s) => s.porTramo.flatMap((v, t) => (v > 0 ? [t] : [])));
  const primeraHora = tramosConDatos.length ? Math.floor(Math.min(...tramosConDatos) / TRAMOS_POR_HORA) : 8;
  const ultimaHora = tramosConDatos.length ? Math.floor(Math.max(...tramosConDatos) / TRAMOS_POR_HORA) : 20;

  if (!acumulado) {
    const horas = Array.from({ length: ultimaHora - primeraHora + 1 }, (_, i) => primeraHora + i);
    return {
      etiquetas: horas.map((h) => `${String(h).padStart(2, '0')}h`),
      series: series.map((s) => ({
        etiqueta: s.etiqueta,
        data: horas.map((h) => s.porTramo.slice(h * TRAMOS_POR_HORA, (h + 1) * TRAMOS_POR_HORA).reduce((a, v) => a + v, 0)),
      })),
    };
  }

  // El punto en el borde b suma lo que entró antes de b.
  const inicio = primeraHora * TRAMOS_POR_HORA;
  const ultimoBorde = Math.max(inicio + 1, ...series.map((s) => s.ultimoTramo + 1));
  const bordes = Array.from({ length: ultimoBorde - inicio + 1 }, (_, i) => inicio + i);
  return {
    etiquetas: bordes.map(etiquetaHoraMinuto),
    series: series.map((s) => {
      let suma = 0;
      const data = bordes.map((b, j) => {
        if (j > 0) suma += s.porTramo[b - 1];
        return b > s.ultimoTramo + 1 ? null : suma;
      });
      return { etiqueta: s.etiqueta, data };
    }),
  };
}
