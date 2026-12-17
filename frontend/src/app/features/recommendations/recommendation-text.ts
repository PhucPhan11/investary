/**
 * Display-only structuring of a brokerage recommendation text (ADR 0019). Everything here is deterministic: the text is
 * only split and marked up, never reworded, summarised or translated, and the rating is never interpreted.
 */

/** A recommendation text split for reading: facts, and the sentences in which the brokerage states its own view. */
export interface StructuredRecommendation {
  facts: string[];
  view: string[];
}

/** A piece of a sentence; `figure` marks a number (with its unit) to emphasise. */
export interface TextSegment {
  text: string;
  figure: boolean;
}

const SEPARATOR = /\s+[-–—]\s+/u;

/**
 * Removes the leading `TICKER - rating - ` that newsletters repeat before the text, but only when it names this ticker
 * and one of the ratings shown next to it. Anything else is returned unchanged.
 */
export function stripLeadIn(content: string, ticker: string, ratings: readonly (string | null | undefined)[]): string {
  const text = content.trim();
  const first = text.match(SEPARATOR);
  if (!first || first.index === undefined || text.slice(0, first.index).trim() !== ticker) {
    return text;
  }
  const rest = text.slice(first.index + first[0].length);
  const second = rest.match(SEPARATOR);
  if (!second || second.index === undefined) {
    return text;
  }
  const rating = rest.slice(0, second.index).trim().toLocaleLowerCase();
  const known = ratings.filter((r): r is string => !!r).map((r) => r.trim().toLocaleLowerCase());
  return known.includes(rating) ? rest.slice(second.index + second[0].length).trim() : text;
}

/** Words that end with a full stop but do not end a sentence. */
const ABBREVIATIONS = new Set(['tp', 'q', 'p', 'tr', 'ths', 'ts', 'mr', 'ms', 'dr', 'vs', 'no', 'e.g', 'i.e', 'etc', 'st', 'co', 'inc', 'ltd', 'jsc']);

/**
 * Splits a text into sentences at `.`, `!`, `?` or `…` followed by whitespace and an upper-case letter, digit or opening
 * quote/bracket. Numbers such as `123.785` or `4,25` never split (no whitespace), nor do known abbreviations.
 * Joining the result with single spaces gives back the whitespace-normalised input.
 */
export function splitSentences(text: string): string[] {
  const normalised = text.replace(/\s+/gu, ' ').trim();
  if (!normalised) {
    return [];
  }
  const sentences: string[] = [];
  const boundary = /([.!?…]["”’)]*) (?=["“‘(\p{Lu}\p{N}])/gu;
  let start = 0;
  for (let m = boundary.exec(normalised); m; m = boundary.exec(normalised)) {
    const end = m.index + m[1].length;
    const lastWord = normalised.slice(start, m.index).split(' ').pop() ?? '';
    if (m[1] === '.' && ABBREVIATIONS.has(lastWord.toLocaleLowerCase())) {
      continue;
    }
    sentences.push(normalised.slice(start, end));
    start = end + 1;
  }
  sentences.push(normalised.slice(start));
  return sentences.filter((s) => s.length > 0);
}

const VIEW_START = /^(chúng tôi|tcbs (đánh giá|cho rằng|kỳ vọng|nhận định|dự báo|khuyến nghị)|we |tcbs (expects|believes|assesses|forecasts|recommends))/iu;

/** True when the sentence is the brokerage speaking in its own voice ("Chúng tôi đánh giá …", "We expect …"). */
export function isViewSentence(sentence: string): boolean {
  return VIEW_START.test(sentence.trim());
}

const UNIT = String.raw`(?:\s?%|\s?(?:x|bps|YoY|QoQ|MoM|lần|điểm|đồng\/cp|đồng|tỷ đồng|nghìn tỷ đồng|triệu đồng|tỷ|nghìn tỷ|triệu|USD\/kg|USD\/tấn|USD|cổ phiếu|cp|cửa hàng)(?![\p{L}\p{N}]))?`;
/**
 * Dates (`11/2026`, `03/12/2026`) and periods (`tháng 4`, `11 tháng`, `quý 3`) are matched first so they are not
 * emphasised as figures.
 */
const PERIOD_WORD = String.raw`(?:tháng|quý|năm|ngày|tuần|months?|quarters?|years?|weeks?|days?)`;
const DATE = String.raw`\d{1,2}\/\d{1,4}(?:\/\d{2,4})?|(?:tháng|quý|năm|ngày|tuần)\s\d{1,4}(?![.,]?\d)|\d{1,4}\s${PERIOD_WORD}(?!\p{L})`;
const NUMBER = String.raw`(?:VND\s?)?[+\-−]?\d+(?:[.,]\d+)*${UNIT}`;
// Never start inside a word or a number ("11M2026", the "500" of "122.500").
const TOKEN = new RegExp(String.raw`(?<![\p{L}\p{N}\/]|\p{N}[.,])(?:(${DATE})|${NUMBER})(?![\p{L}\p{N}\/])`, 'giu');
const BARE_YEAR = /^(19|20)\d{2}$/u;

/**
 * Splits a sentence into plain text and figures (numbers with their unit, such as `+27%`, `123.785 tỷ đồng` or
 * `4,25 USD/kg`) so the figures can be emphasised. Dates and bare years stay plain text.
 */
export function figureSegments(sentence: string): TextSegment[] {
  const segments: TextSegment[] = [];
  let last = 0;
  for (const m of sentence.matchAll(TOKEN)) {
    if (m[1] !== undefined || BARE_YEAR.test(m[0])) {
      continue;
    }
    const index = m.index ?? 0;
    if (index > last) {
      segments.push({ text: sentence.slice(last, index), figure: false });
    }
    segments.push({ text: m[0], figure: true });
    last = index + m[0].length;
  }
  if (last < sentence.length) {
    segments.push({ text: sentence.slice(last), figure: false });
  }
  return segments;
}

/** Strips the lead-in, splits into sentences and separates the brokerage's own view from the facts. */
export function structureRecommendation(
  content: string,
  ticker: string,
  ratings: readonly (string | null | undefined)[],
): StructuredRecommendation {
  const facts: string[] = [];
  const view: string[] = [];
  for (const sentence of splitSentences(stripLeadIn(content, ticker, ratings))) {
    (isViewSentence(sentence) ? view : facts).push(sentence);
  }
  return { facts, view };
}
