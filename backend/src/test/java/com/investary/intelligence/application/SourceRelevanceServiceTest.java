package com.investary.intelligence.application;

import static com.investary.intelligence.IntelligenceTestData.FPT;
import static com.investary.intelligence.IntelligenceTestData.PORTFOLIO;
import static com.investary.intelligence.IntelligenceTestData.SCS;
import static com.investary.intelligence.IntelligenceTestData.VNM;
import static com.investary.intelligence.IntelligenceTestData.holding;
import static com.investary.intelligence.IntelligenceTestData.instrument;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.investary.intelligence.IntelligenceTestData;
import com.investary.intelligence.application.SourceRelevanceService.PortfolioRelevance;
import com.investary.intelligence.application.SourceRelevanceService.RelevantHolding;
import com.investary.portfolio.application.PortfolioQueryService;
import com.investary.portfolio.application.PortfolioViews.HoldingView;
import com.investary.portfolio.application.PortfolioViews.InstrumentView;
import com.investary.portfolio.application.PortfolioViews.PortfolioSnapshot;
import com.investary.portfolio.application.PortfolioViews.PortfolioView;
import com.investary.portfolio.domain.Exchange;
import com.investary.portfolio.domain.InstrumentType;

class SourceRelevanceServiceTest {

    private static final UUID EMPTY = new UUID(7, 8);

    private final PortfolioQueryService portfolios = mock(PortfolioQueryService.class);
    private final SourceRelevanceService service = new SourceRelevanceService(portfolios);

    @BeforeEach
    void setUp() {
        PortfolioSnapshot main = IntelligenceTestData.snapshot();
        PortfolioView closed = new PortfolioView(EMPTY, "Đã bán hết", null, "VND", 2, Instant.EPOCH, Instant.EPOCH);
        PortfolioSnapshot sold = new PortfolioSnapshot(closed, main.summary(),
                List.of(withQuantity(holding(FPT, "FPT", "600", "60000000", "0"), BigDecimal.ZERO)), main.instruments());
        when(portfolios.portfolios()).thenReturn(List.of(main.portfolio(), closed));
        when(portfolios.snapshot(PORTFOLIO)).thenReturn(main);
        when(portfolios.snapshot(EMPTY)).thenReturn(sold);
    }

    @Test
    void matchesTickersCaseInsensitivelyAndIgnoresBlankOnes() {
        List<PortfolioRelevance> result = service.match(Arrays.asList(" fpt ", null, "  ", "HPG"), false);

        assertThat(result).singleElement().satisfies(r -> {
            assertThat(r.portfolioId()).isEqualTo(PORTFOLIO);
            assertThat(r.holdings()).extracting(RelevantHolding::symbol).containsExactly("FPT");
            assertThat(r.marketContext()).isFalse();
            assertThat(r.snapshotHash()).isEqualTo(ImpactAssessmentService.snapshotHash(IntelligenceTestData.snapshot()));
        });
    }

    @Test
    void aClosedPositionIsNeverRelevant() {
        assertThat(service.match(List.of("FPT"), false)).extracting(PortfolioRelevance::portfolioId).containsExactly(PORTFOLIO);
    }

    @Test
    void matchesAnInstrumentAliasButSkipsBlankAliasesAndUnknownInstruments() {
        PortfolioSnapshot base = IntelligenceTestData.snapshot();
        InstrumentView fptWithAliases = new InstrumentView(FPT, "FPT", "FPT", InstrumentType.STOCK, Exchange.HOSE, "VND",
                Arrays.asList(null, " ", "fpt corp"));
        InstrumentView vnmNoAliases = new InstrumentView(VNM, "VNM", "Vinamilk", InstrumentType.STOCK, Exchange.HOSE, "VND", null);
        // SCS has no instrument view at all: only its symbol can match.
        when(portfolios.snapshot(PORTFOLIO)).thenReturn(new PortfolioSnapshot(base.portfolio(), base.summary(), base.holdings(),
                List.of(fptWithAliases, vnmNoAliases, instrument(FPT, "FPT", "duplicate id"))));

        assertThat(service.match(List.of("FPT CORP", "Vinamilk", "Dịch vụ Hàng hóa Sài Gòn"), false))
                .singleElement().satisfies(r -> assertThat(r.holdings()).extracting(RelevantHolding::instrumentId).containsExactly(FPT));
        assertThat(service.match(List.of("scs"), false)).singleElement()
                .satisfies(r -> assertThat(r.holdings()).extracting(RelevantHolding::instrumentId).containsExactly(SCS));
    }

    @Test
    void marketContextReportsOnlyPortfoliosWithOpenHoldings() {
        assertThat(service.match(List.of(), true)).singleElement().satisfies(r -> {
            assertThat(r.portfolioId()).isEqualTo(PORTFOLIO);
            assertThat(r.holdings()).isEmpty();
            assertThat(r.marketContext()).isTrue();
        });
    }

    @Test
    void aHoldingWithoutQuantityIsNotOpen() {
        PortfolioSnapshot base = IntelligenceTestData.snapshot();
        HoldingView unknown = withQuantity(base.holdings().get(0), null);
        when(portfolios.snapshot(PORTFOLIO)).thenReturn(new PortfolioSnapshot(base.portfolio(), base.summary(), List.of(unknown),
                base.instruments()));

        assertThat(service.match(List.of("FPT"), true)).isEmpty();
    }

    @Test
    void portfolioNamesKeepPortfolioOrder() {
        assertThat(service.portfolioNames()).containsExactly(
                java.util.Map.entry(PORTFOLIO, "Danh mục thử"), java.util.Map.entry(EMPTY, "Đã bán hết"));
    }

    private static HoldingView withQuantity(HoldingView h, BigDecimal quantity) {
        return new HoldingView(h.instrumentId(), h.symbol(), h.name(), h.instrumentType(), h.exchange(), quantity, h.averageCost(),
                h.costBasis(), h.realizedPnl(), h.firstTradeDate(), h.lastTradeDate(), h.costWeightPct(), h.valuationStatus(),
                h.latestPrice(), h.priceAsOf(), h.priceSource(), h.priceAgeDays(), h.marketValue(), h.unrealizedPnl(),
                h.unrealizedPnlPct(), h.marketWeightPct());
    }
}
