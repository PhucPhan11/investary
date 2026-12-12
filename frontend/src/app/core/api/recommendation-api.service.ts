import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { RecommendationOverview } from '../models/recommendation.model';

export const RECOMMENDATIONS_API = '/api/v1/recommendations';

/** A brokerage's stock recommendations from its emails. */
@Injectable({ providedIn: 'root' })
export class RecommendationApiService {
  private readonly http = inject(HttpClient);

  overview(brokerage: string, windowDays?: number): Observable<RecommendationOverview> {
    let params = new HttpParams().set('brokerage', brokerage);
    if (windowDays !== undefined) {
      params = params.set('windowDays', windowDays);
    }
    return this.http.get<RecommendationOverview>(RECOMMENDATIONS_API, { params });
  }
}
