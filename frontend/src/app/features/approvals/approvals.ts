import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { BehaviorSubject, finalize, of, switchMap } from 'rxjs';
import { Auth } from '../../core/auth/auth';
import { Api, Approval } from '../../core/services/api';
import { LoadState } from '../../shared/state';
import { StatusBadge } from '../../shared/status';

@Component({
  selector: 'wso-approvals',
  imports: [DatePipe, RouterLink, MatButtonModule, LoadState, StatusBadge],
  templateUrl: './approvals.html'
})
export class Approvals {
  private readonly api = inject(Api);
  readonly auth = inject(Auth);
  private readonly refresh = new BehaviorSubject(0);
  readonly result = toSignal(this.refresh.pipe(switchMap(() => this.auth.account()?.approvalsEnabled
    ? this.api.watch<Approval[]>('approvals') : of({ data: [], error: false }))));
  readonly working = signal(false);
  readonly feedback = signal('');
  readonly feedbackError = signal(false);

  decide(request: Approval, action: 'approve' | 'reject') {
    this.working.set(true);
    this.feedback.set('');
    this.api.post<Approval>('approvals/' + request.approval.id + '/' + action)
      .pipe(finalize(() => this.working.set(false))).subscribe({
        next: () => {
          this.feedbackError.set(false);
          this.feedback.set(action === 'approve' ? 'Synthetic correction recorded. Access verification is pending.' : 'Approval request rejected.');
          this.refresh.next(0);
        },
        error: () => { this.feedbackError.set(true); this.feedback.set('Decision could not be recorded. Check the latest approval state.'); this.refresh.next(0); }
      });
  }
}
