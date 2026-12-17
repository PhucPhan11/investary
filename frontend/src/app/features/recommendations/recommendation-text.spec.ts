import { figureSegments, isViewSentence, splitSentences, stripLeadIn, structureRecommendation } from './recommendation-text';

// Synthetic sentences in the newsletter style; not real newsletter text.
describe('recommendation-text', () => {
  describe('stripLeadIn', () => {
    it('removes "TICKER - rating - " when it names the ticker and a shown rating', () => {
      expect(stripLeadIn('AAA - Chờ mua - Doanh thu tăng.', 'AAA', ['Chờ mua'])).toBe('Doanh thu tăng.');
      expect(stripLeadIn('AAA – Awaiting Buy – Revenue rose.', 'AAA', ['Chờ mua', 'Awaiting Buy'])).toBe('Revenue rose.');
    });

    it('keeps the text when the ticker or rating does not match', () => {
      expect(stripLeadIn('AAA - Mua - Doanh thu tăng.', 'AAA', ['Chờ mua'])).toBe('AAA - Mua - Doanh thu tăng.');
      expect(stripLeadIn('BBB - Chờ mua - Doanh thu tăng.', 'AAA', ['Chờ mua'])).toBe('BBB - Chờ mua - Doanh thu tăng.');
      expect(stripLeadIn('Doanh thu tăng - mạnh - nhờ xuất khẩu.', 'AAA', ['Chờ mua'])).toBe('Doanh thu tăng - mạnh - nhờ xuất khẩu.');
    });
  });

  describe('splitSentences', () => {
    it('splits at sentence ends but not inside numbers or abbreviations', () => {
      const text = 'Doanh thu đạt 123.785 tỷ đồng (+27% YoY). Giá lên 4,25 USD/kg. Dự án tại TP. Hồ Chí Minh hoàn thành.  2027 là năm bản lề!';
      expect(splitSentences(text)).toEqual([
        'Doanh thu đạt 123.785 tỷ đồng (+27% YoY).',
        'Giá lên 4,25 USD/kg.',
        'Dự án tại TP. Hồ Chí Minh hoàn thành.',
        '2027 là năm bản lề!',
      ]);
    });

    it('never loses or changes text', () => {
      const text = 'Một. Hai, ba… Bốn? "Năm" sáu.\nBảy (tám). 9 mười.';
      expect(splitSentences(text).join(' ')).toBe(text.replace(/\s+/g, ' ').trim());
    });

    it('does not split before a lower-case word', () => {
      expect(splitSentences('Tăng 5 lần so với cùng kỳ. và hơn thế.')).toHaveLength(1);
    });
  });

  it('recognises the brokerage speaking in its own voice', () => {
    expect(isViewSentence('Chúng tôi đánh giá AAA duy trì tăng trưởng.')).toBe(true);
    expect(isViewSentence('We expect margins to improve.')).toBe(true);
    expect(isViewSentence('TCBS kỳ vọng lợi nhuận phục hồi.')).toBe(true);
    expect(isViewSentence('Doanh thu tăng 10%.')).toBe(false);
  });

  it('marks figures with their units, but not dates or bare years', () => {
    const figures = (s: string) => figureSegments(s).filter((x) => x.figure).map((x) => x.text);
    expect(figures('Doanh thu 123.785 tỷ đồng (+27% YoY), cổ tức 5.000 đồng/cp, giá 4,25 USD/kg.')).toEqual([
      '123.785 tỷ đồng',
      '+27%',
      '5.000 đồng/cp',
      '4,25 USD/kg',
    ]);
    expect(figures('Tháng 11/2026 và ngày 03/12/2026, mục tiêu năm 2030.')).toEqual([]);
    expect(figures('Lũy kế 11M2026 của quý Q3.')).toEqual([]);
    expect(figures('Lũy kế 11 tháng, từ tháng 4, Tháng 11/2026 và quý 3 tăng 5%.')).toEqual(['5%']);
    expect(figures('Vượt kế hoạch cả năm 122.500 tỷ đồng.')).toEqual(['122.500 tỷ đồng']);
  });

  it('keeps every character when splitting a sentence into segments', () => {
    const s = 'Giá trị 1.234 tỷ đồng, tăng −3,5% trong 11/2026.';
    expect(figureSegments(s).map((x) => x.text).join('')).toBe(s);
  });

  it('structures a text into facts and view', () => {
    const r = structureRecommendation('AAA - Chờ mua - Doanh thu tăng. Lợi nhuận tăng. Chúng tôi đánh giá tích cực.', 'AAA', ['Chờ mua']);
    expect(r).toEqual({ facts: ['Doanh thu tăng.', 'Lợi nhuận tăng.'], view: ['Chúng tôi đánh giá tích cực.'] });
  });
});
