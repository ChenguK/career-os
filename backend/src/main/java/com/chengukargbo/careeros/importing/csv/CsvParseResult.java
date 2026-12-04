package com.chengukargbo.careeros.importing.csv;

import com.chengukargbo.careeros.importing.ImportIssue;
import com.chengukargbo.careeros.importing.RawImportRow;

import java.util.List;

public record CsvParseResult(List<RawImportRow> rows, List<ImportIssue> fileWarnings) {
    public CsvParseResult {
        rows = List.copyOf(rows);
        fileWarnings = List.copyOf(fileWarnings);
    }
}
