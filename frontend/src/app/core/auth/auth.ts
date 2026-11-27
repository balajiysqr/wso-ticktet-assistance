import { HttpBackend, HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { UserManager, WebStorageStateStore } from 'oidc-client-ts';
import { firstValueFrom } from 'rxjs';
import { Account, Api } from '../services/api';

interface AuthConfig { mode: string; issuer: string; clientId: string }

@Injectable({ providedIn: 'root' })
export class Auth {
  private readonly api = inject(Api);
  private readonly rawHttp = new HttpClient(inject(HttpBackend));
  private readonly router = inject(Router);
  private manager?: UserManager;
  readonly header = signal('');
  readonly account = signal<Account | null>(null);
  readonly mode = signal('');
  readonly error = signal('');
  readonly ready = signal(false);

  async initialize() {
    this.error.set('');
    try {
      const config = await firstValueFrom(this.rawHttp.get<AuthConfig>('/api/v1/auth/config'));
      this.mode.set(config.mode);
      if (config.mode === 'local') {
        const stored = sessionStorage.getItem('wso-local-auth');
        if (stored) {
          this.header.set(stored);
          await this.loadAccount();
        }
      } else if (config.issuer && config.clientId) {
        this.manager = new UserManager({
          authority: config.issuer,
          client_id: config.clientId,
          redirect_uri: location.origin + '/auth/callback',
          post_logout_redirect_uri: location.origin,
          response_type: 'code',
          scope: 'openid profile',
          userStore: new WebStorageStateStore({ store: sessionStorage }),
          automaticSilentRenew: true
        });
        this.manager.events.addUserLoaded(user => this.header.set('Bearer ' + user.access_token));
        this.manager.events.addAccessTokenExpired(() => this.clear());
        const callback = location.pathname === '/auth/callback';
        const user = callback ? await this.manager.signinRedirectCallback() : await this.manager.getUser();
        if (user && !user.expired) {
          this.header.set('Bearer ' + user.access_token);
          await this.loadAccount();
        }
        if (callback) await this.router.navigateByUrl('/dashboard', { replaceUrl: true });
      } else {
        this.error.set('Single sign-on is not configured.');
      }
    } catch {
      this.clear();
      this.error.set('Could not connect or restore your session. Please try again.');
    } finally {
      this.ready.set(true);
    }
  }

  async signIn(username: string, password: string) {
    this.error.set('');
    try {
      const bytes = new TextEncoder().encode(username + ':' + password);
      this.header.set('Basic ' + btoa(String.fromCharCode(...bytes)));
      await this.loadAccount();
      sessionStorage.setItem('wso-local-auth', this.header());
    } catch {
      this.clear();
      this.error.set('Sign-in failed. Check your local credentials and connection.');
    }
  }

  async sso() {
    this.error.set('');
    try {
      if (!this.manager) throw new Error('SSO unavailable');
      await this.manager.signinRedirect();
    } catch {
      this.error.set('Single sign-on could not be started.');
    }
  }

  async signOut() {
    this.clear();
    if (this.manager) {
      try {
        await this.manager.signoutRedirect();
      } catch {
        await this.manager.removeUser();
        this.error.set('The identity provider could not complete sign-out.');
      }
    }
  }

  has(...roles: string[]) {
    return this.account()?.roles.some(role => roles.includes(role)) ?? false;
  }

  private clear() {
    this.header.set('');
    this.account.set(null);
    sessionStorage.removeItem('wso-local-auth');
  }

  private async loadAccount() {
    this.account.set(await firstValueFrom(this.api.get<Account>('auth/me')));
  }
}
