package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.questions.QuestionEnums.AnswerType;

import org.springframework.stereotype.Service;

import java.util.*;

/** One provider-neutral grammar. Provider metadata is evidence, never authority. */
@Service
public class ApplicantFactSemanticResolver {
    public enum Identity {
        AGE_THRESHOLD,
        FIRST_NAME,
        LAST_NAME,
        FULL_NAME,
        PREFERRED_NAME,
        EMAIL,
        PHONE,
        LINKEDIN_URL,
        GITHUB_URL,
        PORTFOLIO_URL,
        CITY_STATE,
        CITY_STATE_ABBREVIATION,
        CITY_STATE_COUNTRY,
        CITY,
        STATE_REGION,
        POSTAL_CODE,
        COUNTRY,
        EDUCATION_CREDENTIAL,
        CURRENT_EMPLOYER,
        CURRENT_JOB_TITLE,
        WORK_AUTHORIZATION,
        SPONSORSHIP_REQUIRED,
        CONDITIONAL_APPROVED_FACT,
        EXPERIENCE_DURATION,
        WRITING_QUALIFICATION
    }

    public record Mapping(
            Identity identity,
            String canonicalKey,
            double confidence,
            String evidence,
            boolean requiresHumanConfirmation) {}

    private static final Set<String> WRAPPER =
            Set.of(
                    "what",
                    "which",
                    "is",
                    "are",
                    "your",
                    "you",
                    "please",
                    "provide",
                    "enter",
                    "the",
                    "a",
                    "an",
                    "of",
                    "to",
                    "for",
                    "do",
                    "live",
                    "in",
                    "current",
                    "primary",
                    "personal");
    private static final Map<String, String> TECHNICAL =
            Map.ofEntries(
                    Map.entry("name", "Full name"),
                    Map.entry("first_name", "First name"),
                    Map.entry("firstname", "First name"),
                    Map.entry("last_name", "Last name"),
                    Map.entry("lastname", "Last name"),
                    Map.entry("email", "Email"),
                    Map.entry("phone", "Phone"),
                    Map.entry("org", "Current employer"),
                    Map.entry("urls[LinkedIn]", "LinkedIn"),
                    Map.entry("urls[GitHub]", "GitHub"),
                    Map.entry("urls[Portfolio]", "Portfolio"),
                    Map.entry("_systemfield_name", "Full name"),
                    Map.entry("_systemfield_email", "Email"));
    private static final Map<String, String> AUTOCOMPLETE =
            Map.ofEntries(
                    Map.entry("name", "Full name"),
                    Map.entry("given-name", "First name"),
                    Map.entry("family-name", "Last name"),
                    Map.entry("nickname", "Preferred name"),
                    Map.entry("email", "Email"),
                    Map.entry("tel", "Phone"),
                    Map.entry("address-level2", "City"),
                    Map.entry("address-level1", "State"),
                    Map.entry("postal-code", "Postal code"),
                    Map.entry("country-name", "Country"));

    public Mapping resolve(String label, AnswerType type) {
        return resolve(label, type, null, null);
    }

    public Mapping resolve(
            String label, AnswerType type, String externalId, ApplicantFieldEvidence evidence) {
        String text = Objects.toString(label, "").strip();
        // Explicit human-facing wording wins; never rescue a conflicting label with an input
        // name/type.
        if (evidence != null
                && evidence.accessibleLabel() != null
                && !evidence.accessibleLabel().isBlank()) {
            text = evidence.accessibleLabel().strip();
        }
        if ((text.matches("(?:name|id):[^ ]+") || text.isBlank())
                && evidence != null
                && evidence.placeholder() != null
                && !evidence.placeholder().isBlank()) {
            text = evidence.placeholder();
        }
        boolean technical =
                text.equals(externalId)
                                && !text.contains(" ")
                                && grammar(text, type).identity() == null
                        || text.matches("(?:name|id):[^ ]+")
                        || text.startsWith("_systemfield_");
        if (technical) {
            String raw = text.replaceFirst("^(?:name|id):", "");
            String alias = TECHNICAL.get(raw);
            String inputAlias =
                    evidence == null || evidence.inputName() == null
                            ? null
                            : TECHNICAL.get(evidence.inputName());
            Mapping byName =
                    alias == null
                            ? inputAlias == null ? null : grammar(inputAlias, type)
                            : grammar(alias, type);
            String auto = evidence == null ? null : evidence.autocomplete();
            Mapping byAuto =
                    auto == null || !AUTOCOMPLETE.containsKey(auto)
                            ? null
                            : grammar(AUTOCOMPLETE.get(auto), type);
            // Unknown identifiers require an unambiguous standard autocomplete token.
            // Third-party, historical, billing/shipping or composite identity is never overridden.
            if ((raw
                            + " "
                            + (evidence == null
                                    ? ""
                                    : Objects.toString(evidence.inputName(), "")
                                            + " "
                                            + Objects.toString(evidence.inputId(), "")))
                    .toLowerCase(Locale.ROOT)
                    .matches(
                            ".*(emergency|reference|previous|billing|shipping|parent|manager|contact_person|birth|citizenship|nationality|demograph|voluntary|ethnic|gender|veteran|disabilit|eeo).*")) {
                return ambiguous("Control identifies another person or address scope");
            }
            if (byName != null
                    && byAuto != null
                    && !Objects.equals(byName.canonicalKey(), byAuto.canonicalKey())) {
                return ambiguous("Input identity conflicts with autocomplete evidence");
            }
            Mapping mapped = byName != null ? byName : byAuto;
            if (mapped == null) {
                return ambiguous("Technical control has no verified applicant-fact identity");
            }
            return compatible(mapped, evidence, "Exact standard control identity", type);
        }
        var meaning = grammar(text, type);
        if (meaning.identity() == Identity.CITY_STATE && evidence != null) {
            String format =
                    Objects.toString(
                            evidence.instructions(), Objects.toString(evidence.placeholder(), ""));
            var requested = grammar(format, type);
            if (requested.identity() == Identity.CITY_STATE_ABBREVIATION
                    || requested.identity() == Identity.CITY_STATE_COUNTRY) {
                meaning = requested;
            }
        }
        return compatible(meaning, evidence, "Accessible employer question", type);
    }

    static boolean otherPersonOrAddressScope(String text) {
        return Objects.toString(text, "")
                .toLowerCase(Locale.ROOT)
                .matches(
                        ".*(emergency|reference|previous|billing|shipping|parent|manager|contact_person|birth|citizenship|nationality|demograph|voluntary|ethnic|gender|veteran|disabilit|eeo).*");
    }

    private Mapping compatible(
            Mapping mapping,
            ApplicantFieldEvidence evidence,
            String source,
            AnswerType answerType) {
        if (mapping.identity() == null) {
            return mapping;
        }
        if (evidence != null) {
            if (otherPersonOrAddressScope(evidence.scopeLabel())) {
                return ambiguous(
                        "The surrounding section identifies another person or address scope");
            }
            if ((Objects.toString(evidence.inputName(), "")
                            + " "
                            + Objects.toString(evidence.inputId(), ""))
                    .toLowerCase(Locale.ROOT)
                    .matches(
                            ".*(emergency|reference|previous|billing|shipping|parent|manager|contact_person|birth|citizenship|nationality|demograph|voluntary|ethnic|gender|veteran|disabilit|eeo).*")) {
                return ambiguous("Native identity identifies another person or address scope");
            }
            String nativeName =
                    evidence.inputName() == null ? null : TECHNICAL.get(evidence.inputName());
            if (nativeName != null
                    && !Objects.equals(
                            mapping.canonicalKey(),
                            grammar(nativeName, AnswerType.TEXT).canonicalKey())) {
                return ambiguous("Label conflicts with native input identity");
            }
            String type = Objects.toString(evidence.inputType(), "text");
            boolean conditionalChoice =
                    Set.of(
                                            Identity.AGE_THRESHOLD,
                                            Identity.WORK_AUTHORIZATION,
                                            Identity.SPONSORSHIP_REQUIRED,
                                            Identity.WRITING_QUALIFICATION,
                                            Identity.EXPERIENCE_DURATION)
                                    .contains(mapping.identity())
                            && (type.equals("checkbox") && answerType == AnswerType.BOOLEAN
                                    || type.equals("radio")
                                            && answerType == AnswerType.SINGLE_SELECT);
            if (!Set.of("text", "email", "tel", "url", "textarea", "select", "number")
                            .contains(type)
                    && !conditionalChoice) {
                return ambiguous("Incompatible native control type");
            }
            if (type.equals("email") && mapping.identity() != Identity.EMAIL
                    || type.equals("tel") && mapping.identity() != Identity.PHONE) {
                return ambiguous("Label conflicts with native input type");
            }
            if (evidence.autocomplete() != null
                    && AUTOCOMPLETE.containsKey(evidence.autocomplete())) {
                var auto = grammar(AUTOCOMPLETE.get(evidence.autocomplete()), AnswerType.TEXT);
                if (!Objects.equals(mapping.canonicalKey(), auto.canonicalKey())) {
                    return ambiguous("Label conflicts with autocomplete evidence");
                }
            }
        }
        return new Mapping(
                mapping.identity(),
                mapping.canonicalKey(),
                1.0,
                source + "; " + mapping.evidence(),
                false);
    }

    /** Plain factual thresholds only. Future dates, legal eligibility and occupational rules need context. */
    public record AgeThreshold(int years, boolean under) {
        public String canonicalKey() {
            return "age_" + (under ? "under_" : "at_least_") + years;
        }

        public boolean answer(java.time.LocalDate birth, java.time.LocalDate date) {
            var anniversary = birth.plusYears(years);
            // Conservative calendar convention: Feb 29 reaches a threshold on Mar 1 in a non-leap
            // year.
            if (birth.getMonthValue() == 2
                    && birth.getDayOfMonth() == 29
                    && !anniversary.isLeapYear()) {
                anniversary = anniversary.plusDays(1);
            }
            boolean reached = !date.isBefore(anniversary);
            return under ? !reached : reached;
        }
    }

    public static Optional<AgeThreshold> ageThreshold(String wording) {
        String text = normalize(wording);
        var below =
                java.util.regex.Pattern.compile(
                                "^are you (?:currently )?under (\\d{1,3})(?: years(?: of age| old)?)?$")
                        .matcher(text);
        var least =
                java.util.regex.Pattern.compile(
                                "^are you (?:currently )?at least (\\d{1,3})(?: years(?: of age| old)?)?$")
                        .matcher(text);
        var older =
                java.util.regex.Pattern.compile(
                                "^are you (?:currently )?(\\d{1,3})(?: years(?: of age| old)?)? (?:or older|and older)$")
                        .matcher(text);
        boolean under = below.matches();
        var match = under ? below : least.matches() ? least : older.matches() ? older : null;
        if (match == null) {
            return Optional.empty();
        }
        int years = Integer.parseInt(match.group(1));
        return years >= 1 && years <= 125
                ? Optional.of(new AgeThreshold(years, under))
                : Optional.empty();
    }

    private Mapping grammar(String label, AnswerType type) {
        String normalized = conditionalWording(label);
        if (Set.of(AnswerType.BOOLEAN, AnswerType.SINGLE_SELECT).contains(type)
                && ResumeWritingQualification.years(label).isPresent()) {
            return exact(Identity.WRITING_QUALIFICATION, "writing_qualification");
        }
        var age = ageThreshold(label);
        if (age.isPresent()
                && Set.of(AnswerType.BOOLEAN, AnswerType.SINGLE_SELECT, AnswerType.TEXT)
                        .contains(type)) {
            return new Mapping(
                    Identity.AGE_THRESHOLD,
                    age.get().canonicalKey(),
                    1.0,
                    "Explicit age threshold; derived only from verified DOB on the decision date",
                    false);
        }
        var experience = ExperienceQuestion.parse(label, type);
        if (experience.isPresent() && !experience.get().narrative()) {
            return new Mapping(
                    Identity.EXPERIENCE_DURATION,
                    "experience_duration",
                    1.0,
                    "Explicit technology-duration question; no inferred elapsed time",
                    false);
        }
        if (type == AnswerType.TEXT || type == AnswerType.SINGLE_SELECT) {
            if (normalized.matches(
                    "(?:your |current )?(?:location|city (?:and )?state(?: region)?|city and state region)")) {
                return exact(Identity.CITY_STATE, normalized);
            }
            if (normalized.matches(
                    "(?:your |current )?city (?:and )?state (?:abbreviation|abbreviated|code)")) {
                return exact(Identity.CITY_STATE_ABBREVIATION, normalized);
            }
            if (normalized.matches(
                    "(?:your |current )?city (?:and )?state(?: region)? (?:and )?country")) {
                return exact(Identity.CITY_STATE_COUNTRY, normalized);
            }
        }
        // Conditional facts must later match an approved answer's complete wording, jurisdiction
        // and type.
        if (type == AnswerType.BOOLEAN
                || type == AnswerType.SINGLE_SELECT
                || type == AnswerType.TEXT) {
            if (normalized.matches(
                    "are you (?:legally )?authorized to work in (?:the )?(?:united states|canada|united kingdom|us|usa|uk)")) {
                return exact(Identity.WORK_AUTHORIZATION, normalized);
            }
            if (normalized.matches(
                    "(?:will you now or in the future require|do you require) (?:employment |visa )?sponsorship(?: to work in (?:the )?(?:united states|canada|united kingdom|us|usa|uk))?")) {
                return exact(Identity.SPONSORSHIP_REQUIRED, normalized);
            }
        }
        if (type != AnswerType.TEXT && type != AnswerType.SINGLE_SELECT) {
            return ambiguous("Applicant facts require a compatible control");
        }
        if (Set.of("current employer", "current company").contains(normalized)) {
            return exact(Identity.CURRENT_EMPLOYER, normalized);
        }
        if (Set.of("current job title", "current position title").contains(normalized)) {
            return exact(Identity.CURRENT_JOB_TITLE, normalized);
        }
        Set<String> words = new LinkedHashSet<>(Arrays.asList(normalized.split(" +")));
        words.removeAll(WRAPPER);
        List<Identity> candidates = new ArrayList<>();
        if (words.contains("linkedin")) {
            candidates.add(Identity.LINKEDIN_URL);
        }
        if (words.contains("github")) {
            candidates.add(Identity.GITHUB_URL);
        }
        if (words.contains("portfolio")) {
            candidates.add(Identity.PORTFOLIO_URL);
        }
        if (words.contains("phone")
                || words.contains("telephone")
                || words.contains("mobile")
                || words.contains("cell")) {
            candidates.add(Identity.PHONE);
        }
        if (words.contains("email") || words.containsAll(Set.of("e", "mail"))) {
            candidates.add(Identity.EMAIL);
        }
        if (words.contains("city")) {
            candidates.add(Identity.CITY);
        }
        if (words.contains("state") || words.contains("region") || words.contains("province")) {
            candidates.add(Identity.STATE_REGION);
        }
        if (words.contains("postal") || words.contains("zip")) {
            candidates.add(Identity.POSTAL_CODE);
        }
        if (words.equals(Set.of("country"))) {
            candidates.add(Identity.COUNTRY);
        }
        if (words.equals(Set.of("degree")) || words.equals(Set.of("education", "credential"))) {
            candidates.add(Identity.EDUCATION_CREDENTIAL);
        }
        if (words.contains("name")) {
            if (words.contains("preferred")) {
                candidates.add(Identity.PREFERRED_NAME);
            } else if (words.contains("first") || words.contains("given")) {
                candidates.add(Identity.FIRST_NAME);
            } else if (words.contains("last")
                    || words.contains("family")
                    || words.contains("surname")) {
                candidates.add(Identity.LAST_NAME);
            } else {
                candidates.add(Identity.FULL_NAME);
            }
        }
        if (words.equals(Set.of("surname"))) {
            candidates.add(Identity.LAST_NAME);
        }
        if (candidates.size() != 1) {
            return ambiguous("No single canonical applicant fact is identified");
        }
        Identity identity = candidates.getFirst();
        if (type == AnswerType.SINGLE_SELECT
                && !Set.of(
                                Identity.COUNTRY,
                                Identity.STATE_REGION,
                                Identity.CITY,
                                Identity.EDUCATION_CREDENTIAL)
                        .contains(identity)) {
            return ambiguous("This applicant fact is incompatible with a selection control");
        }
        Set<String> permitted =
                switch (identity) {
                    case LINKEDIN_URL ->
                            Set.of(
                                    "linkedin",
                                    "url",
                                    "profile",
                                    "account",
                                    "website",
                                    "link",
                                    "address");
                    case GITHUB_URL ->
                            Set.of(
                                    "github", "url", "profile", "account", "website", "link",
                                    "address");
                    case PORTFOLIO_URL ->
                            Set.of("portfolio", "url", "website", "link", "address", "site");
                    case PHONE ->
                            Set.of("phone", "telephone", "mobile", "cell", "number", "contact");
                    case EMAIL -> Set.of("email", "e", "mail", "address", "contact");
                    case FIRST_NAME -> Set.of("first", "given", "name");
                    case LAST_NAME -> Set.of("last", "family", "surname", "name");
                    case FULL_NAME -> Set.of("full", "complete", "name");
                    case PREFERRED_NAME -> Set.of("preferred", "name");
                    case CITY -> Set.of("city", "residence");
                    case STATE_REGION -> Set.of("state", "region", "province", "residence", "or");
                    case POSTAL_CODE -> Set.of("postal", "zip", "code");
                    case COUNTRY -> Set.of("country");
                    case EDUCATION_CREDENTIAL -> Set.of("degree", "education", "credential");
                    default -> Set.of();
                };
        if (!permitted.containsAll(words)) {
            return ambiguous("Additional wording changes or obscures the applicant-fact meaning");
        }
        return exact(identity, String.join(" ", words));
    }

    private Mapping exact(Identity identity, String evidence) {
        return new Mapping(
                identity,
                identity.name().toLowerCase(Locale.ROOT),
                1.0,
                "Deterministic applicant-fact grammar: " + evidence,
                false);
    }

    /** Ignore only a recognized proof-at-hire notice, never an additional eligibility condition. */
    static String conditionalWording(String text) {
        String normalized = normalize(text);
        String question =
                "are you (?:legally )?authorized to work in (?:the )?(?:united states|canada|united kingdom|us|usa|uk)";
        String notice =
                " you will be required to provide proof of your identity and employment eligibility if you are hired";
        if (normalized.matches(question + "(?:" + notice + ")?")) {
            return normalized
                    .replaceFirst(notice + "$", "")
                    .replaceFirst("^are you legally authorized", "are you authorized");
        }
        return normalized;
    }

    /** Local factual input only. This does not establish the employer's choices or control support. */
    static boolean factualBoolean(String text) {
        String normalized = normalize(text);
        if (ageThreshold(text).isPresent() || ResumeWritingQualification.years(text).isPresent()) {
            return true;
        }
        var meaning = new ApplicantFactSemanticResolver().resolve(text, AnswerType.BOOLEAN);
        if (Set.of("work_authorization", "sponsorship_required")
                .contains(Objects.toString(meaning.canonicalKey(), ""))) {
            return true;
        }
        // Bounded Yes/No propositions, not arbitrary questions beginning with “do/have you”.
        return normalized.matches("have you ever been employed by [a-z0-9 ]+")
                        && !normalized.matches(
                                ".*\\b(describe|explain|specify|select|choose|provide|when|where|how|why|list|details|date)\\b.*")
                || normalized.matches(
                        "do you have a bachelor(?: s|s)? degree in [a-z0-9 ]+ or can substitute with [0-9]+ additional years of technical writing experience");
    }

    public static String normalize(String text) {
        return java.text.Normalizer.normalize(
                        Objects.toString(text, ""), java.text.Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim()
                .replaceAll(" +", " ");
    }

    private Mapping ambiguous(String evidence) {
        return new Mapping(null, null, 0, evidence, true);
    }
}
