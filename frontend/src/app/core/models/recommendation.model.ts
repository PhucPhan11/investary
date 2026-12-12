/**
 * A brokerage's stock recommendations from its emails, latest per ticker. Ratings and text are the brokerage's own
 * statement, copied verbatim; never Investary advice.
 */
export interface RecommendationEntry {
  itemId: string;
  sourceMessageId: string;
  publishedAt: string | null;
  /** The brokerage's rating exactly as written (e.g. "Chờ mua"). */
  rating: string | null;
  content: string;
  language: string | null;
  /** Translations the source itself published, keyed by language. */
  translations: Record<string, unknown> | null;
}

export interface TickerDocument {
  id: string;
  originalFilename: string;
  publishedOn: string | null;
  uploadedAt: string;
}

export interface TickerRecommendation {
  ticker: string;
  latest: RecommendationEntry;
  /** The latest recommendation is inside the window. */
  current: boolean;
  /** Newest first; the first entry is `latest`. */
  history: RecommendationEntry[];
  documents: TickerDocument[];
}

export interface RecommendationOverview {
  brokerage: string;
  asOf: string;
  windowDays: number;
  /** Current tickers first, then newest first. */
  tickers: TickerRecommendation[];
}
