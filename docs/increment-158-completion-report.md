Increment 158 completion report — October 14, 2026

Save & Continue called the local Needs You packet endpoint at the provider-upload boundary. Preparation approval was already current and no local tasks remained, so finalization returned without another transition. The controller refreshed the same packet; its generic Saving… feedback did not expose the separate upload boundary. The controller also retained local-work routing after later provider tasks appeared. The completion pass routes upload, processing, and recovery to their dedicated action, rejects a stale local Save & Continue request with a visible explanation, and selects new provider tasks from authoritative state.

The execution mismatch came from two separate facts: local preparation was approved, while provider preparation had not been executed. Session 10014 remained WAITING_FOR_USER/PREPARING_FIELDS and automation retained NEEDS_ANSWERS/UNKNOWN from the original observation. Upload eligibility required execution evidence and could not be satisfied by local approval alone. The new coordinator validates the approved canonical plan and exact observed provider identity. Only after explicit applicant permission does it use authoritativePreparationReady and the existing scoped preparation contract. It does not directly force session statuses or regenerate answers or writing.

ProviderUploadOperationService records an application-locked, durable operation with a unique application/scope hash. The scope binds application, employer, exact destination/form identity, approval, approved plan and snapshot, document identities, filenames, lengths and hashes, and owning tasks/batches. Its permitted action includes restoring approved answers and uploading the disclosed documents. Database constraints prohibit submission authority. Dispatch occurs after commit, uses a single state claim, and launches the existing supervised worker. File transfer, byte capabilities, upload interaction limits, result records and provider verification remain in the established services.

The observed provider is ASHBY. Existing Ashby adapter capabilities support field preparation, deterministic file controls, and upload verification. Provider resolution uses the policy registry and observed form identity; the orchestration remains shared with the other registered provider policies. Before restoration and each upload, the worker validates the current question and material surface. It checks wording, types and choices for required questions and optional questions whose approved answers it restores, plus current file-format acceptance. Unsupported or ambiguous capabilities remain explicit blockers. Live employer behavior is pending the applicant's personal acceptance; automated verification used isolated fixtures.

Repeated consent requests return the recorded operation without relaunching. States distinguish AUTHORIZED, DISPATCHED, RUNNING, UPLOAD_ATTEMPTED, CONFIRMED, FAILED and INDETERMINATE. Confirmation requires provider evidence for every disclosed document. Unknown outcomes prevent replay. Retry starting is available only for an unacknowledged, unbegun, unexpired operation with unchanged scope. Expiry projects an indeterminate result and prevents another worker claim. Selected documents are protected from replacement during active or uncertain operations. Confirmed uploads resolve the original authority tasks; batch handoff occurs only after the next provider task has a ready return channel, with an idempotent handoff checkpoint. Submission stays separately authorized.

The controller shows the exact employer, destination and selected files, explains approved-answer restoration, and offers Upload Documents & Continue only with backend executable readiness. Processing, request uncertainty, provider failure and reconciliation remain visible. It preserves Save for Later and stays open for unresolved decisions. Completed local work no longer forces later provider tasks into the local-answer panel.

Résumé presentation emphasizes the selected Ready document. Download is immediately available; Change résumé and Add a new résumé are secondary disclosures. Applicant-facing format text says PDF or DOCX, up to 5 MB in CareerOS, with employer restrictions checked before upload. Raw provider metadata remains internal. Tracker links and row action icons share the Position Links color token. The caret and Edit, Mark Applied and Delete controls are borderless, retain labels/focus behavior, and preserve deletion confirmation.

Verification:
- Frontend: 288 tests passed across 50 files; lint and production build passed.
- Worker: 447 tests passed across 36 files. After the optional-question protection change, 62 focused tests passed across four files; final lint and TypeScript build passed.
- Backend: 66 focused tests passed, including 13 PostgreSQL operation fixtures. Final replacement/archive/batch regression run: 27 passed, including 14 operation fixtures.
- Flyway: 103 migrations validated; schema 103 is current.
- git diff --check: passed.
- Initial restricted runs could not launch Chromium or connect to PostgreSQL. They were rerun with local access. Two frontend timeouts passed on a run with fewer workers. An overlapping Maven build invalidated compiled output; sequential backend verification passed. A nullable provider-material type compile error was corrected.

Migrations V102 and V103 add the operation ledger, per-file operation lineage, and durable handoff checkpoint. No new migrations were needed on resumption; the local database was already at 103.

Read-only live acceptance verified application 9354 SAVED, résumé 1139 (Chengu Kargbo.Resume 2026.docx, 41,987 bytes), approval 6590, selected PDF artifact 39/material 923, and unselected DOCX artifact 40/material 924. Approved Revision 16, document records, approval, Applicant Knowledge and inference fingerprints matched before/after. Application 2517 remained APPLIED. Batch 108 remains PAUSED and item 214 WAITING_FOR_HUMAN; task 884 is PENDING. Session 10014 and automation remain at their pre-consent boundary. There are zero live upload operations, upload authorizations/results, and submission authorizations/results for 9354. No employer upload, submission, writing regeneration or applicant action replay was performed.

The updated live readiness response returns ASHBY, canAuthorize=true, no blockers, exact verified documents and source task 884/batch 108. Browser inspection confirmed the enabled Upload Documents & Continue action. The local backend was refreshed to load this code and remains running. The temporary controller tab is retained for applicant review.

Human acceptance:
1. Open the Turquoise Health Needs You controller for application 9354/task 884.
2. Review Ashby's destination address, résumé 1139 and the selected cover-letter PDF, plus the approved-answer restoration disclosure.
3. Personally click Upload Documents & Continue once.
4. Observe Processing… and the authoritative next provider decision. Keep the provider browser open for any challenge or final review.
5. If the result is uncertain, use Check upload readiness again and reconcile; do not repeat the upload. Final submission requires its separate permission.

There is no current readiness blocker. Actual employer acceptance is intentionally left to the applicant. No new increment was started. Commit and working-tree status are reported in the final chat response; nothing is pushed. The pre-existing .gitignore change is excluded from the implementation commit.

Files changed:
- backend/src/main/java/com/chengukargbo/careeros/applications/lock/ApplicationLockGuard.java
- backend/src/main/java/com/chengukargbo/careeros/humanreview/HumanReviewService.java
- backend/src/main/java/com/chengukargbo/careeros/humanreview/NeedsYouPacketService.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/AshbyMaterialUploadProviderPolicy.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/MaterialUploadAuthorization.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/MaterialUploadAuthorizationService.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/MaterialUploadProviderPolicyRegistry.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/MaterialUploadProviderVerificationService.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/PreparationNextBoundaryService.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/ProviderUploadReadinessService.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/ResumeUploadAuthorizationDtos.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/ResumeUploadExecutionService.java
- backend/src/main/java/com/chengukargbo/careeros/preparation/SupervisedPreparationContinuationService.java
- backend/src/main/java/com/chengukargbo/careeros/writing/ApplicationCoverLetterSelectionService.java
- backend/src/test/java/com/chengukargbo/careeros/humanreview/NeedsYouPacketServiceTest.java
- backend/src/test/java/com/chengukargbo/careeros/preparation/ProviderUploadReadinessServiceTest.java
- careeros-worker/src/ApprovedFieldExecutionIdentity.ts
- careeros-worker/src/backend/CareerOsClient.ts
- careeros-worker/src/continuousSessionWorker.ts
- careeros-worker/src/index.test.ts
- careeros-worker/src/index.ts
- careeros-worker/src/worker.ts
- frontend/src/features/applications/api/applicationsApi.ts
- frontend/src/features/applications/components/ApplicationList.tsx
- frontend/src/features/applications/components/LocalNeedsYouPanel.test.tsx
- frontend/src/features/applications/components/LocalNeedsYouPanel.tsx
- frontend/src/features/applications/components/ProviderUploadDisclosure.test.tsx
- frontend/src/features/applications/components/ProviderUploadDisclosure.tsx
- frontend/src/features/applications/components/ResumeSelection.test.tsx
- frontend/src/features/applications/components/ResumeSelection.tsx
- frontend/src/features/applications/pages/HumanReviewControllerPage.test.tsx
- frontend/src/features/applications/pages/HumanReviewControllerPage.tsx
- frontend/src/index.css
- backend/src/main/java/com/chengukargbo/careeros/preparation/ProviderUploadOperationService.java
- backend/src/main/resources/db/migration/V102__provider_upload_operations.sql
- backend/src/main/resources/db/migration/V103__provider_upload_handoff_checkpoint.sql
- backend/src/test/java/com/chengukargbo/careeros/preparation/ProviderUploadOperationPostgresTest.java
- careeros-worker/src/ScopedUploadSurface.test.ts

- docs/increment-158-completion-report.md
