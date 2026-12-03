import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { LucideArrowLeft, LucideChevronLeft, LucideChevronRight } from '@lucide/angular';
import { ReporteService } from '../services/reporte.service';
import { FacturaService } from '../services/factura.service';
import { Caja, CajaService, CajaDelDia } from '../services/caja.service';
import { ReporteResumen } from '../models/reporte';
import { CabeceraInterna } from '../shared/cabecera-interna/cabecera-interna';
import { ResumenCierre } from '../cajas/resumen-cierre/resumen-cierre';
import { CajaOperaciones } from '../cajas/caja-operaciones/caja-operaciones';
import { cerrarConAtrasEnCelular } from '../shared/modal/atras.service';
import { ToastService } from '../shared/toast/toast.service';
import { MarcaFaltaFacturar } from '../shared/marca-falta-facturar/marca-falta-facturar';
import { Spinner } from '../shared/spinner/spinner';
import { PesosPipe } from '../shared/pesos.pipe';
import { TourStep } from '../shared/tour/tour';
import { aFechaISO } from '../shared/fecha.util';

const PASOS_TUTORIAL: TourStep[] = [
  {
    selector: '[data-tour="selector-dia"]',
    titulo: 'Qué día ver',
    texto: 'Arranca en hoy. Con las flechas o la fecha podés ver un día anterior.',
  },
  {
    selector: '[data-tour="resumen-hoy"]',
    titulo: 'Cómo viene el día',
    texto: 'Las entradas pagas que ingresaron y lo recaudado en el día.',
  },
  {
    selector: '[data-tour="cajas-del-dia"]',
    titulo: 'Cajas del día',
    texto: 'Las cajas que se abrieron ese día y cuánto vendieron. Tocá una para ver el detalle.',
  },
];

function hoyISO(): string {
  return aFechaISO(new Date());
}

const MINIMO_ENTRE_RECARGAS_MS = 60_000;

@Component({
  selector: 'app-dashboard-hoy',
  imports: [PesosPipe, DatePipe, FormsModule, CabeceraInterna, Spinner, ResumenCierre, CajaOperaciones, LucideArrowLeft, LucideChevronLeft, LucideChevronRight, MarcaFaltaFacturar],
  templateUrl: './hoy.html',
  styleUrls: ['../configuracion/configuracion-shared.css', './hoy.css'],
})
export class DashboardHoy implements OnInit, OnDestroy {
  private reporteService = inject(ReporteService);
  private cajaService = inject(CajaService);

  readonly pasosTutorial = PASOS_TUTORIAL;

  cargando = signal(false);
  error = signal<string | null>(null);
  resumen = signal<ReporteResumen | null>(null);

  private toast = inject(ToastService);
  private facturaService = inject(FacturaService);
  readonly facturacionHabilitada = this.facturaService.habilitada;

  hoy = signal(hoyISO());
  /** Null = hoy: si pasa la medianoche con la pantalla abierta, sigue al día nuevo. */
  private diaElegido = signal<string | null>(null);
  dia = computed(() => this.diaElegido() ?? this.hoy());
  esHoy = computed(() => this.dia() === this.hoy());

  cargandoCajas = signal(false);
  errorCajas = signal(false);
  cajas = signal<CajaDelDia[]>([]);

  faltaFacturarVisto(cajaId: number): void {
    this.cajas.update(cs => cs.map(c => c.id === cajaId ? { ...c, faltaFacturarVisto: true } : c));
  }

  /** Caja con el detalle desplegado debajo de su fila. */
  cajaExpandidaId = signal<number | null>(null);
  /** Su cierre. Null en una abierta: se muestran sus operaciones. */
  cierre = signal<Caja | null>(null);
  cargandoDetalle = signal(false);
  private pedidoDetalle = new Subscription();

  /** En celular el detalle ocupa toda la pantalla: el botón atrás lo cierra. */
  private atrasDetalle = cerrarConAtrasEnCelular(
    () => this.cajaExpandidaId() !== null,
    () => this.cerrarDetalle(),
  );

  private pedidosDelDia = new Subscription();

  elegirDia(fecha: string | null): void {
    // El input queda vacío si borran la fecha, y al tipear pasa por años como 0002.
    if (!fecha || fecha < '2000-01-01' || fecha === this.dia()) return;
    this.hoy.set(hoyISO());
    if (fecha > this.hoy()) return;
    this.diaElegido.set(fecha === this.hoy() ? null : fecha);
    this.cerrarDetalle();
    this.resumen.set(null);
    this.cajas.set([]);
    this.cargar();
  }

  moverDia(dias: number): void {
    const [anio, mes, dia] = this.dia().split('-').map(Number);
    this.elegirDia(aFechaISO(new Date(anio, mes - 1, dia + dias)));
  }

  verCaja(caja: CajaDelDia): void {
    const yaAbierta = this.cajaExpandidaId() === caja.id;
    this.cerrarDetalle();
    if (yaAbierta) return;

    this.cajaExpandidaId.set(caja.id);
    if (!caja.fechaCierre) return;

    this.cargandoDetalle.set(true);
    this.pedidoDetalle = this.cajaService.obtenerDetalle(caja.id).subscribe({
      next: (c) => {
        this.cierre.set(c);
        this.cargandoDetalle.set(false);
      },
      error: (err) => {
        console.error('Error al cargar la caja:', err);
        this.toast.error('No se pudo cargar la caja.');
        this.cerrarDetalle();
      },
    });
  }

  cerrarDetalle(): void {
    this.pedidoDetalle.unsubscribe();
    this.cajaExpandidaId.set(null);
    this.cierre.set(null);
    this.cargandoDetalle.set(false);
  }

  private ultimaCarga = 0;

  /** Al volver a la app (el celular la deja en segundo plano) los números pueden estar viejos. */
  private alVolverALaApp = (): void => {
    if (document.visibilityState === 'visible' && Date.now() - this.ultimaCarga > MINIMO_ENTRE_RECARGAS_MS) {
      this.cargar();
    }
  };

  ngOnInit(): void {
    this.facturaService.actualizarEstadoServicio();
    this.cargar();
    document.addEventListener('visibilitychange', this.alVolverALaApp);
  }

  ngOnDestroy(): void {
    this.pedidoDetalle.unsubscribe();
    this.pedidosDelDia.unsubscribe();
    document.removeEventListener('visibilitychange', this.alVolverALaApp);
  }

  cargar(): void {
    this.hoy.set(hoyISO());
    const dia = this.dia();
    // Al cambiar rápido de día no puede llegar último el pedido del día anterior.
    this.pedidosDelDia.unsubscribe();
    this.pedidosDelDia = new Subscription();
    this.ultimaCarga = Date.now();

    this.cargando.set(true);
    this.error.set(null);
    this.pedidosDelDia.add(this.reporteService.getResumen(dia, dia).subscribe({
      next: (r) => {
        this.resumen.set(r);
        this.cargando.set(false);
      },
      error: (err) => {
        console.error('Error al cargar el resumen de hoy:', err);
        this.error.set('No se pudo cargar el resumen del día.');
        this.resumen.set(null);
        this.cargando.set(false);
      },
    }));

    this.cargandoCajas.set(true);
    this.errorCajas.set(false);
    this.pedidosDelDia.add(this.cajaService.obtenerCajasDelDia(dia).subscribe({
      next: (cs) => {
        this.cajas.set(cs);
        this.cargandoCajas.set(false);
      },
      error: (err) => {
        console.error('Error al cargar las cajas:', err);
        this.errorCajas.set(true);
        this.cerrarDetalle();
        this.cargandoCajas.set(false);
      },
    }));

  }

  /** Entradas con cargo que ingresaron en el día: vendidas en la puerta y anticipadas validadas. */
  desglosePersonasHoy(r: ReporteResumen): { puerta: number; anticipada: number } {
    return r.afluenciaDiaria.reduce(
      (acc, d) => ({
        puerta: acc.puerta + d.pasesVendidosBoleteria,
        anticipada: acc.anticipada + d.pasesValidadosAnticipada,
      }),
      { puerta: 0, anticipada: 0 },
    );
  }

  /** Anticipadas reservadas para VENIR hoy (por fecha de visita), estén ya validadas o no. */
  anticipadasParaHoy(r: ReporteResumen): number {
    return r.afluenciaDiaria.reduce((acc, d) => acc + d.pasesVendidosAnticipada, 0);
  }

  /** Recaudación de hoy vendida/cobrada en el parque: todo lo cobrado en boletería salvo lo
   * pagado online por Mercado Pago (eso es la recaudación anticipada web, aparte). */
  recaudacionParque(r: ReporteResumen): { monto: number; cantidad: number; entradas: number } {
    const recaudado = r.recaudacionPorFormaPago
      .filter((f) => f.formaPago !== 'MERCADO_PAGO')
      .reduce((acc, f) => ({ monto: acc.monto + f.monto, cantidad: acc.cantidad + f.cantidad }), { monto: 0, cantidad: 0 });
    return { ...recaudado, entradas: r.entradasCobradasParque };
  }

  /** Recaudación de hoy por anticipadas pagadas online (Mercado Pago), sin importar para qué
   * día de visita sean. */
  recaudacionAnticipadaWeb(r: ReporteResumen): { monto: number; cantidad: number; entradas: number } {
    const recaudado = r.recaudacionPorFormaPago
      .filter((f) => f.formaPago === 'MERCADO_PAGO')
      .reduce((acc, f) => ({ monto: acc.monto + f.monto, cantidad: acc.cantidad + f.cantidad }), { monto: 0, cantidad: 0 });
    return { ...recaudado, entradas: r.entradasCobradasWeb };
  }
}
