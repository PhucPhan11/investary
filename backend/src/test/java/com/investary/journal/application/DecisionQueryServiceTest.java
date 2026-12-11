package com.investary.journal.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.investary.journal.application.DecisionViews.DecisionAction;
import com.investary.journal.application.DecisionViews.LinkState;
import com.investary.journal.domain.DecisionStatus;
import com.investary.journal.domain.DecisionTransactionLink;
import com.investary.journal.domain.InvestmentDecision;
import com.investary.portfolio.application.PortfolioViews.TransactionView;
import com.investary.portfolio.domain.TransactionType;

class DecisionQueryServiceTest {

    private static final LocalDate TRADED = LocalDate.parse("2026-10-20");

    @Test
    void actionsFollowTheStatusAndLinkingNeedsAPortfolio() {
        assertThat(DecisionQueryService.actions(decision(DecisionStatus.DRAFT, UUID.randomUUID()))).containsExactly(DecisionAction.EDIT,
                DecisionAction.FINALIZE, DecisionAction.CANCEL, DecisionAction.ATTACH_EVIDENCE, DecisionAction.LINK_TRANSACTION);
        assertThat(DecisionQueryService.actions(decision(DecisionStatus.DECIDED, null))).containsExactly(DecisionAction.AMEND,
                DecisionAction.EXECUTE, DecisionAction.CANCEL, DecisionAction.ATTACH_EVIDENCE);
        assertThat(DecisionQueryService.actions(decision(DecisionStatus.EXECUTED, UUID.randomUUID()))).containsExactly(DecisionAction.AMEND,
                DecisionAction.ATTACH_EVIDENCE, DecisionAction.LINK_TRANSACTION);
        assertThat(DecisionQueryService.actions(decision(DecisionStatus.CANCELLED, UUID.randomUUID()))).isEmpty();
    }

    @Test
    void aLinkIsCurrentOnlyWhileTheLinkedFactsAreUnchanged() {
        DecisionTransactionLink link = link("BUY", TRADED, "100", "25000");

        assertThat(DecisionQueryService.state(link, null)).isEqualTo(LinkState.DELETED);
        assertThat(DecisionQueryService.state(link, transaction(TransactionType.BUY, TRADED, "100.00", "25000.0")))
                .as("numbers compare by value").isEqualTo(LinkState.CURRENT);
        assertThat(DecisionQueryService.state(link, transaction(TransactionType.SELL, TRADED, "100", "25000"))).isEqualTo(LinkState.CHANGED);
        assertThat(DecisionQueryService.state(link, transaction(TransactionType.BUY, TRADED.plusDays(1), "100", "25000")))
                .isEqualTo(LinkState.CHANGED);
        assertThat(DecisionQueryService.state(link, transaction(TransactionType.BUY, TRADED, "120", "25000"))).isEqualTo(LinkState.CHANGED);
        assertThat(DecisionQueryService.state(link, transaction(TransactionType.BUY, TRADED, "100", "26000"))).isEqualTo(LinkState.CHANGED);
        assertThat(DecisionQueryService.state(link, transaction(TransactionType.BUY, TRADED, "100", null))).isEqualTo(LinkState.CHANGED);
        assertThat(DecisionQueryService.state(link("BUY", TRADED, "100", null), transaction(TransactionType.BUY, TRADED, "100", null)))
                .isEqualTo(LinkState.CURRENT);
    }

    private static InvestmentDecision decision(DecisionStatus status, UUID portfolioId) {
        InvestmentDecision decision = mock(InvestmentDecision.class);
        when(decision.getStatus()).thenReturn(status);
        when(decision.getPortfolioId()).thenReturn(portfolioId);
        return decision;
    }

    private static DecisionTransactionLink link(String type, LocalDate date, String quantity, String price) {
        DecisionTransactionLink link = mock(DecisionTransactionLink.class);
        when(link.getTransactionType()).thenReturn(type);
        when(link.getTradeDate()).thenReturn(date);
        when(link.getQuantity()).thenReturn(new BigDecimal(quantity));
        when(link.getPrice()).thenReturn(price == null ? null : new BigDecimal(price));
        return link;
    }

    private static TransactionView transaction(TransactionType type, LocalDate date, String quantity, String price) {
        return new TransactionView(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "FPT", "FPT", type, date, new BigDecimal(quantity),
                price == null ? null : new BigDecimal(price), BigDecimal.ZERO, BigDecimal.ZERO, null, null, Instant.EPOCH, Instant.EPOCH);
    }
}
