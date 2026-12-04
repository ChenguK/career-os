package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.ObservationDiagnosticDtos.*;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import java.sql.SQLException;

final class ObservationBackendFailure {
    private ObservationBackendFailure() {}

    static Reason reason(Throwable error) {
        int depth = 0;
        boolean validation = false;
        for (Throwable cause = error; cause != null && depth++ < 64; cause = cause.getCause()) {
            if (cause instanceof BusinessValidationException
                    || cause
                            instanceof
                            org.springframework.http.converter.HttpMessageNotReadableException) {
                validation = true;
            }
            if (cause instanceof SQLException sql) {
                String state = sql.getSQLState();
                if (state == null) {
                    return Reason.UNEXPECTED_BACKEND_ERROR;
                }
                return switch (state) {
                    case "23505" -> Reason.DATABASE_DUPLICATE_ID;
                    case "23514" -> Reason.DATABASE_CHECK_REJECTED;
                    case "23502" -> Reason.DATABASE_MISSING_REQUIRED_COLUMN;
                    case "22001" -> Reason.DATABASE_VALUE_TOO_LONG;
                    default ->
                            state.startsWith("08")
                                    ? Reason.DATABASE_UNAVAILABLE
                                    : state.startsWith("23")
                                            ? Reason.DATABASE_CONSTRAINT_REJECTED
                                            : Reason.UNEXPECTED_BACKEND_ERROR;
                };
            }
        }
        return validation ? Reason.BACKEND_VALIDATION_REJECTED : Reason.UNEXPECTED_BACKEND_ERROR;
    }
}
