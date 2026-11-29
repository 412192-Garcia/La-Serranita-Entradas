import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { FiltroBusquedaCompras } from './boleteria.service';

/** Planillas CSV para Excel (ADMIN). */
@Injectable({ providedIn: 'root' })
export class ExportacionService {
  private http = inject(HttpClient);
  private url = `${environment.apiBase}/interno/exportar`;

  loteCupones(familiaId: number): Observable<Blob> {
    return this.http.get(`${this.url}/lotes-cupones/${familiaId}`, { responseType: 'blob' });
  }

  compras(filtro: FiltroBusquedaCompras): Observable<Blob> {
    return this.http.get(`${this.url}/compras`, { params: this.params(filtro), responseType: 'blob' });
  }

  clientes(filtro: FiltroBusquedaCompras): Observable<Blob> {
    return this.http.get(`${this.url}/clientes`, { params: this.params(filtro), responseType: 'blob' });
  }

  private params(filtro: FiltroBusquedaCompras): HttpParams {
    let params = new HttpParams();
    if (filtro.texto) params = params.set('texto', filtro.texto);
    if (filtro.fecha) params = params.set('fecha', filtro.fecha);
    if (filtro.tipo) params = params.set('tipo', filtro.tipo);
    for (const estado of filtro.estados ?? []) params = params.append('estados', estado);
    if (filtro.formaPago) params = params.set('formaPago', filtro.formaPago);
    if (filtro.cupon) params = params.set('cupon', filtro.cupon);
    return params;
  }
}

/** Baja un archivo que llegó como Blob. */
export function guardarArchivo(contenido: Blob, nombre: string): void {
  const url = URL.createObjectURL(contenido);
  const enlace = document.createElement('a');
  enlace.href = url;
  enlace.download = nombre;
  enlace.click();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

/** El mensaje del back viene dentro de un Blob cuando el pedido era de archivo. */
export async function mensajeErrorDescarga(err: unknown): Promise<string> {
  const e = err as { error?: unknown; status?: number };
  if (e?.status === 0) return 'No se pudo contactar con el servidor.';
  if (e?.error instanceof Blob) {
    const texto = (await e.error.text()).trim();
    if (texto && !texto.startsWith('{')) return texto;
  }
  return 'No se pudo generar el archivo.';
}
