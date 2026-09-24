package com.chengukargbo.careeros.materials;
import org.springframework.http.MediaType;import org.springframework.web.bind.annotation.*;import org.springframework.web.multipart.MultipartFile;
@RestController @RequestMapping("/api/applications/{applicationId}/human-materials/cover-letter")
public class HumanCoverLetterController {private final HumanCoverLetterService service;public HumanCoverLetterController(HumanCoverLetterService service){this.service=service;}@PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)public HumanCoverLetterService.Result save(@PathVariable Long applicationId,@RequestPart("file") MultipartFile file){return service.save(applicationId,file);}}
