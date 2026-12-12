package com.investary.research.api;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.investary.research.application.InvalidRecommendationWindowException;
import com.investary.research.application.RecommendationService;
import com.investary.research.application.RecommendationViews.RecommendationOverview;

/**
 * A brokerage's stock recommendations from its emails, latest per ticker. Ratings and text are the brokerage's own
 * statement (third-party opinion), copied verbatim; never Investary advice. Read-only.
 */
@RestController
@RequestMapping("/api/v1/recommendations")
public class RecommendationController {

    static final int MIN_WINDOW_DAYS = 1;
    static final int MAX_WINDOW_DAYS = 365;

    private final RecommendationService recommendations;
    private final int defaultWindowDays;

    public RecommendationController(RecommendationService recommendations,
                                    @Value("${investary.research.recommendations.current-window-days:30}") int defaultWindowDays) {
        this.recommendations = recommendations;
        this.defaultWindowDays = defaultWindowDays;
    }

    @GetMapping
    public RecommendationOverview overview(@RequestParam(defaultValue = "TCBS") String brokerage,
                                           @RequestParam(required = false) Integer windowDays) {
        int days = windowDays == null ? defaultWindowDays : windowDays;
        if (days < MIN_WINDOW_DAYS || days > MAX_WINDOW_DAYS || brokerage.isBlank()) {
            throw new InvalidRecommendationWindowException(MIN_WINDOW_DAYS, MAX_WINDOW_DAYS);
        }
        return recommendations.overview(brokerage, Duration.ofDays(days));
    }
}
