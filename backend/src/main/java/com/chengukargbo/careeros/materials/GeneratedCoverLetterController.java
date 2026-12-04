package com.chengukargbo.careeros.materials;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/generated-cover-letter")
public class GeneratedCoverLetterController {
    private final GeneratedCoverLetterService service;

    public GeneratedCoverLetterController(GeneratedCoverLetterService s) {
        service = s;
    }

    @GetMapping
    public GeneratedCoverLetterService.Status status(@PathVariable Long applicationId) {
        return service.status(applicationId);
    }

    @PutMapping
    public GeneratedCoverLetterService.Status edit(
            @PathVariable Long applicationId, @RequestBody Edit body) {
        service.revise(applicationId, body.text());
        return service.status(applicationId);
    }

    @GetMapping("/download")
    public ResponseEntity<byte[]> download(@PathVariable Long applicationId) {
        var value = service.download(applicationId);
        return ResponseEntity.ok()
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + value.filename() + "\"")
                .contentType(MediaType.parseMediaType(value.mimeType()))
                .body(value.bytes());
    }

    public record Edit(String text) {}
}
