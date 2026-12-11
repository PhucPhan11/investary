import { Page, ResearchDocument } from '../core/models/document.model';

/** Synthetic library documents shared by the document specs. */
export function researchDocument(overrides: Partial<ResearchDocument> = {}): ResearchDocument {
  return {
    id: 'd1',
    originalFilename: 'ssi-fpt-2026.pdf',
    fileSize: 2048,
    mimeType: 'application/pdf',
    sha256Checksum: 'a'.repeat(64),
    brokerageCompany: 'SSI Research',
    reportType: 'STOCK_ANALYSIS',
    ticker: 'FPT',
    publishedOn: '2026-10-20',
    uploadedAt: '2026-10-21T02:00:00Z',
    ...overrides,
  };
}

export function page<T>(content: T[], overrides: Partial<Page<T>> = {}): Page<T> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: content.length ? 1 : 0, ...overrides };
}
