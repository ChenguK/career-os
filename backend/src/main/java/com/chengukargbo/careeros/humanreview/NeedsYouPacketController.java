package com.chengukargbo.careeros.humanreview;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/needs-you")
public class NeedsYouPacketController {
    private final NeedsYouPacketService service;

    public NeedsYouPacketController(NeedsYouPacketService service) {
        this.service = service;
    }

    @GetMapping
    public NeedsYouPacketService.Packet current(@PathVariable Long applicationId) {
        return service.current(applicationId);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.preparation.AutomaticFormVerification formVerification;

    @PostMapping("/open")
    public NeedsYouPacketService.Packet open(@PathVariable Long applicationId) {
        formVerification.discoverAuthorizedOptions(applicationId);
        return service.open(applicationId);
    }

    @PostMapping("/reconcile")
    public NeedsYouPacketService.Packet reconcile(@PathVariable Long applicationId) {
        return service.reconcile(applicationId);
    }

    @PostMapping("/submit")
    public NeedsYouPacketService.Packet submit(
            @PathVariable Long applicationId, @RequestBody NeedsYouPacketService.Submit request) {
        return service.submit(applicationId, request);
    }

    public record CoverLetterChoice(boolean skip) {}

    @PostMapping("/cover-letter")
    public NeedsYouPacketService.CoverLetterChoice coverLetter(
            @PathVariable Long applicationId, @RequestBody CoverLetterChoice choice) {
        return service.chooseCoverLetter(applicationId, choice.skip());
    }
}
