package com.chengukargbo.careeros.materials;

import com.chengukargbo.careeros.materials.CareerMaterialDtos.Response;
import com.chengukargbo.careeros.materials.HistoricalMaterialDigestDtos.*;

import jakarta.validation.Valid;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/applicant-profile/materials")
public class CareerMaterialController {
    private final CareerMaterialService service;
    private final HistoricalMaterialDigestVerificationService digestVerification;

    public CareerMaterialController(
            CareerMaterialService service,
            HistoricalMaterialDigestVerificationService digestVerification) {
        this.service = service;
        this.digestVerification = digestVerification;
    }

    @GetMapping
    public List<Response> list() {
        return service.list();
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Response upload(
            @RequestPart("file") MultipartFile file,
            @RequestParam String displayName,
            @RequestParam(required = false) String targetJobFamily,
            @RequestParam(required = false) String targetSeniority,
            @RequestParam(required = false) String versionLabel,
            @RequestParam(required = false) String notes) {
        return service.upload(
                file, displayName, targetJobFamily, targetSeniority, versionLabel, notes);
    }

    @PostMapping("/{id}/default")
    public Response setDefault(@PathVariable Long id) {
        return service.setDefault(id);
    }

    @PostMapping("/{id}/deactivate")
    public Response deactivate(@PathVariable Long id) {
        return service.deactivate(id);
    }

    public record Rename(String displayName) {}

    @PatchMapping("/{id}")
    public Response rename(@PathVariable Long id, @RequestBody Rename request) {
        return service.rename(id, request.displayName());
    }

    @PostMapping("/{id}/restore")
    public Response restore(@PathVariable Long id) {
        return service.restore(id);
    }

    @PostMapping(value = "/{id}/replace", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Response replace(@PathVariable Long id, @RequestPart("file") MultipartFile file) {
        return service.replace(id, file);
    }

    @GetMapping("/{id}/deletion-impact")
    public CareerMaterialService.DeletionImpact deletionImpact(@PathVariable Long id) {
        return service.deletionImpact(id);
    }

    @DeleteMapping("/{id}")
    public CareerMaterialService.Deletion delete(@PathVariable Long id) {
        return service.delete(id);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable Long id) {
        var d = service.download(id);
        ContentDisposition disposition =
                ContentDisposition.attachment()
                        .filename(d.filename(), StandardCharsets.UTF_8)
                        .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(d.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(d.content());
    }

    @PostMapping("/{id}/verify-content-digest")
    public VerifyResponse verifyContentDigest(
            @PathVariable Long id, @Valid @RequestBody VerifyRequest request) {
        return digestVerification.verify(id, request);
    }

    @GetMapping("/{id}/content-digest-verification")
    public StatusResponse contentDigestVerification(@PathVariable Long id) {
        return digestVerification.status(id);
    }
}
