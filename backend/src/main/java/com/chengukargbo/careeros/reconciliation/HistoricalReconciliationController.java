package com.chengukargbo.careeros.reconciliation;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

/** Local applicant access follows the existing single-applicant API boundary. Reviewer access is separate. */
@RestController
@RequestMapping("/api/applications/{app}/historical-reconciliation/{operation}")
class HistoricalReconciliationController {
    private final HistoricalReconciliationService service;

    HistoricalReconciliationController(HistoricalReconciliationService service) {
        this.service = service;
    }

    @GetMapping
    HistoricalReconciliationService.View view(
            @RequestHeader(value = "X-Reconciliation-Reviewer", required = false) String credential,
            @PathVariable Long app,
            @PathVariable UUID operation,
            jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        service.authorizeReviewer(credential);
        return service.view(app, operation);
    }

    @GetMapping("/applicant")
    HistoricalReconciliationService.ApplicantView applicant(
            @PathVariable Long app,
            @PathVariable UUID operation,
            jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return service.applicantView(app, operation);
    }

    @PostMapping(value = "/applicant", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    HistoricalReconciliationService.ApplicantView applicantAdd(
            @PathVariable Long app,
            @PathVariable UUID operation,
            @RequestPart("evidence") HistoricalReconciliationService.ApplicantIntake evidence,
            @RequestPart(value = "file", required = false) MultipartFile file)
            throws IOException {
        return service.applicantIntake(app, operation, evidence, file);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    HistoricalReconciliationService.Event add(
            @RequestHeader(value = "X-Reconciliation-Reviewer", required = false) String credential,
            @PathVariable Long app,
            @PathVariable UUID operation,
            @RequestPart("evidence") HistoricalReconciliationService.Intake evidence,
            @RequestPart(value = "file", required = false) MultipartFile file)
            throws IOException {
        service.authorizeReviewer(credential);
        return service.intake(app, operation, evidence, file);
    }

    @PostMapping("/review")
    HistoricalReconciliationService.Event review(
            @PathVariable Long app,
            @PathVariable UUID operation,
            @RequestHeader(value = "X-Reconciliation-Reviewer", required = false) String credential,
            @RequestBody HistoricalReconciliationService.Review review) {
        return service.review(app, operation, review, credential);
    }

    @GetMapping("/evidence/{evidence}/download")
    ResponseEntity<byte[]> download(
            @PathVariable Long app, @PathVariable UUID operation, @PathVariable UUID evidence)
            throws IOException {
        try (var file = service.download(app, operation, evidence)) {
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(
                            HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"reconciliation-evidence\"")
                    .header("X-Content-Type-Options", "nosniff")
                    .cacheControl(CacheControl.noStore())
                    .body(file.content().readAllBytes());
        }
    }
}
