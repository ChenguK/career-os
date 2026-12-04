package com.chengukargbo.careeros.applications.timeline;

import java.time.OffsetDateTime;

public record ApplicationHistoryItem(
        String id,
        OffsetDateTime timestamp,
        String category,
        String message,
        String actor,
        String importance,
        String detailType) {}
