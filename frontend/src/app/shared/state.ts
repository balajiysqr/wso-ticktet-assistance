import { Component, input } from '@angular/core';

@Component({
  selector: 'wso-state',
  template: `
    @if (error()) { <p class="notice error" role="alert">Could not load the latest data. The connection will be retried automatically.</p> }
    @else if (loading()) { <p class="notice" role="status">Loading…</p> }
    @else if (empty()) { <p class="notice">{{ message() }}</p> }
  `
})
export class LoadState {
  readonly loading = input(false);
  readonly error = input(false);
  readonly empty = input(false);
  readonly message = input('No results found.');
}
