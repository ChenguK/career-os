package com.chengukargbo.careeros.writing;

import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class WritingInstructionClassifier {
    public record Classification(
            WritingContent.AiPolicy policy, WritingContent.RequestType requestType) {}

    public Classification classify(String instruction) {
        String v = instruction == null ? "" : instruction.toLowerCase(Locale.ROOT);
        WritingContent.AiPolicy policy =
                (v.contains("without ai")
                                || v.contains("no ai")
                                || v.contains("your own words")
                                || v.contains("written personally")
                                || v.contains("human-authored"))
                        ? WritingContent.AiPolicy.AI_PROHIBITED
                        : (v.contains("ai may") || v.contains("ai assistance is allowed"))
                                ? WritingContent.AiPolicy.AI_ALLOWED
                                : WritingContent.AiPolicy.AI_POLICY_UNKNOWN;
        WritingContent.RequestType type =
                v.contains("cover letter")
                        ? WritingContent.RequestType.STANDARD_COVER_LETTER
                        : v.contains("short note")
                                ? WritingContent.RequestType.SHORT_NOTE
                                : v.contains("principle") || v.contains("values")
                                        ? WritingContent.RequestType.COMPANY_VALUES
                                        : v.contains("technical") || v.contains("build here")
                                                ? WritingContent.RequestType.TECHNICAL_RESPONSE
                                                : v.contains("personal") || v.contains("story")
                                                        ? WritingContent.RequestType
                                                                .PERSONAL_NARRATIVE
                                                        : v.isBlank()
                                                                ? WritingContent.RequestType.OTHER
                                                                : WritingContent.RequestType
                                                                        .CUSTOM_PROMPT;
        return new Classification(policy, type);
    }
}
