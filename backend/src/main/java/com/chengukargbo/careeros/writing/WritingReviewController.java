package com.chengukargbo.careeros.writing;
import java.util.List;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/applications/{app}/writing/{content}/review")
public class WritingReviewController {
 private final WritingReviewService service;
 public WritingReviewController(WritingReviewService service){this.service=service;}
 @GetMapping public List<WritingReviewService.Suggestion> get(@PathVariable Long app,@PathVariable Long content){return service.get(app,content);}
 @GetMapping("/history") public List<WritingReviewService.Suggestion> history(@PathVariable Long app,@PathVariable Long content){return service.history(app,content);}
 @PostMapping public List<WritingReviewService.Suggestion> inspect(@PathVariable Long app,@PathVariable Long content){return service.inspect(app,content);}
 @PostMapping("/{suggestion}/decision")public WritingWorkspaceService.Workspace decide(@PathVariable Long app,@PathVariable Long content,@PathVariable Long suggestion,@RequestBody WritingReviewService.Decision body){return service.decide(app,content,suggestion,body);}
}
