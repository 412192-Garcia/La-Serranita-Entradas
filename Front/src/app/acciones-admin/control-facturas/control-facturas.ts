import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { ToastService } from '../../shared/toast/toast.service';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  LucideBanknote,
  LucideChevronDown,
  LucideCircleAlert,
  LucideCircleCheck,
  LucideCreditCard,
  LucideDownload,
  LucideFileText,
  LucideRefreshCw,
  LucideShieldCheck,
} from '@lucide/angular';
import { ControlFacturacion, Facturado, VentaSinFactura, TotalesFacturacion, esNotaDeCredito, nombreComprobante, numeroComprobante } from '../../models/factura';
import { FacturaService } from '../../services/factura.service';
import { PesosPipe } from '../../shared/pesos.pipe';
import { AtrasService } from '../../shared/modal/atras.service';
import { Spinner } from '../../shared/spinner/spinner';
import { FichaCompraModal } from '../../reservas/ficha-compra-modal/ficha-compra-modal';
import { FacturaCompraModal } from '../../shared/factura-compra-modal/factura-compra-modal';
import { Reserva } from '../../services/boleteria.service';
import { etiquetaFormaPago } from '../../models/forma-pago';
import { aFechaISO } from '../../shared/fecha.util';

const DIAS_AVISO_CERTIFICADO = 30;
const VENTAS_POR_PAGINA = 10;

/**
 * Acciones > Facturación > Control: lo que hay que mirar de la facturación sin entrar a la base.
 * - Estado: vencimiento del certificado de ARCA, control nocturno de numeración y facturas con
 *   problema (los tres prenden el aviso de la campanita).
 * - Facturas con problema: en ERROR (se reintentan desde acá) o trabadas en reintentos.
 * - Facturado: totales del período por origen y las ventas con tarjeta o QR que no tienen factura.
 * - Comprobantes emitidos: totales del período y el CSV con todos los comprobantes.
 */
@Component({
  selector: 'app-control-facturas',
  imports: [FormsModule, DatePipe, PesosPipe, Spinner, LucideBanknote, LucideChevronDown, LucideCircleAlert, LucideCircleCheck, LucideCreditCard, LucideDownload,
    FichaCompraModal, FacturaCompraModal, LucideFileText, LucideRefreshCw, LucideShieldCheck],
  templateUrl: './control-facturas.html',
  styleUrl: './control-facturas.css',
})
export class ControlFacturas implements OnInit {
  private facturaService = inject(FacturaService);
  private toast = inject(ToastService);
  private atras = inject(AtrasService);
  private destroyRef = inject(DestroyRef);

  readonly numeroComprobante = numeroComprobante;
  readonly diasAviso = DIAS_AVISO_CERTIFICADO;

  control = signal<ControlFacturacion | null>(null);
  cargando = signal(true);
  error = signal<string | null>(null);

  controlando = signal(false);
  reintentandoId = signal<number | null>(null);
  reintentandoTodas = signal(false);

  desde = signal(aFechaISO(new Date(new Date().getFullYear(), new Date().getMonth(), 1)));
  hasta = signal(aFechaISO(new Date()));
  totales = signal<TotalesFacturacion[] | null>(null);
  descargando = signal(false);
  errorListado = signal<string | null>(null);

  facturado = signal<Facturado | null>(null);
  cargandoFacturado = signal(false);
  errorFacturado = signal<string | null>(null);
  mostrarVentas = signal(false);
  pagina = signal(0);
  fichaDe = signal<number | null>(null);
  facturaDe = signal<Reserva | null>(null);

  readonly origenes = computed(() => {
    const f = this.facturado();
    if (!f) return [];
    return [
      { nombre: 'Boletería', ...f.boleteria },
      { nombre: 'Online', ...f.online },
      { nombre: 'Manuales', ...f.manual },
    ];
  });
  readonly totalFacturado = computed(() => this.origenes().reduce((suma, o) => suma + o.total, 0));
  readonly montoSinFacturar = computed(() => (this.facturado()?.sinFacturar ?? []).reduce((suma, v) => suma + v.monto, 0));
  readonly paginas = computed(() => Math.ceil((this.facturado()?.sinFacturar.length ?? 0) / VENTAS_POR_PAGINA));
  readonly ventasPagina = computed(() => {
    const desde = this.pagina() * VENTAS_POR_PAGINA;
    return (this.facturado()?.sinFacturar ?? []).slice(desde, desde + VENTAS_POR_PAGINA);
  });

  readonly hayEnError = computed(() => (this.control()?.problemas ?? []).some((p) => p.factura.estado === 'ERROR'));

  /** Neto del período: facturas menos notas de crédito. */
  readonly netoPeriodo = computed(() => {
    const t = this.totales() ?? [];
    return t.reduce((suma, x) => suma + (esNotaDeCredito(x.tipoComprobante) ? -x.total : x.total), 0);
  });

  ngOnInit(): void {
    this.cargar();
    this.verPeriodo();
  }

  verPeriodo(): void {
    this.pagina.set(0);
    this.verFacturado();
    this.verTotales();
  }

  private verFacturado(): void {
    if (!this.periodoValido()) return;
    const desde = this.desde();
    const hasta = this.hasta();
    this.cargandoFacturado.set(true);
    this.errorFacturado.set(null);
    this.facturaService.facturado(desde, hasta).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (f) => {
        // Si ya se eligió otro período, esta respuesta no va.
        if (desde !== this.desde() || hasta !== this.hasta()) return;
        this.facturado.set(f);
        // Al facturar la última de una página, esa página ya no existe.
        this.pagina.set(Math.max(0, Math.min(this.pagina(), this.paginas() - 1)));
        this.cargandoFacturado.set(false);
      },
      error: (err) => {
        this.cargandoFacturado.set(false);
        this.errorFacturado.set(this.mensaje(err, 'No se pudo consultar lo facturado.'));
      },
    });
  }

  formasDe(v: VentaSinFactura): string {
    return etiquetaFormaPago(v.formaPago) + (v.formaPagoSecundaria ? ' + ' + etiquetaFormaPago(v.formaPagoSecundaria) : '');
  }

  pasarAFactura(reserva: Reserva): void {
    this.fichaDe.set(null);
    setTimeout(() => this.atras.cuandoTermineDeCerrar(() => this.facturaDe.set(reserva)));
  }

  /** Puede haberse facturado recién: se recalcula. */
  cerrarFactura(): void {
    this.facturaDe.set(null);
    this.verFacturado();
    this.verTotales();
  }

  cargar(): void {
    this.cargando.set(true);
    this.error.set(null);
    this.facturaService
      .control()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => {
          this.control.set(c);
          this.cargando.set(false);
        },
        error: (err) => {
          this.cargando.set(false);
          this.error.set(this.mensaje(err, 'No se pudo consultar el estado de la facturación.'));
        },
      });
  }

  certificadoEnRiesgo(c: ControlFacturacion): boolean {
    return c.diasParaVencer !== null && c.diasParaVencer <= DIAS_AVISO_CERTIFICADO;
  }

  tipoTexto(tipo: number): string {
    return nombreComprobante(tipo);
  }

  controlarAhora(): void {
    this.controlando.set(true);
    this.facturaService.controlarNumeracion().subscribe({
      next: (desfases) => {
        this.controlando.set(false);
        if (desfases.length) this.toast.error('La numeración no coincide con ARCA: revisá los puntos de venta marcados.');
        else this.toast.exito('Numeración controlada: coincide con ARCA.');
        this.cargar();
      },
      error: (err) => {
        this.controlando.set(false);
        this.toast.error(this.mensaje(err, 'No se pudo controlar la numeración.'));
      },
    });
  }

  reintentar(facturaId: number): void {
    this.reintentandoId.set(facturaId);
    this.facturaService.reintentar(facturaId).subscribe({
      next: () => {
        this.reintentandoId.set(null);
        this.toast.exito('Se vuelve a intentar: en unos segundos se actualiza.');
        setTimeout(() => this.cargar(), 3000);
      },
      error: (err) => {
        this.reintentandoId.set(null);
        this.toast.error(this.mensaje(err, 'No se pudo reintentar.'));
      },
    });
  }

  /** Reintenta de a una todas las que están en ERROR (las trabadas en PENDIENTE se reintentan solas). */
  reintentarTodas(): void {
    const ids = (this.control()?.problemas ?? []).filter((p) => p.factura.estado === 'ERROR').map((p) => p.factura.id);
    if (!ids.length) return;
    this.reintentandoTodas.set(true);
    let pendientes = ids.length;
    let fallidas = 0;
    for (const id of ids) {
      this.facturaService.reintentar(id).subscribe({
        next: () => this.terminarUna(--pendientes, fallidas, ids.length),
        error: () => this.terminarUna(--pendientes, ++fallidas, ids.length),
      });
    }
  }

  private terminarUna(pendientes: number, fallidas: number, total: number): void {
    if (pendientes > 0) return;
    this.reintentandoTodas.set(false);
    if (fallidas) this.toast.error(`Se reintentaron ${total - fallidas} de ${total}; ${fallidas} no se pudieron reintentar.`);
    else this.toast.exito(`Se reintentaron ${total}: en unos segundos se actualiza.`);
    setTimeout(() => this.cargar(), 3000);
  }

  periodoValido(): boolean {
    return !!this.desde() && !!this.hasta() && this.desde() <= this.hasta();
  }

  verTotales(): void {
    if (!this.periodoValido()) return;
    this.errorListado.set(null);
    this.facturaService.totales(this.desde(), this.hasta()).subscribe({
      next: (t) => {
        this.totales.set(t);
      },
      error: (err) => {
        this.errorListado.set(this.mensaje(err, 'No se pudieron calcular los totales.'));
      },
    });
  }

  descargarCsv(): void {
    if (!this.periodoValido()) return;
    this.descargando.set(true);
    this.errorListado.set(null);
    this.facturaService.exportar(this.desde(), this.hasta()).subscribe({
      next: (csv) => {
        this.descargando.set(false);
        const url = URL.createObjectURL(csv);
        const enlace = document.createElement('a');
        enlace.href = url;
        enlace.download = `facturas-${this.desde()}-al-${this.hasta()}.csv`;
        enlace.click();
        setTimeout(() => URL.revokeObjectURL(url), 10_000);
      },
      error: (err) => {
        this.descargando.set(false);
        this.errorListado.set(this.mensaje(err, 'No se pudo generar el archivo.'));
      },
    });
  }

  private mensaje(err: unknown, porDefecto: string): string {
    const e = err as { error?: unknown; status?: number };
    if (typeof e?.error === 'string' && e.error.trim()) return e.error;
    if (e?.status === 0) return 'No se pudo contactar con el servidor.';
    return porDefecto;
  }
}
