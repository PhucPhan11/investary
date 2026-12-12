package com.investary.research.application;

import org.springframework.http.HttpStatus;

import com.investary.common.error.ApiException;
import com.investary.common.error.ErrorCode;

public class InvalidRecommendationWindowException extends ApiException {

    public InvalidRecommendationWindowException(int min, int max) {
        super(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Invalid window",
                "windowDays must be between " + min + " and " + max + ".");
    }
}
