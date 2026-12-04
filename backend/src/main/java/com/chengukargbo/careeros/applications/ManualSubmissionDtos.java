package com.chengukargbo.careeros.applications;

import com.chengukargbo.careeros.applications.dto.ApplicationResponse;
import com.chengukargbo.careeros.applications.lock.ApplicationLockDtos;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

public final class ManualSubmissionDtos {
    private ManualSubmissionDtos() {}

    public record Request(
            @NotNull LocalDate applicationDate,
            @jakarta.validation.constraints.Size(max = 4000) String notes) {
        public Request(LocalDate date) {
            this(date, null);
        }
    }

    public record Response(ApplicationResponse application, ApplicationLockDtos.Response lock) {}
}
