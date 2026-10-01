# Increment 154 — Guided questions and canonical applicant facts

Continuation date: October 1, 2026. Increment 155 was not started. This supplements, rather than replaces, the historical evidence in `increment-154-acceptance-report.md`.

## Outcome and scope

The generic controller, applicant-fact resolution, numeric-readiness and authoritative-context paths have been repaired. The same Application 9354 and Batch 108 were retained. Codex did not save applicant answers, inject a job description, directly process the application, grant provider execution/submission authority, upload materials, or submit.

The user saved all four original answers through CareerOS at 15:35–15:36 UTC. Those approved values and timestamps were preserved. The numeric Python question was incorrectly considered ready despite containing prose; normal reconciliation now requests a numeric clarification instead of inventing a duration. This is a legitimate remaining human boundary, not permission for Codex to supply a number.

The full live loop is not yet complete: the final corrected numeric answer has not been saved by the user, so automatic continuation after that answer is regression-tested, not yet live-proved. Do not close Increment 154 as a successful full writing-quality acceptance.

## Root causes

1. Provider labels were not consistently resolved to canonical applicant identities. A known phone number or LinkedIn URL could become an unnecessary applicant question.
2. Source support returned broad employment/project lists in fixed résumé order. Verification alone was being confused with question relevance.
3. NUMBER controls accepted narrative text, both during save and during reconstruction of readiness from approved answers.
4. The local controller displayed multiple questions and did not reliably retain the completion/continuation view after task resolution. Its final local save did not continue the owning batch automatically.
5. Import persistence accepts the supplied job-description column, including an absent value. Form observation captures controls, not the complete posting. Preparation/writing had no normal official-source acquisition bridge for an imported posting URL with no description. This is a retrieval/orchestration gap, not proof that import discarded supplied text.
6. Live validation of the new retrieval bridge exposed a detached lazy job relationship. With `spring.jpa.open-in-view=false`, reading the URL after the repository transaction failed and was misleadingly reported as an invalid URL. An explicit job-fetch repository query repairs that read boundary; PostgreSQL regression coverage clears the persistence context before accessing the fetched job.
7. Batch pause previously cleared the user-pause flag at the safe boundary. Automatic continuation must distinguish an expected human-work pause from a deliberate user pause; the flag now survives until explicit resume.

## Architecture changed

- `ApplicantFactSemanticResolver` separates canonical identity/key from provider external identity and wording. A conservative token grammar maps compatible TEXT controls with deterministic confidence/evidence. Composite wording, extra meaning, incompatible controls and judgments fail to human review. FIRST_NAME, LAST_NAME, FULL_NAME, EMAIL, PHONE, LINKEDIN_URL, GITHUB_URL, PORTFOLIO_URL, CITY and STATE_REGION are supported.
- `PreparationAuthorityService` compares verified profile and eligible approved reusable authority. Conflicting distinct values fail closed. Exact application-approved answers keep their existing precedence and are not rewritten.
- `AtsPreparationPlanService` consults semantic identity before creating unresolved local work, and validates numeric execution values independently of the answer's APPROVED status.
- `/api/applications/{id}/preparation/applicant-facts` exposes external ID, employer label, canonical identity/key, confidence, mapping evidence, authority source/value and human-confirmation requirement.
- `ApplicantEvidenceRetriever` selects positive-relevance source records and retains original source lines, material digest, extraction ID and schema. Ordinary question support no longer falls back to the whole résumé. Employer-policy source-only restrictions remain intact.
- `LocalNeedsYouPanel` presents one step, progress, editable supported suggestions, missing-fact explanations and provenance. Each draft is independently keyed by requirement ID. Save & Continue saves only the current step through the existing preparation workflow. Local questions have no Start/presence/readiness browser actions. Numeric clarification shows the previous saved narrative read-only, separately from the numeric input.
- `LocalAnswerBatchContinuationService` resumes and launches only owning PAUSED batches without an explicit pause request. It does not process the application directly or authorize submission.
- `OfficialJobPostingSource` is the provider-neutral acquisition interface. Its Ashby adapter uses the documented public job-board API, fixed trusted HTTPS hosts, no redirects, bounded response size/time, and exact posting-identity matching. No applicant information or credentials are sent. Other providers fail explicitly rather than inventing context.
- Preparation and normal Needs You reconciliation invoke `JobContextAcquisitionService`. Flyway V91 preserves official source URL, posting URL, title, full source text and fingerprint alongside bounded generation context.
- `QuestionAssistanceDraftService` stores the first generated suggestion packet immutably by task. User edits/approved answers remain separate. Missing duration evidence produces no numeric suggestion.

Ashby's public acquisition contract is documented in [its official public job-posting API documentation](https://developers.ashbyhq.com/docs/public-job-posting-api).

## Canonical mappings demonstrated against existing data

The live product endpoint returned:

| Employer label / external identity | Canonical identity | Authority | Confidence | Human confirmation |
| --- | --- | --- | --- | --- |
| Name / `_systemfield_name` | FULL_NAME | DERIVED_VERIFIED_VALUE | 1.0 | No |
| Email / `_systemfield_email` | EMAIL | VERIFIED_APPLICANT_PROFILE | 1.0 | No |
| Phone / `phone` | PHONE | VERIFIED_APPLICANT_PROFILE | 1.0 | No |
| LinkedIn Profile / `question_8004972006` | LINKEDIN_URL | VERIFIED_APPLICANT_PROFILE | 1.0 | No |

Both requested contact values exist in the current verified profile. Their historical application answers remain approved and unchanged. A regression test proves an observed phone/LinkedIn pair becomes READY from profile authority without copied application answers. Equivalent labels including LinkedIn, LinkedIn URL, LinkedIn Profile, profile link and website address share the same canonical identity.

## Four-question re-evaluation

| Question | Current disposition | Reason |
| --- | --- | --- |
| Phone | No human work | Unambiguous PHONE mapping and verified profile value |
| LinkedIn Profile | No human work | Unambiguous LINKEDIN_URL mapping and verified profile value |
| Which frontend frameworks do you have the most experience with? | User-approved answer retained | Judgment/writing question; user already approved an answer. Verified frameworks do not establish a ranking of experience. |
| How many years of experience do you have working with Python? | Numeric clarification required | Approved prose is not a NUMBER. Learning six years ago plus intermittent use does not establish six years of professional Python experience. |

The recomputed packet contains only Python task 818. Progress is Question 2 of 2, with one substantive question saved; contact tasks are excluded from genuine-question progress. The previous Python task 796 remains RESOLVED as historical evidence. Task 818 is the new clarification, not a silent reopening or mutation of the saved answer.

Python support now surfaces the Working Actor OS project (FastAPI), Python/FastAPI skill records and their original source ranges. It does not lead with Standardized Patient employment. Framework retrieval is tested against relevant React/TypeScript project and skill evidence with unrelated employment excluded.

## Cross-answer contamination investigation

Durable `application_questions` rows 4565 and 4567 have distinct external question keys and separately saved answers. The Python answer is exactly:

> I first learned Python during my software development bootcamp about six years ago and have continued using it on and off since then, including for backend development and personal projects. My experience has included building APIs with FastAPI, working with application logic and data, and using Python as part of larger full-stack projects.

It does not contain a LinkedIn URL. The URL is stored only in the separate LinkedIn answer. No durable cross-answer contamination was found, and no saved value was repaired or silently truncated. The original captured-text concatenation's precise origin is not proven: the original browser tab could not be inspected because its browser connection timed out. A fresh controller inspection and an independently keyed answer-state regression are additional checks, not retrospective proof of that original capture mechanism.

## Live context, writing and final states

The original stored job-description field was null; there were zero context observations and no generated writing before this continuation. Existing user-authored framework/Python answers are not CareerOS-generated writing.

### Authoritative job context

CareerOS normal reconciliation persisted observation 2 at `2026-10-01T16:52:06.310355Z`:

- Source: `https://api.ashbyhq.com/posting-api/job-board/turquoise-health`.
- Exact posting: `https://jobs.ashbyhq.com/turquoise-health/1fbc3cd7-fc6a-4b8a-8e73-d2c14f737826`.
- Title: Software Engineer II, Frontend-leaning.
- Full source text: 4,686 characters, preserved and exposed under Authoritative job context in the controller.
- SHA-256: `c3c490ab3b1c33c8ae0a11be445e8c6436cc8df8685b5eb6eba3197a987158ac`.
- Schema: 1.1. The original imported job-description column was not manually changed.
- Normal narrative generation assessment now reports `eligible=true`, `blockers=[]` and that same description hash.

This proves acquisition/persistence and generation eligibility, not comprehensive job analysis. The existing bounded heading/bullet parser currently includes qualification bullets among responsibilities and returns an empty qualification list for this posting. The full official text remains available for inspection; hard/preferred qualification classification is not accepted as correct in this run.

### Exact first CareerOS writing

After context became available, the existing CareerOS question-assistance endpoint was exercised for resolved framework task 795. It generated and immutably preserved first assistance draft 1 at `2026-10-01T16:52:20.072913Z`, separately from the existing application-approved answer. No approved answer was changed or copied into the draft.

Employer question:

> Which frontend frameworks do you have the most experience with?

CareerOS's exact first suggestion:

> My verified experience includes React.

Applicant evidence used: the trusted structured résumé explicitly lists React in project technology records. Product source retrieval exposes DEVCOMMANDS API (lines 32–34), THE WORKING ACTOR OS (28–30), JavaScript frontend work in NEW FAVORITE VIDEO (36–38), and React/TypeScript/JavaScript skill spans. Material 1, extraction 2, schema 1.1, digest `2e579d8af54317b81ec7ca7e5899296a04015655e58dcacd6e2021e843da6fd5`. The writing template's actual claim is limited to the explicit React technology fact; the other retrieved excerpts are review support, not proof of a duration or ranking.

Job-context evidence attached to the draft packet:

- Role: Software Engineer II, Frontend-leaning.
- Company: Turquoise Health.
- Job technologies: React, TypeScript, Python.
- Development of Django-based websites using Python, Postgresql, etc.
- Build frontend data visualization components that enable users to explore and interpret complex healthcare pricing data.

The template requires available authoritative context but does not synthesize these job details into its one-sentence output. This distinction matters: available evidence is not proof that the writer substantively used all of it.

Writing/style source: `CareerOS deterministic framework-evidence template; no style sample selected; experience ranking inference rejected`. No prior user-authored sample was selected. The packet specifically explains that listed frameworks do not establish which has the most experience. Python duration inference is separately rejected, with no generated numeric answer.

Review: this is a grounded but very minimal factual starting point. It does not fully answer the ranking question or demonstrate credible personalized human-style application writing. Writing-quality acceptance is **not passed**. Codex did not polish it after generation. The preserved first packet remains available through CareerOS's task-assistance endpoint and the draft ledger; it is quoted here exactly for evaluation.

The separate narrative-response ledger still contains zero drafts. Do not confuse the new assistance draft with a generated/approved narrative response or with the user's existing approved framework prose.

### Cover letter and material state

No cover-letter artifact or text has been generated for Application 9354. Its generated-cover-letter endpoint returns `400: Generated Cover Letter is unavailable`. The observed employer field is optional and the application's `cover_letter_needed` flag is false, but the current CareerOS instruction policy makes the observed cover-letter requirement effectively required. The normal plan reports `NO_CURRENT_COVER_LETTER_ARTIFACT` / `BLOCKED_AUTHORITY`. Resume material 1 is READY via PROFILE_DEFAULT; it is not the missing material. This corrects the earlier initial report's identification of a required resume-material gap.

Cover-letter generation/review is not accepted as completed. A subsequent normal material boundary still needs to demonstrate it; it must not be hidden by manually injecting an artifact.

### Final durable state

| Entity | State/evidence |
| --- | --- |
| Batch 108 | PAUSED; pause_requested=false; completed_at=null |
| Item 214 | WAITING_FOR_HUMAN / QUESTION; result QUESTION_HUMAN_REVIEW_REQUIRED; completed_at=null |
| Processors | Runs 3 and 4 COMPLETED with exit 0; no active processor; no new processor launched during this continuation |
| Application 9354 | SAVED; application_date=null; cover_letter_needed=false |
| Automation 5694 | NEEDS_ANSWERS; PREPARE_ONLY; approved_to_submit_at=null |
| Preparation | Original session 10014, target 10667 and snapshot 7572 retained |
| Workflow | WAITING_FOR_USER_INPUT; 14 requirements; 6 READY; 1 needs input; 1 waiting material; 6 optional unresolved |
| Genuine Needs You | Python task 818 PENDING; Question 2 of 2, one substantive answer saved |
| Historical questions | Tasks 793–796 remain RESOLVED; all four approved answer timestamps remain unchanged |
| Frozen preparation approvals | 0 |
| Writing | First assistance draft 1 preserved; narrative drafts 0; cover-letter artifacts 0 |
| Submission/provider mutation | No submission authority granted or provider actions performed |

The six optional questions remain optional/unresolved according to the existing observed contract; their employer-requiredness has not been independently accepted as correct. Application 2517 was not advanced. Historical Batch 105 / item 209 were not rewritten to manufacture a passing run.

The fresh controller visibly renders the genuine Python question with a numeric input, specific missing evidence, preserved prior narrative, relevant source excerpts and Save & Continue. No Start button or provider-browser presence machinery is used for this local answer step. The saved narrative displayed in the controller contains no LinkedIn URL, confirming current controller state as well as durable state; the original captured-text mechanism remains unproven.

## Tests and implementation commit

- Final backend suite: **670 tests, 0 failures, 0 errors, 1 skipped**. Run through `scripts/test-backend.sh` with Node 20 and Java 21. Includes PostgreSQL/Flyway validation and the detached official-context repository regression.
- Final frontend suite: **34 files, 168 tests passed**; lint and production build passed after the stable controller-completion fix.
- Numeric narrative rejection verifies no workflow save or task resolution on invalid input.
- Canonical semantic variants, composite/ambiguous/incompatible controls, conflicting authorities, profile-only readiness without copied answers, and numeric readiness reconstruction are covered.
- Guided step advancement, editable first suggestion, completion messaging, material-step retention and cross-question isolation are covered. The LinkedIn-to-Python regression proves the numeric draft begins blank and only its own value is submitted.
- Batch continuation tests verify one normal resume/processor launch per owning batch, terminal-history preservation and durable explicit-user-pause preservation.
- Official-source tests verify exact posting matching and rejection of malicious hosts, credentials, ports and absent/ambiguous postings.
- `git diff --check` passed. Flyway schema is 91.
- Implementation commit: `0161e735d0ef7a62386280dfd5669d2b108f8d85` (`fix: guide local applicant questions and acquire authoritative job context`). The final report-only HEAD is provided in the delivery message.

Initial sandbox-only Mockito attachment failures and a readiness-status regression were encountered during development; neither is present in the final successful suites. The worker was unchanged and was not rerun as a live processing workaround.

## Acceptance limits and next action

Do not submit. Use the CareerOS Needs You controller for Application 9354 to provide the truthful requested Python experience number and press Save & Continue. Do not enter 6 merely because Python was learned six years ago. If the employer's measure is unclear, establish the intended measure before approving a number.

After a valid final answer, CareerOS's normal save/reconciliation resumes the owning batch according to policy. The user should not press Resume simply to complete expected local question work. Any subsequent material, provider-authority or final-review boundary still needs its own truthful handling. No claim is made that automatic continuation, cover-letter generation or finalization has been live-proved before this numeric clarification is completed.
