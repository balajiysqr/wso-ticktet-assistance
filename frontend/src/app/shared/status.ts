import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { readable, Status } from '../core/services/api';

@Component({
  selector: 'wso-status',
  template: '<span class="status" [class]="tone()"><span class="status-dot" aria-hidden="true"></span>{{ label() }}</span>',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class StatusBadge {
  readonly value = input.required<Status>();
  readonly label = computed(() => readable(this.value()));
  readonly tone = computed(() => {
    const value = this.value();
    if (['COMPLETED', 'VERIFIED', 'APPROVED', 'CORRECTION_APPLIED'].includes(value)) return 'green';
    if (['MANUAL_REVIEW', 'RETRY_PENDING', 'AWAITING_APPROVAL', 'VERIFICATION_PENDING'].includes(value)) return 'amber';
    if (['FAILED', 'REJECTED', 'APPROVAL_EXPIRED'].includes(value)) return 'red';
    if (['INVESTIGATING', 'AI_ANALYZING', 'GENERATING_RECOMMENDATION', 'QUEUED', 'RECEIVED'].includes(value)) return 'blue';
    return 'gray';
  });
}
