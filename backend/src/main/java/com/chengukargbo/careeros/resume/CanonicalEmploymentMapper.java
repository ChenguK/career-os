package com.chengukargbo.careeros.resume;

import org.springframework.stereotype.Component;

import java.util.*;

@Component
public class CanonicalEmploymentMapper {
    public record ProviderEmploymentGroup(String groupId, Map<String, Boolean> requiredFields) {}

    public record FieldValue(
            String groupId,
            String canonicalField,
            String value,
            boolean required,
            boolean missingRequired) {}

    public List<FieldValue> map(
            List<StructuredResume.Employment> jobs, List<ProviderEmploymentGroup> groups) {
        List<FieldValue> out = new ArrayList<>();
        for (int i = 0; i < groups.size() && i < jobs.size(); i++) {
            var j = jobs.get(i);
            var g = groups.get(i);
            put(out, g, "employer", j.employer());
            put(out, g, "title", j.title());
            put(out, g, "location", j.location());
            put(out, g, "start_date", j.startDate());
            put(out, g, "end_date", j.current() ? null : j.endDate());
            put(out, g, "currently_employed", String.valueOf(j.current()));
            put(
                    out,
                    g,
                    "responsibilities",
                    j.responsibilities().isEmpty()
                            ? null
                            : String.join("\n", j.responsibilities()));
        }
        return List.copyOf(out);
    }

    private void put(List<FieldValue> out, ProviderEmploymentGroup g, String field, String value) {
        boolean required = Boolean.TRUE.equals(g.requiredFields().get(field));
        out.add(
                new FieldValue(
                        g.groupId(),
                        field,
                        value,
                        required,
                        required && (value == null || value.isBlank())));
    }
}
