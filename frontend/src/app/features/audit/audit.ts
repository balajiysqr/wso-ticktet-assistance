import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { BehaviorSubject, switchMap } from 'rxjs';
import { Api, AuditLog, Filters, Page, dateFilters, readable, statuses } from '../../core/services/api';
import { LoadState } from '../../shared/state';
import { StatusBadge } from '../../shared/status';

@Component({
  selector: 'wso-audit',
  imports: [DatePipe, ReactiveFormsModule, MatButtonModule, MatFormFieldModule, MatInputModule,
    MatPaginatorModule, MatSelectModule, LoadState, StatusBadge],
  templateUrl: './audit.html'
})
export class Audit {
  private readonly api = inject(Api);
  readonly form = inject(FormBuilder).nonNullable.group({ query: '', action: '', status: '', from: '', to: '' });
  private readonly filters = new BehaviorSubject<Filters>({ page: 0, size: 20 });
  readonly result = toSignal(this.filters.pipe(switchMap(filters => this.api.watch<Page<AuditLog>>('audit-logs', filters))));
  readonly statuses = statuses;
  readonly readable = readable;
  readonly invalidRange = signal(false);

  apply() {
    const { from, to, ...values } = this.form.getRawValue();
    const invalid = !!from && !!to && from > to;
    this.invalidRange.set(invalid);
    if (!invalid) this.filters.next({ ...values, ...dateFilters(from, to), page: 0, size: this.filters.value['size'] });
  }

  reset() { this.form.reset(); this.apply(); }
  paginate(event: PageEvent) { this.filters.next({ ...this.filters.value, page: event.pageIndex, size: event.pageSize }); }
}
