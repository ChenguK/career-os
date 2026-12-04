package com.chengukargbo.careeros.questions.research;

import com.chengukargbo.careeros.questions.QuestionEnums.*;

import java.util.List;

public interface QuestionResearchProvider {
    String providerId();

    boolean canHandle(JobFamily jobFamily, Seniority seniority);

    List<LikelyQuestion> research(JobFamily jobFamily, Seniority seniority);
}
