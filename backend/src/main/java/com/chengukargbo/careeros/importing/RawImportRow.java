package com.chengukargbo.careeros.importing;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record RawImportRow(int rowNumber, Map<String, String> fields) {
    public RawImportRow {
        fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }
}
