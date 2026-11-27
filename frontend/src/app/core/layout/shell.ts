import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatMenuModule } from '@angular/material/menu';
import { Auth } from '../auth/auth';

@Component({
  selector: 'wso-root',
  imports: [RouterLink, RouterLinkActive, RouterOutlet, ReactiveFormsModule, MatButtonModule, MatFormFieldModule,
    MatInputModule, MatMenuModule],
  templateUrl: './shell.html'
})
export class Shell {
  readonly auth = inject(Auth);
  readonly collapsed = signal(false);
  readonly menuOpen = signal(false);
  readonly signingIn = signal(false);
  readonly form = inject(FormBuilder).nonNullable.group({
    username: ['', [Validators.required, Validators.maxLength(80)]],
    password: ['', [Validators.required, Validators.maxLength(128)]]
  });

  constructor() { void this.auth.initialize(); }

  toggleNavigation() {
    if (matchMedia('(max-width: 760px)').matches) this.menuOpen.update(value => !value);
    else this.collapsed.update(value => !value);
  }

  closeNavigation() { this.menuOpen.set(false); }

  async signIn() {
    if (this.form.invalid || this.signingIn()) return;
    const { username, password } = this.form.getRawValue();
    this.signingIn.set(true);
    try {
      await this.auth.signIn(username, password);
    } finally {
      this.form.controls.password.reset();
      this.signingIn.set(false);
    }
  }
}
