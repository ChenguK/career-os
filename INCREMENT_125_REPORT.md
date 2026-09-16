# Increment 125 completion report

## Outcome

The authorized Tarro reconstruction ran once. All 16 Capture 1 answers restored, and the exact stored résumé was uploaded once. CareerOS preserved the same headed browser through Human Review and repeated handbacks, but never proved the exact finalization control ready. The user subsequently reported accidentally clicking Submit and using Mark Applied. That manual submission is recorded as `APPLIED / 2026-09-16 / SUBMITTED`; it is not an automated acceptance success.

The user then requested moving to Corporate Tools Application 2517. Its observation uncovered a separate generic form-discovery defect. The search-form false-positive path is fixed and regression-tested, but the custom application validation contract remains unsupported. No Corporate Tools preparation, upload, CAPTCHA interaction, or submission was performed.

## Source and verification

- Starting HEAD: `0b1969c0267c64e71e297bca4c312ff252e6a0fe`.
- Tarro preservation commit: `a85728c` — `fix(preparation): preserve blocked finalization review`, committed before reconstruction.
- Corporate Tools discovery safety commit: `3361a2f` — `fix(observation): exclude search forms and reject custom validation`.
- No push.
- Preservation tests: focused 41/41; full worker 293/293; worker ESLint and TypeScript build passed.
- Backend full suite: 437/437; PostgreSQL 17.10; Flyway V57 validated. No new backend/schema changes.
- Discovery fix: full worker 296/296 (26 files); ESLint and TypeScript build passed.
- Increment-owned whitespace checks passed. Global diff-check has pre-existing trailing whitespace in the unrelated frontend edit, intentionally preserved.
- macOS Chromium verification was requested through escalated execution and approved. Frontend was not modified or retested for these worker-only changes.

## Tarro evidence

| Evidence | Result |
| --- | --- |
| Preparation session/snapshot/approval | 1382 / 1373 / 1333 |
| Execution authorization / approved field plan | 1318 / 1018 |
| Fresh supervised session | 20; `4c24670a-3169-4f55-a3ef-1038c6a08e58` |
| Restoration authorization | 107; consumed; Capture 1; 16 fields |
| Restoration results | 16 `RESTORED` |
| Résumé | Career Material 1, PROFILE, active |
| Original filename | `Chengu Kargbo.Resume 2026.docx` |
| Storage key | `0b56e107-d8e4-46ea-a5f9-a7636a4c8aed` |
| Byte identity | 41,902 bytes; SHA-256 `2e579d8af54317b81ec7ca7e5899296a04015655e58dcacd6e2021e843da6fd5` |
| Upload authorization/result/verification | 181 / 171 / 160 |
| Upload interactions | 1 |
| Machine upload outcome | `PROVIDER_STATE_INDETERMINATE`; provisional material policy used, not falsely relabeled accepted |
| Upload stages | Handle/target confirmed; direct transfer successful; association recognized; exact target-field correlation; no provider errors |
| Required state | Four required captured answer controls plus required résumé; zero invalid required controls in finalization evidence |
| Finalization evidence | 2, 3, 4, 5 |
| Exact finalization identity | `ashby:public-applicant-submit` |
| Control count / visible / enabled | 0 / false / false |
| Interactable / native validity | Not proven / unavailable (no exact control) |
| Classification | `MISSING` |
| Challenge / pending state | Present / false |
| Invalid field IDs | None after reconstruction/handbacks |
| Human Review | Task 86; provider manual action; same live browser preserved untimed |
| Handback | Received multiple times; actual live evidence revalidated; challenge remained detected |
| Controller/badge | Task resolved after user-confirmed manual submission; no next task. Actual badge rendering not independently verified |
| Final supervised state | `CANCELLED`, inactive; browser and exact worker stopped after manual submission |
| Workflow projection | `BLOCKED_PROVIDER_STATE`; not authoritative automated readiness, despite separate manual-completion lifecycle |
| Automated submission | Zero fresh submission authorizations; zero attempt results; CareerOS Submit interactions: zero |
| Capture 1 | One immutable capture, 16 values; unchanged |

## User workflow and deviations

1. One reconstruction started through the normal continuation endpoint.
2. It reached a challenge/finalization blocker and kept the same headed browser open, rather than closing as previous increments had.
3. The user clicked Hand Back and saw “Application changes are still being saved; the Human Review task remains open.” Commands were received and acknowledged; this was an unresolved provider-state loop, not proof of a pending database save. The frontend's generic message was misleading.
4. The user asked whether two unanswered optional referral follow-ups were blocking. Evidence showed zero invalid required controls and a challenge blocker; no evidence tied the blocker to those optional answers.
5. The user requested completing Tarro and moving to Corporate Tools, then clarified they had accidentally clicked Submit and Mark Applied. Manual history records USER `SAVED -> APPLIED` at `2026-09-16 07:14:22.6766+00`; lock history records USER `NOT_SUBMITTED -> SUBMITTED`, reason “User recorded manual application submission.” This does not prove provider success beyond the user's manual attestation.
6. The leftover Tarro browser was closed; its worker required forced termination after graceful termination did not exit. The supported session-state endpoint recorded CANCELLED. The remaining task was resolved based on the user's manual completion, not fabricated provider readiness.
7. Corporate Tools' Indeed-link Session 2354 failed at form opening.
8. The user supplied the official careers page. Its exact remote Software Engineer Apply Now destination was verified, and only Job 2521's URL was updated through the existing API.
9. An approval-system usage-limit rejection prevented the first update/retry command from running. After explicit user approval, health checks passed and the command ran.
10. Linked Session 2355 persisted Snapshot 2345, fingerprint `c8b40f7ca31718ec02364d3d80966f8c6daad9868a64505a7b98ab921250563f`. It contained only `id:toolbox-search-form-input`, not the application. It must NOT be used for preparation.
11. Full rendered read-only inspection showed asynchronous application loading, 16 base fields, PDF cover letter rather than résumé, company-specific narratives, optional links/projects, eligibility questions, reCAPTCHA, and Submit. Requiredness was not inferred from accessibility labels.
12. The generic observer now excludes semantic search/GET forms, waits for a visible non-search form, rejects ambiguity, and rejects `novalidate` custom validation without an explicit provider contract. Historical Snapshot 2345 was preserved; Session 2355 was cancelled without preparation.
13. Exactly one fresh post-fix observation, Session 2356 linked to 2355, ended FAILED without a snapshot. The durable failure message is generic; live persistence does not expose the underlying custom-validation exception. No retry followed.

## Explicit answers A–Y

| Question | Answer |
| --- | --- |
| A: All 16 restored/verified? | Yes, 16 RESTORED; no restoration failure projected |
| B: Exact stored résumé? | Yes; bytes, filename, digest and material identity verified |
| C: Finalization controls after reconstruction? | Zero recognized exact controls |
| D/E/F/G: Unique, visible, enabled, interactable? | No / false / false / not proven |
| H: Natively valid? | Not established; evidence nullable because exact finalization form/control unavailable |
| I: Provider blocker? | MISSING exact finalization control with challenge present |
| J: Restoration failure? | No evidence of one; 16 RESTORED |
| K: Conditional requiredness? | No evidence; zero invalid required controls |
| L: Human input required? | Yes, provider verification challenge |
| M: Same browser preserved/focused? | Preserved and user interacted; independent focus-event proof unavailable |
| N: Are You There appeared? | Not independently verified; Human Review panel/task was used |
| O: Handback revalidated actual state? | Yes; fresh immutable evidence 3–5 |
| P: Control ready after Human Review? | No, never proved by CareerOS |
| Q: Genuinely READY_FOR_SUBMISSION? | No automated readiness proof; manually submitted instead |
| R: Capture changed? | No |
| S: More than one Tarro reconstruction? | No |
| T: More than one Tarro upload interaction? | No |
| U: Any fresh submission authorization? | No |
| V: CareerOS clicked Submit? | No; user explicitly reported clicking it manually |
| W: Tarro remained unsubmitted? | NO—user manually submitted and marked Applied; expected outcome superseded by user action |
| X: Apps 410/8 untouched? | No provider contact or mutations by this work; protected persisted states unchanged |
| Y: Smallest next boundary? | No further Tarro provider contact. Corporate Tools needs explicit custom-form identity/requiredness/option metadata observation support before any preparation |

## Final safety/runtime state

- Tarro 1362: APPLIED, date 2026-09-16, SUBMITTED, manual USER history; no further contact.
- Application 410: APPLIED, date 2026-09-02, SUBMITTED; unchanged.
- Application 8: SAVED, date null, NOT_SUBMITTED; unchanged.
- Corporate Tools 2517: SAVED, date null, NOT_SUBMITTED; no selected résumé, authorities, preparation execution, uploads or Submit actions in this work.
- Backend: PID 13191, port 8080, actuator UP.
- Frontend: PID 63316, port 5174, HTTP reachable.
- PostgreSQL: healthy container `0d47a92f8988`, `career-os-postgres`, PostgreSQL 17.10, Flyway V57.
- No active supervised provider session intentionally retained after Tarro manual completion; read-only Corporate browser inspection was not a preparation handoff.
- Working tree before report: only pre-existing unrelated `frontend/src/features/applications/pages/HumanReviewControllerPage.tsx` edit. This report is increment-owned documentation.
- Nonblocking follow-ups: misleading “still saving” message for unresolved finalization; manual-submit lifecycle did not automatically stop the supervised worker/resolve its task; durable generic failure omitted specific unsupported-validation code. Recorded, not broadened into unrelated UI/runtime rewrites.

## Completion boundary

Increment 125's authorized Tarro run is complete, with a manual-submission exception, not provider-readiness acceptance. The Corporate Tools extension is safely blocked after the discovery safety fix. Do not fabricate required controls from its historical search-only snapshot, weaken custom validation, upload DOCX to a PDF-only cover-letter control, automate CAPTCHA, or submit. The next implementation should define and test the Corporate Tools custom observation contract, then separately authorize one fresh read-only observation.
