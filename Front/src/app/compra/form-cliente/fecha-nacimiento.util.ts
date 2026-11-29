import { aFechaISO } from '../../shared/fecha.util';

/** Pone las barras de dd/mm/aaaa mientras se escribe. "5/3/1990" queda "05/03/1990". */
export function formatearNacimiento(texto: string): string {
  const completo = texto.replace(/(^|\D)(\d)(?=[/.-])/g, '$10$2');
  const digitos = completo.replace(/\D/g, '').slice(0, 8);
  return [digitos.slice(0, 2), digitos.slice(2, 4), digitos.slice(4)].filter(Boolean).join('/');
}

/** dd/mm/aaaa → yyyy-MM-dd; null si no es una fecha que exista, es futura o anterior a 1900. */
export function nacimientoAISO(texto: string): string | null {
  const partes = /^(\d{2})\/(\d{2})\/(\d{4})$/.exec(texto.trim());
  if (!partes) return null;
  const iso = `${partes[3]}-${partes[2]}-${partes[1]}`;
  const fecha = new Date(+partes[3], +partes[2] - 1, +partes[1]);
  return aFechaISO(fecha) === iso && partes[3] >= '1900' && iso <= aFechaISO(new Date()) ? iso : null;
}

/** yyyy-MM-dd → dd/mm/aaaa. */
export function nacimientoDesdeISO(iso: string | null | undefined): string {
  return iso ? iso.split('-').reverse().join('/') : '';
}
