package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.preparation.ObservationDtos.*;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/applications/{applicationId}/preparation/observations")
public class FormObservationController {
    private final FormObservationService service;

    @org.springframework.beans.factory.annotation.Autowired
    private ObservationWorkerLaunchService worker;

    @org.springframework.beans.factory.annotation.Autowired
    private com.chengukargbo.careeros.humanreview.HumanReviewService tasks;

    @PostMapping("/reinspect")
    SnapshotResponse reinspect(@PathVariable Long applicationId) {
        var expected = service.reinspectionContext(applicationId);
        var input = worker.reinspect(applicationId, expected.url());
        var result = service.saveReinspection(applicationId, expected, input);
        tasks.reconcileQueue(applicationId);
        return result;
    }

    public FormObservationController(FormObservationService service) {
        this.service = service;
    }

    @GetMapping("/snapshots")
    List<SnapshotResponse> snapshots(@PathVariable Long applicationId) {
        return service.snapshots(applicationId);
    }

    @GetMapping("/snapshots/{snapshotId}/custom-contract")
    String customContract(@PathVariable Long applicationId, @PathVariable Long snapshotId) {
        return service.customContract(applicationId, snapshotId);
    }

    @GetMapping("/questions")
    List<QuestionResponse> questions(@PathVariable Long applicationId) {
        return service.latestQuestions(applicationId);
    }

    @GetMapping("/material-requirements")
    List<MaterialRequirementResponse> materialRequirements(@PathVariable Long applicationId) {
        return service.latestMaterialRequirements(applicationId);
    }

    @GetMapping("/snapshots/{snapshotId}/questions")
    List<QuestionResponse> snapshotQuestions(
            @PathVariable Long applicationId, @PathVariable Long snapshotId) {
        return service.snapshotQuestions(applicationId, snapshotId);
    }

    @GetMapping("/snapshots/{snapshotId}/material-requirements")
    List<MaterialRequirementResponse> snapshotMaterialRequirements(
            @PathVariable Long applicationId, @PathVariable Long snapshotId) {
        return service.snapshotMaterialRequirements(applicationId, snapshotId);
    }
}
