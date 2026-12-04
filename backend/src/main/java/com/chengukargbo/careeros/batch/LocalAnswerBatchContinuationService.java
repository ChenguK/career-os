package com.chengukargbo.careeros.batch;

import org.springframework.stereotype.Service;

import java.util.List;

/** Continues only the batches owning the completed local work, retaining user pause policy. */
@Service
public class LocalAnswerBatchContinuationService {
    private ApplicationBatchItemRepository items;

    @org.springframework.beans.factory.annotation.Autowired
    void items(ApplicationBatchItemRepository value) {
        items = value;
    }

    public String resumeForApplication(Long app, List<Long> hints) {
        var owners = new java.util.LinkedHashSet<Long>(hints);
        if (items != null) {
            items.findByApplicationId(app).stream()
                    .filter(item -> item.getState() == ApplicationBatchItem.State.WAITING_FOR_HUMAN)
                    .map(ApplicationBatchItem::getBatchId)
                    .forEach(owners::add);
        }
        return resume(List.copyOf(owners));
    }

    private final ApplicationBatchService batches;
    private final ApplicationBatchProcessorService processors;

    public LocalAnswerBatchContinuationService(
            ApplicationBatchService batches, ApplicationBatchProcessorService processors) {
        this.batches = batches;
        this.processors = processors;
    }

    public synchronized String resume(List<Long> ids) {
        boolean resumed = false;
        for (Long id : ids.stream().distinct().toList()) {
            var batch = batches.get(id);
            if (batch.pauseRequested() || !batches.hasCurrentContinuationScope(id)) {
                continue;
            }
            if ("RUNNING".equals(batch.state())) {
                batches.reconcile(id);
                processors.launch(id);
                resumed = true;
                continue;
            }
            if (!"PAUSED".equals(batch.state())) {
                continue;
            }
            var continued = batches.resume(id);
            if ("RUNNING".equals(continued.state())) {
                processors.launch(id);
                resumed = true;
            }
        }
        return resumed
                ? "Required questions complete. CareerOS resumed your batch and is checking the next preparation boundary. Nothing was submitted."
                : "Your saved progress was checked. Remaining requirements are available in Needs You; any explicit pause or expired authority is preserved. Nothing was submitted.";
    }
}
