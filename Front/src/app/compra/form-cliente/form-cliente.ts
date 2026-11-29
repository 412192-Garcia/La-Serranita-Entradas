import {Component, ElementRef, EventEmitter, Input, OnChanges, OnInit, Output, SimpleChanges, inject, output} from '@angular/core';
import {CurrencyPipe} from "@angular/common";
import {AbstractControl, FormBuilder, FormGroup, ReactiveFormsModule, ValidationErrors, Validators} from '@angular/forms';
import {Spinner} from '../../shared/spinner/spinner';
import {formatearNacimiento, nacimientoAISO, nacimientoDesdeISO} from './fecha-nacimiento.util';
import {apellidoSinNombre} from './apellido-autocompletado.util';

/**
 * Acepta cualquier formato humano de teléfono (con espacios, guiones, paréntesis,
 * "+" inicial de código de país) — sólo cuenta los dígitos reales y exige que haya
 * una cantidad razonable (8 a 15, el rango de números de teléfono en general).
 */
function telefonoValidator(control: AbstractControl): ValidationErrors | null {
  const valor = (control.value ?? '').trim();
  if (!valor) return null; // los campos opcionales no tienen por qué tener valor; Validators.required ya cubre los obligatorios
  const cantidadDigitos = valor.replace(/\D/g, '').length;
  return cantidadDigitos >= 8 && cantidadDigitos <= 15 ? null : { telefonoInvalido: true };
}

/** Un documento con letras es un pasaporte o cédula extranjera, no un DNI. */
function tieneLetras(documento: string | null | undefined): boolean {
  return /[A-Za-z]/.test(documento ?? '');
}

/** Deja sólo lo que identifica al documento (letras y números), sacando puntos, espacios
 * y guiones usados como separador visual — sirve tanto para DNI argentino como para
 * pasaporte/cédula extranjera. Mayúsculas para uniformar (los pasaportes suelen tener
 * letras, ej. "AAB123456"). */
function normalizarDocumento(valor: string | null | undefined): string {
  return (valor ?? '').toString().replace(/[.\s-]/g, '').toUpperCase();
}

/** Acepta DNI argentino (7 u 8 dígitos, con puntos o espacios como separador, ej. "46.308.241")
 * o un documento extranjero (pasaporte/cédula: letras y números, sin un formato fijo entre países). */
function dniValidator(control: AbstractControl): ValidationErrors | null {
  const valor = (control.value ?? '').toString().trim();
  if (!valor) return null; // Validators.required ya cubre el caso vacío en los campos obligatorios
  const limpio = normalizarDocumento(valor);
  return /^[A-Z0-9]{6,15}$/.test(limpio) ? null : { dniInvalido: true };
}

/** El campo de "confirmar DNI" tiene que coincidir con el documento de su mismo grupo (ignorando formato). */
function confirmacionDniValidator(control: AbstractControl): ValidationErrors | null {
  const valor = normalizarDocumento(control.value);
  if (!valor) return null; // Validators.required ya cubre el caso vacío
  const original = normalizarDocumento(control.parent?.get('dni')?.value);
  return valor === original ? null : { dniNoCoincide: true };
}

function nacimientoValidator(control: AbstractControl): ValidationErrors | null {
  const valor = (control.value ?? '').trim();
  return !valor || nacimientoAISO(valor) ? null : { fechaInvalida: true };
}

@Component({
  selector: 'app-form-cliente',
  imports: [
    ReactiveFormsModule,
    Spinner
  ],
  templateUrl: './form-cliente.html',
  styleUrl: './form-cliente.css',
})
export class FormCliente implements OnInit, OnChanges {

  constructor(private fb: FormBuilder) {
  }

  private elementRef = inject(ElementRef<HTMLElement>);

  formGroup!: FormGroup;
  cargando: boolean = false;

  @Input() datosPrevios: any = null;
  /** Cuando es un regalo, se piden primero los datos de quien lo recibe (entra con su DNI y se le
   * avisa por mail) y de quien compra sólo el contacto, sin DNI. */
  @Input() esRegalo: boolean = false;
  @Input() datosPreviosReceptor: any = null;

  /**
   * El DNI abre el teclado numérico (inputmode), pero eso es sólo una sugerencia: el campo acepta
   * letras. Hace falta esta llave porque en iPhone, y en Gboard, ese teclado no tiene forma de
   * pasar a letras, y quien tiene pasaporte extranjero no podría escribirlo.
   */
  usaPasaporte = false;
  receptorUsaPasaporte = false;

  @Output() siguiente = new EventEmitter<any>()
  @Output() atras = new EventEmitter<any>()
  /** Al tocar Siguiente con datos que faltan: el campo a mostrar (el scroll lo hace Entradas). */
  readonly campoConError = output<HTMLElement>();

  ngOnInit(): void {
    this.formGroup = this.fb.group({
      nombre: ['', [Validators.required, Validators.minLength(2)]],
      apellido: ['', [Validators.required, Validators.minLength(2)]],
      // Validators en actualizarValidadoresReceptor: en un regalo no se pide.
      dni: [''],
      // El DNI es lo que valida el ingreso al parque: pedirlo dos veces (como una
      // contraseña) atrapa errores de tipeo antes de que lleguen a generar la reserva.
      dniConfirmacion: [''],
      email: ['', [Validators.required, Validators.email]],
      // Libre: el backend lo parte en código de área y número para Mercado Pago.
      telefono: ['', [Validators.required, telefonoValidator]],
      // Opcionales: no llevan Validators.required.
      fechaNacimiento: ['', nacimientoValidator],
      localidad: [''],
      // Los validators obligatorios del receptor se aplican después, en actualizarValidadoresReceptor
      // (acá arrancan vacíos): el calendario con el toggle de regalo queda montado en el panel
      // izquierdo todo el tiempo, así que esRegalo puede cambiar mientras este form ya está armado.
      receptor: this.fb.group({
        nombre: [''],
        dni: [''],
        dniConfirmacion: [''],
        email: [''],
        // Opcional siempre, sin importar esRegalo.
        telefono: ['', telefonoValidator],
      }),
    });
    this.actualizarValidadoresReceptor();

    if (this.datosPrevios) {
      // Volvió de un paso siguiente: el DNI ya está confirmado, no hace falta escribirlo de nuevo.
      this.formGroup.patchValue({
        ...this.datosPrevios,
        dniConfirmacion: this.datosPrevios.dni,
        fechaNacimiento: nacimientoDesdeISO(this.datosPrevios.fechaNacimiento),
      });
      this.usaPasaporte = tieneLetras(this.datosPrevios.dni);
    }
    if (this.datosPreviosReceptor) {
      this.formGroup.get('receptor')!.patchValue({ ...this.datosPreviosReceptor, dniConfirmacion: this.datosPreviosReceptor.dni });
      this.receptorUsaPasaporte = tieneLetras(this.datosPreviosReceptor.dni);
    }

    // Si corrige el DNI original después de haber tipeado la confirmación, hay que
    // volver a chequear que sigan coincidiendo (los validators no se re-evalúan solos
    // cuando cambia OTRO control, sólo el propio).
    this.formGroup.get('dni')!.valueChanges.subscribe(() =>
      this.formGroup.get('dniConfirmacion')!.updateValueAndValidity());
    this.formGroup.get('receptor.dni')!.valueChanges.subscribe(() =>
      this.formGroup.get('receptor.dniConfirmacion')!.updateValueAndValidity());

    this.corregirApellidoAutocompletado();
  }

  /** Sólo cuando el texto llega todo junto (autocompletado o pegado), no mientras se escribe. */
  private corregirApellidoAutocompletado(): void {
    const anterior = { nombre: this.f['nombre'].value ?? '', apellido: this.f['apellido'].value ?? '' };
    for (const campo of ['nombre', 'apellido'] as const) {
      this.f[campo].valueChanges.subscribe((valor: string | null) => {
        const saltoDeTexto = (valor ?? '').length - anterior[campo].length > 1;
        anterior[campo] = valor ?? '';
        if (!saltoDeTexto) return;
        const corregido = apellidoSinNombre(this.f['nombre'].value, this.f['apellido'].value);
        if (corregido !== null) this.f['apellido'].setValue(corregido);
      });
    }
  }

  ngOnChanges(changes: SimpleChanges): void {
    // El primer cambio (llegada del input inicial) lo procesa ngOnInit al armar el form; acá
    // sólo interesa reaccionar si esRegalo cambia DESPUÉS, con el form ya armado — el calendario
    // con el toggle de regalo queda visible en el panel izquierdo aunque ya se haya avanzado al
    // paso de Datos, así que se puede activar/desactivar sin salir de esta pantalla.
    if (changes['esRegalo'] && !changes['esRegalo'].firstChange && this.formGroup) {
      this.actualizarValidadoresReceptor();
    }
  }

  /** Los campos del receptor sólo son obligatorios mientras esRegalo esté activo; si se
   * desactiva, hay que sacarles el validator (no sólo ocultarlos) — si no, quedan inválidos
   * para siempre (vacíos + required) y bloquean "Siguiente" aunque ya no se vean.
   *
   * Al revés con el DNI de quien compra: en un regalo no se le pide, porque quien entra al
   * parque (y a quien se le controla el documento) es el receptor, no el comprador. */
  private actualizarValidadoresReceptor(): void {
    this.f['dni'].setValidators(this.esRegalo ? [] : [Validators.required, dniValidator]);
    this.f['dniConfirmacion'].setValidators(this.esRegalo ? [] : [Validators.required, confirmacionDniValidator]);
    this.f['dni'].updateValueAndValidity();
    this.f['dniConfirmacion'].updateValueAndValidity();

    const receptor = this.formGroup.get('receptor') as FormGroup;
    receptor.get('nombre')!.setValidators(this.esRegalo ? [Validators.required, Validators.minLength(2)] : []);
    receptor.get('dni')!.setValidators(this.esRegalo ? [Validators.required, dniValidator] : []);
    receptor.get('dniConfirmacion')!.setValidators(this.esRegalo ? [Validators.required, confirmacionDniValidator] : []);
    receptor.get('email')!.setValidators(this.esRegalo ? [Validators.required, Validators.email] : []);
    for (const campo of ['nombre', 'dni', 'dniConfirmacion', 'email']) {
      receptor.get(campo)!.updateValueAndValidity();
    }
  }
  get f() {
    return this.formGroup.controls;
  }

  /** Al borrar no se reformatea: volvería a poner la barra recién sacada. */
  alEscribirNacimiento(campo: HTMLInputElement, evento: Event): void {
    if ((evento as InputEvent).inputType?.startsWith('delete')) return;
    // Corrigiendo en el medio: no mover el cursor.
    if (campo.selectionStart !== campo.value.length) return;
    this.f['fechaNacimiento'].setValue(formatearNacimiento(campo.value));
  }

  alternarPasaporte(campo: HTMLInputElement, deReceptor = false): void {
    if (deReceptor) {
      this.receptorUsaPasaporte = !this.receptorUsaPasaporte;
    } else {
      this.usaPasaporte = !this.usaPasaporte;
    }
    // El celular recién cambia de teclado cuando el campo vuelve a tomar el foco.
    setTimeout(() => {
      campo.blur();
      campo.focus();
    });
  }

  get fReceptor() {
    return (this.formGroup.get('receptor') as FormGroup).controls;
  }

  onSiguiente(): void{
    if(this.formGroup.valid){
      const { receptor, dniConfirmacion, ...cliente } = this.formGroup.value;
      // Se limpia el separador visual (puntos, espacios, guiones) antes de mandarlo.
      // dniConfirmacion no se manda: sólo existía para que el usuario se auto-corrija antes de enviar.
      cliente.dni = normalizarDocumento(cliente.dni);
      cliente.fechaNacimiento = nacimientoAISO(cliente.fechaNacimiento ?? '');

      let receptorLimpio = null;
      if (this.esRegalo && receptor) {
        // En un regalo quien compra no viene al parque: ni su DNI ni su nacimiento/localidad (que
        // alimentan las estadísticas de visitantes) aplican. Se descartan aunque hayan quedado
        // tipeados de antes de tildar "Comprar como Regalo".
        cliente.dni = null;
        cliente.fechaNacimiento = null;
        cliente.localidad = null;
        const { dniConfirmacion: _receptorConfirmacion, ...resto } = receptor;
        resto.dni = normalizarDocumento(resto.dni);
        receptorLimpio = resto;
      }

      this.siguiente.emit({ cliente, receptor: receptorLimpio });
    }
    else
    {
      this.formGroup.markAllAsTouched();
      const campo = this.primerCampoConError();
      if (campo) {
        campo.focus({ preventScroll: true });
        this.campoConError.emit(campo.closest<HTMLElement>('.campo-grupo') ?? campo);
      }
    }
  }

  /** Se mira el formulario y no la clase ng-invalid, que puede no estar al día todavía. */
  private primerCampoConError(): HTMLElement | null {
    const campos = this.elementRef.nativeElement.querySelectorAll('[formcontrolname]') as NodeListOf<HTMLElement>;
    for (const campo of Array.from(campos)) {
      const grupo = campo.closest('[formgroupname="receptor"]') ? this.formGroup.get('receptor') : this.formGroup;
      if (grupo?.get(campo.getAttribute('formcontrolname')!)?.invalid) return campo;
    }
    return null;
  }

  onVolver(): void {
   this.atras.emit();
  }
}
