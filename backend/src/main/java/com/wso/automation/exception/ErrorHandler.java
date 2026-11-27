package com.wso.automation.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.*;
import org.springframework.http.*;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ErrorHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ErrorHandler.class);

    @ExceptionHandler(ApiException.class)
    ProblemDetail specific(ApiException error) {
        return ProblemDetail.forStatusAndDetail(error.status, error.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail general(Exception error, HttpServletRequest request) {
        if (error instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
            return ProblemDetail.forStatusAndDetail(response.getStatusCode(), "Request could not be processed");
        }
        LOG.error("Request failed method={} type={}", request.getMethod(), error.getClass().getSimpleName());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "The application could not complete the request");
    }
}
