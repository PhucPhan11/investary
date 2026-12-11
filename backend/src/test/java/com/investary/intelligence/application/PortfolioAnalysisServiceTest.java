package com.investary.intelligence.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.investary.intelligence.IntelligenceTestData;
import com.investary.intelligence.application.IntelligenceViews.Observation;
import com.investary.intelligence.application.IntelligenceViews.PortfolioAnalysis;
import com.investary.intelligence.application.IntelligenceViews.RelevantResearch;
import com.investary.intelligence.application.ResearchMatcher.HoldingResearch;
import com.investary.intelligence.application.ResearchMatcher.MatchKind;
import com.investary.intelligence.application.ResearchMatcher.MatchedEvidence;
import com.investary.intelligence.application.ResearchMatcher.PortfolioResearch;
import com.investary.intelligence.application.ResearchMatcher.ResearchFilters;
import com.investary.investor.application.GoalView;
import com.investary.investor.application.InvestorQueryService;
import com.investary.investor.application.ProfileView;
import com.investary.knowledge.search.SearchResult;
import com.investary.portfolio.application.PortfolioQueryService;
import com.investary.portfolio.application.PortfolioViews.HoldingView;
import com.investary.portfolio.application.PortfolioViews.PortfolioSnapshot;
import com.investary.portfolio.application.PortfolioViews.PortfolioSummary;
import com.investary.portfolio.domain.InstrumentType;
import com.investary.portfolio.application.PortfolioViews.ValuationStatus;

/** Deterministic observations: valuation coverage, concentration, profile fit, goals and research freshness. */
class PortfolioAnalysisServiceTest {

    private final PortfolioQueryService portfolios = mock(PortfolioQueryService.class);
    private final InvestorQueryService investor = mock(InvestorQueryService.class);
    private final ResearchMatcher matcher = mock(ResearchMatcher.class);
    private final PortfolioAnalysisService service = new PortfolioAnalysisService(portfolios, investor, matcher,
            new IntelligenceProperties(90, 30, 10, 3, 3));

    @BeforeEach
    void setUp() {
        when(portfolios.today()).thenReturn(IntelligenceTestData.TODAY);
        when(investor.profile()).thenReturn(profile(false, List.of(), null));
        when(investor.goals()).thenReturn(List.of());
    }

    @Test
    void anEmptyPortfolioWithoutProfileOrGoalsSaysSo() {
        snapshot(summary(0, ValuationStatus.UNAVAILABLE, 0, 0), List.of());
        research(List.of());

        PortfolioAnalysis analysis = service.analyze(IntelligenceTestData.PORTFOLIO);

        assertThat(analysis.observations()).extracting(Observation::code).containsExactly("NO_HOLDINGS", "PROFILE_MISSING", "NO_GOALS");
        assertThat(analysis.goalCount()).isZero();
    }

    @Test
    void valuationCoverageIsDescribedForEachStatus() {
        assertThat(codes(summary(3, ValuationStatus.AVAILABLE, 3, 0))).doesNotContain("VALUATION_STALE", "VALUATION_PARTIAL",
                "VALUATION_UNAVAILABLE");
        assertThat(messages(summary(3, ValuationStatus.STALE, 3, 2))).contains("2 mã có giá cũ hơn 7 ngày; giá trị thị trường có thể không còn đúng.");
        assertThat(messages(summary(3, ValuationStatus.PARTIAL, 1, 0)))
                .contains("Chỉ 1/3 mã có giá; tổng giá trị thị trường và lãi/lỗ chưa thực hiện không được tính.");
        assertThat(codes(summary(3, ValuationStatus.UNAVAILABLE, 0, 0))).contains("VALUATION_UNAVAILABLE");
    }

    @Test
    void concentrationProfileFitAndRestrictionsAreFlaggedPerHolding() {
        when(investor.profile()).thenReturn(profile(true, List.of(" etf ", "BOND"), "Không đầu tư FPT hay cổ phiếu ngân hàng; tránh SCSX."));
        when(investor.goals()).thenReturn(List.of(mock(GoalView.class)));
        snapshot(summary(3, ValuationStatus.AVAILABLE, 3, 0), IntelligenceTestData.snapshot().holdings());
        research(List.of());

        PortfolioAnalysis analysis = service.analyze(IntelligenceTestData.PORTFOLIO);

        assertThat(analysis.observations()).extracting(Observation::code, Observation::symbol).containsExactly(
                org.assertj.core.groups.Tuple.tuple("CONCENTRATION", "FPT"),
                org.assertj.core.groups.Tuple.tuple("TYPE_NOT_PREFERRED", "FPT"),
                org.assertj.core.groups.Tuple.tuple("RESTRICTION_MENTIONS_HOLDING", "FPT"),
                org.assertj.core.groups.Tuple.tuple("TYPE_NOT_PREFERRED", "SCS"),
                org.assertj.core.groups.Tuple.tuple("TYPE_NOT_PREFERRED", "VNM"));
        assertThat(analysis.observations().getFirst().message()).isEqualTo("FPT chiếm 60% tổng giá vốn, trên ngưỡng tham chiếu 30%.");
        assertThat(analysis.goalCount()).isEqualTo(1);
    }

    @Test
    void aProfileWithoutPreferencesOrRestrictionsAddsNothing() {
        when(investor.profile()).thenReturn(profile(true, List.of(), null));
        snapshot(summary(1, ValuationStatus.AVAILABLE, 1, 0), List.of(holding("VNM", "10")));
        research(List.of());

        assertThat(service.analyze(IntelligenceTestData.PORTFOLIO).observations()).extracting(Observation::code).containsExactly("NO_GOALS");
    }

    @Test
    void researchCoverageNotesMissingAndOutdatedResearch() {
        snapshot(summary(3, ValuationStatus.AVAILABLE, 3, 0), List.of());
        MatchedEvidence fresh = new MatchedEvidence(null, MatchKind.DIRECT, 5L, false);
        MatchedEvidence old = new MatchedEvidence(null, MatchKind.MENTION, 200L, true);
        research(List.of(
                new HoldingResearch(IntelligenceTestData.FPT, "FPT", "FPT", List.of(fresh), List.of(old), LocalDate.parse("2026-10-25")),
                new HoldingResearch(IntelligenceTestData.SCS, "SCS", "SCS", List.of(), List.of(old), LocalDate.parse("2026-04-01")),
                new HoldingResearch(IntelligenceTestData.VNM, "VNM", "VNM", List.of(), List.of(), null)));

        PortfolioAnalysis analysis = service.analyze(IntelligenceTestData.PORTFOLIO);

        assertThat(analysis.researchCoverage()).extracting(c -> c.symbol() + ":" + c.directCount() + "/" + c.mentionCount() + ":" + c.outdated())
                .containsExactly("FPT:1/1:false", "SCS:0/1:true", "VNM:0/0:true");
        assertThat(analysis.observations()).filteredOn(o -> o.symbol() != null).extracting(Observation::message).containsExactly(
                "Nghiên cứu mới nhất về SCS (2026-04-01) cũ hơn 90 ngày.",
                "Kho tài liệu chưa có nghiên cứu nào nhắc tới VNM.");
    }

    @Test
    void relevantResearchListsHoldingsAndMarketContextWithTheDisclaimer() {
        snapshot(summary(3, ValuationStatus.AVAILABLE, 3, 0), List.of());
        ResearchFilters filters = new ResearchFilters("TCBS", null, null);
        when(matcher.match(any(), any(), any())).thenReturn(new PortfolioResearch(
                List.of(new HoldingResearch(IntelligenceTestData.FPT, "FPT", "FPT", List.of(), List.of(), null)),
                List.of(), SearchResult.Mode.LEXICAL_ONLY, IntelligenceTestData.TODAY, 90));

        RelevantResearch research = service.relevantResearch(IntelligenceTestData.PORTFOLIO, filters);

        assertThat(research.holdings()).extracting(h -> h.symbol()).containsExactly("FPT");
        assertThat(research.marketContext()).isEmpty();
        assertThat(research.disclaimer()).isEqualTo(IntelligenceViews.DISCLAIMER);
    }

    // ---- helpers ----

    private List<String> codes(PortfolioSummary summary) {
        snapshot(summary, List.of());
        research(List.of());
        return service.analyze(IntelligenceTestData.PORTFOLIO).observations().stream().map(Observation::code).toList();
    }

    private List<String> messages(PortfolioSummary summary) {
        snapshot(summary, List.of());
        research(List.of());
        return service.analyze(IntelligenceTestData.PORTFOLIO).observations().stream().map(Observation::message).toList();
    }

    private void snapshot(PortfolioSummary summary, List<HoldingView> holdings) {
        PortfolioSnapshot base = IntelligenceTestData.snapshot();
        when(portfolios.snapshot(IntelligenceTestData.PORTFOLIO)).thenReturn(new PortfolioSnapshot(base.portfolio(), summary, holdings,
                base.instruments()));
    }

    private void research(List<HoldingResearch> holdings) {
        when(matcher.match(any(), any(), any())).thenReturn(new PortfolioResearch(holdings, List.of(), SearchResult.Mode.HYBRID,
                IntelligenceTestData.TODAY, 90));
    }

    private static PortfolioSummary summary(int open, ValuationStatus status, int priced, int stale) {
        return new PortfolioSummary(IntelligenceTestData.PORTFOLIO, "Danh mục thử", "VND", open, 0, 3, new BigDecimal("100000000"),
                BigDecimal.ZERO, status, priced, stale, null, null, null, null, null, null, null, null, null, 7, List.of());
    }

    private static HoldingView holding(String symbol, String weight) {
        HoldingView base = IntelligenceTestData.holding(IntelligenceTestData.VNM, symbol, "100", "1000000", weight);
        assertThat(base.instrumentType()).isEqualTo(InstrumentType.STOCK);
        return base;
    }

    private static ProfileView profile(boolean configured, List<String> preferred, String restrictions) {
        return new ProfileView(configured, null, null, null, null, preferred, restrictions, null, null, null);
    }
}
