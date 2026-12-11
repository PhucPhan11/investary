package com.investary.notebook.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.investary.knowledge.KnowledgeSourceType;
import com.investary.knowledge.search.ResearchAvailabilityService;
import com.investary.knowledge.search.ResearchAvailabilityService.SourceRef;
import com.investary.knowledge.search.ResearchAvailabilityService.SourceState;
import com.investary.knowledge.search.SearchFilters;
import com.investary.notebook.application.NotebookExceptions.NotebookConflictException;
import com.investary.notebook.application.NotebookExceptions.NotebookNotFoundException;
import com.investary.notebook.application.NotebookExceptions.NotebookSourceLimitException;
import com.investary.notebook.application.NotebookViews.NotebookDetail;
import com.investary.notebook.persistence.NotebookStore;
import com.investary.notebook.persistence.NotebookStore.NotebookRow;
import com.investary.notebook.persistence.NotebookStore.SourceRow;

class NotebookServiceTest {

    private static final UUID ID = new UUID(4, 4);
    private static final Instant ADDED = Instant.parse("2026-11-01T02:00:00Z");
    private static final UUID DOC = new UUID(1, 1);
    private static final UUID MAIL = new UUID(2, 2);
    private static final UUID NOTE = new UUID(3, 3);

    private final NotebookStore store = mock(NotebookStore.class);
    private final ResearchAvailabilityService availability = mock(ResearchAvailabilityService.class);
    private final NotebookService service = new NotebookService(store, availability, properties(5));

    @BeforeEach
    void setUp() {
        NotebookRow row = new NotebookRow(ID, "Ngân hàng", null, 3, ADDED, ADDED, 3, 0, 0);
        when(store.find(ID)).thenReturn(Optional.of(row));
        when(store.lock(ID)).thenReturn(Optional.of(row));
        when(store.sources(ID)).thenReturn(List.of(new SourceRow(DOC, null, null, ADDED), new SourceRow(null, MAIL, null, ADDED),
                new SourceRow(null, null, NOTE, ADDED.plusSeconds(60))));
    }

    @Test
    void aFailedUpdateIsAConflictWhenTheNotebookStillExists() {
        when(store.update(ID, "Mới", null, 2)).thenReturn(false);
        assertThatThrownBy(() -> service.update(ID, " Mới ", "  ", 2)).isInstanceOf(NotebookConflictException.class);

        UUID gone = UUID.randomUUID();
        when(store.find(gone)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.update(gone, "Mới", null, 2)).isInstanceOf(NotebookNotFoundException.class);
        assertThatThrownBy(() -> service.delete(gone)).isInstanceOf(NotebookNotFoundException.class);
        assertThatThrownBy(() -> service.require(gone)).isInstanceOf(NotebookNotFoundException.class);
    }

    @Test
    void anUpdateStoresTheStrippedDescription() {
        when(store.update(ID, "Mới", "Theo dõi NIM", 3)).thenReturn(true);

        assertThat(service.update(ID, " Mới ", " Theo dõi NIM ", 3).id()).isEqualTo(ID);
    }

    @Test
    void scopeSplitsSourcesByKindAndDetailListsTickersOfIndexedSourcesOnly() {
        when(availability.describe(Set.of(DOC), Set.of(MAIL), Set.of(NOTE))).thenReturn(List.of(
                state(KnowledgeSourceType.DOCUMENT, DOC, "INDEXED", "VCB", List.of("CTG", "VCB")),
                state(KnowledgeSourceType.EMAIL, MAIL, "PENDING", null, List.of("HPG")),
                state(KnowledgeSourceType.NOTE, NOTE, "INDEXED", null, List.of("ACB"))));

        NotebookService.Scope scope = service.scope(ID);
        NotebookDetail detail = service.detail(ID);

        assertThat(scope.documentIds()).containsExactly(DOC);
        assertThat(scope.messageIds()).containsExactly(MAIL);
        assertThat(scope.noteIds()).containsExactly(NOTE);
        assertThat(detail.tickers()).containsExactly("ACB", "CTG", "VCB");
        assertThat(detail.searchableSources()).isEqualTo(2);
        assertThat(detail.sources()).extracting(s -> s.addedAt()).containsExactly(ADDED, ADDED, ADDED.plusSeconds(60));
    }

    @Test
    void explicitSourcesBeyondTheCapacityAreRejected() {
        assertThatThrownBy(() -> service.addSources(ID, Set.of(UUID.randomUUID(), UUID.randomUUID()), Set.of(UUID.randomUUID()), null))
                .isInstanceOf(NotebookSourceLimitException.class);
        verify(store, never()).addSources(any(), anyCollection(), anyCollection(), anyCollection());
    }

    @Test
    void sourcesAlreadyPresentDoNotCountAgainstTheCapacity() {
        UUID newDoc = UUID.randomUUID();
        when(store.addSources(eq(ID), anyCollection(), anyCollection(), anyCollection())).thenReturn(1);

        service.addSources(ID, Set.of(DOC, newDoc), Set.of(MAIL), Set.of(NOTE), null);

        verify(store).addSources(ID, Set.of(newDoc), Set.of(), Set.of());
        verify(store).touch(ID);
        verify(availability, never()).matching(any(), anyInt());
    }

    @Test
    void aFilterFillsOnlyTheFreeRoomSkippingSourcesAlreadyChosen() {
        UUID explicit = UUID.randomUUID();
        UUID email = UUID.randomUUID();
        UUID note = UUID.randomUUID();
        SearchFilters filter = new SearchFilters("VCB", null, null, null, null);
        when(availability.matching(filter, 5)).thenReturn(List.of(new SourceRef(KnowledgeSourceType.DOCUMENT, DOC),
                new SourceRef(KnowledgeSourceType.DOCUMENT, explicit), new SourceRef(KnowledgeSourceType.EMAIL, email),
                new SourceRef(KnowledgeSourceType.NOTE, note)));
        when(store.addSources(eq(ID), anyCollection(), anyCollection(), anyCollection())).thenReturn(2);

        service.addSources(ID, Set.of(explicit), Set.of(), Set.of(), filter);

        ArgumentCaptor<Collection<UUID>> documents = captor();
        ArgumentCaptor<Collection<UUID>> messages = captor();
        ArgumentCaptor<Collection<UUID>> notes = captor();
        verify(store).addSources(eq(ID), documents.capture(), messages.capture(), notes.capture());
        assertThat(documents.getValue()).containsExactly(explicit);
        assertThat(messages.getValue()).containsExactly(email);
        assertThat(notes.getValue()).isEmpty();
    }

    @Test
    void aFilterAddsNotesAndNothingNewLeavesTheNotebookUntouched() {
        UUID note = UUID.randomUUID();
        SearchFilters filter = new SearchFilters("VCB", null, null, null, null);
        when(availability.matching(filter, 5)).thenReturn(List.of(new SourceRef(KnowledgeSourceType.NOTE, note)));
        when(store.addSources(eq(ID), anyCollection(), anyCollection(), anyCollection())).thenReturn(0);

        service.addSources(ID, Set.of(), Set.of(), filter);

        verify(store).addSources(ID, Set.of(), Set.of(), Set.of(note));
        verify(store, never()).touch(ID);
    }

    @Test
    void removingTouchesTheNotebookOnlyWhenASourceWasRemoved() {
        when(store.removeSource(ID, DOC)).thenReturn(true);
        service.removeSource(ID, DOC);
        verify(store).touch(ID);

        UUID missing = UUID.randomUUID();
        when(store.lock(missing)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.removeSource(missing, DOC)).isInstanceOf(NotebookNotFoundException.class);
        assertThatThrownBy(() -> service.addSources(missing, Set.of(), Set.of(), null)).isInstanceOf(NotebookNotFoundException.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<Collection<UUID>> captor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(Collection.class);
    }

    private static SourceState state(KnowledgeSourceType type, UUID id, String state, String sourceTicker, List<String> tickers) {
        return new SourceState(type, id, UUID.randomUUID(), "Nguồn " + id, null, null, null, null, ADDED, sourceTicker, tickers, state, null);
    }

    private static NotebookProperties properties(int maxSources) {
        return new NotebookProperties(maxSources, 8, 4, 12, 3, 20_000, 20, 3, Duration.ofSeconds(1), Duration.ofSeconds(60),
                new NotebookProperties.Worker(false, Duration.ofSeconds(1), Duration.ofMinutes(5)));
    }
}
