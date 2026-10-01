# Increment 154 — Normal preparation and batch acceptance

Acceptance date: October 1, 2026. All transition times below are UTC.

Continuation: the initial-run evidence below is historical. See [guided acceptance continuation](increment-154-guided-acceptance-continuation.md) for the subsequent saved answers, canonical fact resolution, numeric clarification, context acquisition and current boundary.

## Outcome

The initial-unprepared-application regression is repaired and proved live. CareerOS routed Application 9354 into a preparation-permission task, accepted the user's approval through CareerOS, claimed the same batch item, created its own preparation session, observed the Ashby form, and paused for actual applicant input. Codex did not approve preparation, answer questions, upload materials, directly invoke application processing, or submit.

This is **not a completed writing-quality acceptance**. No substantive answer or cover letter was generated. CareerOS's generation assessment reports `MISSING_AUTHORITATIVE_JOB_DESCRIPTION`; there is no persisted job-context observation. The current boundary is four unanswered required questions plus a required resume material. The absence of output must not be mistaken for successful writing evaluation.

## 1. Existing single-application lifecycle

1. A saved application starts with automation `NOT_APPROVED`. The ordinary editor offers preparation approval through `ApplicationAutomationService.approvePrep`; this user permission permits preparation, not submission.
2. `ApplicationPreparationService.initialize` requires that permission, a valid target URL, and application locking. It creates a form target and preparation session. It does not grant field-fill, upload, or submission authority.
3. The normal worker's initial preparation run opens the provider under observation capability, discovers the application form, collects controls/material requirements, persists a snapshot, and closes its observation browser. Observations, question mapping, and trusted-value readiness determine the next local work.
4. `ApplicationPreparationWorkflowService`, `AtsPreparationPlanService`, and the existing authority services reconstruct requirements from durable evidence. Verified profile/resume information and explicitly approved reusable answers may support preparation. Unknown applicant facts remain user-owned. Human responses are saved through the existing workflow, not invented by the batch.
5. Narrative generation is a separate normal service/API with policy and evidence gates. The UI can generate, edit, approve, reject, or skip eligible narrative drafts. Generated cover letters use the existing material-generation system; the writing workspace supports user editing, explicit use of samples, document generation, checks, and artifact selection.
6. `PreparationApprovalService` freezes the current plan, snapshot, values, and material identities under a plan hash. User acknowledgement and current readiness are required. This frozen-plan approval is distinct from the initial permission to inspect/prepare.
7. Provider field preparation requires its separate execution authority; material uploads retain their separate authorization and verification contracts. Final review reconstructs intended/prepared values and material outcomes. Submission requires separate explicit authority and is never inferred from batch membership.

The normal single-application UI invokes these existing services. Batch processing invokes `ProductionApplicationWorkflow`, which initializes and runs the same preparation worker; it does not contain a second writing/preparation implementation.

## 2. Original batch failure and architectural repair

Previously `ApplicationBatchService.claimNext` treated `NOT_APPROVED` as terminal `BLOCKED/PREPARATION_NOT_APPROVED` before claiming the application. This converted an ordinary prerequisite into completed batch work. The processor launcher itself was already repaired in baseline commit `dd07b07dbac0345de17a85ef81f777de30ea09b5` and was not reimplemented.

Changes:

- Preview now considers an unapproved application eligible with likely human review.
- Claiming routes it to `WAITING_FOR_HUMAN/REVIEW`, result `PREPARATION_APPROVAL_REQUIRED`, without claiming or opening the provider.
- A deduplicated typed `PREPARATION_APPROVAL` task uses the existing review queue. Its UI calls the existing user preparation-approval API and resumes the batch.
- Resume reconstructs current authority, resolves that permission task, and requeues the same item for an ordinary bounded claim. It does not fabricate authority.
- Pending human work and readiness are not completion: `completedAt` is null for `WAITING_FOR_HUMAN` and `READY_FOR_SUBMISSION`. Normal reconciliation can clear stale completion timestamps on those nonterminal items without rewriting terminal history.
- Final-review artifact loading is limited to actual `FINAL_REVIEW` tasks, avoiding an invalid final-review request at the initial permission boundary.
- Live acceptance exposed a second generic defect: `HumanReviewService.reconcileQueue` appended to the immutable list returned by its active-task filter. It now copies into a mutable list. Once concrete workflow questions are projected, their generic null-control placeholder is resolved; task creation remains inside the normal reconciliation service.
- A subsequent live check exposed an expected missing-job-context error poisoning the Needs You transaction: question assistance caught the generation exception after the inner transactional service had marked rollback-only. Question assistance now checks current job-context availability before attempting generation. Missing context offers no suggestion and does not block truthful local applicant input.

Existing durable concepts distinguish unstarted preparation, running work, human inputs, frozen-plan readiness, execution authority, final review, submission authority, real terminal failures, and completion. No parallel batch-only preparation state machine or authority shortcut was added.

## 3. Historical evidence preserved

Batch 105 was terminal and could not be legitimately resumed through the normal paused-batch contract. It remains `COMPLETED`; item 209 remains `BLOCKED/PREPARATION_NOT_APPROVED`, with null `started_at` and no `ITEM_STARTED` event. Processor run 2 completed with exit 0. It was not deleted or rewritten.

Application 2517 was not reopened or changed. New Batch 108 was created through the normal API with Application 9354, as explicitly authorized by Part 3 of the increment.

## 4. Live durable transitions

| Time | Durable event/state |
| --- | --- |
| 11:59:11.930636 | Batch 108 created; item 214 queued for Application 9354 |
| 12:00:30.452200 | Batch started; normal durable processor run 3 launched |
| 12:00:31.831712 | Item waiting for preparation approval; task 769 created |
| 12:00:31.837106 | Batch paused at the permission boundary |
| 12:02:58.361146 | User preparation permission recorded by CareerOS (`approvedForPrepAt`) |
| 12:02:58.434392 | Batch resumed through the new CareerOS UI |
| 12:02:58.471452 | Same item requeued after permission reconstruction |
| 12:02:59.409814 | Normal worker claimed item 214; `ITEM_STARTED` persisted |
| 12:02:59.536154 | Preparation session 10014 initialized |
| 12:02:59.662138 | Worker opening the provider form |
| 12:03:03.910566 | Worker collecting observed requirements |
| 12:03:04.350936 | Snapshot 7572 captured |
| 12:03:04.362659 | Session `WAITING_FOR_USER`, checkpoint `questions-reviewed` |
| 12:03:04.677129 | Item `WAITING_FOR_HUMAN/QUESTION`, `QUESTION_HUMAN_REVIEW_REQUIRED` |
| 12:03:04.682840 | Batch paused for applicant questions |

Form target: 10667. Snapshot fingerprint: `2f5bde97370a0b8661d77e967c8ef91a68ad594dc8b25a95abfab9de292edb1d`.

Processor run 3: PID 44081, 12:00:30.648549–12:00:32.034070, completed exit 0. Processor run 4: PID 45877, 12:02:58.497819–12:03:04.971141, completed exit 0. Neither is actively processing now. A paused human boundary is not a stuck queued application.

Application remains `SAVED`, application date null, automation `NEEDS_ANSWERS`, submission mode `PREPARE_ONLY`. The ordinary workflow reports `WAITING_FOR_USER_INPUT`: 14 requirements, 3 ready, 4 needing input, 1 waiting material. Batch progress's existing `processed` counter counts encountered boundaries; it does not mean the application completed. Completed/submitted counts remain zero.

After restart, normal Batch 108 reconciliation retained `PAUSED/WAITING_FOR_HUMAN` and cleared item 214's stale completion timestamp to null. Normal human-review reconciliation resolved generic task 780 and projected tasks 793–796, bound to Batch 108 and session 10014. Earlier failed packet transactions consumed sequence numbers but did not persist extra question tasks.

Final live verification after the missing-context fix: the normal Needs You packet returns `WAITING_FOR_USER_INPUT`, four typed questions, no suggestions, null preparation approval, and `errors=[]`. The controller visibly renders “Turquoise Health needs 4 things from you,” four editable answer controls, verified applicant source excerpts, and Save & Continue / Save for Later. It was left open for the user. No answer was entered by Codex. Source excerpts are from Career Material 1, extraction 2, schema 1.1; these are reference support, not generated-answer evidence selection or style-sample ranking.

## 5. Questions and detected requirements

Required unresolved questions, exactly as returned by CareerOS:

| Question | Observed answer type | Requirement identity |
| --- | --- | --- |
| Phone | TEXT | `phone` |
| LinkedIn Profile | TEXT | `question_8004972006` |
| Which frontend frameworks do you have the most experience with? | TEXT | `f045bc6c-ca31-40e5-befa-c2553e629010` |
| How many years of experience do you have working with Python? | NUMBER | `75f8f5ff-8a16-4a77-90d1-5d55a7a5fda4` |

Other questions appear in the workflow's optional requests: Preferred First Name; Pronouns; production frontend-architecture ownership; legal US work authorization; future sponsorship; and confidentiality/noncompetition/nonsolicitation agreements. These are reported as CareerOS classified them, not independently validated as optional against employer intent. All current human requests disallow reusable scope. Codex supplied none of these answers.

The observed employer requests a required Resume and an optional Cover Letter. Observed accepted file types include PDF, Word, ODT, RTF, text/Markdown, and media types. Required material readiness is not proof of an upload.

CareerOS discovered form-level requiredness and answer types, but did not persist the complete job description or bounded job context. Therefore no hidden constraints, hard-versus-preferred job qualification assessment, employer instructions, or comprehensive job-analysis success can be claimed. The stored job is Turquoise Health, Software Engineer II, Frontend-leaning; the application URL is the Ashby posting. Stored job description and notes were absent.

## 6. Exact writing output and provenance

Generated substantive application answers: **none** (API returns `[]`; durable count 0). Consequently there is no generated text to quote, no selected answer evidence, no inferred claim to evaluate, no selected style sample, no sample-ranking rationale, no empirical length result, and no post-generation edits. Codex did not replace missing CareerOS output.

Generation assessment: `eligible=false`, blockers `[MISSING_AUTHORITATIVE_JOB_DESCRIPTION]`, job-description hash null. Verified profile/resume authority hashes are present; their availability does not prove evidence selection for a nonexistent draft.

Code audit distinguishes available architecture from acceptance evidence:

- Narrative generation uses deterministic intent-based templates and trusted context; it is not a demonstrated human-style synthesis system. Templates use selected skills/employment/project facts, while values answers require user rationale.
- Generation context uses verified profile, trusted structured resume extraction, approved reusable answers, and cover-letter instructions. Its bounded job parser is heading/bullet/known-technology based. It is not a demonstrated complete hidden-constraint reader or hard/preferred classifier.
- Prior approved writing samples are available in the writing workspace for explicit user selection/copy. Automatic ranked retrieval and selection of a prior user-authored style sample are not wired into narrative or cover-letter generation in the audited path.
- Existing narrative and material review/approval surfaces keep drafts reviewable. This live run has not exercised substantive-writing review because no draft exists.

These are remaining product-quality gaps, not passing writing assertions.

## 7. Cover-letter acceptance

Employer requested: optional Cover Letter field observed (material requirement 944). CareerOS decision to generate: **no generation decision/output recorded**. Cover-letter need/usefulness beyond optional availability was not established without authoritative job context.

Generated text/document/style sample/project selection: none. Application-specific materials count is zero; writing-content count is zero. No letter was edited or uploaded.

The existing generator composes deterministic resume-backed content, caps it at 350 words, and renders DOCX with Aptos 11 and one-inch margins plus identity/contact header; PDF rendering exists. It favors matching skills, employment achievements, and a project. Those are code capabilities, not evidence that any of them ran for Application 9354. Employer-specific structural compliance and credible human voice remain untested.

## 8. Provider interactions and safety evidence

CareerOS's ordinary worker performed read-only Ashby navigation, form discovery, and observation after the user granted initial preparation permission. It did not populate provider answers, upload materials, retain a supervised browser, finalize, or submit.

Application 9354 durable counts at this boundary:

| Evidence | Count |
| --- | ---: |
| Preparation sessions | 1 |
| Job-context observations | 0 |
| Generated application responses | 0 |
| Writing contents | 0 |
| Application-specific career materials | 0 |
| Supervised browser sessions | 0 |
| Frozen preparation approvals | 0 |
| Preparation execution authorizations | 0 |
| Material upload authorizations/results | 0 / 0 |
| Submission authorizations/results | 0 / 0 |

Initial preparation permission is not a frozen-plan approval or submission authority. No submission occurred.

## 9. Regression coverage and limits

New integration regression proves an initially unapproved item waits rather than terminates, has no completion timestamp, pauses the batch, and—after independently supplied current permission—resolves its task, requeues, and receives a fresh normal claim. Domain coverage distinguishes waiting/readiness from terminal completion timestamps. Frontend coverage ensures the preparation-permission panel does not invoke final review. Human-review regression uses an immutable active queue and verifies exact question projection with batch identity preserved and the placeholder resolved.

An additional question-assistance regression verifies missing job context returns insufficient-context/no suggestion without invoking the throwing generation builder inside packet reconciliation.

Existing tests cover pause/resume/cancel, bounded claims, stale-claim clearing, duplicate membership/running-application database constraints, durable processor launch, and authority boundaries. Worker coordinator fixtures prove sequential mixed-provider processing, continuation after human outcomes, and bounded failure isolation. Processor idempotency/startup reconciliation remains in the existing implementation; this increment does not independently prove those paths with a live restart/concurrency experiment. The complete worker suite also passed. This live acceptance contains one item: it does not prove a real multi-item run, crash restart, or concurrent-processor scenario end-to-end. No broader live claim is made.

## 10. Verification

Required runtimes: Java 21 and Node 20.20.2.

- Focused final regression plus isolation of `ObservationDiagnosticHttpPostgresTest`: 20 tests passed, no skips/errors/failures.
- Full backend after the primary change: 653 tests, 0 failures, 0 errors, 1 skipped; after queue reconciliation fix: 654 tests passed with 1 skipped. Final full suite after the missing-context correction: **655 tests, 0 failures, 0 errors, 1 skipped**, BUILD SUCCESS.
- Full worker: 35 files, 437 tests passed; lint and TypeScript build passed.
- Full frontend: 34 files, 164 tests passed; lint and production build passed.
- Flyway validated 90 migrations; schema version 90, no new migration required.
- `git diff --check` passed.

Earlier broad-run failures are disclosed: simultaneous backend compilation replaced test classes, producing missing-class failures; a sequential rerun under inherited Node 16 failed six worker-runtime diagnostic tests. Sequential Java 21/Node 20 reruns passed, including the isolated diagnostic class. The initial worker run hit macOS Chromium sandbox launch restrictions (11 failing suites, 208 passing tests, 229 skipped); the approved unsandboxed full rerun passed all 437. The first new frontend regression retained stale mock calls; clearing mocks fixed it and the full suite passed. The live immutable-list 500 rolled back; it did not leave extra question tasks.

## 11. Repository and next user action

Baseline HEAD: `dd07b07dbac0345de17a85ef81f777de30ea09b5`. Implementation files are in batch orchestration, human review, and the preparation-permission UI, with corresponding regression tests. The final commit identifier is supplied with the delivery message to avoid a self-referential hash in this committed report.

Open Application 9354's normal Needs You controller and provide the four truthful applicant answers. Do not submit. A required resume and missing authoritative job description remain separate preparation/writing prerequisites; answering the questions is not a promise that a letter or provider execution becomes ready. Further writing acceptance must use CareerOS's own job-context and writing workflow, with genuine user decisions and separate authorities retained.
