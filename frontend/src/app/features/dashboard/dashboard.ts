import { DatePipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { Api, Row, Summary, duration } from '../../core/services/api';
import { LoadState } from '../../shared/state';
import { StatusBadge } from '../../shared/status';

@Component({
  selector: 'wso-dashboard',
  imports: [DatePipe, RouterLink, MatButtonModule, LoadState, StatusBadge],
  templateUrl: './dashboard.html'
})
export class Dashboard {
  private readonly api = inject(Api);
  readonly summary = toSignal(this.api.watch<Summary>('dashboard/summary'));
  readonly activity = toSignal(this.api.watch<Row[]>('dashboard/activity'));
  readonly duration = duration;
}
