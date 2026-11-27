import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatTabsModule } from '@angular/material/tabs';
import { BehaviorSubject, combineLatest, finalize, switchMap } from 'rxjs';
import { Auth } from '../../core/auth/auth';
import { Api, Detail, readable } from '../../core/services/api';
import { LoadState } from '../../shared/state';
import { StatusBadge } from '../../shared/status';

@Component({
  selector: 'wso-ticket-details',
  imports: [RouterLink, DatePipe, MatButtonModule, MatTabsModule, LoadState, StatusBadge],
  templateUrl: './ticket-details.html'
})
export class TicketDetails {
  private readonly api = inject(Api);
  private readonly route = inject(ActivatedRoute);
  readonly auth = inject(Auth);
  private readonly refresh = new BehaviorSubject(0);
  readonly result = toSignal(combineLatest([this.route.paramMap, this.refresh]).pipe(
    switchMap(([params]) => this.api.watch<Detail>('tickets/' + encodeURIComponent(params.get('id') ?? '')))
  ));
  readonly initialTab = this.route.snapshot.queryParamMap.get('tab') === '2' ? 2 : 0;
  readonly readable = readable;
  readonly working = signal(false);
  readonly feedback = signal('');
  readonly feedbackError = signal(false);

  action(path: string, success: string) {
    this.working.set(true);
    this.feedback.set('');
    this.api.post(path).pipe(finalize(() => this.working.set(false))).subscribe({
      next: () => { this.feedbackError.set(false); this.feedback.set(success); this.refresh.next(0); },
      error: () => { this.feedbackError.set(true); this.feedback.set('The action could not be completed. Check the latest ticket state.'); }
    });
  }
}
