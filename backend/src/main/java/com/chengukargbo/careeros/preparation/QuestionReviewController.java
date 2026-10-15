package com.chengukargbo.careeros.preparation;

import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import com.chengukargbo.careeros.questions.QuestionDtos;

@RestController
@RequestMapping("/api/applications/{applicationId}/question-review")
public class QuestionReviewController {
 private final QuestionReviewService service;
 public QuestionReviewController(QuestionReviewService service){this.service=service;}
 @GetMapping public QuestionReviewService.Packet get(@PathVariable Long applicationId){return service.get(applicationId);}
 @PutMapping("/answer") public QuestionDtos.QuestionResponse save(@PathVariable Long applicationId,@Valid @RequestBody QuestionReviewService.Write request){return service.save(applicationId,request);}
 @PostMapping("/approve") public QuestionDtos.QuestionResponse approve(@PathVariable Long applicationId,@Valid @RequestBody QuestionReviewService.Write request){return service.approve(applicationId,request);}
 @PostMapping("/skip") public QuestionReviewService.Packet skip(@PathVariable Long applicationId,@Valid @RequestBody QuestionReviewService.Write request){return service.skip(applicationId,request);}
}
