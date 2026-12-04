package com.chengukargbo.careeros.common.exception;

import com.chengukargbo.careeros.answers.ApprovedAnswerNotFoundException;
import com.chengukargbo.careeros.applications.ApplicationNotFoundException;
import com.chengukargbo.careeros.companies.CompanyNotFoundException;
import com.chengukargbo.careeros.importing.history.ImportBatchNotFoundException;
import com.chengukargbo.careeros.jobs.JobOpportunityNotFoundException;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.time.OffsetDateTime;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(
            com.chengukargbo.careeros.preparation.PreparationAuthorityService.EligibilityConflict
                    .class)
    public ResponseEntity<java.util.Map<String, Object>> handleEligibility(
            com.chengukargbo.careeros.preparation.PreparationAuthorityService.EligibilityConflict
                    exception,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(
                        java.util.Map.of(
                                "status",
                                409,
                                "error",
                                "Job requirements need review",
                                "code",
                                "JOB_ELIGIBILITY_CONFLICT",
                                "message",
                                exception.getMessage(),
                                "path",
                                request.getRequestURI()));
    }

    @ExceptionHandler(
            com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.Failure.class)
    public ResponseEntity<java.util.Map<String, Object>> handleIntelligenceFailure(
            com.chengukargbo.careeros.intelligence.WritingIntelligenceProvider.Failure exception,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(
                        java.util.Map.of(
                                "status",
                                400,
                                "error",
                                "Writing Intelligence unavailable",
                                "code",
                                exception.code(),
                                "message",
                                exception.getMessage(),
                                "path",
                                request.getRequestURI()));
    }

    @ExceptionHandler(CompanyNotFoundException.class)
    public ResponseEntity<ApiError> handleCompanyNotFound(
            CompanyNotFoundException exception, HttpServletRequest request) {
        return buildError(HttpStatus.NOT_FOUND, exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(JobOpportunityNotFoundException.class)
    public ResponseEntity<ApiError> handleJobOpportunityNotFound(
            JobOpportunityNotFoundException exception, HttpServletRequest request) {
        return buildError(HttpStatus.NOT_FOUND, exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(ApplicationNotFoundException.class)
    public ResponseEntity<ApiError> handleApplicationNotFound(
            ApplicationNotFoundException exception, HttpServletRequest request) {
        return buildError(HttpStatus.NOT_FOUND, exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(ApprovedAnswerNotFoundException.class)
    public ResponseEntity<ApiError> handleApprovedAnswerNotFound(
            ApprovedAnswerNotFoundException exception, HttpServletRequest request) {
        return buildError(HttpStatus.NOT_FOUND, exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(ImportBatchNotFoundException.class)
    public ResponseEntity<ApiError> handleImportBatchNotFound(
            ImportBatchNotFoundException exception, HttpServletRequest request) {
        return buildError(HttpStatus.NOT_FOUND, exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(
            MethodArgumentNotValidException exception, HttpServletRequest request) {
        String message =
                exception.getBindingResult().getFieldErrors().stream()
                        .findFirst()
                        .map(error -> error.getDefaultMessage())
                        .orElse("Request validation failed");

        return buildError(HttpStatus.BAD_REQUEST, message, request.getRequestURI());
    }

    @ExceptionHandler(BusinessValidationException.class)
    public ResponseEntity<ApiError> handleBusinessValidation(
            BusinessValidationException exception, HttpServletRequest request) {
        return buildError(HttpStatus.BAD_REQUEST, exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleMaximumUploadSize(
            MaxUploadSizeExceededException exception, HttpServletRequest request) {
        return buildError(
                HttpStatus.BAD_REQUEST,
                "Uploaded file exceeds the server file-size limit",
                request.getRequestURI());
    }

    @ExceptionHandler({
        org.springframework.dao.DataIntegrityViolationException.class,
        org.springframework.transaction.UnexpectedRollbackException.class
    })
    public ResponseEntity<ApiError> handlePersistenceFailure(
            RuntimeException exception, HttpServletRequest request) {
        return buildError(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "CareerOS could not complete that operation. Nothing was submitted; please retry.",
                request.getRequestURI());
    }

    private ResponseEntity<ApiError> buildError(HttpStatus status, String message, String path) {
        ApiError error =
                new ApiError(
                        status.value(),
                        status.getReasonPhrase(),
                        message,
                        path,
                        OffsetDateTime.now());

        return ResponseEntity.status(status).body(error);
    }
}
