import { armarIngresosComparacion } from './ingresos-comparacion';

describe('armarIngresosComparacion', () => {
  const fila = (hora: number, minuto: number, entradas: number) => ({ hora, minuto, cantidadCompras: 1, cantidadEntradas: entradas });

  it('acumulado arranca en 0 en la hora en punto y avanza de a 15 minutos', () => {
    const r = armarIngresosComparacion(
      [{ etiqueta: 'Sábado', filas: [fila(10, 15, 3), fila(10, 45, 2), fila(11, 0, 4)] }],
      true,
      true
    );
    expect(r.etiquetas).toEqual(['10:00', '10:15', '10:30', '10:45', '11:00', '11:15']);
    expect(r.series[0].data).toEqual([0, 0, 3, 3, 5, 9]);
  });

  it('acumulado corta cada período tras su último ingreso', () => {
    const r = armarIngresosComparacion(
      [
        { etiqueta: 'A', filas: [fila(10, 0, 1)] },
        { etiqueta: 'B', filas: [fila(10, 30, 2)] },
      ],
      true,
      true
    );
    expect(r.etiquetas).toEqual(['10:00', '10:15', '10:30', '10:45']);
    expect(r.series[0].data).toEqual([0, 1, null, null]);
    expect(r.series[1].data).toEqual([0, 0, 0, 2]);
  });

  it('por hora suma los cuatro tramos de cada hora', () => {
    const r = armarIngresosComparacion([{ etiqueta: 'A', filas: [fila(10, 15, 3), fila(10, 45, 2), fila(12, 0, 4)] }], true, false);
    expect(r.etiquetas).toEqual(['10h', '11h', '12h']);
    expect(r.series[0].data).toEqual([5, 0, 4]);
  });

  it('cuenta compras si la medida es compras', () => {
    const r = armarIngresosComparacion([{ etiqueta: 'A', filas: [fila(9, 0, 5), fila(9, 30, 5)] }], false, false);
    expect(r.series[0].data).toEqual([2]);
  });
});
