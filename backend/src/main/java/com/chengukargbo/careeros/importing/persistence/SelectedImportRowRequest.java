package com.chengukargbo.careeros.importing.persistence;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record SelectedImportRowRequest(int rowNumber, Map<String, String> fields) {
    public SelectedImportRowRequest {
        fields =
                fields == null
                        ? Map.of()
                        : Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }
}
