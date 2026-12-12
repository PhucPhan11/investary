package com.investary.research.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.investary.research.application.RecommendationService;
import com.investary.research.application.RecommendationViews.RecommendationOverview;

@WebMvcTest(RecommendationController.class)
class RecommendationControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    RecommendationService service;

    @Test
    void defaultsToTcbsAndThirtyDays() throws Exception {
        when(service.overview("TCBS", Duration.ofDays(30)))
                .thenReturn(new RecommendationOverview("TCBS", Instant.parse("2026-12-12T00:00:00Z"), 30, List.of()));

        mvc.perform(get("/api/v1/recommendations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.brokerage").value("TCBS"))
                .andExpect(jsonPath("$.windowDays").value(30));
    }

    @Test
    void passesTheWindow() throws Exception {
        when(service.overview(eq("TCBS"), eq(Duration.ofDays(7))))
                .thenReturn(new RecommendationOverview("TCBS", Instant.parse("2026-12-12T00:00:00Z"), 7, List.of()));

        mvc.perform(get("/api/v1/recommendations").param("windowDays", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.windowDays").value(7));
    }

    @Test
    void rejectsAWindowOutOfRange() throws Exception {
        mvc.perform(get("/api/v1/recommendations").param("windowDays", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(get("/api/v1/recommendations").param("windowDays", "366"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verify(service, never()).overview(any(), any());
    }
}
