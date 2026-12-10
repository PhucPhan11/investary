/**
 * Brokerage cash / stock allocation recommendations read from weekly allocation reports. They are the brokerage's
 * statements (third-party opinion), never Investary advice.
 */
export interface AllocationRecommendation {
  documentId: string;
  brokerage: string | null;
  reportDate: string;
  stance: string | null;
  summary: string | null;
  stockMin: number;
  stockMax: number;
  cashMin: number;
  cashMax: number;
  vnindexClose: number | null;
  vnindexWeekPct: number | null;
  rsi14: number | null;
}

/** REPORT: the weekly report of that date. CHART: read from the history chart printed in a later report. */
export type AllocationBasis = 'REPORT' | 'CHART';

export interface AllocationWeek {
  week: string;
  stockMin: number;
  stockMax: number;
  cashMin: number;
  cashMax: number;
  basis: AllocationBasis;
  sourceDocumentId: string;
  sourceReportDate: string;
  stance: string | null;
  /** A later report's chart shows a different range for this week. */
  chartDiffers: boolean;
}

export interface AllocationOverview {
  brokerage: string | null;
  latest: AllocationRecommendation | null;
  /** Newest first. */
  weeks: AllocationWeek[];
  reportCount: number;
}

export interface AllocationRescanResult {
  scanned: number;
  found: number;
  unparsed: number;
}
