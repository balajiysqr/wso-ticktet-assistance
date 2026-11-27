import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { BehaviorSubject, finalize, switchMap } from 'rxjs';
import { Auth } from '../../core/auth/auth';
import { Api, Filters, Page, Row, categories, dateFilters, duration, readable, roles, statuses } from '../../core/services/api';
import { LoadState } from '../../shared/state';
import { StatusBadge } from '../../shared/status';

@Component({
  selector: 'wso-tickets',
  imports: [DatePipe, RouterLink, ReactiveFormsModule, MatButtonModule, MatFormFieldModule, MatInputModule,
    MatPaginatorModule, MatSelectModule, LoadState, StatusBadge],
  templateUrl: './tickets.html'
})
export class Tickets {
  private readonly api = inject(Api);
  readonly auth = inject(Auth);
  readonly form = inject(FormBuilder).nonNullable.group({
    number: '', role: '', status: '', environment: '', category: '', from: '', to: '', sort: 'updatedAt,desc'
  });
  readonly statuses = statuses;
  readonly roles = roles;
  readonly categories = categories;
  readonly readable = readable;
  readonly duration = duration;
  readonly feedback = signal('');
  readonly feedbackError = signal(false);
  readonly working = signal(false);
  private readonly filters = new BehaviorSubject<Filters>({ page: 0, size: 20 });
  readonly result = toSignal(this.filters.pipe(switchMap(filters => this.api.watch<Page<Row>>('tickets', filters))));

  apply() {
    const { from, to, ...filters } = this.form.getRawValue();
    if (from && to && from > to) {
      this.feedbackError.set(true);
      this.feedback.set('The start date must be on or before the end date.');
      return;
    }
    this.feedback.set('');
    this.filters.next({ ...filters, ...dateFilters(from, to), page: 0, size: this.filters.value['size'] });
  }

  reset() { this.form.reset(); this.apply(); }

  paginate(event: PageEvent) {
    this.filters.next({ ...this.filters.value, page: event.pageIndex, size: event.pageSize });
  }

  download(format: 'csv' | 'xlsx') {
    this.working.set(true);
    this.feedback.set('');
    this.api.export(format, this.filters.value).pipe(finalize(() => this.working.set(false))).subscribe({
      next: file => {
        const href = URL.createObjectURL(file);
        const link = document.createElement('a');
        link.href = href;
        link.download = 'wso-tickets.' + format;
        link.click();
        setTimeout(() => URL.revokeObjectURL(href), 1000);
      },
      error: () => { this.feedbackError.set(true); this.feedback.set('Export failed. Check the connection or narrow the filters.'); }
    });
  }

  retry(row: Row) {
    this.working.set(true);
    this.feedback.set('');
    this.api.post('tickets/' + encodeURIComponent(row.id) + '/retry')
      .pipe(finalize(() => this.working.set(false))).subscribe({
        next: () => {
          this.feedbackError.set(false);
          this.feedback.set(row.number + ' was queued for retry.');
          this.filters.next(this.filters.value);
        },
        error: () => { this.feedbackError.set(true); this.feedback.set('Retry failed. Refresh the ticket status and try again.'); }
      });
  }
}
