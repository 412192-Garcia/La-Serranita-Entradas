import { Component, HostListener, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { ToastService } from '../shared/toast/toast.service';
import { ConfirmacionService } from '../shared/confirmacion/confirmacion.service';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { BoleteriaService, EstadoCompra, Reserva } from '../services/boleteria.service';
import { esRegalo } from '../shared/reserva-vista.util';
import { aFechaISO } from '../shared/fecha.util';
import { Calendario } from '../compra/calendario/calendario';
import { DatePipe } from '@angular/common';
import { CabeceraInterna } from '../shared/cabecera-interna/cabecera-interna';
import { CajaService, Caja } from '../services/caja.service';
import { AperturaCaja } from '../pos/apertura-caja/apertura-caja';
import { LucideEllipsisVertical, LucideChevronDown, LucideDownload, LucideListFilter, LucideX } from '@lucide/angular';
import { SesionService } from '../services/sesion.service';
import { ExportacionService, guardarArchivo, mensajeErrorDescarga } from '../services/exportacion.service';
import { Modal } from '../shared/modal/modal';
import { cerrarConAtrasEnCelular } from '../shared/modal/atras.service';
import { TourStep } from '../shared/tour/tour';
import { DetectorEscaneoDni } from '../shared/escaner-dni.util';
import {
  ESTADOS_ANTICIPADA_PRINCIPALES,
  ESTADOS_ANTICIPADA_SECUNDARIOS,
  ReservasBusqueda,
} from '../reservas/busqueda-reservas';
import { BuscadorReservas } from '../reservas/buscador-reservas/buscador-reservas';
import { PanelRegalos } from '../reservas/panel-regalos/panel-regalos';
import { ListadoReservas } from '../reservas/listado-reservas/listado-reservas';

/** ~7 pasos, todos apuntando a elementos siempre presentes en el DOM (nada detrás de "Más
 * filtros" ni de una fila de resultado puntual, que dependen de los datos del momento). La única
 * excepción es el botón de regalos, que sólo existe si hay: ese paso trae un `alternativo`. */
const PASOS_TUTORIAL: TourStep[] = [
  {
    selector: '[data-tour="caja"]',
    titulo: 'Tu caja',
    texto: 'Si querés que lo que cobrás acá se sume a una caja, abrila. Para validar o cobrar no hace falta.',
  },
  {
    selector: '[data-tour="buscador"]',
    titulo: 'Buscar una reserva',
    texto: 'Buscá por DNI, nombre, email o código de reserva. También podés escanear el DNI.',
  },
  {
    selector: '[data-tour="fecha"]',
    titulo: 'Día a consultar',
    texto: 'Elegí un día puntual, o tocá "Ver todas las fechas" para buscar sin importar cuándo es la visita. Ahí podés verlas por semana o por mes.',
  },
  {
    selector: '[data-tour="regalos"]',
    // El botón sólo existe si hay regalos: sin ellos se resalta la barra de fecha, que siempre está.
    alternativo: '[data-tour="fecha"]',
    titulo: 'Regalos y reservas sin fecha',
    texto: 'Acá están los regalos y las reservas sin fecha. En un regalo, el nombre y DNI son de quien lo recibe.',
  },
  {
    selector: '[data-tour="estado"]',
    alternativo: '[data-tour="boton-filtros"]',
    titulo: 'Pagadas o a cobrar',
    texto: 'Filtrá entre lo que falta cobrar en caja, lo pagado online y lo que ya entró. Al buscar a alguien se ven todos los estados.',
  },
  {
    selector: '[data-tour="mas-filtros"]',
    alternativo: '[data-tour="boton-filtros"]',
    titulo: 'Más filtros',
    texto: 'Más filtros: otros estados, tipo de venta, forma de pago y código de descuento.',
  },
  {
    selector: '[data-tour="resultados"]',
    titulo: 'Validar o cobrar',
    texto: 'Validá el ingreso o cobrá con el botón de cada reserva. En el menú ⋮ podés ver todos los datos de la compra, marcar que faltó alguien (lo que no se usó sale en un voucher para la cantina), editar el contacto, cambiar la fecha, reenviar el mail, ver la factura o reembolsar.',
  },
];

/** Sólo para administradores. */
const PASO_DESCARGAR: TourStep = {
  selector: '[data-tour="descargar"]',
  alternativo: '[data-tour="boton-filtros"]',
  titulo: 'Descargar planilla',
  texto: 'Bajá en Excel las compras o los clientes de lo que estás viendo, con los filtros que elegiste.',
};

/**
 * Control de Accesos: buscar una reserva y validar el ingreso o cobrarla. Es la pantalla completa
 * (cabecera, caja, filtros y el menú ⋮ con editar / reenviar mail / reembolsar); el buscador, el
 * listado y la fila los comparte con el panel de anticipadas del POS (ver `reservas/`).
 */
import { FacturaCompraModal } from '../shared/factura-compra-modal/factura-compra-modal';
import { FacturaService } from '../services/factura.service';
import { FichaCompraModal } from '../reservas/ficha-compra-modal/ficha-compra-modal';
@Component({
  selector: 'app-boleteria',
  imports: [
    FormsModule,
    Calendario,
    DatePipe,
    CabeceraInterna,
    AperturaCaja,
    Modal,
    BuscadorReservas,
    PanelRegalos,
    ListadoReservas,
    LucideEllipsisVertical,
    LucideChevronDown,
    LucideListFilter,
    LucideDownload,
    LucideX,
    FacturaCompraModal,
    FichaCompraModal,
  ],
  providers: [ReservasBusqueda],
  templateUrl: './boleteria.html',
  styleUrl: './boleteria.css',
})
export class Boleteria implements OnInit, OnDestroy {
  private boleteriaService = inject(BoleteriaService);
  private toast = inject(ToastService);
  private confirmacion = inject(ConfirmacionService);
  private cajaService = inject(CajaService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);
  protected busqueda = inject(ReservasBusqueda);

  private sesion = inject(SesionService);
  private exportacionService = inject(ExportacionService);
  protected esAdmin = this.sesion.esAdmin;
  readonly pasosTutorial = this.sesion.esAdmin()
    ? [...PASOS_TUTORIAL.slice(0, -1), PASO_DESCARGAR, PASOS_TUTORIAL[PASOS_TUTORIAL.length - 1]]
    : PASOS_TUTORIAL;

  exportando = signal<'compras' | 'clientes' | null>(null);

  descargar(que: 'compras' | 'clientes'): void {
    if (this.exportando()) return;
    this.exportando.set(que);
    const filtro = this.busqueda.filtroExportacion();
    const pedido = que === 'compras' ? this.exportacionService.compras(filtro) : this.exportacionService.clientes(filtro);
    pedido.subscribe({
      next: (csv) => {
        this.exportando.set(null);
        const sufijo = filtro.fecha ?? 'todas-las-fechas';
        guardarArchivo(csv, `${que}-${sufijo}.csv`);
      },
      error: async (err) => {
        this.exportando.set(null);
        this.toast.error(await mensajeErrorDescarga(err));
      },
    });
  }
  /** En celular el foco levantaría el teclado y taparía la barra de abajo. */
  readonly autoenfocar = !window.matchMedia('(pointer: coarse) and (max-width: 600px)').matches;

  readonly estadosPrincipales = ESTADOS_ANTICIPADA_PRINCIPALES;
  readonly estadosSecundarios = ESTADOS_ANTICIPADA_SECUNDARIOS;

  constructor() {
    // Es una pantalla de control: también se ven las que ya entraron (el POS muestra sólo las que faltan).
    this.busqueda.usarEstadosPorDefecto(['RESERVADO_EFECTIVO', 'APROBADO', 'USADO']);
  }

  toggleEstado(estado: EstadoCompra): void {
    if (!this.busqueda.toggleEstado(estado)) this.toast.info('Dejá al menos un estado elegido.');
  }

  /** undefined = todavía no llegó la respuesta; null = no tiene ninguna caja abierta. */
  cajaActual = signal<Caja | null | undefined>(undefined);
  mostrarAperturaCaja = signal(false);

  /** El propio indicador de "caja cerrada" duplica como botón para abrirla, sin tener que ir a Vender entradas. */
  onCajaAbierta(caja: Caja): void {
    this.cajaActual.set(caja);
    this.mostrarAperturaCaja.set(false);
  }

  /** Estado/Forma de pago quedan colapsados por defecto: son los filtros que casi no se tocan en el uso diario. */
  mostrarMasFiltros = signal(false);

  filtrosCelularAbiertos = signal(false);
  private atrasMenu = cerrarConAtrasEnCelular(
    () => this.menuAbiertoId() !== null,
    () => this.menuAbiertoId.set(null),
  );
  private atrasFiltros = cerrarConAtrasEnCelular(
    () => this.filtrosCelularAbiertos(),
    () => this.filtrosCelularAbiertos.set(false),
  );

  /** En la hoja de celular entran todos los filtros: no hace falta el paso de "Más filtros". */
  abrirFiltrosCelular(): void {
    this.mostrarMasFiltros.set(true);
    this.filtrosCelularAbiertos.set(true);
  }

  /** Detecta un escaneo de DNI cuando el foco no está en un campo de texto (ver DetectorEscaneoDni). */
  private detectorEscaneo = new DetectorEscaneoDni((escaneo) => {
    if (this.busqueda.buscando()) return;
    this.busqueda.texto.set(escaneo);
    this.busqueda.buscar();
  });

  ngOnInit(): void {
    // La opción "Factura" del menú depende de esto: entrando directo acá (sin pasar por el POS) no se sabía.
    this.facturaService.actualizarEstadoServicio();
    // Si se llega acá desde el escaneo de fondo del POS, ya viene con el DNI: precargamos el
    // buscador y disparamos la búsqueda en vez de la de "hoy" por defecto. Se limpia el query
    // param enseguida para que un refresh no repita la búsqueda ni el botón "atrás" quede
    // pegado en esta URL.
    const dniDesdeEscaneo = this.route.snapshot.queryParamMap.get('dni');
    if (dniDesdeEscaneo) {
      this.busqueda.texto.set(dniDesdeEscaneo);
      this.busqueda.buscar();
      this.router.navigate([], { relativeTo: this.route, queryParams: {}, replaceUrl: true });
    } else {
      // Al entrar, mostramos directamente lo accionable de hoy: es lo que un boletero
      // necesita ver primero, sin tener que buscar nada.
      this.busqueda.ejecutarBusqueda();
    }

    // Acá no se abre/cierra caja (eso es en Vender entradas), pero conviene saber de
    // un vistazo si ya la abriste antes de mandarte a buscar una reserva para cobrar.
    this.cajaService.getActual().subscribe({
      next: (caja) => this.cajaActual.set(caja),
      error: (err) => {
        console.error('Error al consultar la caja actual:', err);
        this.cajaActual.set(null);
      },
    });
  }

  @HostListener('window:keydown', ['$event'])
  onKeydownGlobal(event: KeyboardEvent): void {
    if (event.key === 'Escape' && this.menuAbiertoId() !== null) {
      this.menuAbiertoId.set(null);
      return;
    }
    this.detectorEscaneo.procesarTecla(event);
  }

  ngOnDestroy(): void {
    this.detectorEscaneo.destruir();
  }

  // ---------- Menú de acciones (deshacer / editar contacto / reenviar mail / reembolsar) ----------

  /** Igual al límite que ya valida el backend (`CompraServiceImpl.deshacerValidacion`): un
   * "Deshacer validación" en el menú "⋮", disponible más allá de los 8s de la fila roja —para
   * cuando el error se nota minutos después, no al toque— pero no ilimitado, porque más allá
   * de esta ventana el backend lo rechaza igual (y correr más ese límite ahí arriescaría
   * descuadrar una caja que ya se cerró con esa venta adentro). */
  private static readonly VENTANA_DESHACER_MENU_MS = 2_400_000;

  menuAbiertoId = signal<number | null>(null);

  /** La factura de una compra (anticipada o de puerta): ver, mandar, anular o facturar. */
  private facturaService = inject(FacturaService);
  readonly facturacionHabilitada = this.facturaService.habilitada;
  facturaDe = signal<Reserva | null>(null);

  abrirFactura(reserva: Reserva, event: MouseEvent): void {
    event.stopPropagation();
    this.menuAbiertoId.set(null);
    this.facturaDe.set(reserva);
  }

  fichaDe = signal<Reserva | null>(null);

  abrirFicha(reserva: Reserva, event: MouseEvent): void {
    event.stopPropagation();
    this.menuAbiertoId.set(null);
    this.fichaDe.set(reserva);
  }

  toggleMenu(reserva: Reserva, event: MouseEvent): void {
    event.stopPropagation();
    this.menuAbiertoId.update((actual) => (actual === reserva.id ? null : reserva.id));
  }

  @HostListener('document:click')
  cerrarMenu(): void {
    this.menuAbiertoId.set(null);
  }

  editando = signal<Reserva | null>(null);
  /** dni/receptorDni: cuál de los dos aplica depende de esRegaloDe(reserva) — un titular normal
   * usa dni, un regalo usa receptorDni (es el que se presenta en la puerta para ingresar). */
  formEdit = { nombre: '', apellido: '', dni: '', email: '', telefono: '', receptorDni: '' };
  guardandoEdit = signal(false);
  errorEdit = signal<string | null>(null);

  /** Sin fecha de visita = regalo: el DNI que vale para entrar es el de quien lo recibe, no el
   * del comprador (ver receptorDni en Compra). */
  esRegaloDe(reserva: Reserva): boolean {
    return esRegalo(reserva);
  }

  abrirEdicion(reserva: Reserva, event: MouseEvent): void {
    event.stopPropagation();
    this.menuAbiertoId.set(null);
    this.errorEdit.set(null);
    this.formEdit = {
      nombre: reserva.cliente?.nombre ?? '',
      apellido: reserva.cliente?.apellido ?? '',
      dni: reserva.cliente?.dni ?? '',
      email: reserva.contactEmail ?? '',
      telefono: reserva.contactPhone ?? '',
      receptorDni: reserva.receptorDni ?? '',
    };
    this.editando.set(reserva);
  }

  cancelarEdicion(): void {
    this.editando.set(null);
    this.errorEdit.set(null);
  }

  async guardarEdicion(): Promise<void> {
    const reserva = this.editando();
    if (!reserva || this.guardandoEdit()) return;

    // El DNI es lo que se compara contra el documento real en la puerta: si se está por
    // cambiar, mejor confirmar — no es un dato de contacto cualquiera como el teléfono.
    const dniTitularCambio = !this.esRegaloDe(reserva) && this.formEdit.dni.trim() !== (reserva.cliente?.dni ?? '');
    const dniReceptorCambio = this.esRegaloDe(reserva) && this.formEdit.receptorDni.trim() !== (reserva.receptorDni ?? '');
    if (dniTitularCambio || dniReceptorCambio) {
      const confirmado = await this.confirmacion.pedir({
        titulo: 'Cambiar el DNI',
        mensaje: 'Vas a cambiar el DNI de esta reserva. Es el que se pide al ingresar.',
        aceptar: 'Cambiar el DNI',
      });
      if (!confirmado) return;
    }

    this.guardandoEdit.set(true);
    this.errorEdit.set(null);

    this.boleteriaService.editarContacto(reserva.id, { ...this.formEdit }).subscribe({
      next: (actualizada) => {
        this.busqueda.reemplazarEnResultado(actualizada);
        this.guardandoEdit.set(false);
        this.editando.set(null);
      },
      error: (err) => {
        console.error('Error al editar el contacto:', err);
        this.errorEdit.set(typeof err?.error === 'string' ? err.error : 'No se pudo guardar los cambios.');
        this.guardandoEdit.set(false);
      },
    });
  }

  // ---------- Cambiar la fecha de visita ----------

  /** Anticipadas que todavía no ingresaron. Un regalo no: el día lo elige quien lo recibe. */
  puedeCambiarFecha(reserva: Reserva): boolean {
    return (reserva.estado === 'APROBADO' || reserva.estado === 'RESERVADO_EFECTIVO') && !esRegalo(reserva);
  }

  cambiandoFecha = signal<Reserva | null>(null);
  fechaNueva = signal<Date | null>(null);
  avisarPorMail = signal(true);
  guardandoFecha = signal(false);
  errorFecha = signal<string | null>(null);

  abrirCambioFecha(reserva: Reserva, event: MouseEvent): void {
    event.stopPropagation();
    this.menuAbiertoId.set(null);
    this.fechaNueva.set(null);
    this.avisarPorMail.set(!!reserva.contactEmail);
    this.errorFecha.set(null);
    this.cambiandoFecha.set(reserva);
  }

  cerrarCambioFecha(): void {
    if (this.guardandoFecha()) return;
    this.cambiandoFecha.set(null);
  }

  guardarFecha(): void {
    const reserva = this.cambiandoFecha();
    const fecha = this.fechaNueva();
    if (!reserva || !fecha || this.guardandoFecha()) return;

    this.guardandoFecha.set(true);
    this.errorFecha.set(null);
    const avisar = this.avisarPorMail() && !!reserva.contactEmail;

    this.boleteriaService.cambiarFecha(reserva.id, aFechaISO(fecha), avisar).subscribe({
      next: () => {
        this.guardandoFecha.set(false);
        this.cambiandoFecha.set(null);
        this.toast.exito(`Reserva #${reserva.codigoReserva} pasada al ${fecha.toLocaleDateString('es-AR')}${avisar ? ', con aviso por mail' : ''}.`);
        // Cambió de día: se rehace la búsqueda para que aparezca donde corresponde (otro día, o
        // fuera del bloque de sin fecha).
        this.busqueda.ejecutarBusqueda();
      },
      error: (err) => {
        console.error('Error al cambiar la fecha:', err);
        this.errorFecha.set(typeof err?.error === 'string' && err.error ? err.error : 'No se pudo cambiar la fecha.');
        this.guardandoFecha.set(false);
      },
    });
  }

  reenviandoId = signal<number | null>(null);

  reenviarMail(reserva: Reserva, event: MouseEvent): void {
    event.stopPropagation();
    this.menuAbiertoId.set(null);
    this.reenviandoId.set(reserva.id);

    this.boleteriaService.reenviarMail(reserva.id).subscribe({
      next: () => {
        this.reenviandoId.set(null);
        this.toast.exito(`Mail reenviado (compra #${reserva.codigoReserva}).`);
      },
      error: (err) => {
        console.error('Error al reenviar el mail:', err);
        this.reenviandoId.set(null);
        this.toast.error(typeof err?.error === 'string' && err.error ? err.error : 'No se pudo reenviar el mail.');
      },
    });
  }

  /** Sólo tiene sentido para lo pagado online que todavía no ingresó: es lo único que se reembolsa. */
  puedeReembolsar(reserva: Reserva): boolean {
    return reserva.estado === 'APROBADO' && reserva.formaPago !== 'RESERVA_ADMIN';
  }

  /** Una reserva generada desde Acciones no se cobró por la app: no hay nada que devolver, se cancela. */
  puedeCancelarReserva(reserva: Reserva): boolean {
    return reserva.estado === 'APROBADO' && reserva.formaPago === 'RESERVA_ADMIN';
  }

  /** Habilita "Deshacer validación" en el menú "⋮" para cualquier USADO reciente, más allá de
   * los 8s de la fila roja — el backend vuelve a chequear la ventana igual, así que esto es
   * sólo para no mostrar un botón que de entrada ya sabemos que va a fallar. */
  puedeDeshacerDesdeMenu(reserva: Reserva): boolean {
    if (reserva.estado !== 'USADO' || !reserva.fechaValidacion) return false;
    const validado = new Date(reserva.fechaValidacion).getTime();
    return Date.now() - validado < Boleteria.VENTANA_DESHACER_MENU_MS;
  }

  reembolsandoId = signal<number | null>(null);

  async reembolsar(reserva: Reserva, event: MouseEvent): Promise<void> {
    event.stopPropagation();
    this.menuAbiertoId.set(null);
    const confirmado = await this.confirmacion.pedir({
      titulo: 'Reembolsar la compra',
      mensaje: `Se le devuelve al cliente la compra #${reserva.codigoReserva} por $${reserva.montoTotal} por Mercado Pago. No se puede deshacer.`,
      aceptar: 'Reembolsar',
      peligro: true,
    });
    if (!confirmado) return;

    this.reembolsandoId.set(reserva.id);
    this.busqueda.errorAccion.set(null);

    this.boleteriaService.reembolsar(reserva.id).subscribe({
      next: (actualizada) => {
        this.busqueda.reemplazarEnResultado(actualizada);
        this.reembolsandoId.set(null);
      },
      error: (err) => {
        console.error('Error al reembolsar:', err);
        this.busqueda.errorAccion.set(typeof err?.error === 'string' ? err.error : 'No se pudo procesar el reembolso.');
        this.reembolsandoId.set(null);
      },
    });
  }

  async cancelarReserva(reserva: Reserva, event: MouseEvent): Promise<void> {
    event.stopPropagation();
    this.menuAbiertoId.set(null);
    const confirmado = await this.confirmacion.pedir({
      titulo: 'Cancelar la reserva',
      mensaje: `La reserva #${reserva.codigoReserva} queda cancelada y ya no se puede usar para ingresar. No se puede deshacer.`,
      aceptar: 'Cancelar reserva',
      peligro: true,
    });
    if (!confirmado) return;

    this.reembolsandoId.set(reserva.id);
    this.busqueda.errorAccion.set(null);

    this.boleteriaService.cancelarReserva(reserva.id).subscribe({
      next: (actualizada) => {
        this.busqueda.reemplazarEnResultado(actualizada);
        this.reembolsandoId.set(null);
      },
      error: (err) => {
        console.error('Error al cancelar la reserva:', err);
        this.busqueda.errorAccion.set(typeof err?.error === 'string' ? err.error : 'No se pudo cancelar la reserva.');
        this.reembolsandoId.set(null);
      },
    });
  }
}
