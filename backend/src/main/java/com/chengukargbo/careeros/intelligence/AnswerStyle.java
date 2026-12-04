package com.chengukargbo.careeros.intelligence;

/** Applicant writing preference, distinct from observed employer execution compatibility. */
public enum AnswerStyle {
    DIRECT("Return only the verified structured value. No prose generation."),
    FACTUAL("Give a brief, precise factual statement. No additional narrative is required."),
    CONCISE(
            "Answer directly, then add a small amount of relevant verified context, usually one or two short sentences."),
    PROFESSIONAL(
            "Write a polished, natural, job-appropriate response with a direct answer and relevant verified experience. Usually two concise sentences; do not recite resume bullets."),
    NARRATIVE(
            "Develop an explanation appropriate to this question, not an automatic essay. Respect employer instructions and observed length limits.");
    public final String instruction;

    AnswerStyle(String instruction) {
        this.instruction = instruction;
    }

    public String instructions() {
        return "\nAnswer style: "
                + name()
                + ". "
                + instruction
                + "\nSTYLE_REVIEW_V1 STYLE_COMPLETENESS_V2: This selected style overrides optional context preferences, never factual or employer restrictions. The critic must independently report quality.grounded and quality.complete, plus quality.limitation and quality.meaningfullyDifferent. For an explicit rewrite, compare against the original previous wording supplied in the review instructions. Mark meaningfullyDifferent=false for merely cosmetic or superficial changes; true requires meaningful wording or detail changes. Do not fabricate variety. Without a rewrite comparison, set it true. For contextual styles also return quality.contextAssessment and quality.contextEvidenceIds. INCLUDED means meaningful relevant applicant context is present, not a second sentence repeating the duration; cite the supporting applicant evidence IDs. MISSING_CONTEXT means relevant context was omitted. NO_SUITABLE_CONTEXT or EMPLOYER_CONSTRAINT are semantic omission exceptions: explain specifically why the supplied context cannot appropriately be used, and list ALL supplied applicant-context evidence IDs considered, even those rejected. NOT_REQUIRED is for Direct/Factual only. A complete=true declaration is not an exception. Empty, none, n/a, not applicable, no limitations and similarly non-explanatory limitations cannot justify omission. Professional/Concise must use suitable relevant experience when supplied, distinguishing personal projects from paid employment. Transferable software/API experience may be relevant without proving any Azure/AWS use; do not discard it solely because it is not direct experience with the requested technology. Explain a genuine exception; never invent contextual prose or force irrelevant details. Grounded means every factual assertion is semantically supported. Complete means the answer addresses the question and selected style. For Concise/Professional, a bare duration is incomplete when relevant supporting experience exists. Assess relevance semantically, never by length alone. If no suitable context exists, the most truthful short answer may pass; explain that limitation. Never imply direct or professional use of an unsupported technology. Request one targeted revision when grounding or completeness fails. Preserve exact wording during criticism; repair citations without rewriting text.";
    }
}
