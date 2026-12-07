import { Component } from '@angular/core';
import { LucideArrowLeft, LucideMail, LucideMapPin, LucideMessageCircle } from '@lucide/angular';
import { cerrarOVolverAlSitio } from '../resultado-pago/ventana-resultado.util';

/**
 * Ayuda y contacto: preguntas frecuentes de la compra online. Como los términos, se abre en otra
 * pestaña desde la compra (que está en un iframe del sitio), así que "Volver" cierra la pestaña.
 */
@Component({
  selector: 'app-ayuda',
  imports: [LucideArrowLeft, LucideMail, LucideMapPin, LucideMessageCircle],
  templateUrl: './ayuda.html',
  styleUrl: './ayuda.css',
})
export class Ayuda {
  volver(): void {
    cerrarOVolverAlSitio();
  }
}
