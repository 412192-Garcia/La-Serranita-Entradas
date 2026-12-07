import { Routes } from '@angular/router';
import {Calendario} from './compra/calendario/calendario';
import {SeleccionEntradas} from './compra/seleccion-entradas/seleccion-entradas';
import {Entradas} from './compra/entradas/entradas';
import {PagoExitoso} from './resultado-pago/pago-exitoso/pago-exitoso';
import {PagoFallido} from './resultado-pago/pago-fallido/pago-fallido';
import {rolGuard, destinoInicial} from './guards/rol-guard';

export const routes: Routes = [
  // ---------- Módulo web (público) ----------
  // Va en el bundle inicial: es lo que se embebe en el sitio del parque.
  { path: 'entradas', component: Entradas, pathMatch: 'full' },
  { path: 'pago-exitoso', component: PagoExitoso },
  { path: 'pago-fallido', component: PagoFallido },
  {
    path: 'ayuda',
    loadComponent: () => import('./ayuda/ayuda').then((m) => m.Ayuda),
  },

  // ---------- Módulo interno (boletería/gestión) ----------
  // Donde arranca la app instalada (ver start_url del manifest).
  { path: 'inicio', pathMatch: 'full', redirectTo: destinoInicial },
  // Se carga bajo demanda: sólo lo usa el staff, así que no tiene sentido que
  // cada visitante que entra a comprar una entrada se lo baje también.
  {
    path: 'login',
    loadComponent: () => import('./login/login').then((m) => m.Login),
  },
  {
    path: 'boleteria',
    loadComponent: () => import('./boleteria/boleteria').then((m) => m.Boleteria),
    // El boletero busca, valida y cobra anticipadas desde el POS (botón "Anticipadas"): esta
    // pantalla completa, con filtros y acciones de gestión (editar, reembolsar), es sólo del admin.
    canActivate: [rolGuard(['ADMIN'])],
  },
  {
    path: 'pos',
    loadComponent: () => import('./pos/pos').then((m) => m.Pos),
    canActivate: [rolGuard(['BOLETERO', 'ADMIN'])],
  },
  {
    path: 'mi-cuenta',
    loadComponent: () => import('./mi-cuenta/mi-cuenta').then((m) => m.MiCuenta),
    canActivate: [rolGuard(['BOLETERO', 'ADMIN'])],
  },
  {
    path: 'acciones',
    loadComponent: () => import('./acciones-admin/acciones-admin').then((m) => m.AccionesAdmin),
    canActivate: [rolGuard(['ADMIN'])],
  },
  {
    path: 'configuracion',
    loadComponent: () => import('./configuracion/configuracion').then((m) => m.Configuracion),
    canActivate: [rolGuard(['ADMIN'])],
  },
  {
    path: 'hoy',
    loadComponent: () => import('./hoy/hoy').then((m) => m.DashboardHoy),
    canActivate: [rolGuard(['ADMIN'])],
  },
  {
    path: 'reportes',
    loadComponent: () => import('./reportes/reportes').then((m) => m.ConfiguracionReportes),
    canActivate: [rolGuard(['ADMIN'])],
  },
  {
    path: 'cajas',
    loadComponent: () => import('./cajas/cajas').then((m) => m.ConfiguracionCajas),
    canActivate: [rolGuard(['ADMIN'])],
  },
  {
    path: 'sistema',
    loadComponent: () => import('./sistema/sistema').then((m) => m.Sistema),
    // Monitoreo: sólo soporte de la app, no el admin del parque (igual que en el backend).
    canActivate: [rolGuard(['SUPERADMIN'])],
  },

  // Cualquier otra ruta (links viejos, archivos que piden bots o Safari) va a la compra.
  { path: '**', redirectTo: 'entradas' },
];
