package com.chengukargbo.careeros.applications.tracker;

import com.chengukargbo.careeros.applications.dto.ApplicationTrackerResponse;

import java.util.List;

public record ApplicationTrackerPageResponse(
        List<ApplicationTrackerResponse> content,
        int page,
        int size,
        long totalRows,
        int totalPages) {}
