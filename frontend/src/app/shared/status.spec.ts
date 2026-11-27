import { TestBed } from '@angular/core/testing';
import { StatusBadge } from './status';

describe('StatusBadge', () => {
  it('shows readable statuses with an accessible text label', () => {
    const fixture = TestBed.createComponent(StatusBadge);
    fixture.componentRef.setInput('value', 'MANUAL_REVIEW');
    fixture.detectChanges();
    const badge: HTMLElement = fixture.nativeElement.querySelector('.status');
    expect(badge.textContent?.trim()).toBe('Manual review');
    expect(badge.classList.contains('amber')).toBe(true);

    fixture.componentRef.setInput('value', 'COMPLETED');
    fixture.detectChanges();
    expect(badge.textContent?.trim()).toBe('Completed');
    expect(badge.classList.contains('green')).toBe(true);
  });
});
