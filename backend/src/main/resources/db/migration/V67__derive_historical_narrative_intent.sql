-- Existing semantic categories are authoritative bounded evidence for these
-- equivalent intent concepts. This does not infer authorship or approval.
UPDATE generated_application_responses
SET question_intent = CASE semantic_category
    WHEN 'WHY_THIS_COMPANY' THEN 'EMPLOYER_INTEREST'
    WHEN 'WHY_THIS_ROLE' THEN 'ROLE_INTEREST'
    ELSE question_intent
END
WHERE question_intent = 'UNKNOWN'
  AND semantic_category IN ('WHY_THIS_COMPANY','WHY_THIS_ROLE');
