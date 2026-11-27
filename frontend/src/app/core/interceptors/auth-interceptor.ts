import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Auth } from '../auth/auth';

export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const auth = inject(Auth).header();
  return next(auth && request.url.startsWith('/api/v1/')
    ? request.clone({ setHeaders: { Authorization: auth, 'X-Requested-With': 'XMLHttpRequest' } })
    : request);
};
