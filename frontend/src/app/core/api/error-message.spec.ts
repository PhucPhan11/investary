import { HttpErrorResponse } from '@angular/common/http';

import { errorMessage } from './error-message';

describe('errorMessage', () => {
  const http = (status: number, error: unknown = null) => new HttpErrorResponse({ status, error });

  it('explains an unreachable backend', () => {
    expect(errorMessage(http(0))).toContain('Cannot reach');
  });

  it('maps duplicates to a friendly message', () => {
    expect(errorMessage(http(409, { code: 'DUPLICATE_DOCUMENT', detail: 'x' }))).toBe(
      'This document has already been uploaded.',
    );
  });

  it('lists field errors', () => {
    expect(errorMessage(http(400, { errors: { ticker: 'bad' } }))).toBe('ticker: bad');
  });

  it('falls back to problem detail, then default', () => {
    expect(errorMessage(http(400, { detail: 'Only PDF documents are accepted' }))).toBe(
      'Only PDF documents are accepted',
    );
    expect(errorMessage(new Error('boom'), 'fallback')).toBe('fallback');
  });
  it('translates every known error code and an oversized upload', () => {
    const cases: [number, string | null, string][] = [
      [413, null, 'larger than the allowed upload size'],
      [409, 'DUPLICATE_EMAIL', 'already been imported'],
      [409, 'GMAIL_SYNC_IN_PROGRESS', 'Gmail sync is already running'],
      [403, 'LOCAL_ONLY', 'only be changed from this computer'],
      [409, 'DUPLICATE_SOURCE_RULE', 'source with this name already exists'],
      [409, 'DECISION_CONFLICT', 'decision was changed elsewhere'],
      [409, 'NOTEBOOK_CONFLICT', 'notebook was changed elsewhere'],
      [422, 'NOTEBOOK_EMPTY', 'no indexed sources yet'],
      [429, 'NOTE_LIMIT_REACHED', 'daily limit for generated notes'],
    ];
    for (const [status, code, text] of cases) {
      expect(errorMessage(http(status, code ? { code, detail: 'server text' } : null)), code ?? String(status)).toContain(text);
    }
  });

  it('ignores a non-JSON error body and uses the fallback', () => {
    expect(errorMessage(http(502, '<html>Bad gateway</html>'), 'fallback')).toBe('fallback');
    expect(errorMessage(http(500))).toBe('Something went wrong. Please try again.');
  });
});
