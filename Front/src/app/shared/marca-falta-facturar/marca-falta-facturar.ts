import { Component, inject, input, output, signal } from '@angular/core';
import { LucideCheck } from '@lucide/angular';
import { CajaService } from '../../services/caja.service';
import { ToastService } from '../toast/toast.service';
import { PesosPipe } from '../pesos.pipe';

/** Marca de "Falta facturar" de una caja cerrada. Se va cuando el admin la da por vista. */
@Component({
  selector: 'app-marca-falta-facturar',
  imports: [PesosPipe, LucideCheck],
  template: `
    <button type="button" class="marca" [disabled]="guardando()"
            title="Cobrado con tarjeta o QR y sin facturar. Tocá para darlo por visto y sacar la marca" (click)="darPorVisto($event)">
      Falta facturar {{ monto() | pesos }}
      <svg lucideCheck class="marca-icono" [strokeWidth]="3" aria-hidden="true"></svg>
    </button>
  `,
  styleUrl: './marca-falta-facturar.css',
})
export class MarcaFaltaFacturar {
  private cajaService = inject(CajaService);
  private toast = inject(ToastService);

  cajaId = input.required<number>();
  monto = input.required<number>();
  vista = output<void>();

  guardando = signal(false);

  darPorVisto(evento: Event): void {
    // La fila de la caja se despliega al tocarla: la marca no.
    evento.stopPropagation();
    this.guardando.set(true);
    this.cajaService.marcarFaltaFacturarVisto(this.cajaId(), true).subscribe({
      next: () => {
        this.guardando.set(false);
        this.vista.emit();
      },
      error: () => {
        this.guardando.set(false);
        this.toast.error('No se pudo guardar. Probá de nuevo.');
      },
    });
  }
}
