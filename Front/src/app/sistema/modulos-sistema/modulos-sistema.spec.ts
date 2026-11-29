import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ModulosSistema } from './modulos-sistema';

const estado = (codigo: string, nombre: string, activo: boolean, opcion: boolean) => ({
  codigo, nombre, descripcion: '', activo, configurado: true, faltaConfigurar: null, padre: null, opcion,
});

describe('ModulosSistema', () => {
  beforeEach(() => localStorage.clear());

  it('las opciones van en su pestaña y se prenden y apagan con un toque', () => {
    TestBed.configureTestingModule({
      imports: [ModulosSistema],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(ModulosSistema);
    const http = TestBed.inject(HttpTestingController);
    const el: HTMLElement = fixture.nativeElement;
    const nombres = () => [...el.querySelectorAll('.modulo strong')].map((n) => n.textContent?.trim());
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/interno/modulos')).flush([
      estado('POINT', 'Cobro con Point', true, false),
      estado('ICONO_VOUCHER', 'Icono en los vouchers', false, true),
    ]);
    fixture.detectChanges();
    expect(nombres()).toEqual(['Cobro con Point']);

    el.querySelectorAll<HTMLButtonElement>('.modo')[1].click();
    fixture.detectChanges();
    expect(nombres()).toEqual(['Icono en los vouchers']);

    for (const activo of [true, false]) {
      el.querySelector<HTMLButtonElement>('.interruptor')!.click();
      const put = http.expectOne((r) => r.url.endsWith('/sistema/modulos/ICONO_VOUCHER'));
      expect(put.request.body).toEqual({ activo });
      put.flush(estado('ICONO_VOUCHER', 'Icono en los vouchers', activo, true));
      fixture.detectChanges();
      expect(el.querySelector('.interruptor')!.getAttribute('aria-checked')).toBe(String(activo));
    }
    http.verify();
  });
});
