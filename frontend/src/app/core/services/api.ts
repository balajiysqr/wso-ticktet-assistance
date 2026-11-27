import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { catchError, exhaustMap, map, of, timer } from 'rxjs';
import { environment } from '../../../environments/environment';

export const statuses = [
  'RECEIVED', 'QUEUED', 'AI_ANALYZING', 'INVESTIGATING', 'GENERATING_RECOMMENDATION', 'COMPLETED',
  'MANUAL_REVIEW', 'EXCLUDED', 'RETRY_PENDING', 'FAILED', 'AWAITING_APPROVAL', 'APPROVED', 'REJECTED',
  'APPROVAL_EXPIRED', 'CORRECTION_APPLIED', 'VERIFICATION_PENDING', 'VERIFIED'
] as const;
export const roles = ['SUPERVISOR', 'AGENT', 'UNKNOWN'] as const;
export const categories = ['EXISTING_FAILURE', 'NEW_ACCESS', 'ROLE_ELEVATION', 'UNSUPPORTED', 'UNKNOWN'] as const;
export type Status = typeof statuses[number];
export type Role = typeof roles[number];
export type Category = typeof categories[number];

export interface Row {
  id: string; number: string; role: Role; environment: string; category: Category; status: Status;
  receivedAt: string; updatedAt: string; processingSeconds: number | null;
}
export interface Summary {
  total: number; queued: number; processing: number; completed: number; manualReview: number; failed: number;
  averageProcessingSeconds: number; targetSeconds: number; approvalsEnabled: boolean; mode: string;
}
export interface Transition { timestamp: string; previousStatus: Status | null; newStatus: Status }
export interface AuditLog extends Transition {
  number: string; action: string; actor: string; result: string; correlationId: string;
}
export interface Evidence {
  reference: string; kind: string; environment: string | null; identityMatches: boolean; active: boolean | null; authoritative: boolean;
}
export interface Rule {
  id: string; name: string; description: string; role: Role; environment: string; requiredEvidence: string;
  result: string; severity: string; recommendation: string; evidenceReferences: string[];
}
export interface Detail {
  ticket: Row;
  original: {
    number: string; environment: string; shortDescription: string; description: string; affectedUser: string | null;
    assignmentGroup: string; createdAt: string; updatedAt: string; version: number;
  };
  analysis: {
    issueCategory: Category; role: Role; environment: string; missingInformation: string[];
    investigationRequired: boolean; uncertain: boolean;
  } | null;
  investigation: {
    date: string; ruleVersion: string; evidence: Evidence[]; rules: Rule[]; aiInterpretation: string; verifiedDefect: boolean;
  } | null;
  recommendation: {
    findingSummary: string; rootCause: string | null; evidenceReferences: string[]; nextAction: string;
    missingInformation: string[]; manualReview: boolean;
  } | null;
  history: Transition[]; audit: AuditLog[];
  attempts: { number: number; started: string; finished: string | null; result: string | null }[];
  aiUsage: { stage: string; model: string; promptVersion: string; inputTokens: number; outputTokens: number }[];
  error: string | null; canRetry: boolean;
}
export interface Approval {
  ticketId: string; ticketNumber: string; status: Status; evidence: Evidence[];
  approval: {
    id: string; expires: string; proposedCorrection: string; expectedVersion: number; existingValue: string;
    proposedValue: string; approver: string | null; decision: string;
  };
}
export interface Page<T> { items: T[]; total: number; page: number; size: number }
export interface Account { username: string; roles: string[]; mode: string; approvalsEnabled: boolean }
export type Filters = Record<string, string | number>;

export function readable(value: string | null): string {
  if (!value) return '—';
  if (value === 'AI_ANALYZING') return 'AI analyzing';
  return value.charAt(0) + value.substring(1).toLowerCase().replaceAll('_', ' ');
}

export function duration(seconds: number | null): string {
  if (seconds === null) return '—';
  if (seconds < 1) return '< 1s';
  return seconds < 60 ? `${seconds}s` : `${Math.floor(seconds / 60)}m ${seconds % 60}s`;
}

export function dateFilters(from: string, to: string): Filters {
  const date = (value: string, tomorrow: boolean) => {
    if (!value) return '';
    const [year, month, day] = value.split('-').map(Number);
    return new Date(year, month - 1, day + (tomorrow ? 1 : 0)).toISOString();
  };
  return { from: date(from, false), to: date(to, true) };
}

@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);
  get<T>(path: string, filters: Filters = {}) {
    const values = Object.fromEntries(Object.entries(filters).filter(([, value]) => value !== ''));
    return this.http.get<T>('/api/v1/' + path, { params: new HttpParams({ fromObject: values }) });
  }

  post<T>(path: string) {
    return this.http.post<T>('/api/v1/' + path, null);
  }

  watch<T>(path: string, filters: Filters = {}) {
    return timer(0, environment.refreshInterval).pipe(exhaustMap(() => this.get<T>(path, filters).pipe(
      map(data => ({ data, error: false })),
      catchError(() => of({ data: null, error: true }))
    )));
  }

  export(format: 'csv' | 'xlsx', filters: Filters) {
    const values = Object.fromEntries(Object.entries(filters).filter(([, value]) => value !== ''));
    return this.http.get('/api/v1/reports/export', {
      responseType: 'blob',
      params: new HttpParams({ fromObject: { ...values, format } })
    });
  }
}
