package com.chengukargbo.careeros.intelligence;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/writing-style-sources")
public class WritingStyleController {
    private final WritingStyleService service;

    public WritingStyleController(WritingStyleService service) {
        this.service = service;
    }

    @GetMapping
    public List<WritingStyleService.Source> inventory() {
        return service.inventory();
    }

    @PutMapping("/{kind}/{id}")
    public List<WritingStyleService.Source> choose(
            @PathVariable String kind,
            @PathVariable Long id,
            @RequestBody WritingStyleService.Choice choice) {
        return service.choose(kind, id, choice);
    }
}
