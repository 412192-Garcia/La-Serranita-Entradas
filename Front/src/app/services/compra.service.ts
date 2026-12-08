import { Injectable } from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {Observable, catchError, shareReplay, throwError} from 'rxjs';
import {environment} from '../../environments/environment';

export interface EstadoCompraResponse {
  estado: string;
}

export interface CompraResponseDTO {
  id: number;
  codigoReserva: string;
  preferenceId?: string | null;
  formaPago: 'MERCADO_PAGO' | 'EFECTIVO_BOLETERIA';
  initPoint?: string | null;
  estado: string;
  montoTotal: number;
  mensaje?: string;
  cliente?: { dni: string | null } | null;
  fechaVisita?: string | null;
  /** Sólo en un regalo: el DNI (enmascarado) con el que entra quien lo recibe. */
  receptorDni?: string | null;
}

export interface CotizacionResponseDTO {
  subtotal: number;
  ahorro: number;
  /** Lo que descuenta el cupón sobre las entradas (0 si no vino cupón o no aplica). */
  descuentoCupon?: number;
  /** Por qué el cupón no aplica con estas entradas (o por qué no sirve), o null. */
  avisoCupon?: string | null;
  /** El cupón existe y está vigente, aunque no descuente con estas entradas. */
  cuponValido?: boolean;
}

/** Partes de la compra online que se apagan en Sistema > Módulos. */
export interface OpcionesCompra {
  reservaEfectivo: boolean;
  ayuda: boolean;
  terminos: boolean;
}

@Injectable({
  providedIn: 'root',
})
export class CompraService {
  constructor(private http: HttpClient) { }
  private apiUrl = `${environment.apiBase}/compras`;

  /**
   * Inicia la compra en el backend (crea la compra PENDIENTE + preferencia MP)
   */
  private opcionesPago$: Observable<OpcionesCompra> | null = null;

  /** Lo que se apaga de la compra online en Sistema > Módulos. Se pide una vez. */
  opcionesPago(): Observable<OpcionesCompra> {
    this.opcionesPago$ ??= this.http.get<OpcionesCompra>(`${this.apiUrl}/opciones-pago`).pipe(
      catchError((err) => {
        this.opcionesPago$ = null;
        return throwError(() => err);
      }),
      shareReplay(1)
    );
    return this.opcionesPago$;
  }

  iniciarCompraConPago(compraRequest: any): Observable<CompraResponseDTO> {
    return this.http.post<CompraResponseDTO>(`${this.apiUrl}/iniciar-pago`, compraRequest);
  }

  /**
   * Sólo ADMIN: genera una reserva sin cobrar nada por acá (invitados, ventas por agencia con
   * el cobro resuelto por fuera, etc). La forma de pago del cuerpo se ignora en el backend,
   * siempre queda como RESERVA_ADMIN — no hace falta mandarla acá.
   */
  generarReserva(compraRequest: any): Observable<CompraResponseDTO> {
    return this.http.post<CompraResponseDTO>(`${environment.apiBase}/interno/compras/generar-reserva`, compraRequest);
  }

  /**
   * Consulta en el backend el estado actual de la compra guardada en DB.
   */
  obtenerEstadoCompra(compraId: number): Observable<EstadoCompraResponse> {
    return this.http.get<EstadoCompraResponse>(`${this.apiUrl}/${compraId}/estado`);
  }

  /** Resumen público de la compra (sin datos de contacto, DNI enmascarado). */
  obtenerCompra(compraId: number): Observable<CompraResponseDTO> {
    return this.http.get<CompraResponseDTO>(`${this.apiUrl}/${compraId}`);
  }

  /** Mismo resumen, a partir del código de reserva: es lo que Mercado Pago devuelve en external_reference. */
  obtenerCompraPorCodigo(codigoReserva: string): Observable<CompraResponseDTO> {
    return this.http.get<CompraResponseDTO>(`${this.apiUrl}/codigo/${encodeURIComponent(codigoReserva)}`);
  }

  /**
   * Cotiza el subtotal aplicando los descuentos por grupo/forma de pago, sin persistir nada.
   */
  cotizar(cotizacionRequest: any): Observable<CotizacionResponseDTO> {
    return this.http.post<CotizacionResponseDTO>(`${this.apiUrl}/cotizar`, cotizacionRequest);
  }

  /**
   * Fuerza una reconciliación directa contra la API de Mercado Pago (no depende del
   * webhook). Se llama al volver del pago y como respaldo si el monitoreo del popup
   * no logra confirmar nada por su cuenta.
   */
  /** Anota qué pasó con la ventana de pago, para Reportes. No importa si falla. */
  registrarEventoPago(compraId: number, codigoReserva: string, tipo: string): void {
    this.http.post(`${this.apiUrl}/${compraId}/evento-pago`, { codigoReserva, tipo }).subscribe({ error: () => {} });
  }

  verificarPago(compraId: number): Observable<EstadoCompraResponse> {
    return this.http.post<EstadoCompraResponse>(`${this.apiUrl}/${compraId}/verificar-pago`, {});
  }
}
