import { bootstrapApplication } from '@angular/platform-browser';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideRouter, Routes } from '@angular/router';
import { Shell } from './app/core/layout/shell';
import { authInterceptor } from './app/core/interceptors/auth-interceptor';

const routes: Routes = [
  { path: 'dashboard', loadComponent: () => import('./app/features/dashboard/dashboard').then(m => m.Dashboard) },
  { path: 'tickets', loadComponent: () => import('./app/features/tickets/tickets').then(m => m.Tickets) },
  { path: 'tickets/:id', loadComponent: () => import('./app/features/ticket-details/ticket-details').then(m => m.TicketDetails) },
  { path: 'approvals', loadComponent: () => import('./app/features/approvals/approvals').then(m => m.Approvals) },
  { path: 'audit', loadComponent: () => import('./app/features/audit/audit').then(m => m.Audit) },
  { path: 'auth/callback', redirectTo: 'dashboard', pathMatch: 'full' },
  { path: '**', redirectTo: 'dashboard' }
];

bootstrapApplication(Shell, { providers: [provideRouter(routes), provideHttpClient(withInterceptors([authInterceptor]))] })
  .catch(error => globalThis.console.error(error));
