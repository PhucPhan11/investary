package com.investary.notebook.api;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.investary.knowledge.KnowledgeSourceType;
import com.investary.knowledge.search.SearchFilters;
import com.investary.notebook.application.NoteService;
import com.investary.notebook.application.NotebookChatService;
import com.investary.notebook.application.NotebookExceptions.NoteLimitReachedException;
import com.investary.notebook.application.NotebookExceptions.NotebookConflictException;
import com.investary.notebook.application.NotebookService;
import com.investary.notebook.application.NotebookViews.NoteView;
import com.investary.notebook.domain.NoteKind;
import com.investary.notebook.domain.NoteStatus;

@WebMvcTest(NotebookController.class)
class NotebookControllerTest {

    private static final UUID NOTEBOOK = new UUID(4, 4);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    NotebookService notebooks;

    @MockitoBean
    NotebookChatService chat;

    @MockitoBean
    NoteService notes;

    @Test
    void rejectsInvalidRequests() throws Exception {
        mvc.perform(post("/api/v1/notebooks").contentType(MediaType.APPLICATION_JSON).content("{\"title\": \" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_FAILED")))
                .andExpect(jsonPath("$.errors", hasKey("title")));
        mvc.perform(post("/api/v1/notebooks/{id}/ask", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("{\"question\": \"a\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasKey("question")));
        mvc.perform(post("/api/v1/notebooks/{id}/sources", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasKey("anySource")));
        mvc.perform(post("/api/v1/notebooks/{id}/sources", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("""
                        {"filter": {"ticker": "not a ticker!"}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasKey("filter.ticker")));
        mvc.perform(post("/api/v1/notebooks/{id}/sources", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("""
                        {"filter": {}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasKey("filter.anyCriterion")));
        mvc.perform(post("/api/v1/notebooks/{id}/notes", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasKey("kind")));
        mvc.perform(patch("/api/v1/notebooks/{id}", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasKey("expectedVersion")));
        verifyNoInteractions(notebooks, chat, notes);
    }

    @Test
    void addsSourcesByIdsOrByAResolvedFilter() throws Exception {
        UUID document = new UUID(5, 5);
        mvc.perform(post("/api/v1/notebooks/{id}/sources", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("""
                        {"documentIds": ["%s"]}""".formatted(document)))
                .andExpect(status().isOk());
        verify(notebooks).addSources(NOTEBOOK, Set.of(document), Set.of(), Set.of(), null);

        mvc.perform(post("/api/v1/notebooks/{id}/sources", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("""
                        {"filter": {"ticker": "imp", "brokerage": " TCBS ", "from": "2026-10-01"}}"""))
                .andExpect(status().isOk());
        verify(notebooks).addSources(NOTEBOOK, Set.of(), Set.of(), Set.of(),
                new SearchFilters("IMP", "TCBS", null, LocalDate.of(2026, 10, 1), null));
    }

    @Test
    void filterCriteriaAndDateRangeAreValidated() throws Exception {
        mvc.perform(post("/api/v1/notebooks/{id}/sources", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("""
                        {"filter": {"from": "2026-10-02", "to": "2026-10-01"}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasKey("filter.dateRangeValid")));
        mvc.perform(post("/api/v1/notebooks/{id}/sources", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("""
                        {"filter": {"brokerage": "  "}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasKey("filter.anyCriterion")));
        verifyNoInteractions(notebooks);

        assertThat(new NotebookController.SourceFilter(null, null, KnowledgeSourceType.EMAIL, null, null).isAnyCriterion()).isTrue();
        assertThat(new NotebookController.SourceFilter(null, null, null, null, LocalDate.of(2026, 1, 1)).isAnyCriterion()).isTrue();
        assertThat(new NotebookController.SourceFilter("  ", null, null, null, null).isAnyCriterion()).isFalse();
        assertThat(new NotebookController.SourceFilter(null, null, null, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 1))
                .isDateRangeValid()).isTrue();
    }

    @Test
    void newNotesAreAcceptedAndReusedNotesAreReturned() throws Exception {
        when(notes.request(eq(NOTEBOOK), eq(NoteKind.SUMMARY), any())).thenReturn(note(false));
        mvc.perform(post("/api/v1/notebooks/{id}/notes", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("{\"kind\": \"SUMMARY\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is("PENDING")));

        when(notes.request(eq(NOTEBOOK), eq(NoteKind.SUMMARY), any())).thenReturn(note(true));
        mvc.perform(post("/api/v1/notebooks/{id}/notes", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("{\"kind\": \"SUMMARY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reused", is(true)));
    }

    @Test
    void mapsExpectedFailures() throws Exception {
        when(notes.request(eq(NOTEBOOK), eq(NoteKind.FAQ), any())).thenThrow(new NoteLimitReachedException(30));
        mvc.perform(post("/api/v1/notebooks/{id}/notes", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("{\"kind\": \"FAQ\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code", is("NOTE_LIMIT_REACHED")));

        when(notebooks.update(eq(NOTEBOOK), any(), any(), eq(2))).thenThrow(new NotebookConflictException(3));
        mvc.perform(patch("/api/v1/notebooks/{id}", NOTEBOOK).contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "Mới", "expectedVersion": 2}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("NOTEBOOK_CONFLICT")))
                .andExpect(jsonPath("$.currentVersion", is(3)));
    }

    private static NoteView note(boolean reused) {
        return new NoteView(new UUID(5, 5), NoteKind.SUMMARY, null, reused ? NoteStatus.DONE : NoteStatus.PENDING, null, List.of(), null,
                null, null, Instant.parse("2026-11-22T01:00:00Z"), null, List.of(), reused);
    }
}
