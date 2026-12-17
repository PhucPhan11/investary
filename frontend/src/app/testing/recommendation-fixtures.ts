import { RecommendationEntry, RecommendationOverview } from '../core/models/recommendation.model';

function entry(id: string, rating: string, publishedAt: string, extra: Partial<RecommendationEntry> = {}): RecommendationEntry {
  return {
    itemId: id,
    sourceMessageId: `m-${id}`,
    publishedAt,
    rating,
    content: `Synthetic recommendation text ${id}.`,
    language: 'vi',
    translations: null,
    ...extra,
  };
}

/** Synthetic recommendations (not real newsletter text). */
export function recommendationOverview(): RecommendationOverview {
  const aaaLatest = entry('i1', 'Chờ mua', '2026-12-10T02:00:00Z', {
    translations: { en: { content: 'AAA - Awaiting Buy - synthetic English text.', sourceRecommendation: 'Awaiting Buy' } },
  });
  // Synthetic multi-sentence text in the newsletter form "TICKER - rating - text".
  const bbbLatest = entry('i3', 'Nắm giữ', '2026-12-05T02:00:00Z', {
    content: 'BBB - Nắm giữ - Synthetic recommendation text i3. Doanh thu đạt 1.234 tỷ đồng (+12% YoY) trong tháng 11/2026. '
      + 'Biên lợi nhuận cải thiện. Cổ tức dự kiến 1.500 đồng/cp. Chúng tôi đánh giá triển vọng ổn định.',
  });
  return {
    brokerage: 'TCBS',
    asOf: '2026-12-12T00:00:00Z',
    windowDays: 30,
    tickers: [
      {
        ticker: 'AAA',
        latest: aaaLatest,
        current: true,
        history: [aaaLatest, entry('i2', 'Nắm giữ', '2026-11-20T02:00:00Z')],
        documents: [{ id: 'd1', originalFilename: 'AAA.pdf', publishedOn: '2026-12-01', uploadedAt: '2026-12-02T00:00:00Z' }],
      },
      {
        ticker: 'BBB',
        latest: bbbLatest,
        current: true,
        history: [bbbLatest],
        documents: [],
      },
      {
        // Current (inside the window) but more than NEW_DAYS before asOf, rating unchanged.
        ticker: 'DDD',
        latest: entry('i5', 'Nắm giữ', '2026-11-25T02:00:00Z'),
        current: true,
        history: [entry('i5', 'Nắm giữ', '2026-11-25T02:00:00Z'), entry('i6', 'Nắm giữ', '2026-11-01T02:00:00Z')],
        documents: [],
      },
      {
        ticker: 'CCC',
        latest: entry('i4', 'Theo dõi', '2026-10-01T02:00:00Z'),
        current: false,
        history: [entry('i4', 'Theo dõi', '2026-10-01T02:00:00Z')],
        documents: [],
      },
    ],
  };
}

export function olderOnlyOverview(): RecommendationOverview {
  const o = recommendationOverview();
  return { ...o, tickers: o.tickers.filter((t) => !t.current) };
}

export function emptyRecommendationOverview(): RecommendationOverview {
  return { brokerage: 'TCBS', asOf: '2026-12-12T00:00:00Z', windowDays: 30, tickers: [] };
}
