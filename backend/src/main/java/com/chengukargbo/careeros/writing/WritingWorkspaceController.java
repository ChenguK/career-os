package com.chengukargbo.careeros.writing;
import org.springframework.http.ResponseEntity;import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/applications/{applicationId}/writing")public class WritingWorkspaceController{
 private final WritingWorkspaceService service;public WritingWorkspaceController(WritingWorkspaceService service){this.service=service;}
 @PostMapping("/tasks/{taskId}")public WritingWorkspaceService.Workspace open(@PathVariable Long applicationId,@PathVariable Long taskId){return service.open(applicationId,taskId);}
 @GetMapping("/{contentId}")public WritingWorkspaceService.Workspace get(@PathVariable Long applicationId,@PathVariable Long contentId){return service.get(applicationId,contentId);}
 @PutMapping("/{contentId}")public WritingWorkspaceService.Workspace save(@PathVariable Long applicationId,@PathVariable Long contentId,@RequestBody WritingWorkspaceService.Save body){return service.save(applicationId,contentId,body.content());}
 @PostMapping("/{contentId}/samples/{sampleId}")public WritingWorkspaceService.Workspace useSample(@PathVariable Long applicationId,@PathVariable Long contentId,@PathVariable Long sampleId){return service.useSample(applicationId,contentId,sampleId);}
 @PostMapping("/{contentId}/draft")public WritingWorkspaceService.Workspace draft(@PathVariable Long applicationId,@PathVariable Long contentId){return service.generateDraft(applicationId,contentId);}
 @PostMapping("/{contentId}/basic-draft")public WritingWorkspaceService.Workspace basicDraft(@PathVariable Long applicationId,@PathVariable Long contentId){return service.basicDraft(applicationId,contentId);}
 @PostMapping("/{contentId}/samples")public WritingWorkspaceService.Workspace approveSample(@PathVariable Long applicationId,@PathVariable Long contentId,@RequestBody WritingWorkspaceService.SampleRequest body){return service.approveSample(applicationId,contentId,body);}
 @PostMapping("/{contentId}/check")public WritingWorkspaceService.Workspace check(@PathVariable Long applicationId,@PathVariable Long contentId){return service.check(applicationId,contentId);}
 @PostMapping("/{contentId}/artifacts")public WritingWorkspaceService.Workspace generate(@PathVariable Long applicationId,@PathVariable Long contentId,@RequestBody WritingWorkspaceService.Generate body){return service.generate(applicationId,contentId,WritingArtifact.Format.valueOf(body.format()));}
 @PostMapping("/{contentId}/artifacts/{artifactId}/select")public WritingWorkspaceService.Workspace select(@PathVariable Long applicationId,@PathVariable Long contentId,@PathVariable Long artifactId){return service.select(applicationId,contentId,artifactId);}
 @GetMapping("/artifacts/{artifactId}/download")public ResponseEntity<byte[]> download(@PathVariable Long applicationId,@PathVariable Long artifactId){return service.download(applicationId,artifactId);}
}
