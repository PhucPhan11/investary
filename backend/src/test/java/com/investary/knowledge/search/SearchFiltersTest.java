package com.investary.knowledge.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.investary.knowledge.KnowledgeSourceType;

class SearchFiltersTest {

    private static final UUID DOC = new UUID(1, 1);
    private static final UUID MAIL = new UUID(2, 2);
    private static final UUID NOTE = new UUID(3, 3);

    @Test
    void normalisesTickerAndBrokerage() {
        SearchFilters filters = new SearchFilters("  imp ", "  TCBS ", null, null, null);

        assertThat(filters.ticker()).isEqualTo("IMP");
        assertThat(filters.brokerage()).isEqualTo("TCBS");
        assertThat(new SearchFilters(" ", "", null, null, null)).isEqualTo(SearchFilters.NONE);
    }

    @Test
    void unscopedFiltersAreNeverAnEmptyScope() {
        assertThat(SearchFilters.NONE.scoped()).isFalse();
        assertThat(SearchFilters.NONE.emptyScope()).isFalse();
        assertThat(SearchFilters.RESEARCH_ONLY.excludeNotes()).isTrue();
        assertThat(SearchFilters.RESEARCH_ONLY.scoped()).isFalse();
    }

    @Test
    void scopingKeepsTheOtherCriteriaAndTreatsMissingSetsAsEmpty() {
        SearchFilters base = new SearchFilters("FPT", null, KnowledgeSourceType.DOCUMENT, LocalDate.of(2026, 1, 1), null).withoutNotes();

        SearchFilters scoped = base.scopedTo(null, Set.of(MAIL));

        assertThat(scoped.ticker()).isEqualTo("FPT");
        assertThat(scoped.excludeNotes()).isTrue();
        assertThat(scoped.documentIds()).isEmpty();
        assertThat(scoped.messageIds()).containsExactly(MAIL);
        assertThat(scoped.noteIds()).isEmpty();
        assertThat(scoped.emptyScope()).isFalse();
        assertThat(base.scopedTo(Set.of(), null, null).emptyScope()).isTrue();
    }

    @Test
    void anyOneScopedSourceMakesTheScopeNonEmpty() {
        assertThat(SearchFilters.NONE.scopedTo(Set.of(DOC), Set.of()).emptyScope()).isFalse();
        assertThat(SearchFilters.NONE.scopedTo(Set.of(), Set.of(), Set.of(NOTE)).emptyScope()).isFalse();
    }

    @Test
    void scopeSetsAreDefensiveCopiesAndPartialSetsAreFilledIn() {
        Set<UUID> documents = new HashSet<>(Set.of(DOC));
        SearchFilters filters = new SearchFilters(null, null, null, null, null, documents, null, null, false);
        documents.add(MAIL);

        assertThat(filters.documentIds()).containsExactly(DOC);
        assertThat(filters.messageIds()).isEmpty();
        assertThat(filters.noteIds()).isEmpty();
        assertThat(new SearchFilters(null, null, null, null, null, null, null, Set.of(NOTE), false).documentIds()).isEmpty();
    }

    @Test
    void withBrokerageKeepsTheScope() {
        SearchFilters scoped = SearchFilters.NONE.scopedTo(Set.of(DOC), Set.of()).withBrokerage(" SSI ");

        assertThat(scoped.brokerage()).isEqualTo("SSI");
        assertThat(scoped.documentIds()).containsExactly(DOC);
    }
}
