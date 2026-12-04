package com.chengukargbo.careeros.questions.research;

import com.chengukargbo.careeros.questions.QuestionEnums.*;

import java.math.BigDecimal;

public record LikelyQuestion(
        String canonicalKey,
        String question,
        AnswerType answerType,
        Classification classification,
        boolean required,
        BigDecimal probability,
        String source,
        JobFamily jobFamily,
        Seniority seniority,
        BigDecimal confidence) {}
