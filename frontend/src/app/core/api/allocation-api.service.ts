import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { AllocationOverview, AllocationRescanResult } from '../models/allocation.model';

export const ALLOCATIONS_API = '/api/v1/allocations';

/** Brokerage cash / stock allocation recommendations. */
@Injectable({ providedIn: 'root' })
export class AllocationApiService {
  private readonly http = inject(HttpClient);

  overview(brokerage?: string): Observable<AllocationOverview> {
    const params = brokerage ? new HttpParams().set('brokerage', brokerage) : new HttpParams();
    return this.http.get<AllocationOverview>(ALLOCATIONS_API, { params });
  }

  /** Checks every library document again (local-only). */
  rescan(): Observable<AllocationRescanResult> {
    return this.http.post<AllocationRescanResult>(`${ALLOCATIONS_API}/rescan`, null);
  }
}
