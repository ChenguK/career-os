package com.chengukargbo.careeros.writing;

import java.util.*;
import java.util.regex.Pattern;

/** Conservative mechanical replacements only; never composes applicant claims. */
final class WritingSuggestionRules {
    record Proposal(
            String key, int start, int end, String original, String replacement, String reason) {}

    static List<Proposal> inspect(String text) {
        List<Proposal> result = new ArrayList<>();
        var dash = Pattern.compile("—").matcher(text);
        while (dash.find()) {
            result.add(
                    new Proposal(
                            "EM_DASH",
                            dash.start(),
                            dash.end(),
                            dash.group(),
                            ", ",
                            "Replace this em dash with a comma. Check that the surrounding sentence remains grammatical; this is optional and no change has been applied."));
        }
        var list = Pattern.compile("\"[^\"\\n]+\"(?:\\s*,\\s*\"[^\"\\n]+\")+").matcher(text);
        while (list.find()) {
            result.add(
                    new Proposal(
                            "QUOTED_LIST",
                            list.start(),
                            list.end(),
                            list.group(),
                            list.group().replace("\"", "").replaceAll("\\s*,\\s*", ", "),
                            "Remove structured-data quotation marks and add conventional comma spacing. This changes formatting, not experience claims."));
        }
        return List.copyOf(result);
    }
}
