import {ChangeDetectorRef, Component, DoCheck, ElementRef, NgZone, OnDestroy, OnInit, inject} from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { Calendario } from '../calendario/calendario';
import { SeleccionEntradas } from '../seleccion-entradas/seleccion-entradas';
import { FormCliente } from '../form-cliente/form-cliente';
import { Resumen } from '../resumen/resumen';
import { CompraService } from '../../services/compra.service';
import { ConfiguracionService, HorarioGeneral } from '../../services/configuracion.service';
import { AnaliticaService } from '../../services/analitica.service';
import { aFechaISO } from '../../shared/fecha.util';
import { ThemeService } from '../../services/theme.service';
import { PagoExitoso } from '../../resultado-pago/pago-exitoso/pago-exitoso';
import {FormaPagoType, ResumenCompraData} from "../../models/compra";
import { DiaAbierto } from '../../services/dia-apertura.service';
import { LucideCircleQuestionMark, LucideClock, LucideCloudRain, LucideTriangleAlert } from '@lucide/angular';
import { Modal } from '../../shared/modal/modal';
import { AtrasService, EntradaAtras } from '../../shared/modal/atras.service';
import { Observable, Subscription, concat, of, timer } from 'rxjs';
import { catchError, map, switchMap, take } from 'rxjs/operators';

interface HorarioVista {
  apertura: string;
  cierre: string;
  limiteCompra: string | null;
  /** El día elegido, sólo si tiene un horario distinto al general. */
  fechaEspecial: Date | null;
}

enum etapaCompra {
  SELECCION,
  DATOS,
  RESUMEN
}

@Component({
  selector: 'app-entradas',
  imports: [
    DatePipe,
    FormsModule,
    Calendario,
    SeleccionEntradas,
    FormCliente,
    Resumen,
    PagoExitoso,
    LucideClock,
    LucideCloudRain,
    LucideTriangleAlert,
    LucideCircleQuestionMark,
    Modal
  ],
  templateUrl: './entradas.html',
  styleUrl: './entradas.css',
})
export class Entradas implements OnInit, OnDestroy, DoCheck {
  /** Cada cuánto se le pregunta al backend si el pago se acreditó: seguido los primeros 2 minutos, */
  private static readonly POLL_RAPIDO = { cadaMs: 3000, veces: 40 };
  /** y más espaciado los 8 siguientes. Pasados ~10 min se deja de insistir. */
  private static readonly POLL_LENTO = { cadaMs: 10000, veces: 48 };
  /** Estado sintético para distinguir "cerró la ventana" de un estado real del backend. */
  private static readonly VENTANA_CERRADA = 'VENTANA_CERRADA';
  /** El sitio embebido escucha este "type" para saber que el mensaje es nuestro y no de otra cosa. */
  private static readonly MENSAJE_ALTURA = 'la-serranita-alto';
  /** Pedido al sitio de que lleve su scroll a una altura del iframe (ver llevarVistaA). */
  private static readonly MENSAJE_DESPLAZAR = 'la-serranita-desplazar';

  etapa: etapaCompra = etapaCompra.SELECCION;

  private atras = inject(AtrasService);
  /** Una entrada del historial por cada paso avanzado: el botón atrás vuelve de a un paso. */
  private pasosEnHistorial: EntradaAtras[] = [];

  /** El paso cambia desde muchos lugares: acá se acomoda el historial a lo que quedó. */
  ngDoCheck(): void {
    const deseados = this.pagoConfirmado ? 0 : this.etapa;
    while (this.pasosEnHistorial.length < deseados) {
      const paso: EntradaAtras = {
        cerrar: () => this.volverConAtras(paso),
        estaAbierta: () => this.pasosEnHistorial.includes(paso),
      };
      this.pasosEnHistorial.push(paso);
      this.atras.abrir(paso);
    }
    while (this.pasosEnHistorial.length > deseados) {
      this.atras.cerrado(this.pasosEnHistorial.pop()!);
    }
  }

  /** Con el pago en curso no se vuelve: queda en este paso. */
  private volverConAtras(paso: EntradaAtras): void {
    if (this.procesandoPago) return;
    this.pasosEnHistorial = this.pasosEnHistorial.filter((p) => p !== paso);
    this.volverPasoAnterior();
    this.cdr.markForCheck();
  }

  constructor(private compraService: CompraService,
  private cdr: ChangeDetectorRef,
              private ngZone: NgZone,
              private route: ActivatedRoute,
              private themeService: ThemeService,
              private configuracionService: ConfiguracionService,
              private analitica: AnaliticaService,
              private elementRef: ElementRef<HTMLElement>) {}

  /** Puntos de quiebre por defecto del layout responsive (ver aplicarBreakpoints()). */
  private static readonly ANCHO_MOVIL_DEFECTO = 600;
  private static readonly ANCHO_APILADO_DEFECTO = 1200;

  /** <style> inyectado por aplicarBreakpoints(); se guarda la referencia para poder sacarlo en ngOnDestroy. */
  private estiloBreakpoints: HTMLStyleElement | null = null;

  /**
   * El sitio del parque no puede tocar código ni redeployar para probar un ajuste
   * visual: por eso el embebido acepta esta configuración por query param, en vez de
   * quedar todo hardcodeado. Cubre colores (reusa ThemeService, el mismo motor de "Mi
   * cuenta" del módulo interno), radio de esquinas, los puntos de quiebre del layout
   * responsive y el on/off del panel de info. Los hex viajan SIN "#" (ej.
   * ?primario=2563eb) porque "#" en una URL abre el fragmento y cortaría el resto de
   * los parámetros.
   */
  private aplicarConfigDesdeUrl(): void {
    const params = this.route.snapshot.queryParamMap;
    const aHex = (valor: string | null): string | null => (valor && /^[0-9a-fA-F]{6}$/.test(valor)) ? `#${valor}` : null;
    const aEntero = (valor: string | null): number | null => {
      const n = Number(valor);
      return valor !== null && Number.isFinite(n) && n > 0 ? Math.round(n) : null;
    };

    this.themeService.aplicarPrimario(aHex(params.get('primario')));
    this.themeService.aplicarTarjeta(aHex(params.get('tarjeta')));
    this.themeService.aplicarBorde(aHex(params.get('borde')));

    // Fondo detrás de la tarjeta: por defecto transparente (ver styles.css,
    // body.ruta-publica) para que el fondo lo ponga la página del parque. Si en cambio
    // viene ?fondo=, se pisa el body con ese color puntual (el estilo inline gana
    // siempre por sobre la clase, sin necesitar !important).
    const fondo = aHex(params.get('fondo'));
    this.themeService.aplicarFondo(fondo);
    document.body.style.backgroundColor = fondo ?? '';

    // Radio de esquinas de tarjetas/paneles (--radius-lg, ver styles.css). En px.
    const radio = aEntero(params.get('radio'));
    if (radio !== null) {
      document.documentElement.style.setProperty('--radius-lg', `${radio}px`);
    } else {
      document.documentElement.style.removeProperty('--radius-lg');
    }

    const ocultarInfo = params.get('ocultarInfo');
    this.ocultarInfoUtil = ocultarInfo === '1' || ocultarInfo === 'true';

    this.aplicarBreakpoints(
      aEntero(params.get('anchoMovil')) ?? Entradas.ANCHO_MOVIL_DEFECTO,
      aEntero(params.get('anchoApilado')) ?? Entradas.ANCHO_APILADO_DEFECTO
    );
  }

  /**
   * Genera los dos @container de entradas.css (colapsar a una columna, achicar padding)
   * con el ancho que se les pida. Van por acá y no por CSS con var() porque una condición
   * de @container NO acepta custom properties — la única forma de que el número sea
   * configurable es armar la regla entera en JS. Siempre corre (con los valores por
   * defecto si no vinieron por query param) para que sea la ÚNICA fuente de estos dos
   * breakpoints; entradas.css ya no los declara, así nunca conviven dos reglas para el
   * mismo quiebre pisándose entre sí de forma confusa.
   *
   * Las propiedades van con !important a propósito: este <style> es CSS plano, sin el
   * atributo "_ngcontent-ng-cXXX" que Angular agrega a cada regla del componente (View
   * Encapsulation emulada) — así que aunque este <style> se inserte después, pierde por
   * especificidad contra la regla base (no-condicional) de .modulo-compra-container, que
   * sí tiene ese atributo. Sin !important, cambiar el breakpoint no tendría ningún efecto.
   */
  private aplicarBreakpoints(anchoMovil: number, anchoApilado: number): void {
    this.estiloBreakpoints ??= document.createElement('style');
    this.estiloBreakpoints.textContent = `
      @container modulo (max-width: ${anchoMovil}px) {
        .columna-izquierda-contenido { min-width: 100% !important; padding: 10px 10px 10px 0 !important; }
      }
      @container modulo (max-width: ${anchoApilado}px) {
        .modulo-compra-container { flex-direction: column !important; align-items: center !important; gap: 16px !important; padding: 0px !important; }
        .panel-derecho { flex: none !important; width: 100% !important; order: 3; }
        /* Apilado, la columna izquierda se disuelve para poder ocultar sus partes por separado
           a partir del segundo paso (ver etapa-avanzada). Orden: calendario, info, entradas. */
        .columna-izquierda-contenido { display: contents !important; }
        app-calendario { order: 1; }
        .contenedor-info-util { order: 2; }
        /* Pasado el primer paso el calendario ya no se usa: en su lugar, la barra con el día. */
        .modulo-compra-container.etapa-avanzada app-calendario,
        .modulo-compra-container.etapa-avanzada .contenedor-info-util { display: none !important; }
        .modulo-compra-container.etapa-avanzada .barra-fecha-elegida { display: flex !important; order: 0; }
        /* Las entradas recién se despliegan al elegir el día (o regalo): antes sólo alargaban la página. */
        .modulo-compra-container.sin-fecha-elegida .panel-derecho { display: none !important; }
        .panel-derecho { animation: serranita-desplegar 0.25s ease-out; }
      }
      @keyframes serranita-desplegar {
        from { opacity: 0; transform: translateY(-8px); }
        to { opacity: 1; transform: none; }
      }
    `;
    if (!this.estiloBreakpoints.isConnected) {
      document.head.appendChild(this.estiloBreakpoints);
    }
  }

  /** Panel de "Horarios / Seguro de lluvia / Prioridad de ingreso": ver ?ocultarInfo en aplicarConfigDesdeUrl(). */
  ocultarInfoUtil = false;

  /**
   * Al abrir, el horario general (GET /api/configuracion/horario); al elegir un día, el de ese
   * día, que ya viene con los días abiertos del calendario. Null mientras carga o si falla la
   * consulta: el renglón no se muestra antes que mostrar un horario que ya no es el real.
   */
  horario: HorarioVista | null = null;
  private horarioGeneral: HorarioGeneral | null = null;
  private diaElegido: DiaAbierto | null = null;

  /** "45 minutos", "1 hora", "1 hora y 30 minutos"; null si no hay corte (0 minutos) o el dato no llegó. */
  private textoLapso(minutos: number | null | undefined): string | null {
    if (!minutos || minutos <= 0) return null;
    const horas = Math.floor(minutos / 60);
    const resto = minutos % 60;
    const partes: string[] = [];
    if (horas > 0) partes.push(`${horas} ${horas === 1 ? 'hora' : 'horas'}`);
    if (resto > 0) partes.push(`${resto} ${resto === 1 ? 'minuto' : 'minutos'}`);
    return partes.join(' y ');
  }

  /** El del día elegido, o el general. El límite de compra sale siempre del general. */
  private actualizarHorario(): void {
    const general = this.horarioGeneral;
    const dia = this.diaElegido;
    const horario: HorarioVista | null = !general ? null : {
      apertura: (dia?.horaApertura ?? general.horaApertura).slice(0, 5),
      cierre: (dia?.horaCierre ?? general.horaCierre).slice(0, 5),
      limiteCompra: this.textoLapso(general.minutosLimiteCompra),
      fechaEspecial: dia?.especial ? this.compraAcumulada.fechaVisita : null,
    };
    this.ngZone.run(() => {
      this.horario = horario;
      this.cdr.detectChanges();
    });
  }

  private cargarHorarioGeneral(): void {
    this.configuracionService.getHorarioGeneral().pipe(
      catchError(() => of(null))
    ).subscribe((general) => {
      this.horarioGeneral = general;
      this.actualizarHorario();
    });
  }

  onDiaAbiertoCambio(dia: DiaAbierto | null): void {
    this.diaElegido = dia;
    this.actualizarHorario();
  }

  /**
   * Embebido en un <iframe> del sitio del parque, en un origen distinto: el padre no
   * puede leer la altura del documento por política de mismo origen. En vez de eso,
   * avisamos la altura por postMessage cada vez que cambia (cambio de paso, error
   * mostrado, etc.) para que el sitio pueda ajustar el alto del iframe y no le quede
   * scroll propio. El snippet que tiene que poner el sitio para escuchar esto está en
   * el README, sección "Embeber el módulo /entradas en el sitio del parque".
   */
  private observadorAltura: ResizeObserver | null = null;
  /** "¿Dudas?" bajo el calendario; se apaga en Sistema > Módulos. */
  mostrarAyuda = true;

  ngOnInit(): void {
    this.aplicarConfigDesdeUrl();
    this.cargarHorarioGeneral();
    this.compraService.opcionesPago().subscribe({
      next: ({ ayuda }) => {
        this.mostrarAyuda = ayuda ?? true;
        this.cdr.markForCheck();
      },
      error: () => {},
    });

    if (window.parent === window) return; // no está embebido, no hay a quién avisarle

    // document.documentElement/body NO sirven acá: styles.css los fija a height:100% (para el
    // resto de la app, que sí necesita llenar el viewport), así que su propio tamaño queda
    // pegado al viewport y nunca "crece" cuando el contenido lo desborda — el ResizeObserver
    // no dispara nunca más allá del primer aviso. El host de este componente (todo el módulo
    // /entradas) no tiene esa restricción: su alto sí sigue al contenido real.
    const elementoRaiz = this.elementRef.nativeElement;
    const avisarAltura = () => {
      const alto = elementoRaiz.scrollHeight;
      // "*" porque el origen del padre varía (sitio real, túnel de prueba, etc.) y acá
      // sólo viaja un número de píxeles, nada sensible.
      window.parent.postMessage({ type: Entradas.MENSAJE_ALTURA, alto }, '*');
    };

    this.observadorAltura = new ResizeObserver(avisarAltura);
    this.observadorAltura.observe(elementoRaiz);
    avisarAltura();
  }

  ngOnDestroy(): void {
    this.pasosEnHistorial.forEach((p) => this.atras.cerrado(p));
    this.detenerVerificacion();
    this.ventanaPago = null;
    this.observadorAltura?.disconnect();
    this.estiloBreakpoints?.remove();
    // aplicarConfigDesdeUrl() pisa estos dos directo en body/:root (no vía ThemeService):
    // sin deshacerlos acá, navegar por SPA desde /entradas?fondo=...&radio=... hacia una
    // pantalla interna deja el fondo y el radio de esquinas contaminados fuera de esta ruta.
    document.body.style.backgroundColor = '';
    document.documentElement.style.removeProperty('--radius-lg');
  }

  procesandoPago: boolean = false;
  compraIdActual: number | null = null;
  codigoReservaActual: string | null = null;
  private montoTotalActual: number | null = null;
  pagoConfirmado: boolean = false;
  /**
   * Aviso al usuario durante el checkout. Reemplaza a los alert() nativos, que
   * rompían la contención visual del módulo embebido en el sitio del parque y
   * eran inconsistentes con el resto de la app, que muestra los errores inline.
   */
  aviso: string | null = null;
  /**
   * El DNI tipeado ya está registrado a nombre de otra persona (backend: mensaje con
   * prefijo "DNI_YA_REGISTRADO:"). Se muestra en vez del resumen normal, con la opción
   * de confirmar (reintenta con confirmarDniExistente=true) o volver a revisar los datos.
   */
  dniAConfirmar: string | null = null;
  /** Checkbox del cartel de confirmación: si además de confirmar "soy yo" quiere pisar los datos viejos con los recién tipeados. */
  actualizarDatosCliente = false;

  private suscripcionPago: Subscription | null = null;
  private ventanaPago: Window | null = null;
  /**
   * Link de pago de una compra ya creada cuya ventana bloqueó el navegador. La ventana se abre
   * cuando llega la respuesta del backend, ya fuera del clic, y algunos navegadores (Safari en
   * iPhone, el de Instagram) la bloquean. Antes se avisaba y el botón volvía a "Pagar", que creaba
   * otra compra con cada intento (pasó: 30 en 6 minutos). Ahora se ofrece abrir ESA compra con un
   * clic propio, que ningún navegador bloquea.
   */
  linkPagoBloqueado: string | null = null;

  /**
   * Código del cupón aplicado. Se ingresa en el resumen pero vive acá porque tiene que sobrevivir a
   * un cambio de forma de pago: el descuento depende del subtotal vigente.
   */
  cuponAplicado: string | null = null;
  /** Por qué el cupón aplicado no descuenta con las entradas elegidas (mínimo, tipo de entrada...), o null. */
  avisoCupon: string | null = null;
  /** Por qué no se pudo aplicar el código ingresado (no existe, vencido...), o null. */
  errorCupon: string | null = null;

  compraAcumulada: ResumenCompraData = {
    fechaVisita: null,
    esRegalo: false,
    entradas: [],
    cuponCodigo: null,
    descuentoMonto: 0,
    subtotal: 0,
    subtotalLista: 0,
    descuentoGrupo: 0,
    total: 0,
    formaPago: 'MERCADO_PAGO',
    cliente: null,
    receptor: null
  };

  onFechaSeleccionada(fecha: Date | null): void {
    this.compraAcumulada.fechaVisita = fecha;
    // En el celular las entradas se despliegan abajo del calendario y del cartel: se lleva la vista ahí.
    if (fecha && this.estaApilado) this.llevarVistaA('entradas');
  }

  onEsRegaloCambio(esRegalo: boolean): void {
    this.compraAcumulada.esRegalo = esRegalo;
    if (esRegalo) {
      this.compraAcumulada.fechaVisita = null;
      if (this.estaApilado) this.llevarVistaA('entradas');
      // Un regalo tiene que estar pagado de antemano: si quedó en efectivo de un
      // paso anterior, el receptor terminaría pagando de su bolsillo lo que le
      // "regalaron" al llegar al parque.
      this.compraAcumulada.formaPago = 'MERCADO_PAGO';
    }
  }
  onFormaPagoCambio(metodo: FormaPagoType): void {
    this.compraAcumulada.formaPago = metodo;
    this.actualizarCotizacion();
  }

  /** Cotiza con el cupón aplicado o, si viene `codigoCupon`, con uno nuevo que se valida en el mismo pedido. */
  private actualizarCotizacion(codigoCupon: string | null = this.cuponAplicado): void {
    const entradasPayload = this.compraAcumulada.entradas
      .filter(e => e.cantidad > 0)
      .map(e => ({
        tipoEntradaId: e.id || e.tipoEntradaId,
        cantidad: e.cantidad
      }));

    if (entradasPayload.length === 0) return;

    this.compraService.cotizar({
      formaPago: this.compraAcumulada.formaPago,
      entradas: entradasPayload,
      cuponCodigo: codigoCupon
    }).subscribe({
      next: (res) => {
        this.ngZone.run(() => {
          if (codigoCupon && !res.cuponValido) {
            this.errorCupon = res.avisoCupon ?? 'Cupón inválido o expirado.';
            this.cuponAplicado = null;
          } else if (codigoCupon) {
            this.errorCupon = null;
            this.cuponAplicado = codigoCupon;
          }
          this.compraAcumulada.cuponCodigo = this.cuponAplicado;
          this.compraAcumulada.subtotal = res.subtotal;
          this.compraAcumulada.descuentoGrupo = res.ahorro > 0 ? res.ahorro : 0;
          // El descuento del cupón lo calcula el backend (tipos de entrada, mínimo y máximo de
          // entradas, por compra o por entrada, tope): así el total que se ve es el que se cobra.
          const descuentoCupon = this.cuponAplicado ? (res.descuentoCupon ?? 0) : 0;
          this.avisoCupon = this.cuponAplicado ? (res.avisoCupon ?? null) : null;
          this.compraAcumulada.descuentoMonto = descuentoCupon;
          this.compraAcumulada.total = Math.max(0, this.compraAcumulada.subtotal - descuentoCupon);
          this.cdr.detectChanges();
        });
      },
      error: (err) => {
        console.error('Error al cotizar el precio:', err);
        if (codigoCupon && codigoCupon !== this.cuponAplicado) {
          this.ngZone.run(() => {
            this.errorCupon = 'No se pudo revisar el cupón. Probá de nuevo.';
            this.cdr.detectChanges();
          });
        }
      }
    });
  }

  /** El backend valida el código en la misma cotización: un solo pedido. */
  onAplicarCodigoCupon(codigo: string): void {
    this.errorCupon = null;
    this.actualizarCotizacion(codigo);
  }

  onQuitarCupon(): void {
    this.cuponAplicado = null;
    this.errorCupon = null;
    this.compraAcumulada.cuponCodigo = null;
    this.recalcularTotal();
    this.cdr.detectChanges();
  }

  /**
   * El precio por grupo NO es un descuento (ver resumen.html): cambia el subtotal
   * en sí. El cupón sí es un descuento real, y su monto se recalcula siempre
   * contra el subtotal vigente en ese momento — así, si el cupón es porcentual,
   * un cambio posterior de forma de pago (precio de lista ↔ precio de grupo)
   * no deja un monto de cupón calculado sobre una base que ya no corresponde.
   */
  private recalcularTotal(): void {
    // Sin cupón no hay nada que pedirle al backend. Con cupón se cotiza de nuevo, porque el
    // descuento depende de las entradas elegidas (ver actualizarCotizacion).
    if (!this.cuponAplicado) {
      this.avisoCupon = null;
      this.compraAcumulada.descuentoMonto = 0;
      this.compraAcumulada.total = Math.max(0, this.compraAcumulada.subtotal);
      return;
    }
    // Mientras llega la cotización no se muestra ningún descuento (mejor que uno desactualizado).
    this.compraAcumulada.descuentoMonto = 0;
    this.compraAcumulada.total = Math.max(0, this.compraAcumulada.subtotal);
    this.actualizarCotizacion();
  }

  onPasoSiguiente(datosPaso: any): void {
    if (this.etapa === etapaCompra.SELECCION) {
      this.compraAcumulada = {
        ...this.compraAcumulada,
        ...datosPaso, // fechaVisita, esRegalo, entradas, subtotal (precio de lista actualizado)
        subtotalLista: datosPaso.subtotal,
        descuentoGrupo: 0, // se vuelve a definir según la forma de pago que se elija en el resumen
      };
      // No se toca cuponAplicado/cuponCodigo acá: si el usuario ya había aplicado un
      // cupón en el resumen y vuelve a editar la selección, el cupón se mantiene — sólo
      // se recalcula el monto contra el nuevo subtotal.
      this.recalcularTotal();
      this.etapa = etapaCompra.DATOS;
    } else if (this.etapa === etapaCompra.DATOS) {
      this.compraAcumulada.cliente = datosPaso.cliente;
      this.compraAcumulada.receptor = datosPaso.receptor ?? null;
      this.etapa = etapaCompra.RESUMEN;
    }
    this.llevarVistaAlPaso();
  }

  volverPasoAnterior(): void {
    if (this.etapa === etapaCompra.RESUMEN) {
      this.etapa = etapaCompra.DATOS;
    } else if (this.etapa === etapaCompra.DATOS) {
      this.etapa = etapaCompra.SELECCION;
    }
    this.llevarVistaAlPaso();
  }

  /** "Cambiar" de la barra con el día (celular): vuelve al calendario sin perder lo cargado. */
  volverASeleccion(): void {
    this.etapa = etapaCompra.SELECCION;
    // Acá sí al calendario: se vuelve justamente para cambiar el día.
    this.llevarVistaA('inicio');
  }

  /** Una sola columna (celular): calendario, info y entradas uno abajo del otro. */
  private get estaApilado(): boolean {
    const contenedor = this.elementRef.nativeElement.querySelector('.modulo-compra-container');
    return !!contenedor && getComputedStyle(contenedor).flexDirection === 'column';
  }

  /**
   * Lleva la vista a lo que hay que mirar ahora: al cambiar de paso, el principio del módulo; en
   * el celular, al volver al paso 1 o al elegir el día, el panel de entradas (el calendario ya
   * se usó). Sin esto el botón para avanzar queda abajo de todo, y embebido el iframe se achica
   * y el visitante termina mirando lo que sigue al iframe en la página del sitio.
   *
   * Embebido, ese scroll es de la página del sitio y un iframe de otro dominio no la puede
   * mover: se le pasa al sitio adónde ir (y la altura nueva, para que el iframe ya la tenga
   * al desplazarse) por postMessage, igual que la altura (snippet en el README).
   */
  private llevarVistaA(destino: 'inicio' | 'entradas' | HTMLElement): void {
    this.cuandoLaAlturaSeQuedeQuieta(() => {
      const host = this.elementRef.nativeElement;
      const panel = host.querySelector<HTMLElement>('.panel-derecho');
      const objetivo = destino instanceof HTMLElement ? destino
        : destino === 'entradas' && panel && panel.offsetParent !== null ? panel : host;
      const margen = destino instanceof HTMLElement ? 16 : 0;
      const y = Math.max(0, Math.round(objetivo.getBoundingClientRect().top - host.getBoundingClientRect().top) - margen);

      if (window.parent !== window) {
        window.parent.postMessage({ type: Entradas.MENSAJE_DESPLAZAR, y, alto: host.scrollHeight }, '*');
        return;
      }
      // Mismo criterio que el snippet del sitio: sólo si no quedó en el tercio de arriba.
      const enPantalla = objetivo.getBoundingClientRect().top - margen;
      if (enPantalla < 0 || enPantalla > window.innerHeight / 3) {
        window.scrollTo({ top: window.scrollY + enPantalla, behavior: 'smooth' });
      }
    });
  }

  /**
   * Corre la acción cuando el módulo dejó de cambiar de alto: al marcar/desmarcar regalo el
   * calendario se cierra o se abre con una transición (0.4s), y medir en el medio mandaba al
   * sitio una posición y un alto viejos — la vista terminaba debajo del iframe. También cubre
   * el primer render de un paso nuevo. Tope de ~1.2s por si algo nunca se queda quieto.
   */
  private cuandoLaAlturaSeQuedeQuieta(accion: () => void): void {
    const host = this.elementRef.nativeElement;
    let altoAnterior = -1;
    let revisiones = 0;
    const revisar = () => {
      const alto = host.scrollHeight;
      if (alto === altoAnterior || ++revisiones > 20) {
        accion();
        return;
      }
      altoAnterior = alto;
      setTimeout(revisar, 60);
    };
    setTimeout(revisar, 50);
  }

  /** Siguiente con datos que faltan: lleva la vista al primer campo con error. */
  llevarVistaACampo(campo: HTMLElement): void {
    this.llevarVistaA(campo);
  }

  private llevarVistaAlPaso(): void {
    this.llevarVistaA(this.etapa === etapaCompra.SELECCION && this.estaApilado ? 'entradas' : 'inicio');
  }

  iniciarPagoMercadoPago(confirmarDniExistente: boolean = false, esOtraPersona: boolean = false): void {
    this.procesandoPago = true;
    this.aviso = null;
    this.linkPagoBloqueado = null;
    this.dniAConfirmar = null;
    // No se resetea en el reintento confirmado: ahí es cuando hace falta leer lo que
    // el usuario tildó en el cartel (ver el checkbox más abajo en el HTML).
    if (!confirmarDniExistente) {
      this.actualizarDatosCliente = false;
    }

    // 1. Fecha local YYYY-MM-DD (nunca toISOString: pasa a UTC y puede cambiar el día)
    const fechaFormateada = this.compraAcumulada.fechaVisita ? aFechaISO(this.compraAcumulada.fechaVisita) : null;

    // 2. Mapeamos exactamente a la estructura del CompraRequestDTO del Backend
    const payloadBackend = {
      cliente: {
        dni: this.compraAcumulada.cliente?.dni,
        nombre: this.compraAcumulada.cliente?.nombre,
        apellido: this.compraAcumulada.cliente?.apellido,
        email: this.compraAcumulada.cliente?.email,
        telefono: this.compraAcumulada.cliente?.telefono,
        fechaNacimiento: this.compraAcumulada.cliente?.fechaNacimiento || null,
        localidad: this.compraAcumulada.cliente?.localidad || null
      },
      fecha: fechaFormateada,
      formaPago: this.compraAcumulada.formaPago,
      cuponCodigo: this.compraAcumulada.cuponCodigo || null,
      entradas: this.compraAcumulada.entradas.map((item: any) => ({
        tipoEntradaId: item.id || item.tipoEntradaId,
        cantidad: item.cantidad
      })),
      // Sólo va cuando es un regalo: el backend le manda un mail de aviso al receptor.
      receptor: this.compraAcumulada.esRegalo && this.compraAcumulada.receptor ? {
        nombre: this.compraAcumulada.receptor.nombre,
        email: this.compraAcumulada.receptor.email,
        dni: this.compraAcumulada.receptor.dni,
        telefono: this.compraAcumulada.receptor.telefono || null,
      } : null,
      confirmarDniExistente,
      enIframe: window.self !== window.top,
      // Sólo tiene efecto junto con confirmarDniExistente=true (ver checkbox del cartel).
      actualizarDatosCliente: confirmarDniExistente ? this.actualizarDatosCliente : false,
      esOtraPersona,
    };

    // 3. Invocamos al backend a través del CompraService
    this.compraService.iniciarCompraConPago(payloadBackend).subscribe({
      next: (res) => {
        this.compraIdActual = res.id;
        this.codigoReservaActual = res.codigoReserva;
        this.cierreAnotado = false;
        // El total del backend (con cupón aplicado), que es lo que cobra Mercado Pago.
        this.montoTotalActual = res.montoTotal;

        // EVALUAMOS LA ESTRATEGIA DEVUELTA POR EL BACKEND
        if (res.formaPago === 'MERCADO_PAGO' && res.initPoint) {
          // El botón sigue "procesando" mientras esperamos que el usuario complete el
          // pago en la ventana de Mercado Pago (se libera al cerrarla, al confirmarse o al fallar el pago).
          this.ventanaPago = this.abrirVentanaPago(res.initPoint);
          this.anotarPaso(this.ventanaPago ? 'VENTANA_ABIERTA' : 'VENTANA_BLOQUEADA');

          if (!this.ventanaPago) {
            // Bloqueada: la compra queda esperando y se ofrece el botón "Abrir Mercado Pago".
            // procesandoPago sigue en true para que "Pagar" no cree otra compra mientras tanto.
            this.ngZone.run(() => {
              this.linkPagoBloqueado = res.initPoint ?? null;
              this.cdr.detectChanges();
            });
            return;
          }

          this.iniciarMonitoreoPago();
        } else if (res.formaPago === 'EFECTIVO_BOLETERIA') {
          // Para efectivo no abre ventana popup; congela la reserva y muestra el comprobante
          this.procesandoPago = false;
          this.ngZone.run(() => {
            this.pagoConfirmado = true;
            this.cdr.detectChanges();
          });
        }
      },
      error: (err) => {
        console.error('Error al procesar la reserva:', err);
        const mensaje = typeof err?.error === 'string' ? err.error : null;
        const marcador = 'DNI_YA_REGISTRADO:';
        if (mensaje?.startsWith(marcador)) {
          this.ngZone.run(() => {
            this.procesandoPago = false;
            this.dniAConfirmar = mensaje.slice(marcador.length).trim();
            this.cdr.detectChanges();
          });
          return;
        }
        this.finalizarConAviso(mensaje ?? 'Ocurrió un error al procesar la reserva.');
      }
    });
  }

  /** El usuario confirmó que sí es la misma persona del DNI ya registrado: reintenta el mismo pedido. */
  confirmarDniYContinuar(): void {
    this.iniciarPagoMercadoPago(true);
  }

  /** El usuario aclaró que NO es la misma persona: se crea un cliente aparte con el mismo DNI. */
  noSoyYo(): void {
    this.iniciarPagoMercadoPago(false, true);
  }

  /** El usuario prefiere revisar los datos en vez de confirmar — probablemente un DNI mal tipeado. */
  corregirDatosPorDni(): void {
    this.dniAConfirmar = null;
    this.etapa = etapaCompra.DATOS;
    this.llevarVistaAlPaso();
  }

  /**
   * Consulta periódicamente si el pago se acreditó, mientras el usuario opera en la
   * ventana de Mercado Pago.
   *
   * Usa timer + switchMap en vez de setInterval por dos motivos: switchMap descarta la
   * consulta anterior si el backend tarda más que el intervalo (con setInterval se
   * encimaban), y take() le pone un techo — antes, si la compra quedaba en
   * PENDIENTE_PAGO y el usuario dejaba la pestaña abierta, seguía consultando para siempre.
   */
  private iniciarMonitoreoPago(): void {
    this.detenerVerificacion();

    const { POLL_RAPIDO: rapido, POLL_LENTO: lento } = Entradas;
    this.suscripcionPago = concat(
      timer(0, rapido.cadaMs).pipe(take(rapido.veces)),
      timer(lento.cadaMs, lento.cadaMs).pipe(take(lento.veces))
    )
      .pipe(switchMap(() => this.consultarEstadoPago()))
      .subscribe({
        next: (estado) => this.procesarEstadoPago(estado),
        complete: () => this.alAgotarseElMonitoreo(),
      });
  }

  private consultarEstadoPago(): Observable<string | null> {
    // El usuario cerró la ventana. Antes de darlo por perdido, se reconcilia una vez
    // directamente contra Mercado Pago: si el pago se acreditó pero el webhook nunca
    // llegó (por ejemplo, con el túnel de notificaciones caído), esto lo detecta igual
    // sin depender de esa notificación — es el caso real que motivó este chequeo.
    if (this.ventanaPago?.closed && !this.pagoConfirmado) {
      if (!this.cierreAnotado) {
        this.cierreAnotado = true;
        this.anotarPaso('VENTANA_CERRADA');
      }
      return this.verificarConMercadoPago();
    }
    if (!this.compraIdActual) {
      return of(null);
    }

    return this.compraService.obtenerEstadoCompra(this.compraIdActual).pipe(
      map((res) => res.estado),
      // Un error puntual de red no corta el monitoreo: se reintenta en el próximo tick.
      catchError(() => of(null))
    );
  }

  /** Le pregunta a Mercado Pago (no a nuestra propia DB) si el pago realmente se acreditó. */
  private verificarConMercadoPago(): Observable<string> {
    if (!this.compraIdActual) return of(Entradas.VENTANA_CERRADA);
    return this.compraService.verificarPago(this.compraIdActual).pipe(
      map((res) => (res.estado === 'APROBADO' || res.estado === 'CANCELADO') ? res.estado : Entradas.VENTANA_CERRADA),
      catchError(() => of(Entradas.VENTANA_CERRADA))
    );
  }

  private procesarEstadoPago(estado: string | null): void {
    if (estado === null) return;

    if (estado === Entradas.VENTANA_CERRADA) {
      this.detenerVerificacion();
      this.finalizarConAviso('La ventana de pago se cerró sin completarse. Podés intentarlo de nuevo cuando quieras.');
      return;
    }

    if (estado === 'APROBADO') {
      this.detenerVerificacion();
      this.cerrarVentanaPago();
      this.registrarConversion();
      this.ngZone.run(() => {
        this.pagoConfirmado = true;
        this.procesandoPago = false;
        this.cdr.detectChanges(); // Re-evalúa la plantilla HTML al instante
      });
      return;
    }

    if (estado === 'CANCELADO') {
      this.detenerVerificacion();
      this.cerrarVentanaPago();
      this.finalizarConAviso('El pago fue cancelado o rechazado. Podés intentarlo de nuevo.');
    }
  }

  /** Se agotaron los intentos sin novedades del backend: último intento, directo contra Mercado Pago. */
  private alAgotarseElMonitoreo(): void {
    if (this.pagoConfirmado || !this.compraIdActual) return;

    this.compraService.verificarPago(this.compraIdActual).subscribe({
      next: (res) => {
        if (res.estado === 'APROBADO') {
          this.cerrarVentanaPago();
          this.registrarConversion();
          this.ngZone.run(() => {
            this.pagoConfirmado = true;
            this.procesandoPago = false;
            this.cdr.detectChanges();
          });
        } else {
          this.finalizarConAviso(
            'Todavía no pudimos confirmar el pago. Si ya lo completaste vas a recibir el comprobante por mail; si no, podés reintentar.'
          );
        }
      },
      error: () => this.finalizarConAviso(
        'Todavía no pudimos confirmar el pago. Si ya lo completaste vas a recibir el comprobante por mail; si no, podés reintentar.'
      ),
    });
  }

  private abrirVentanaPago(url: string): Window | null {
    const ancho = 1000;
    const alto = 700;
    const izquierda = (window.screen.width - ancho) / 2;
    const arriba = (window.screen.height - alto) / 2;
    return window.open(
      url,
      'MercadoPagoCheckout',
      `width=${ancho},height=${alto},top=${arriba},left=${izquierda},scrollbars=yes,status=yes`
    );
  }

  /**
   * "Abrir Mercado Pago" después de un bloqueo. window.open dentro del clic (no un <a>) para que la
   * ventana tenga opener: así la pantalla de resultado sabe que es la ventana de pago y no registra
   * la conversión dos veces, y acá se puede seguir viendo si se cerró sin pagar.
   */
  abrirPagoBloqueado(): void {
    if (!this.linkPagoBloqueado) return;
    const ventana = this.abrirVentanaPago(this.linkPagoBloqueado);
    this.anotarPaso(ventana ? 'ABRIO_TRAS_BLOQUEO' : 'SIGUE_BLOQUEADA');
    if (!ventana) {
      this.aviso = 'Tu navegador sigue sin dejar abrir Mercado Pago. Probá abrir esta página en Chrome o Safari.';
      return;
    }
    this.ventanaPago = ventana;
    this.linkPagoBloqueado = null;
    this.aviso = null;
    this.iniciarMonitoreoPago();
  }

  /** Desiste del pago bloqueado: vuelve a dejar elegir forma de pago o datos. La compra pendiente
   * se reusa si vuelve a pagar lo mismo (backend), o la cancela el barrido. */
  cancelarPagoBloqueado(): void {
    this.anotarPaso('DESISTIO');
    this.detenerVerificacion();
    this.linkPagoBloqueado = null;
    this.procesandoPago = false;
  }

  /** La ventana de esta compra ya se anotó como cerrada (se revisa varias veces). */
  private cierreAnotado = false;

  /** Para Reportes: hasta dónde llegó el pago de esta compra. */
  private anotarPaso(tipo: string): void {
    if (this.compraIdActual && this.codigoReservaActual) {
      this.compraService.registrarEventoPago(this.compraIdActual, this.codigoReservaActual, tipo);
    }
  }

  private registrarConversion(): void {
    if (!this.codigoReservaActual || this.montoTotalActual === null) return;
    this.analitica.registrarCompra({ codigoReserva: this.codigoReservaActual, montoTotal: this.montoTotalActual });
  }

  private finalizarConAviso(mensaje: string): void {
    this.ngZone.run(() => {
      this.procesandoPago = false;
      this.linkPagoBloqueado = null;
      this.aviso = mensaje;
      this.cdr.detectChanges();
    });
  }

  /**
   * Cierra el popup de Mercado Pago una vez confirmado el resultado: la confirmación ya se
   * muestra en esta página, no hace falta dejar la pantalla de "pago completado" de MP abierta.
   * close() funciona aunque la ventana esté en otro origen, porque la abrimos nosotros.
   */
  private cerrarVentanaPago(): void {
    try {
      if (this.ventanaPago && !this.ventanaPago.closed) {
        this.ventanaPago.close();
      }
    } catch {
      // Sin acceso a la ventana: no es crítico, el usuario puede cerrarla a mano.
    }
    this.ventanaPago = null;
    this.linkPagoBloqueado = null;
  }

  private detenerVerificacion(): void {
    this.suscripcionPago?.unsubscribe();
    this.suscripcionPago = null;
  }

  protected readonly etapaCompra = etapaCompra;
}
