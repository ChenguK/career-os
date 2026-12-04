package com.chengukargbo.careeros.questions;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import tools.jackson.databind.ObjectMapper;

@Converter
public class QuestionContextConverter implements AttributeConverter<QuestionContext, String> {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public String convertToDatabaseColumn(QuestionContext context) {
        return context == null ? null : MAPPER.writeValueAsString(context);
    }

    public QuestionContext convertToEntityAttribute(String value) {
        return value == null ? null : MAPPER.readValue(value, QuestionContext.class);
    }
}
