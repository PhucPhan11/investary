import { AllocationOverview } from '../core/models/allocation.model';

/** Synthetic allocation overview (not a real report). */
export function allocationOverview(): AllocationOverview {
  return {
    brokerage: 'TCBS',
    reportCount: 2,
    latest: {
      documentId: 'd2',
      brokerage: 'TCBS',
      reportDate: '2025-01-10',
      stance: 'GIẢM TỶ TRỌNG CỔ PHIẾU',
      summary: 'Thị trường biến động, giữ kỷ luật phân bổ.',
      stockMin: 40,
      stockMax: 50,
      cashMin: 50,
      cashMax: 60,
      vnindexClose: 1250.4,
      vnindexWeekPct: -1.25,
      rsi14: 38.5,
    },
    weeks: [
      { week: '2025-01-10', stockMin: 40, stockMax: 50, cashMin: 50, cashMax: 60, basis: 'REPORT', sourceDocumentId: 'd2', sourceReportDate: '2025-01-10', stance: 'GIẢM TỶ TRỌNG CỔ PHIẾU', chartDiffers: false },
      { week: '2025-01-03', stockMin: 45, stockMax: 55, cashMin: 45, cashMax: 55, basis: 'REPORT', sourceDocumentId: 'd1', sourceReportDate: '2025-01-03', stance: 'DUY TRÌ', chartDiffers: true },
      { week: '2024-12-27', stockMin: 50, stockMax: 60, cashMin: 40, cashMax: 50, basis: 'CHART', sourceDocumentId: 'd2', sourceReportDate: '2025-01-10', stance: null, chartDiffers: false },
    ],
  };
}

export function emptyAllocationOverview(): AllocationOverview {
  return { brokerage: 'TCBS', reportCount: 0, latest: null, weeks: [] };
}
