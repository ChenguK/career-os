# ATS provider architecture

## Source ownership and dependencies

The backend owns canonical state and permission decisions; the worker owns browser
observations and execution within those decisions. React presents persisted progress
and the current backend action. Provider capability and applicant authorization are
independent requirements.

```mermaid
flowchart LR
  UI[Tracker / editor] --> API[Backend lifecycle and authorization]
  API <--> DB[(PostgreSQL records and journals)]
  API --> Worker[Owned worker subprocess]
  Worker --> Shared[Shared browser observation / guarded actions]
  Shared --> Adapter[Provider capabilities where required]
  Worker --> Evidence[Observed results via API]
  Evidence --> DB
  API --> Task[Needs You / existing controller]
  Task --> Worker
```

| Decision or capability | Authoritative implementation |
| --- | --- |
| URL intake and canonical save | `JobUrlIntakeService`, `JobIntakeSessionService`; worker `BrowserJobDiscovery` |
| Job and Application records | `JobOpportunityService`, `ApplicationService` and their repositories; distinct canonical entities |
| Résumé matching and selection | `ResumeRoutingService`, `ApplicationResumeSelectionService` |
| Preparation lifecycle | `ApplicationPreparationService`, `ApplicationPreparationWorkflowService` |
| Approved answers and field plan | `ApprovedAnswerService`, `ApprovedFieldPlanService`, preparation authority services |
| Shared inspection | Worker `BrowserObservation`, `SharedFormObservation`, `providerFormInspectionWorker`; backend observation persistence |
| Browser ownership and lifecycle | `SupervisedBrowserSessionService`, `JobIntakeSessionService`, `OwnedSupervisedWorkerRegistry` |
| Applicant assistance | Existing human-review tasks and controller; readiness and handback retain the owned session |
| Upload execution and evidence | `ResumeUploadExecutionService`, `ProviderUploadOperationService`; adapter upload capabilities |
| Submission authority and execution | `SubmissionService`, `ApplicationExecutionOperationService`; adapter submission capabilities |
| Confirmation | Adapter/browser-visible verification reported to operation journals; a click or USER report alone is not independent confirmation |
| Status and next action | `ApplicationStatusHistoryService`, `PreparationNextBoundaryService`, `ApplicationBatchService.applicantAction` |
| Applicant-facing labels | Frontend `applicationPresentation`; no grant of execution authority |

`ApplicationProgress` polls evidence and invokes existing API actions. Its pure status
presentation shares a module with compact tracker labels, while preserving their different
levels of detail. The controller selects existing panels in explicit routing order.
Neither component defines a competing lifecycle.

`SharedFormObservation` collects ordinary DOM contracts for both Generic HTML and
Greenhouse. Generic HTML still supplies reusable native interactions; provider adapters
retain their own upload and confirmation semantics. `AtsAdapterRegistry` resolves explicit,
legacy and declared native capabilities conservatively. Similar-looking compatibility
paths are not interchangeable permissions.

Retained intake and initial-inspection sessions share the repository's
`countRetainedInspections` query. Each lifecycle service still holds advisory lock `(202, 1)`
across the capacity check and creation in its transaction. Ownership checks, controller
presence and restricted networking remain in their existing services and worker guards.

For setup and isolated verification commands, see the [README](../README.md).

### Start, claim, inspect, execute and report

1. **Applicant Start:** the tracker batch control and individual progress control call
   the existing batch-compatible API. Explicit consent is scoped by the backend to
   approved application data, writing policy and selected materials. A page render,
   a refresh or a manual status update does not grant that authority.
2. **Execution claim:** `ApplicationBatchService.claimNext` locks the ordered items,
   checks whether an application can be claimed, checks preparation permission, and
   issues the existing token/lease. Its private stages preserve this order. An item
   needing assistance or having a terminal blocker does not prevent eligible peers
   from being considered. A claimed item cannot be claimed concurrently.
3. **Dispatch and inspection:** `ApplicationBatchProcessorService` owns process launch;
   the existing worker entry point dispatches the requested scope. Observation records
   form discovery and persistence without authorizing answers, files or submission.
   A visible assistance browser uses `EmployerBrowserLaunch` and the existing controller
   readiness boundary. Shared observation does not depend on a source-specific adapter.
4. **Approved execution:** `PreparationExecutionBoundary` validates the approved execution
   contract and classifies failures by the last evidenced stage. `worker.ts` coordinates
   browser operations and result reporting. Upload and submission still require their
   own verified capabilities and backend action checks. A read-only observation cannot
   be promoted into mutation authority by frontend routing.
5. **Assistance or outcome:** backend tasks and next-boundary actions determine whether
   to pause for Needs You, continue the same owned session, require new consent, or stop.
   The existing controller selects the view; `HumanReviewPanel` presents its backend task
   and finalization boundary. A terminal batch or closed browser cannot clear uncertain
   upload/submission evidence. Applied recording preserves its evidence and date.

Frontend ownership is deliberately local: `ApplicationsPage` owns tracker/editor navigation
and filter criteria. `useTrackerResults` owns the server page response and the shared loading
path for navigation and mutation refreshes; generations prevent late responses from replacing
newer results. The existing last-page repair remains specific to post-mutation refreshes.
`useApplicationBatchQueue` owns batch selection, previews, commands and bounded API polling;
`ApplicationBatchIssues` presents saved batch outcomes
with the current row action. It does not derive routing policy from error prose. The selected
batch is derived from the collection, not held as a second copy. Late polling results from
an old selection are ignored. `applicationPresentation` remains the pure progress mapper,
and backend boundary/action services remain the permission authority.

`HumanReviewPanel` presents tasks, finalization and recovery views. Its handback action calls
`handBackOwnedBrowser` in the existing `supervisedBrowserActions` module. That function sends
the existing command, observes only the owned application/session/preparation, checks the
question workflow when needed and requests the existing backend reconciliation. Its result
separates a backend transition, attachment review, unresolved evidence and cancellation.
An attachment review requires a newer acknowledged command; saving a command alone is not
verification. No handback path grants upload or submission authority.

The panel owns an abort signal for the current task/session. Unmount or identity changes stop
polling and suppress late responses; overlapping clicks cannot send competing handback commands.
Cancellation does not undo a command or other durable record already accepted by the backend.
Expired or lost revalidation remains unresolved, rather than being treated as task completion.

The worker's `runApplication` entry point checks the persisted session and dispatches to
`observePreparation` or `executeApprovedPreparation` in the same module. These are the existing
read-only and approved-execution paths, not another coordinator. Their guard, journal,
assistance and cleanup order is preserved. Structural provider discovery and continuous
supervised execution retain their separate contracts.

`ApplicationBatchService` retains its class-level transaction boundary and existing method-level
read-only annotations. Its seven core dependencies use constructor injection. Late integration
wiring, including the lazy execution collaborator, preserves the existing Spring bean graph
and direct-construction tests; the boundary service has a lazy reference back to batch actions.
Formatting or organizing those collaborators must not move locks or commands outside their
existing transactions.

Route components are loaded with React lazy imports and a shared loading fallback. This
keeps materials, questions and companion implementations out of the initial route payload
without introducing a bundling framework or another navigation model.

## Product objective: automation first

CareerOS targets approximately 50–100 eligible applications per day. This is an objective,
not measured current throughput. Supported applications with current approved information,
selected materials, verified capabilities and bounded applicant authorization should execute
automatically. A companion controller is required for applicant assistance, not ordinary
authorized automatic execution. Needs You contains genuine exceptions; after intermediate
handback, revalidate and resume the supported remaining steps. One blocked application must
not stall eligible batch peers. Reuse approved answers while identity, scope and provenance
remain valid. Preserve distinct attempted, submitted, independently confirmed, failed,
skipped and Needs You outcomes.

Applicant-controlled completion is an explicit fallback. Its entry uses the same lifecycle,
controller, task journal and browser engine before restoration or upload. It records human
ownership without issuing or consuming automated mutation authority. It preserves historical
uncertainty and blocks ordinary entry when a previous submission needs verification.
An explicitly acknowledged retry of a supported uncertain human-finalization outcome
links a new supervised session to its source boundary in the journal. The retry
still needs separate final-submission consent. Unresolved automated outcomes retain
their existing duplicate protection. The controller
collects readiness first and separate final-submission intent later. Saved answers and
selected documents are reference material; no fields or files are automatically restored.
A passive adapter observer may record a provider confirmation separately from a USER report;
absence of a verified observer leaves independent confirmation unavailable. The controlled
fixture observer does not register live Ashby survey confirmation support.


CareerOS Core owns applicant consent, approved application snapshots, scope
validation, durable execution state, idempotency, task and batch ownership,
recovery decisions, and verified lifecycle transitions. Shared browser inspection reads ordinary controls. Provider adapters add
verified field identities, dynamic provider semantics, upload protocols, submission controls,
and interpretation of provider acknowledgments.

## Browser-first execution

Observe the public employer page, interpret its requirements, match approved applicant
information, verify the intended action, execute within the applicable consent, and
observe the result. Start with accessible labels, native controls and metadata, nearby
instructions, options, and DOM relationships. Where supported, screenshots can help
investigate ambiguous structure. A screenshot alone does not establish control identity
or permission to act. Ask for focused assistance when material uncertainty remains.

The worker selects Ashby, Greenhouse, or Corporate Tools when their URL contracts
match, then falls back to the origin-scoped Generic HTML adapter. The generic reader
supports ordinary native forms and bounded disclosure discovery. Exact provider
capabilities still govern field restoration, attachment completion, submission, and
confirmation where native semantics are insufficient. General visual interpretation
of arbitrary employer forms remains a design direction.

Read-only reinspection uses the same browser worker with explicit network and adapter
constraints. Automatic reinspection is disabled by default and uses a per-application
allowlist when enabled. Applicant-led completion opens the existing browser under
applicant control. Automated execution uses the shared orchestration and authorization
services with provider-specific evidence surfaced as typed results. Core records the
outcome and enforces recovery and duplicate-submission boundaries.

## Shared job and form inspection

Shared form collection distinguishes real controls from native validation proxies. An
unnamed, transparent, non-focusable, accessibility-hidden input is treated as a proxy
only when its widget contains one labelled, stably identified combobox. The real control
keeps its employer identity and inherits the proxy's required constraint. DOM position
is never promoted to execution identity.

Missing or duplicate control identities retain bounded structural issues and readable
questions/options in `observation_diagnostics` as an explicitly incomplete inspection.
These partial records are not executable form snapshots and cannot authorize uploads
or submission. Supported controls continue to be observed. Owned initial inspections
reuse the retained browser and companion controller for focused question review;
handback revalidates the page and recollects the form before accepting a complete
snapshot. A safe fresh attempt remains an explicit applicant action, with a warning
when saved evidence identifies an unresolved control-reading limitation. The warning
does not assume the current website is unchanged.

URL intake prefers a supported official posting source and otherwise uses the existing
worker in an isolated, read-only browser mode. The fallback collects a single visible
job title, employer, description and location when identifiable; missing facts remain
unknown and are shown for manual review. It grants no application authority. HTTPS GET
requests use validated public IPv4 addresses pinned at socket lookup, bounded redirects
and response sizes, without applicant cookies or credentials during automatic discovery.
The socket lookup supports Node's all-address callback contract while pinning the validated
address. Available page evidence is inspected before HTTP error classification; a 403 alone
is not treated as CAPTCHA. Bounded diagnostics retain stage, category, safe error code,
HTTP status and a hashed URL identity rather than query tokens or cookies.
IPv6-only sources and unsupported hydration remain unavailable.

Intake extends the existing supervised session with exclusive intake ownership before a
canonical application exists. It uses the existing worker registry, browser launch boundary
and named companion controller. A fresh controller-presence acknowledgment and single-use
launch claim precede a headed browser. In applicant-controlled assistance only, guarded
CAPTCHA and visible sign-in requests can carry that isolated context's cookies; CareerOS
never enters credentials. Application answers, uploads and submission are not authorized.
Handback revalidates ownership and destination, then reads the same page without reload.
Sessions share retained-inspection capacity and bounded expiry; restart retires ownership
rather than relaunching an old browser. Cross-origin sign-in flows are not generally supported.

Partial observations persist within the supervised intake record. Same-posting handback
retains earlier captured fields and safe diagnostics. The existing JobForm is prefilled
for correction; one approval uses canonical company/job/application services and URL
identity deduplication. Corrections are applicant-provided, not employer verification.
Intake sessions do not create fake applications or mutation authority.
A visible access-error heading such as Request Blocked is not a job title or proof of
CAPTCHA. PAGE_INACCESSIBLE may retain the same owned assistance lifecycle with an explicit
website-access review action. Background and visible intake share navigation and error
classification; browser-generated error documents do not count as public postings.
Human review does not bypass the network guard or establish
that the site will become accessible. Successful browser observations retain their captured
facts and safe diagnostics separately from canonical records returned by deduplication.
The former unowned intake CLI mode is removed; production intake starts with session ownership.
Existing intake diagnostics also retain bounded resource-policy, HTTP-rejection, network-failure
and script-error counts plus visible challenge-frame/script-element counts. Blocked origins
exclude paths and queries; request bodies, cookies and verification solutions are never recorded.

Generic HTML and Greenhouse observation use one shared DOM collector for native controls,
choice groups, associated labels, ARIA requiredness and observable custom dropdowns.
Greenhouse augments that snapshot with its verified upload-widget identities and preserves
existing native-option identifiers. Reading a grouped selection does not grant interaction
support: current planning still blocks selections without verified execution/readback.
A missing stable control identity stops inspection explicitly rather than omitting a question.
Accessible single-choice comboboxes can use the shared path when one visible control owns
one identifiable listbox with observed option identities. Observation opens and closes the
menu without choosing an answer. Authorized preparation matches the exact observed option
identity and value, selects it, reopens the menu to verify its selected state, and checks
employer validation and conditional form changes. Opaque or unverifiable controls retain
the existing targeted-assistance boundary. This does not grant selection authority.

For an owned paused application, the current preparation plan determines the next action.
Unresolved requirements expose one preparation review action rather than a continuation
that would immediately pause again. Unchanged resume requests do not restart the batch.
Application-specific readiness changes can continue the existing owner after commit when
its existing consent remains current and it was not explicitly paused. No consent is renewed;
material, execution, uncertainty and final-submission safeguards remain authoritative.
Opening that preparation review may perform one bounded read-only option discovery under
the existing valid batch scope, using the existing form-verification worker and journals.

Visible employer launches pass through the shared controller-readiness boundary. Background
inspection and full automatic execution need no companion until assistance is necessary.
Before any employer mutation, a background session can transfer its storage state and current
safe destination into the gated headed browser; subsequent assistance retains that page.
Read-only inspection readiness reuses its existing task, not execution consent. The actual
controller posts presence before launch is claimed; popup failure leaves the task waiting
for a deliberate controller-opening action. A background session that has already begun
employer mutation cannot be reconstructed solely to display it: it stops for evidence review
rather than replaying fields, attachments or submission. That late visibility transition
remains unsupported; explicit supervised workflows already start with a headed browser.

## Shared browser observation and assistance

`BrowserObservation` observes visible browser conditions independently of ATS identity.
The Generic HTML, Ashby, and Greenhouse challenge capabilities use the same observer;
Corporate Tools retains its verified completion check after shared active-challenge detection.
Evidence consists of a condition, bounded signal codes, and a visible frame count. It does
not contain page text, credentials, cookies, response tokens, or full frame URLs.

Visible verification frames/widgets and supported full-page interstitials can establish
human verification. Ambiguous verification headings remain indeterminate. Hidden elements,
response fields, inactive scripts, and an ordinary sign-in link do not establish a challenge.
A visible authentication form is distinct from CAPTCHA. General screenshot interpretation
is not implemented by this observer; an unrecognized surface remains unrecognized.

Initial inspection and application execution reuse existing browser/session ownership,
Needs You tasks, return-channel commands, and intervention events. Observation runs at
existing navigation and execution checkpoints. Assistance retains the current page and
context; repeated handback reobserves the condition. Current destination, preparation
scope, and authority must pass revalidation before supported work resumes. Handback never
renews authority. Recorded uploads or submission attempts are not repeated because a
verification appeared, and task completion does not clear uncertain operation outcomes.

An internal inspection exception, unknown capability, or unverified identity does not
establish a bad link. Automatic link correction requires observed invalid destinations,
verified identity mismatch, or a search-results destination. Explicit applicant URL editing
remains available. Frontend observation recovery uses the backend's current action rather
than matching diagnostic message text. Other legacy preparation and finalization routing
continues to use the existing controller and remains a separate consolidation scope.

## Shared applicant facts and question resolution

Adapters extract employer wording, native label associations, input names and IDs,
control types, autocomplete tokens and provider question context. They do not own
applicant profiles or decide answer authority. `ApplicantFactSemanticResolver`
normalizes this evidence; `ApplicantFactResolutionService` connects it to the
existing `PreparationAuthorityService`, canonical question mappings and question
workspace. Preparation plans and effective question readiness consult this shared
contract before creating applicant tasks. CSV/XLSX, URL intake and manual job editing
continue to create the same canonical Job/Application records.

Current verified profile information supplies ordinary identity, contact, location
and professional-link facts. Legal identity is not inferred from a display name;
missing middle names, street addresses and dialing-code facts are not manufactured.
A current, owned, digest-bound résumé can supply a singular, provenance-bearing
education credential or one explicitly current employer/title. Multiple credentials
or current roles remain unresolved. Dates, experience durations, skills and contextual
stories are not invented from loosely related résumé text or historic answers.
Explicitly approved numeric experience answers can supply an exact question identity;
CareerOS does not derive durations from prose, skills or employment-date arithmetic.
Conditional reusable answers require equivalent complete saved wording; jurisdiction,
time reference and sponsorship conditions cannot be discarded. Motivation, narrative
and voluntary-disclosure intent cannot acquire cross-employer fact authority.
Existing application-specific approvals and writing policies remain separate.

New native control evidence is stored beside immutable observation rows, included
in new observation fingerprints and returned with the observation. Legacy rows and
fingerprints are not rewritten. Automatic reconciliation uses existing machine-source
mapping history (`ADAPTER`, not applicant confirmation), preserves authored answers,
drafts, explicit blocks, revoked mappings and survey boundaries, and resolves only
current-session fact tasks with persisted source/snapshot evidence. Repeated local
reconciliation does not create duplicate questions or grant execution permission.
The existing owning-batch continuation revalidates authorization after assistance.

Ready facts disappear from the unanswered-question wizard and have a separate
saved-information count; they are not counted as newly manually approved answers.
Future resolutions read current verified authority. Frozen approval values and prior
application records retain their historical scope; material drift still invalidates
execution approval. Selected documents remain distinct from verified employer uploads.
Native select observations retain stable option identity/value pairs. Generic HTML
verifies those pairs during preparation; Ashby reuses its existing exact-option
restoration helper for ordinary native selects, checks readback and stops on changed
form structure. Surveys and custom controls retain their separate guarded contracts.

Verified components can also supply `city_state`, `city_state_abbreviation` and
`city_state_country`. Derived authority retains each input's key, value, source and
profile verification version. US region-name/abbreviation conversion requires an
established US country fact; missing components and conflicting authority stop
composition. Full-name authority likewise records its first/last-name components.
No street address or separate dialing code is inferred from location or résumé text.

Native observation recovers explicit label associations, paired question containers,
fieldset legends and card-section instructions. Named choice groups retain one
question with exact option identities; hidden/disabled controls retain availability.
Opaque IDs remain internal; unidentified applicant titles offer form refresh instead.
Location autocomplete and custom selection controls remain unsupported for plain-text
preparation: typing the composed location is not verified place selection.

Public form refresh reuses the observation worker, provider registry, request guard,
snapshot service and current paused preparation session. It has no field, document,
draft or submission authority. The backend checks session/application ownership,
current snapshot and URL again before adoption. Refresh appends observations,
reconciles existing question rows and tasks, and preserves approved answers when the
answer contract is unchanged. New meaning, instructions, choices, requiredness or
structured-interaction requirements invalidate affected authority. Existing batch
ownership and historical operations are preserved. Fact assistance uses canonical
fact evidence; unknown controls never fall back to unrelated résumé writing.

## Applicant authorization and technical capabilities

The normal supported workflow is **Prepare → Review → Submit → Verify**.
Local preparation and writing approvals establish the exact approved content.
The final application review discloses the employer, role, official destination,
approved answers, and exact selected documents. One explicit **Submit Application**
action records an `ApplicationExecutionOperation` permitting restoration of those
answers, transfer of those documents, and one verified submission. It does not
permit new answers, writing generation, document substitution, or unrelated jobs.

A single applicant approval does not merge technical capabilities:

```text
CareerOS Core: application execution consent and immutable scope
    ↓
Preparation / supervised continuation coordinator
    ↓
Capability registry → one provider adapter
    ├── Observation and semantic compatibility
    ├── Exact approved field preparation / restoration
    ├── Single-file upload and per-file authority
    ├── Upload verification and attachment retention
    ├── Human challenge / bounded provider input
    └── Single-interaction final submission and outcome verification
```

`ApplicationExecutionOperationService` delegates to the existing preparation,
upload, and submission services. `provider_upload_operations` retains its
upload-only constraints, including `submission_authorized=false`. Each delegated
upload operation and final submission authorization is linked to its full
application execution. The final submission authority is issued only after
confirmed uploads and final form validation, under the original applicant consent;
it does not require a second routine approval.

The immutable scope covers the applicant, application, job, employer, provider
and destination/form identity, preparation approval, approved plan and snapshot,
exact required and intended optional answers, and selected file identities,
filenames, lengths, and content hashes. Task/batch ownership is preserved in the
delegated operation. Consent is time-limited, revocable before submission begins,
and protected by application locking, a scope idempotency key, and durable
ownership. Full readiness requires the matching worker build; claims bind the
current preparation authorization and field plan so stale dispatches cannot
acquire a replacement execution. Cancellation stops future execution where possible; it cannot undo a
submission already initiated.

## Execution and verification

Durable operation stages record authorization, preparation, form inspection,
answer restoration, document upload, verified uploads, final form validation,
submission initiation, and confirmation or an explicit exception. Existing
preparation attempt events and per-file ledgers retain the more detailed evidence.
The backend validates application scope before delegated actions. The worker
checks semantic compatibility before mutation and again before submission.

Final validation compares exact answer readback with the approved values,
rejects additional unapproved populated information, checks the unchanged
normalized destination/form identity, and verifies the disclosed attachments.
Full execution requires affirmative upload acceptance; the legacy provisional
material-satisfaction policy is insufficient. The final submit control must be
safe and deterministic, and its authorization can be consumed once.

Late provider outcome evidence is preserved after expiration, cancellation or
canonical changes without renewing permission. Upload reconciliation compares the
original disclosed scope. Confirmed submission does not overwrite a lifecycle
state the applicant has already advanced.

Only meaningful provider acceptance evidence changes the application to `APPLIED`
and its lock to `SUBMITTED`. A click, navigation, HTTP success, recorded consent,
or upload completion is insufficient. Confirmed submission reconciles owning
tasks and batch items; a durable checkpoint schedules owning batch continuation
without overriding an explicit user pause. Repeated status checks cannot create
another upload or submission interaction.

## Batch execution scope and independent assistance

The tracker requests full automated submission scope with one explicit batch action. Its
scope is disclosed before the click and recorded in existing batch events.
Only that batch's selected applications can consume the consent. Explicitly
resuming a legacy batch can grant this scope and resolve its redundant initial
preparation-approval tasks. Internal automatic continuation cannot grant consent. The existing
preparation permission, approved-plan snapshot, execution authorization and
single-use execution journal remain authoritative; approved-field consent is
bound once to the current plan under a live application claim. New questions,
changed scope, revoked permission and unsupported controls retain their existing
stops. Legacy preparation-only consent never grants upload or submission scope.

Explicit full batch consent is recorded separately in the existing event journal and
expires after 24 hours. A current item claim can delegate it once to the existing
application execution service. That service binds the current approved plan and
document hashes and retains its existing short-lived, single-use restoration,
upload and final-submission authorities. Revoked, stale or executed approvals are
not silently replaced. Existing historical uncertainty, active browser ownership,
provider restrictions and writing policies remain authoritative. A dispatch is
pending work, not a confirmed submission. Provider confirmation projects Applied
and its submission date; failed or uncertain operations remain non-replayable and
surface their saved explanation. Internal continuation cannot extend batch consent.
The synthetic browser fixture exercises the batch delegation through visible
fields, acknowledged attachments and one application-specific confirmation.

The unified application editor reuses the canonical Job and Application forms and update
services. Job fields remain in Job storage; materials and answers retain their existing
selection, approval and writing services. **Start This Application** discloses full
preparation-through-submission consent and creates a batch containing only that application.
Starting that batch consumes its recorded scope without a second approval or implicit renewal.
It uses the same processor, per-application execution service and provider adapters as batch
execution. Unfinished batch membership and active execution/browser ownership prevent a
competing individual run.

The editor reads persisted operation stages and batch outcomes, distinguishing selected
materials from verified attachments and recorded Applied status from provider confirmation.
Uncertain outcomes remain non-replayable. Application-specific assistance opens the existing
Needs You controller; technical journals and the global queue remain outside the editor.
The editor checks saved progress in the background. A failed form-discovery attempt exposes
**Retry This Application** only when structured diagnostics affirm no mutation or collection,
all preparation history is similarly proven, and no snapshot, execution/upload/submission
authority, browser history or competing batch ownership exists. The existing preparation
retry endpoint rechecks this evidence under the application lock and appends a new session;
the explicit click then grants fresh single-application batch scope. It never reuses prior
execution authority. Needs You navigation is reserved for actionable tasks or existing
execution recovery, and navigation failures are shown next to the action. Material metadata
remains readable before an observation exists without constructing an unavailable approval plan.
Canonical application updates lock the existing row and reject stale edits that would erase
recorded submission status or change its date. Standalone opportunity editing uses the same
Job form without requiring an Application record.

The existing processor claims and prepares batch entries in order; full executions
are dispatched through the existing per-application launcher and retain their own
operation and browser ownership. Separate batches can use separate existing processors; unfinished application membership and the durable
application execution claim prevent overlapping execution of the same
application. Applications with an already owned browser or active execution are
skipped without changing that work or granting new preparation authority.
An applicant-owned boundary does not stop runnable peers. When no
runnable work remains, the existing paused state represents waiting for
assistance unless the applicant explicitly requested a pause. Needs You remains
usable while other applications run.

Missing or invalid links stop before employer contact and remain repairable
through the existing job editor. Correcting a link preserves the application
identity and allows its existing batch checkpoint to requeue with a fresh claim.
Closed applications are skipped without deleting their records. A transient
inspection failure is not evidence that a posting is closed. The tracker reports
submitted, applicant-owned, failed and remaining work separately and focuses the
canonical queue when requested. Existing completion countdown and controller
handoff behavior remain unchanged.

## Application controller

CareerOS has one application controller at `/human-review-controller`, opened
through the existing tracker/task and batch entry points. It remains a named,
small companion window (420 × 680). Local preparation, provider intervention,
execution, and reconciliation are task states within this controller, not separate
embedded and companion presentations.

The controller shows the employer and role, a small state indicator, a concise
status explanation, selected application materials, and the authoritative next
step. An existing operation's immutable document scope takes precedence over
current selections in the displayed authorization. Routine views expose one
primary workflow action and a secondary **Return to CareerOS** action. Approved
answers, transfer details, writing evidence, and exceptional execution options
are expandable when needed. Detailed execution diagnostics remain in backend
ledgers, provider evidence, logs, and developer tooling.

**Return to CareerOS** first focuses the existing same-origin main opener and
requests a tracker refresh without navigating the companion. If that opener is
closed or inaccessible, the existing named main tab is focused without reloading
its document; a new main tab is created only if that named tab is absent. If focus or popups are
blocked, an explicit main-tab link and manual tab-switch instruction are shown;
the controller remains intact. Returning does not grant, revoke, defer, retry,
upload, or submit. Task actions continue to use their existing backend authority
and verification guards; an indeterminate operation offers status reconciliation
rather than another execution.

Applicant-assistance completion launches require a pending readiness task in the existing
browser lifecycle. The companion presents **Yes, I'm Ready** and **Not Right Now**
before the headed employer browser opens. Deferral preserves the task. A launch
requires both explicit acceptance and recent controller presence, and its journal
claim is single-use. Readiness is not restoration, upload, or submission authority.
Readiness alone does not create entry permission or bypass historical mutation
restrictions. Applicant-led entry is a separate explicit choice, journaled against
the current saved preparation without automated mutation grants.

Controller presence is tracked on the readiness task independently of worker
heartbeat and pending browser commands. Refresh and reopening reconnect to the
same lifecycle; they never reconstruct or replay employer actions. Supervised
assistance stages wait when the companion is absent or the applicant pauses the
step. Fully authorized automatic execution does not wait for companion readiness. Page departure clears presence on a best-effort basis, with a short lease
as the fallback. The existing named controller can be reopened from Needs You;
window position and continuous foreground visibility depend on the browser and
operating environment and are not guaranteed.

A valid lifecycle-owned handoff does not require a newer full-execution operation.
Routing verifies application and preparation ownership, active task/lifecycle
state, and freshness. New task instructions replace completed readiness
instructions in the same companion. Read-only inspection remains a separate
mode and cannot be converted to completion through readiness endpoints.

Human Finalization has a separate applicant decision before its final-submission
instructions. This records intent for applicant-controlled submission, grants no
automated submission capability, and sends no handback command. The applicant
clicks Submit in the employer browser. Reporting an existing outcome is a separate
fact-intake path: it preserves USER provenance and cannot retroactively create
consent or independently verified employer confirmation. An uncertain outcome
must not invite another submission.

## Material changes and recovery

New required questions or documents, changed question meaning/types/choices,
new sensitive employer disclosures or attestations, altered approved answers or
files, changed employer/job/destination, unverifiable attachments, and uncertain
form compatibility stop execution. Required fields and intended optional answers
are checked. New optional questions requiring judgment also stop; other new
optional populated information must pass final approved-content validation.
Whitespace, case, trailing label punctuation, field order, and equivalent DOM
structure do not by themselves invalidate stable semantic identities.

The controller explains the exception and preserves canonical content and
external evidence. Changed content requires its existing approval workflow and
fresh execution authority; the original permission is never broadened. Startup
recovery preserves the original operation, batch ownership, approval, preparation
claim and authorization expiry. An unbegun dispatch can use its existing safe-start
retry. An acknowledged worker can also recover a persisted `UPLOADS_VERIFIED`
checkpoint when all disclosed uploads were confirmed, no submission authority was
issued, no other worker owns the application, and the original consent and frozen
scope remain valid. Historical indeterminate submissions are never cleared by this
path. The owning launcher reuses its existing exit callback and dispatch mechanism;
recovery dispatches are bounded by the operation's existing event journal.

Attachment observation distinguishes local selection, pending upload, visible
attachment, visible failure, clear absence and uncertainty. Adapters interpret the
provider UI; orchestration consumes normalized evidence. For Ashby, a visible
expected filename in its unique field can establish attachment completion without
a separate Upload button. Change/Remove controls remain valid completion signals.
Hidden labels, outstanding upload actions, errors, ambiguous fields and pending
state cannot establish completion. Frozen local versions and hashes identify the
authorized documents; neither a filename nor a local hash certifies employer storage.
When selected bytes remain in the browser, their local digest can be compared with
the authorized digest. Indistinguishable retained filenames with different local
hashes require assistance.

Recovery inspects the current form through the guarded loader and validates its
employer, job and field identities. A surviving, explicitly owned loopback browser
connection can reuse the matching page. Otherwise the worker safely reopens the
form; saved upload observations alone do not establish persistence. Currently
verified attachments are reused without another transfer. A clearly empty unique
field may receive a new single-use attachment attempt under the unchanged full
consent only after a fresh, operation-linked absence observation. The earlier
transfer and its consumed authority remain intact. Pending, rejected or ambiguous
attachments use the existing retained-browser Needs You and handback lifecycle.

Required attachments and all selected optional attachments must be verified before
final validation. Application-specific confirmation additionally establishes that
the employer's required-field workflow accepted the form; it does not prove optional
attachment inclusion or private stored bytes. Recovery continues through the same
final validation and single-use submission boundary without routine applicant
approval. Expired/revoked consent, changed scope, unavailable provider capabilities,
any issued submission authority and uncertain or confirmed submission stop this
upload-recovery path. Status reconciliation remains a local evidence read and never
silently starts browser recovery or repeats Submit.

## Explicit employer-form inspection and structural diagnostics

**Inspect Employer Form** records separate, applicant-authorized observation
permission. Opening a controller, polling, and **Check Saved Status** read local
CareerOS evidence only. They never dispatch a provider inspection. Inspection
uses a frozen application/operation/approval/session/snapshot scope, a short-lived
single-claim worker token, bounded process ownership, and an append-only result.
It grants no answer restoration, document upload, draft persistence, or submission.

The optional `READ_ONLY_OBSERVATION` capability opts into
`NON_APPLICATION_CHANGING_OBSERVATION_V1`; legacy observation methods are not a
fallback. The adapter owns direct application-view navigation, equivalent
same-requisition destinations, challenge/session recognition, structural
collection, and submission-control presence. Ashby observation does not click
Apply, populate controls, trigger native validation, inspect files, or finalize.
A fresh context blocks service workers. Before application-changing execution
starts, request interception admits public HTTPS GET/HEAD reads, blocks write
verbs and application save/upload/submit/draft endpoints, and rejects navigation
outside the approved job. Provider data requests that are blocked fail closed.
POST hydration requires the inspection-only V5 contract described below; all other
provider POST traffic remains unsupported by this strict path.

Read-only describes intentional application actions, not zero network effects:
public page reads may create analytics or session state. A form containing
prefilled text is inspected structurally; control contents are removed from
wrapped labels. Answers, file contents, tokens, cookies, raw HTML, and raw provider
payloads are not diagnostic evidence. Worker stdout/stderr is discarded by the
inspection launcher; typed results are persisted through Core.

Versioned diagnostics identify inspection/compatibility/final-validation stage,
category, hashed requirement identity, expected/observed control type,
requiredness, option counts, semantic hashes, bounded PDF/DOCX format categories,
materiality, applicant-input need, and reinspection support. Core attaches
operation/session/attempt or inspection lineage and deduplicates append-only
records. Provider observation codes remain adapter-owned bounded enums. Missing
identity, control/meaning/choice/requiredness changes, new required or judgment
questions, document-control/format changes, destination/session/challenge
failures, unavailable/unsupported forms, and timeouts remain distinct. Unknown
incompatibility stops safely. Detailed diagnostics use the developer API; the
ordinary controller gives a concise safe explanation. Core independently checks
structural observation against the frozen requirements, rather than accepting a
worker's compatibility claim.

A current compatible form cannot establish whether an older attempt changed the
provider application. Post-contact safe recovery requires an earlier durable
safety declaration, a single closed pre-mutation failure, declaration before
browser/contact markers, no changing/legacy-intent markers, consistent lineage,
no field results or restoration/material/submission grants, and no live owned or
supervised worker. Missing historical declarations, contact-only evidence,
partial transfers, or missing results leave uncertainty blocked. Recovery does
not infer negative proof from absent upload authority.

An explicit applicant recovery acknowledgment records the original scope, state,
failure classification, proof lineage, and user decision, then closes that
operation as `RECONCILED_NO_APPLICATION_CHANGE`. It neither extends expiry nor
reuses permission. A fresh authorized changed inspection may also be adopted for
local targeted review while the historical outcome remains unresolved. A compatible
inspection requires resolved history before adoption. Neither path grants external
execution or reclassifies the historical operation. Adoption creates a new
preparation session and immutable snapshot. Existing observation
reconciliation preserves unaffected canonical answers and selected writing;
changed requirements enter Needs You. Fresh preparation approval and a new full
application consent are required for later execution. Active inspections block
new execution and selected-document changes. This exception flow does not add
another routine submission approval to the supported single-approval workflow.

## Provider boundaries

Adapters expose explicit optional capabilities through `AtsCapabilities`.
Missing capabilities are blockers, not invitations to guess selectors or use an
arbitrary submit button. The generic HTML profile uses exact `id:`/`name:`
identities and is bound to the approved HTTPS origin. Standards composition occurs
only when the selected provider explicitly declares compatibility.

Ashby implements bounded public-applicant submission and interprets
`ApiSubmitMultipleFormsAction` in its provider module. Acceptance requires
`FormSubmitSuccess` for the application and every returned survey; validation
responses, GraphQL errors, timeouts, and unknown unions remain distinct safe
outcomes. Exact final file verification handles résumé and cover-letter controls.
Provider payloads, cookies, tokens, and raw responses are not persisted as generic
audit evidence.

Greenhouse's hosted-form adapter supplies observation, approved native-field
preparation and readback, attachment verification, required-state checks, human
challenge detection, and bounded submission. Its backend submission policy binds
one interaction to the hosted job URL and matching `greenhouse:<job-id>` form key.
The employer slug remains bound by the full normalized destination URL. Both
individual and batch execution delegate to the existing full-operation engine;
Greenhouse has no separate execution or recovery service.

Supported fields are native text/email/telephone/URL/number inputs, standalone
checkboxes and exact native single-select options. Required React comboboxes,
radio groups, grouped checkboxes and multiselect execution remain unsupported.
An unanswered optional combobox can remain empty; recognizing it does not grant
selection support. Unknown options and changed question identities stop execution.
Consent and certifications require their existing explicit approved answer authority.

The hosted `.file-upload` group and its `aria-labelledby` identity associate each
résumé or cover letter with its field. Greenhouse removes its file input after
completion, so the surviving visible filename and Remove control establish the
applicant-facing attachment state. Hidden names, an input associated with another
field, progress, errors, or outstanding attachment actions cannot establish success.
Local document hashes still identify authorized bytes; visible evidence does not
certify private employer storage. Separate Choose File → Upload variants are not
declared supported without a verified completion contract.

Submission requires the unique application-form control, matching form destination,
current approved field values, verified selected attachments and no visible errors
or challenge. Confirmation requires navigation after the single interaction to the
same employer/job `/confirmation` route, visible `.confirmation__content` and a
backlink to that exact job. A generic success message, validation response or lost
response is insufficient. Existing operation journals preserve uncertainty and block
resubmission. The same post-upload recovery gate rechecks retained attachments or
permits new narrow transfer authority only after a fresh clear-absence observation.
Automatic restart recovery requires that verified-upload checkpoint. An interruption
after field preparation but before verified uploads does not authorize blind replay.

These bindings were characterized through read-only public hosted forms at
[iCapital](https://job-boards.greenhouse.io/icapitalnetwork/jobs/4362736002) and
[Praxis](https://job-boards.greenhouse.io/praxis/jobs/4496233008), plus Greenhouse's
public client and confirmation route modules. Controlled employer fixtures exercise
the registered production adapter; no live upload or submission is implied by that
coverage. Embedded, localized and other unverified layouts remain outside the
verified submission profile. The employer-credential Job Board API is not an
applicant-side execution path. Generic HTML also omits submission without a
deterministic provider acceptance contract.
The full-operation review remains blocked for unsupported answer or document
types without an exact execution path. Supported selected optional documents
are included in the same disclosure, transfer scope and final verification;
legacy upload-only operations retain their original required-document scope.

Adding an ATS normally requires its adapter, capability declarations, registry
entry, sanitized fixtures, and provider tests. Core changes require a new reusable
capability, not a provider-specific selector, widget, or endpoint.

## Historical compatibility

Historical upload-only operations retain their original permission and distinct
recovery task content in the existing controller. They cannot become submission authority. Unresolved legacy effects
block a new full application execution. Per-file authorizations/results and
provider verification remain authoritative; an operation is not assumed atomic.
A reconciliation audit can establish that document interaction was never
authorized while retaining uncertainty about a provider contact or failed form
check. That fact alone does not permit a live restart.

Historical `ResumeUpload*` names represent the provider-neutral
`SINGLE_FILE_UPLOAD` contract. Legacy standalone final-review/submission paths
retain their permission isolation. Preparation readiness alone never authorizes
submission. Current preparation evidence distinguishes browser launch, provider
contact, mutation, field/material interactions, and terminal results. Older
provider-interaction intent markers are not proof of contact or mutation.

Consumed pre-V37 authorizations have incomplete execution evidence and cannot be
recovered automatically. Explicit append-only legacy abandonment preserves the
original authorization, `begunAt`, approval, plan and field results, makes no claim
about provider effects, and requires new session-bound observation, approval and
authority for later work.

## Application writing authority

See [Application writing authority](application-writing-authority.md). Provider
execution consent covers approved content; it does not grant writing authority.

## Ashby requiredness and guarded observation

Ashby observation associates labels with exact control IDs or names, accessible
label references, wrapping labels, and bounded field owners. This includes its
Boolean Yes/No widget whose label `for` matches the checkbox name. Native
`required`, explicit ARIA/data requiredness, accessible Required indicators, and
the associated provider title's computed CSS asterisk normalize to required.
Hashed CSS class names alone are insufficient. Conflicting or unassociated signals
produce `REQUIREDNESS_UNDETERMINED`; they never silently become optional. Hidden
and disabled conditional controls carry separate availability metadata. Missing
or unavailable required controls block complete inspection.

Inspection policy `GUARDED_FORM_INSPECTION_V5` classifies method, origin, bounded
route class, request semantics, permission, and hydration relevance. It allows
approved job navigation and public static GET/HEAD resources, plus exact-job
public reads. Unknown data traffic, foreign job data, uploads, saves, drafts, and
submission remain blocked. The shared contract can opt into POST hydration only
for positively verified provider semantics, exact origin/route/job binding and
schema. Ashby grants only the two anonymous V5 read contracts below. Query
syntax or persisted-operation names alone are not proof of read-only semantics.
Known mutation attempts can be blocked informationally when a complete public
form remains observable; unverified potentially required hydration blocks inspection.

The worker separates navigation (`DOMContentLoaded` at the authorized job) from
provider-owned semantic readiness. It does not wait for page `load` or network
idle. It requires an unambiguous visible application container, observable controls,
expected required/restored question and selected-document identities, no loading
markers, and exactly one visible submission control. The provider samples structural
identities and control shape every 75 ms and requires 225 ms of stability within
its hydration budget. A scoped, transient MutationObserver detects structural
changes between samples, preventing a changing form from passing merely because
two sampled shapes happen to match. The observer reads no applicant values and
is disconnected on completion or failure. It then compares two bounded normalized
observations.
Missing historical optional unanswered controls are left to compatibility comparison,
not required as a universal hydration predicate. Diagnostics schema
2 retains schema 1 compatibility and adds phase, navigation/extraction outcome,
HTTP status, policy version, and at most 24 classified requests. Operation hashes
replace request documents. It stores no request body, URL query, secrets, answer
values, document bytes, or raw HTML. Request blocking, hydration incompleteness,
provider challenge, extraction failure, navigation blocking, timeout, unavailable
form, and unknown failure remain distinct. An old generic unavailable diagnostic
cannot retrospectively prove which of those failures occurred.

Both worker and Core compare known optional-to-required changes and missing frozen
approved answers. Compatible exact answers and selected documents are retained;
changed meaning/type/choices and invalid typed answers need targeted applicant
review. Boolean prose cannot silently become false. Local review uses the adopted
snapshot lineage without modifying old approvals or automatically generating
answers. Fresh preparation approval and full-app consent still cannot bypass
unresolved historical execution. The existing compact controller presents the
specific next action; an unchanged blocked inspection does not offer repeat
inspection as a default recovery path. A changed scope or inspection policy
requires a new explicit inspection acknowledgment.

### Semantic readiness evidence and partial forms

Ashby resolves explicit legacy application roots first, then its identified production
application panel containing Ashby question containers, then a native form fallback.
Sibling primary and optional question containers belong to that one panel;
anonymous autofill file internals are not document requirements. A generic unrelated form
cannot shadow a valid provider application container. Readiness and extraction
use consistent root precedence. Inspection stays in the main frame; a complete
child-frame form does not establish main-frame readiness. The fresh isolated
worker context does not inherit the applicant browser's profile or cookies.

Readiness evidence names the unsatisfied condition: missing, ambiguous or hidden
container; provider loading; absent controls; missing expected identities; missing
submission control; or unstable structure. It includes bounded control/document
counts, document ready state, child-frame count, samples, elapsed time, and hashes
of missing identities. A count such as 14 is diagnostic, never a provider-wide
threshold. Native choice groups with no choices fail extraction. Hidden/disabled
controls remain represented by the existing availability contract; inspection
never enters answers to reveal conditional controls. Only the currently observable
conditional structure is verified; undisclosed branches have no inferred authority.

Diagnostics retain the existing category and schema-2 contracts and add optional
readiness and request-resource-type evidence; old schema-1/2 records remain readable.
A rendered form that cannot be parsed is an extraction failure, distinct from a
form that did not become structurally ready. Blocked external nonessential reads
can coexist with a complete observation; unknown potentially relevant provider
reads still stop safely. Semantic readiness itself does not broaden network permissions. The V4 bootstrap
exception below adds one document-bound public GET resource class. Earlier generic hydration records do not
identify which old conjunct failed, or establish the purpose of an unclassified
blocked request. Current observations never reconcile historical execution.

### Ashby application navigation and verified bootstrap

The inspection runner creates a fresh provider-owned capability session for each
inspection. Ashby checks the rendered main-frame view independently of the URL:
Overview can still be selected at an `/application` destination. A visible form
needs no tab click. Otherwise, only the unique visible anchor with the provider's
`job-application-form` ID, tab role, `aria-controls="form"`, unselected state,
selected Overview counterpart, and same employer/job application destination can
be selected once. Inline handlers, form-owned controls, alternate targets,
ambiguous controls, foreign destinations, challenges, and unknown states stop
inspection. Network mutation attempts during this transition remain blocked and
invalidate the navigation. No Apply, Continue, Save, Upload, or Submit action is
part of this capability. Semantic readiness still determines when extraction is safe.

Ashby's public HTML can preload a build manifest as a fetch resource, then use its
`index.html` entry and integrity metadata to load the application module. V3 rejected
that manifest as unknown traffic, leaving the page without application scripts.
V4 recognizes `BOOTSTRAP_MANIFEST` only when the authorized job document declares
exactly one matching preload. The new allowance is GET only, resource type fetch
or other, HTTPS origin `cdn.ashbyprd.com`, and path
`/frontend_non_user/<40 lowercase hex build>/.vite/manifest.json`. Credentials,
query parameters, fragments, undeclared manifests, different builds, and unexpected
resource types are denied. This is an inspection-only exception; execution and
other adapters do not inherit it. Existing static script/style permissions remain
unchanged. Unknown GET, POST, GraphQL, draft, upload, and submission traffic gain
no permission.

The provider intercepts the main document before releasing its HTML to bind the
manifest declaration without a preload race. Documents are bounded to 2 MiB.
Manifest responses are fetched without following redirects and released only for
HTTP 200, JSON content type, an unchanged response destination, and a bounded
1 MiB schema. Manifest entries must use safe build-relative asset paths; imports
must reference declared entries, and the application entry must include a valid
SHA-256/384/512 integrity value. Redirects, URL/path substitutions, unknown parameters,
invalid schemas, oversized bodies, and response failures stop bootstrap. The
browser enforces the entry script's integrity metadata. Only equivalent job-page
navigation redirects are permitted within the existing navigation count limit.

Schema-2 evidence adds optional bounded application-navigation and bootstrap
state, whether navigation was needed/attempted, a SHA-256 manifest identity hash,
and an enumerated failure condition. V2/V3 evidence remains readable. Request
classification, readiness counts/missing-identity hashes, and extraction outcomes
retain existing lineage and sanitization. No raw HTML, manifest payload, request
URL, cookies, tokens, applicant values, or document contents are persisted.
Application-view failures and required-resource failures receive distinct applicant
messages in the existing compact controller. A completed bootstrap with absent or
incomplete form remains a failed inspection with navigation or readiness evidence;
it does not become a successful observation. Complete observations reach the existing compatibility comparison,
preserving approved answers and document lineage while identifying changed
requiredness or missing approval. They cannot reconcile an earlier indeterminate
execution or grant application-changing authority.

### Unverified Ashby GraphQL hydration boundary

Ashby's public frontend uses POST `/api/non-user-graphql?op=<operation>` on the
job origin. Exact operation-name plus printed-document hashes from saved V4
inspection evidence match two query ASTs in the public frontend bundle:

| Public operation | SHA-256 of operation name, `|`, and printed document | Static client role |
| --- | --- | --- |
| `ApiJobPosting` | `1e47d74f4e2d5c51dc83e6d610d6815a0cb4dc1df6d0f0fbe8647cf75a188c99` | Job details, application/survey forms, render identifiers, fields/values, requiredness, controls, and recaptcha action |
| `ApiOrganizationFromHostedJobsPageName` | `58bd8614bf5154e4b05ff753a39b4d9abce2337885fba7aa1a6794aa62b55b18` | Organization identity, hosted-page configuration, branding, privacy policy and feature flags |

These are recognized documents, **not verified read permissions**. Source evidence
is the public manifest and SHA-384-checked application bundle from builds
`1fc7e1618128a417811114d19b6bc93eb98d5624` and
`bd8792f15866346a1fa5ab5fb8bb9bdb372bff27`. The ASTs, Apollo typename transformation,
and bundled GraphQL printer's line wrapping reconstruct the saved hashes exactly.
Public query-only fixtures contain no captured variables, headers or applicant data.
The organization operation includes the verified public alias `organization`;
fragments and aliases are not independently permission-bearing.

The client mounts job and organization reads independently and consumes their data
to render the application. This establishes intended dependencies, not the observed
requests' exact concurrency or each operation's independent necessity. Saved request
evidence preserves order, classification and hashes, not timestamps, raw bodies,
headers, variables or responses. Its build-manifest identity hash also differs from
both static builds examined; the matching query hashes identify the documents,
without claiming the whole inspected frontend build was recovered.

Under V4 no GraphQL operation was allowed. That review lacked the actual
intercepted variable/endpoint-parameter/header contract, response status/content
type/schema and employer/job consistency, and an authoritative basis for concluding
that the resolvers do not create or modify application/form state. The job query's
form render identifiers and field values make query syntax alone insufficient.
No live responses or concurrency measurements were captured. Synthetic fixtures must
not be represented as captured employer responses or used to prove server semantics.

Request evidence can now record optional bounded verification metadata: syntactic
operation type (not proof of semantics), exact known-document recognition,
contract-match status, rejection condition, and whether a response was received.
Recognition alone never sets permission or a trusted-contract match. Batches, persisted
queries, malformed/oversized bodies, mutations, subscriptions, unknown documents,
and unexpected destinations remain denied. Old evidence without this optional
metadata remains readable. Raw request/response payloads and secrets remain excluded.
The existing controller derives an employer-data-safety explanation from saved
unverified-query diagnostics without rewriting inspection records, and retains its
blocked recovery state; diagnostic improvements do not bump the inspection policy
or make another identical live inspection appropriate.

Further verification can use provider documentation/source or an existing
sanitized network capture supplied with authorization that establishes the request
and response contracts and resolver behavior. Any later allowance must bind the
complete document (or trusted persisted identity), exact endpoint/method/content
type, constrained variables and employer/job scope, safe headers, size/redirect
limits, and validated response structure. It must be inspection-only, with separate
positive and negative fixture evidence. The scoped V5 contract below makes a
subsequent evidence decision without rewriting these historical records. Future form
compatibility still cannot reconcile historical execution or authorize writes.

## Adaptive Page Discovery and inspection action policy

`AdaptivePageDiscovery` is the provider-neutral orchestration layer inside guarded
form inspection. It is not another browser worker or execution controller. The
existing provider registry, isolated browser context, network interception,
semantic readiness, extraction, comparison, and immutable review workflow remain
authoritative. Working visible forms go directly to semantic verification without
exploratory interaction. Provider-specific root selectors and navigation callbacks
come from the registered read-only capability; the engine has no Ashby selectors. Generic HTML and a structurally different
Greenhouse-shaped native-controls fixture exercise the same engine; this does not
opt the production Greenhouse adapter into guarded inspection.

The bounded lifecycle is OBSERVING → CLASSIFYING → DISCOVERING → EVALUATING_ACTION
→ ACTING → VERIFYING, ending COMPLETE, NEEDS_HUMAN, BLOCKED, or FAILED. COMPLETE
requires the existing semantic-readiness callback, not click completion. Structural
observations record hashed origin/route/title/headings, navigation/selected-state
counts, form/control/group/document/loading/frame counts, below-fold state,
challenge/authentication classification and hashed candidate targets. They exclude
HTML, raw page labels, applicant values, cookies, URL parameters and payloads.
Main-frame extraction is unchanged. At most four already-present same-origin
frames are inspected structurally; finding a child-frame form requires human/provider
support rather than silently adopting that frame for extraction.

Discovery proposes only bounded structural waits, native disclosures containing
form structure, same-job Application-route anchors with tab/accessibility semantics,
and registered provider navigation. Disclosure targets must be closed native details
with a direct summary, relevant form descendants, and no inline click/toggle
handler, customized native element, or form-owned summary. Navigation requires an exact equivalent authorized
job destination, HTTPS same origin, no parameters/fragments or alternate target,
and a unique relevant candidate. Provider callbacks revalidate their stronger
provider-specific contracts, including Ashby's existing tab checks. Ambiguous
controls, changed target bindings, challenges, unexpected destinations, repeated
states and exhausted budgets stop discovery. No arbitrary button, Apply, Continue,
Save, Upload or Submit action is generated. Below-fold forms need no navigation;
existing DOM observation already sees them. Unknown/custom expanders and frames
without an extraction capability stay unsupported.

Candidates identify goal, hashed target, expected structural change, required
inspection category, supporting source, uncertainty, verification and stop condition.
Core-generated target bindings are re-observed before DOM interaction. Candidate
proposals are not execution authority. Default bounds are ten seconds, four
interactions, one navigation, twelve observations, eight repeated identical states,
and 150 ms structural sampling. Configurable limits are capped at ten seconds,
six interactions, two navigations, sixteen observations, eight repeated states and
500 ms sampling. Wait observations consume observation/candidate budgets rather
than interaction authority. The existing request guard independently limits main
navigation to two requests and validates redirects; discovery grants no redirect
exception. Ashby's provider navigation and semantic readiness both receive the remaining
discovery budget. A completed verification beyond that budget cannot claim success.
The enclosing authorized inspection deadline and browser teardown remain in force.

| Action category | Evidence and inspection permission |
| --- | --- |
| OBSERVATION | Authorized inspection, bound destination and structural target; no applicant transmission or application persistence |
| VERIFIED_NAVIGATION | Observation scope plus verified target/destination and native or provider-owned nonmutating semantics |
| INSPECTION_DATA_REQUEST | Verified operation identity, destination, payload/variables and response contract, with sufficient nonmutating semantics |
| APPLICATION_MUTATION | Never permitted by discovery; existing execution approval, provenance, idempotency and recovery rules remain separate |
| FINAL_SUBMISSION | Never permitted by discovery; existing submission and durable provider-verification rules remain separate |
| UNKNOWN | Denied; confidence, likely usefulness and absence of an observed mutation cannot supply missing evidence |

A reusable assessment keeps category, known purpose, evidence source, identity hash,
unverified assumptions, potential consequences, authorization, historical-outcome
knowledge, denial and reconsideration requirements separate. Ordinary viewing can
produce logs, analytics, sessions and caching; these are not automatically application
mutations. Applicant records, saved answers, files, consent and submission remain
consequential. Unknown persistence or applicant transmission is denied. Network
request assessments are descriptive additions to the bounded request evidence;
they never enable a request rejected by the existing provider classifier or guard.
Blocked application writes or unknown POSTs after discovery interaction invalidate
that exploration. Unrelated blocked nonessential GETs retain existing informational
handling. Neither successful discovery nor low risk resolves historical execution.
If the worker lacks authoritative historical-outcome information, its assessment
records UNKNOWN; Core retains the actual operation lineage and recovery gates.

Schema-2 inspection evidence adds optional `ADAPTIVE_PAGE_DISCOVERY_V1` evidence:
at most 48 transitions, 16 sanitized observations and 12 assessed candidates, plus
bounded interaction/navigation counts and a terminal condition. Old schema-1/2
records remain readable. The existing compact controller receives concise final
messages; internal observation traces and assessments stay in developer diagnostics.
No second controller, new live-progress channel, or automatic retry is introduced.

Observation/candidate contracts permit future model suggestions, but no model is
required or called. Model suggestions are untrusted proposals and cannot mint the
engine's DOM bindings, registered callbacks, authority or verified evidence. They
must be resolved to a core-discovered candidate and pass the same deterministic
assessment and network guard. Employer text is never interpreted as authorization
or an instruction to reveal credentials, supply answers, change policy or submit.

The V4 discovery engine did not authorize either recognized Ashby query. Its local
query fixtures establish document identity, not authority by themselves. The V5
read contracts below extend only the provider's scoped inspection session. The
shared discovery assessment still cannot enable a rejected request or change
historical recovery. Live inspection always requires a fresh applicant acknowledgment.

## Ashby anonymous GraphQL inspection reads (V5)

### Evidence decision and scope

Both exact documents in the table above receive `VERIFIED_INSPECTION_READ` only
under `ASHBY_PUBLIC_FORM_READ_V1`. This is a practical, risk-proportionate decision
for anonymous public-job inspection, not a claim of zero server activity. Facts
are reproducible from the two SHA-384-verified public builds: query roots, argument
and fragment selections; route-derived variable construction; Apollo's fetch link
and timestamp header; the job/organization query consumers; and separate answer,
file, autofill, consent and submission mutations. The referenced source-map URL
returned no usable JSON. No live GraphQL request or new employer-page inspection
was used to make this decision.

[The official custom-careers guide](https://developers.ashbyhq.com/docs/creating-a-custom-careers-page)
separates retrieving form definitions from submitting applicant values/files and
says candidate/application identifiers follow successful submission.
[The submission reference](https://developers.ashbyhq.com/reference/applicationformsubmit)
requires candidate-write permission. These corroborate the read/write separation;
they do not document the internal GraphQL endpoint or prove identical server internals.

The reasoning is scoped: a fresh isolated inspection sends only public route IDs,
no applicant values, render/application/candidate/session IDs, credentials, cookies,
consent or files. Exact query documents address job/form metadata or organization
configuration. Known client writes require separate operations/arguments and remain
blocked. Allocating a blank temporary render object, logging, caching or analytics
is incidental viewing state; saving answers or creating/submitting an applicant
application is not. Anonymous read responses containing saved files or nonempty
field values are rejected rather than treated as ordinary initial-form data.
The decision would need reconsideration if provider evidence contradicted this
separation, the operation/variables/endpoint changed, or applicant state appeared.

| Operation | Exact variables | Decision and remaining uncertainty |
| --- | --- | --- |
| `ApiJobPosting` | `organizationHostedJobsPageName: String!` equal to authorized route slug; `jobPostingId: String!` equal to authorized UUID | Verified anonymous inspection read; supplies job details and application/survey fields. Blank render allocation may occur. No server-source guarantee of zero persistence is claimed. |
| `ApiOrganizationFromHostedJobsPageName` | Same required slug; optional `searchContext: OrganizationSearchContext` absent, null, or `JobPosting` | Verified anonymous inspection read; supplies organization/theme/legal configuration. Independent necessity for form rendering remains unproven. |

The actual historical request bodies/headers, full inspected build, live response
nullability/defaults and exact concurrency remain unavailable. Client hooks mount
independently, so there is no client dependency requiring the job query to wait
for organization data. The job fallback deliberately has `applicationForm: null`;
complete form data comes from the job query. Organization consumers can use initial
page configuration. Neither the fixture nor static source establishes that both
network operations are universally required. Both are permitted because both
narrow public reads satisfy the scoped evidence decision, not to force a test pass.

### Request and response enforcement

Only the fresh `READ_ONLY_OBSERVATION` session factory installs this allowance.
Normal execution uses the unchanged base classifier. The guard still requires
explicit applicant inspection authority, same provider origin and a positively
verified read classification. The discovery engine never dispatches a replacement
query or grants network permission independently.

Require HTTPS `jobs.ashbyhq.com`, POST/fetch, path `/api/non-user-graphql`, exactly
one `op` parameter matching the name, JSON content type, the exact name-plus-document
SHA-256 identity above, and at most 64 KiB of JSON. The JSON object may contain only
`operationName`, `query`, `variables`; only the listed variable combinations are
accepted. The authorized job route must have a valid hosted slug and UUID. No
batches, persisted-query extensions, extra variables, subscriptions or mutations
are accepted. Each operation is bounded to two requests per inspection; later
repeats fail closed. Any changed document requires review, even with the same name.

Outbound headers and body are reconstructed from the matched contract. Headers
are JSON content/accept, expected origin, sanitized job referer, a fresh verified
client timestamp and explicitly empty cookie/authorization/proxy-authorization.
Incoming authorization credentials cause denial. Other browser/telemetry headers
are not forwarded. Cookies cannot carry applicant state to these requests, and
response Set-Cookie headers are not forwarded in the fulfilled response. Playwright's
shared request context may retain incidental rendering cookies; every permitted
GraphQL request explicitly omits them. Fresh browser contexts do not inherit the
applicant browser profile. See [Playwright cookie management](https://playwright.dev/docs/api/class-apirequestcontext#cookie-management). Requests have no retries or redirect following.

Before release to the browser, require unchanged response destination, HTTP 200,
JSON content type and a body no larger than 2 MiB. GraphQL errors, partial/null data,
unexpected roots and unsupported structures fail closed. Job data must have the
expected job UUID and `JobPostingDetails` shape, form sections/entries, known field
types, requiredness, unique entry identities, render/action metadata, no form errors
and bounded survey forms. Organization data requires a UUID-shaped organization ID,
matching unique hosted-page slug, organization/theme shape and bounded feature flags.
The slug is the trusted public employer binding; no previously unverified organization
UUID is invented as a baseline. Saved file values and nonempty field values are
outside this anonymous initial-form contract.

The validator enforces a conservative minimum client-consumed response contract
and selected-key allowlists. GraphQL selections and client property access establish
field names and expected shapes; exact live nullability and defaults are not claimed
as observed. Strict validators can therefore reject legitimate changed/defaulted
responses. Such a failure requires contract review, not a generic permission bypass.
Synthetic examples in `ashbyHydrationContract.ts` are derived contract examples,
not captured responses or proof of real employer hydration.

### Discovery, diagnostics and historical recovery

The existing classified request evidence adds contract version, explicit decision,
matched identity, response-received flag and enumerated rejection/validation reason.
No query variables, credentials, response bodies, error text, applicant values or
render identifiers are persisted. Response failures remain distinguishable from
operation/variable/header mismatches, unavailable dependencies and incomplete forms.
Both pending verified reads must settle before accepting an observation; waiting
is bounded to those requests, not whole-page network idle. A late validation failure
cannot coexist with an accepted complete observation.

Validated data is released to the existing client, then Adaptive Page Discovery,
semantic readiness, extraction and compatibility comparison run unchanged. Controlled
fixtures verify manifest/scripts → anonymous reads → rendering → all 14 controls →
four requiredness corrections/four missing approved answers. First-only, second-only
and both-unavailable fixtures test failure handling in a synthetic renderer; they do
not prove individual necessity in the real client. No writing or answers are regenerated.

V5 changes the frozen inspection scope and requires a new applicant-triggered
**Inspect Employer Form** action. No live acceptance occurred during implementation.
That action may contact the public job page, verified assets and these two read
contracts. It cannot intentionally enter answers, upload, save a draft, record consent,
submit or retry historical execution. The compact controller and Return to CareerOS
behavior remain unchanged. Changed requirements use existing targeted review, while
the historical INDETERMINATE operation remains an independent execution block.

### Response-contract diagnosis and bounded structural evidence (V6)

The saved V5 inspection `360b45e6-8315-4440-a5a8-c010b96a8fd9`
(2026-10-15 16:02:46–16:02:59 UTC) establishes partial hydration:
`ApiOrganizationFromHostedJobsPageName` reached `RESPONSE_VALIDATED`, while
`ApiJobPosting` reached `RESPONSE_SCHEMA` after its matched request received a
response. Bootstrap completed and Application was already selected. Readiness
reported `CONTAINER_MISSING`, zero controls and eight missing expected identities;
no complete observation or compatibility comparison resulted.

The historical validator used the same schema category for malformed JSON and
compound structural checks. It did not retain the rejected path, expected/observed
type, size or identity-check progress. Consequently, the saved evidence cannot
establish whether parsing succeeded, which field failed, or whether the response
was a legitimate variation or unsafe drift. The independently integrity-checked
local client bundles and pinned documents establish selections and consumers,
but cannot reconstruct that missing response. No nullable/optional variant is
newly accepted, and no captured-live-response fixture is claimed.

V6 retains the V5 acceptance contract, hashes, variables, bounds, credentials,
redirect handling and inspection-only authority. It replaces compound boolean
checks with individually instrumented checks. Optional `responseEvidence` on each
operation's existing verification record uses `ASHBY_RESPONSE_DIAGNOSTICS_V1`:

- Validation stage: body, JSON parsing, envelope, schema or identity.
- Code-defined structural path, with `[]` instead of question IDs or array indices.
- Rule and expected category; observed type, including missing and null.
- Actual buffered response byte count and identity comparison: not checked, match
  or mismatch. A schema failure does not claim that identity was verified.

Existing response condition enums distinguish size, content type, GraphQL errors,
redirects, status, unavailable responses, schema and identity. Schema evidence
further distinguishes invalid JSON, nullability/presence/type failures, unexpected
keys, unsupported variants, duplicate identities and nonempty initial values.
Unknown property names, type-name values, applicant values, render IDs, raw HTML,
responses, credentials and error messages are never copied into this evidence.
Backend validation bounds paths to a fixed structural vocabulary and accepts old
records without the optional evidence. Transport rejection before buffering retains
its existing specific condition; it does not invent a body size or structural path.

Successful and failed operations retain separate outcomes regardless of response
order. A failed required read cannot produce a complete inspection. Existing
PostgreSQL diagnostic storage/retrieval carries the optional structure without a
new endpoint, table, GraphQL client or inspection framework. For offline diagnosis,
read the latest application's `provider_form_inspections` row and its matching
`provider_form_diagnostics.inspection_id`; inspect each request's operation hash,
verification condition and optional `responseEvidence`. Reading these saved records
does not contact the employer. Old rows are not rewritten or supplemented with
inferred evidence.

The compact 420 × 680 controller remains unchanged. Known response-contract
failures and identity failures have distinct concise messages; historical uncertainty
continues separately. V6 changes the inspection scope to offer one new applicant-
initiated inspection for evidence collection. This is a diagnostic improvement,
not a verified repair of the observed mismatch. **Inspect Employer Form** may
contact the job page, verified assets and the two existing anonymous read contracts.
It must not run automatically. It grants no answer entry, upload, draft, consent,
submission or historical execution retry; a successful inspection still cannot
clear the INDETERMINATE historical operation.

### Application field-entry nullable visibility (V7)

Saved V6 inspection `b052dbd4-aa5c-4870-b57c-d3234ae6c15b` reached schema
validation for `ApiJobPosting` and rejected an explicitly null
`$.data.jobPosting.applicationForm.sections[].fieldEntries[].isHidden` value
under its Boolean type rule. The job response was 23,761 bytes. The organization
read passed validation and employer identity comparison; job identity had not yet
been checked. This evidence identifies one rejected condition, not a complete valid
job response.

Both integrity-verified saved Ashby bundles render field entries with
`fieldEntries.filter(e => e.isHidden !== true)` and skip field-title lookup entries
only for explicit true. The application-form contract therefore accepts a present
Boolean or null at this exact field-entry visibility path. True means hidden;
false and null remain eligible for rendering. The validated response is not
rewritten or coerced. Missing properties and strings, numbers, objects and arrays
remain invalid. Survey-field visibility, section visibility and every other Boolean
contract retain their existing rules.

The existing DOM-based extractor evaluates actual rendered controls and visibility;
it does not discard null metadata. Controlled hydration preserves a required Boolean
entry with null visibility through bootstrap, verified queries, readiness, extraction
and comparison, including the existing four requiredness corrections and four
missing approved answers. These fixtures reproduce the observed structural condition,
not the entire unavailable live response.

All remaining schema checks and subsequent job/employer identity checks still apply.
The query documents, hashes, endpoint, origins, variables, credentials, redirects and
size limits are unchanged. V6 structural diagnostics remain available for subsequent
failures. V7 invalidates the earlier inspection scope so the applicant can explicitly
request one new **Inspect Employer Form** test; no live inspection runs automatically.
Further response failures may still surface. Successful hydration grants no execution
authority and cannot resolve the historical INDETERMINATE operation. The existing
compact controller, targeted review and recovery boundaries remain unchanged.

### Shared visibility and bounded response mismatch collection (V8)

Saved V7 inspection `79ec60ab-5fee-4907-ab84-edfb8b12cdc1` rejected explicit null
at `$.data.jobPosting.surveyForms[].sections[].fieldEntries[].isHidden`.
Its application-form schema had passed; job identity had not yet been checked.
The organization response passed including employer identity. Both query roots
select `FormRenderParts`. In the integrity-verified saved client, the application
and survey paths both use renderer `M9`, which excludes field entries only when
`isHidden === true`. A shared internal field-entry check now accepts Boolean or
explicit null only within these two verified FormRender roots. Missing properties
and all other types remain invalid. No null coercion or unrelated Boolean/section
schema change is made.

The authoritative response validator still stops at the first failed check. Its
accept/reject decision and first-failure V1 evidence are fixed before any additional
diagnostics. Rejected responses receive one diagnostic-only pass using the same
schema checks. This pass cannot grant permission, mutate the input or release
invalid data for rendering/extraction. Candidate mismatches do not authorize rule
changes; each future correction still requires independent provider evidence.
It follows only the fixed schema depth,
skips children of malformed parents and continues independent valid branches.
Identity remains NOT_CHECKED after a schema error; a diagnostic pass does not infer
identity MATCH or replace the authoritative identity check.

Optional per-operation `responseMismatches` uses `ASHBY_RESPONSE_MISMATCHES_V1`.
Each item retains `ASHBY_RESPONSE_DIAGNOSTICS_V1`, including stage, static path,
rule, expected/observed type or presence, response size and identity-check progress.
The collection stores at most 16 items, counts at most 4,096 units of check/key work,
and uses only the existing bounded arrays/2 MiB response. There is one extra bounded
JSON parse, not a reparse for every error. Schema depth is fixed rather than recursive
over arbitrary JSON. Collection stops at its work bound; totalMismatchCount is null
when traversal cannot finish. When traversal finishes, the count describes detected
rule failures, including repeated generic array paths. Truncation is true whenever
items or traversal were limited. Invalid-parent descendants are not invented.

No raw responses, field values, question text, IDs, credentials, cookies, error
messages or dynamic property names are retained. Array paths use `[]`. Backend
validation enforces item/work/path limits; existing records without the optional
collection remain readable, and historical diagnostics are not rewritten. Existing
PostgreSQL evidence storage/retrieval carries both the original failure and the
collection. The separate collection version reflects an added stored contract;
individual V1 evidence and controller messages remain compatible.

Survey controls retain their distinct `.ashby-survey-form-container` boundary.
V9 replaces the V8 blanket survey stop only for structures classified from the
verified response and matched to the rendered controls, as described below. Hidden
entries excluded by the verified renderer do not become answerable questions.
Nullable visibility alone does not establish support for a control.

Unknown cross-origin POSTs retain their existing before-transmission block. Existing
bounded evidence records method, provider/other origin class, resource type, unknown
classification, permission denial and risk assessment. Destination/payload semantics
remain unknown; no raw origin, query parameters or body are newly logged. These
requests are separate from schema failures and gain no allowance or automatic retry.

All pinned query hashes, public variables, endpoint/origin/method constraints,
credential handling, redirect rules, response limits, discovery and execution
boundaries remain unchanged. V8 refreshes the inspection scope for an explicit
applicant-initiated test only. No employer interaction occurred during implementation.
The compact controller remains intact. Further schema or unsupported-survey failures
may remain; successful inspection never clears historical INDETERMINATE execution.


### Provider-neutral question classification and local survey review (V9)

`QuestionContext` accompanies the existing observed/application question and answer
history models. Its classification is APPLICATION, SURVEY or UNKNOWN. It retains
provider, employer/job route key, source form definition, section identity/label,
provider question path, control path, classification version and confidence. Type,
requiredness, options and availability remain on the existing question contracts;
active/inactive state represents removal from the inspected form. Null context is
explicitly legacy metadata, not inferred application provenance. Flyway V107 adds
nullable context and observed fingerprints; V108 adds nullable review activity.
Neither migration backfills or reinterprets historical records.

Application IDs retain their existing provider paths for compatibility. Survey IDs
are `survey:` plus SHA-256 of the JSON tuple (provider, employer/job key, SURVEY,
source form definition, section identity, provider question path). Display text and
ephemeral render IDs are not identity. The verified section contract has no stable
section ID, so section ordinal is used conservatively: moving a question between
sections produces a new identity requiring review. Changing section labels retains
identity but changes its observed context/version. Repeated labels and paths in
different survey forms remain distinct. Duplicate scoped identities or render-entry
IDs stop extraction; they never overwrite a question.

After the unchanged response validator and job/employer identity checks pass, the
Ashby hydration session derives a classification manifest from applicationForm and
surveyForms. The original validated response is rendered unchanged. The adapter
observes the whole application view, including survey siblings of the main form,
and binds survey controls by verified `data-field-entry-id` and field path. Application
controls retain the existing unique-path fallback. Radio/checkbox groups and choices
remain scoped to their form entry. The manifest carries source metadata, not answers.
No extra request or GraphQL operation is introduced.

Supported survey types are String, Email, Phone, LongText, Number, Boolean,
ValueSelect and MultiValueSelect when their rendered controls match the existing
extractor. Requiredness must agree between verified metadata and DOM signals.
Unknown requiredness is rejected, never defaulted to optional. Shared field-entry
visibility still accepts exactly true/false/explicit null; sections retain their
existing contract. Hidden metadata entries are excluded. Visible entries that become
hidden or disabled, or expose unverified conditional metadata, stop with
`ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED`. Survey file controls and unfamiliar types
stop with `ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED`; ordinary document controls remain
separate material requirements. Every visible manifest question must be extracted,
otherwise `ASHBY_SURVEY_EXTRACTION_INCOMPLETE` stops the observation. Duplicate
choice identities/values and missing source-form identities stop with
`ASHBY_SURVEY_IDENTITY_AMBIGUOUS`. Unknown or unbound survey controls retain
`ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED`. A successful observation therefore cannot
silently omit the survey. Diagnostics retain bounded structural codes/hashes, without
adding raw question text or answers to inspection failure evidence.

The existing compatibility engine compares survey identity/context, wording, type,
requiredness, choices and removal, including optional survey questions. A new survey
produces SURVEY_REVIEW_REQUIRED so local adoption is available even when optional;
optional questions may remain unanswered. The existing explicit local review action
adopts the inspection into the immutable snapshot and existing application question
queue. Stable external IDs make repeated adoption idempotent. Removed survey queue
items become inactive/unanswerable while their prior answer remains historical.
No answer, approval, document or historical snapshot is rewritten by a read-only
inspection alone.

Survey answers never resolve automatically through Applicant Knowledge, reusable
canonical answers, mappings, generated writing or cross-form answer authority.
Cross-form suggestions are deliberately not provided in this implementation. The
existing `/questions?applicationId=…` review route presents application questions,
employer surveys and unknown questions separately. It shows original wording,
source section, required/optional status, supported choices/type and saved approval.
The applicant saves an answer and explicitly approves it in separate actions. Every
survey write requires its current observed question fingerprint; stale requests and
inactive questions are rejected. Fingerprints include scoped context, semantics,
requiredness, type, options and activity, excluding option display order. A material
change revokes only that item's authority and preserves prior answer provenance in
history. Other question approvals remain intact. Sensitive/legal/consent/demographic
answers are never inferred, and all survey prose is applicant-authored; no AI-writing
or employer human-authorship boundary is relaxed.

The existing compact 420 × 680 controller points to this review route and retains
its current entry points and Return to CareerOS behavior. Unsupported surveys receive
a concise applicant explanation; raw diagnostics remain outside the ordinary view.
V9 retained source identities without an execution capability. The guarded selection
architecture described below extends the existing field plan; only the verified rendered-radio
contract is enabled for Ashby surveys. Local question
approval grants no employer-side execution authority.
No speculative survey payload, consent action, draft save or submission is added.
Historical INDETERMINATE execution still requires separate reconciliation.

V9 refreshes the inspection scope only for a future explicit applicant inspection.
Synthetic mixed/survey-only fixtures verify classification and local review; they
are not the Turquoise Health survey. The saved V8 attempt established hydrated
survey controls but did not capture their exact questions, counts or requiredness.
Support for that live survey remains unverified until an applicant initiates one
new inspection. New types, dynamic behavior or ambiguous identities may still stop
safely. The two GraphQL documents, variables, credential/redirect/response rules,
unknown-POST blocking, discovery, readiness, selected documents and historical
execution protections remain unchanged.

### Reliable local question review and focused companion

The existing question queue remains the answer/approval store. Its local review
projection (`/api/applications/{id}/question-review`) reads the latest active observed
scope, rather than using resolved human-task counts as answer approval. It includes
required questions needing input, questions already reviewed in that scope, and
supported surveys, preserving external identity and observation fingerprints. Profile
fields already satisfied by trusted authority do not become duplicate review work.
Applications without an observed scope retain their existing material workflow.
Reading the projection does not create answers, approve work or reconcile execution.

Save and approval remain distinct transactions. Each validates the current source
identity and fingerprint; approval also checks the exact saved answer the applicant
selected. Local writes serialize on the application row. Repeated saves of the same
current draft and repeated approvals are idempotent. A failed approval leaves the
persisted draft available. New observed versions request approval only for changed
items, without rewriting historical answers. Optional skips use a nullable,
version-scoped marker (Flyway V109); skipping is not an answer or approval and does
not grant execution authority.

Boolean decisions are stored as canonical `true` or `false`. The previous local
packet serialized explicit Boolean selections as option objects, which persisted as
approved answers but failed the plan's Boolean check and recreated the question task.
Read projections now recognize an already approved legacy object only when its exact
option identity/value matches the current Boolean contract. They do not infer from
prose, rewrite the stored value, or approve an unapproved decision. Structured
question packets no longer generate narrative writing assistance.

One shared question wizard serves the existing companion content and application
question route. Save & Continue explicitly saves then approves locally, verifies both
responses, refreshes authoritative review state and advances. Progress counts current
approved items, not optimistic clicks or recreated human tasks. Failure retains the
selected value; partial success is labelled as a draft awaiting confirmed approval.
Previous/Next protect unsaved edits, reopening resumes the first unresolved question,
and completion displays a local summary. Question identities scope drafts even when
labels repeat across forms. Optional skips remain distinct from approved answers.

While review is active, the same 420 × 680 controller shows employer/role, Current
Step, one question, progress, its appropriate control, navigation and a concise local
safety notice. Materials, complete job text and unresolved-question lists stay outside
this view. Evidence is disclosed on demand; Boolean controls never prefill from prose.
The preparation action switches into the wizard within the current controller instead
of opening an unfocused tab. Return to CareerOS retains its existing focus/fallback
behavior. Local approval grants no new employer permission. A completed verified survey
task can resume its owning batch under existing current authorization; historical
INDETERMINATE protections remain in force. No new
employer inspection, network permission or submission capability is introduced.

Recovery's **Review Application** navigation reloads the existing compact controller
with its application ID and explicit `activity=preparation` selection. It drops stale
recovery-task targeting and opens local question/material review, rather than merely
refreshing the same recovery panel. This selection changes presentation only; all
historical execution and authorization gates remain authoritative.

### Authoritative applicant continuation

`ApplicationContinuationService` projects one read-only next activity from the existing
question-review scope, required material plan, next-boundary projection, execution
ledger, provider verification and recovery contracts. The same decision is included
in Needs You packets and available through `/api/applications/{id}/continuation`.
It distinguishes incomplete local preparation, final review, supported recovery,
authorization readiness, authorized processing, uncertain outcomes, verified submission
and unsupported states. Required local approval and material readiness do not establish
historical nonexecution or employer execution support. Optional unfilled questions do
not become required. Survey approval remains local and execution additionally requires a
verified control contract and current application authorization.

Historical reconciliation takes precedence over new authorization after local work is
complete. Only the existing `canAcknowledgeRecovery` evidence check enables Resolve
Previous Attempt. An adopted inspection is evidence of current form structure, not
proof of an earlier outcome. When the historical attempt lacks sufficient safety proof,
the controller reports that no safe recovery action is currently supported, preserves
the original INDETERMINATE state and offers no repeat inspection, upload or submission
as a remedy. Other unsupported capabilities remain visible in optional details.

The existing companion renders the decision as Current Step with a compact question
count and selected-material summary. Completed work no longer falls through to the
legacy Save & Continue/material-upload packet. The final question's confirmed approval
refreshes the authoritative packet and opens the actual continuation activity in the
same controller. Editing completed questions or materials remains explicit; completing
that review returns to the current decision, not a preparation/recovery loop.
Navigation refreshes the decision before opening an activity and cannot grant authority.

Final authorization continues through the existing full application execution contract:
exact employer/job/destination, approved answer scope, exact document identities,
restoration, uploads, validation and one final submission attempt. Its explicit action
is labelled Authorize & Submit. The unified review does not substitute legacy upload-only
permission. Existing material-change stops, scope hashes, idempotency, supervised
presence/hand-back and provider verification remain authoritative. Submission is called
verified only when the confirmed execution has accepted provider verification evidence.

Save for Later is a direct button. Its local endpoint uses the existing owned-task
save-for-later transition, confirms persistence before exit, and does not alter answers,
material selections, execution authority, history or application submission status.
Closing while previously authorized execution is processing does not revoke permission.
No new employer-side capability or recovery proof is introduced by this projection.

### Evidence-backed historical reconciliation

Historical reconciliation is a provider-neutral local domain, separate from preparation,
answer approval and execution authorization. `historical_reconciliation_events` retains
application/operation ownership, evidence provenance, SHA-256, immutable file references,
independent assessments, linked evidence IDs and superseding decisions. Database triggers
reject updates and deletes. Original operation outcomes, events and permissions are unchanged.

Applicants can provide structured descriptions and optional PDF/PNG/JPEG attachments
(maximum 5 MB), or record that no evidence is available. Attachments use the existing
atomic local-storage abstraction in a separate reconciliation directory. Duplicate bytes
within an operation reuse the evidence record. Downloads verify hashes, require matching
application/operation/evidence ownership, force attachment disposition and disable caching.
Evidence is never sent to employers, included in ordinary diagnostics, selected as application
materials, or processed by an LLM. References and descriptions are private applicant data.
The existing deployment is a local single-applicant application; this is not multi-user
identity isolation. A hosted deployment requires authenticated ownership before exposing
these APIs. Local storage should remain in the applicant's protected account and backups.
Evidence is retained indefinitely while uncertainty remains: no automatic purge or silent
expiry occurs. A later retention workflow must preserve audit hashes/references and record
an authorized disposal; destructive evidence management is not implemented here.

All applicant intake remains UNRESOLVED / REVIEW_REQUIRED, including apparent employer
receipts and screenshots. It does not authenticate the source. Independent review uses a
separate fail-closed credential (`careeros.reconciliation.reviewer-token`, at least 32
characters, plus `careeros.reconciliation.reviewer-id`), configured outside applicant UI.
Both are empty by default. The local review endpoint accepts the credential only in
`X-Reconciliation-Reviewer`; do not place it in URLs, browser applicant bundles or logs.
The reviewer must be independent of the applicant. Deployment operators are responsible
for assigning that role; this application does not provide an external verification service
or reviewer staffing. Without it, evidence remains pending and the applicant should obtain
an identifiable employer response. No provider status query or GraphQL permission is added.

Deterministic review requires employer, requisition, applicant and historical event
correlation, authenticated source, evidence date and a documented verification method.
Every evidence item must be reviewed against the latest audit event; stale decisions and
conflicting outcome claims remain unresolved. No-change additionally requires affirmative
coverage of answers, drafts, attachments and submission over the historical risk boundary.
Missing receipts, blank forms, empty controls and recollection never meet that requirement.
The four distinct outcomes are CONFIRMED_SUBMITTED, EXISTING_DRAFT_OR_ATTACHMENTS,
VERIFIED_NO_APPLICATION_CHANGING_EFFECT and UNRESOLVED. Reviewed submission updates the
application-facing continuation projection and records Applied with a submitted lock for a
Saved/Preparing application, using an independently verified submission date and SYSTEM
history linked to the decision. Later lifecycle states are preserved. It permanently blocks
duplicate authorization. It does not rewrite the historical operation or assert that an
applicant-supplied report is provider verification. Existing drafts/attachments remain blocked
pending a separately supported resume mechanism. Conflicts remain blocked pending further
investigation; this version has no evidence-rejection adjudication tool.

No-change is not execution permission. A subsequent adopted inspection and renewed approval
of that inspected snapshot are required before the historical blocker can be excluded from
new-operation readiness. Any later evidence invalidates that clearance until re-reviewed.
Expired permissions and consumed grants cannot be replayed; current scope, compatibility,
provider capabilities and fresh explicit applicant authorization still apply. Historical
reconciliation grants no survey capability; execution requires currently verified adapter
support. No historical safety declaration is reconstructed retroactively. These historical
no-change rules do not convert current-operation attachment recovery into a finding that
an earlier uncertain employer interaction had no effect.

### Global workflow action and blocking-state rules

Never hide an action inside a disclosure whose label repeats the action or action group.
Use `WorkflowActions` for directly visible primary/secondary controls; keep one primary
workflow action and visible editing, save, cancellation or navigation actions. Disclosures
are for supplementary explanations, evidence and advanced diagnostic information. The
source-level workflow-action regression test rejects known redundant disclosure labels
across screens. New labels must follow the same rule, not evade the test vocabulary.

Every blocking state must state the reason, required evidence/capability, next supported
action, and explicit limitations when no safe action exists. Completed preparation is a
summary, not the next task when historical reconciliation blocks execution. Recovery opens
local evidence review, never inspection or authorization. No-evidence reporting preserves
uncertainty and offers a copyable employer inquiry that CareerOS does not send. Save for
Later remains directly visible. The existing 420 × 680 controller and Return to CareerOS
focus behavior remain shared; recovery content scrolls within that controller, with labelled
native controls, keyboard focus on the new activity, and no full job description or document
manager in its completed preparation summary.

### Native Ashby preparation verification

The registered Ashby adapter fills fields by the frozen external control identity and
reads back every text, numeric and Boolean value before reporting preparation success.
A failed readback stops subsequent planned fields. The generic single-file capability
accepts the exact authorized résumé or cover-letter input; the legacy résumé-only
entry point remains restricted to the résumé field. Upload-response correlation uses
the actual authorized field rather than assuming that every attachment is a résumé.

A populated native file input proves selection, not employer attachment completion.
Retention requires visible attachment completion, a matching displayed filename, or
an employer remove/replace indicator, without pending/error state or a remaining
upload action. Selected bytes without completion remain indeterminate and cannot
justify an automatic repeat.

Continuous preparation uses the same session-specific guarded observation loader as
initial preparation before restoration or upload. Successfully classified metadata is
retained only for its current page and URL; main-frame navigation invalidates it.
Later compatibility checks still re-extract controls and compare the approved scope.
Classification alone grants no survey execution authority and does not relax inspection permissions.

Batch outcome summaries join the existing batch delegation to its execution operation.
A submitted item alone does not establish autonomous confirmation. Confirmed operations
are distinguished by recorded applicant assistance; delegated writing completion uses a
system-specific task reason and is not counted as applicant assistance. Unsupported,
eligibility, authorization, technical-failure and uncertain outcomes remain separate.

### Guarded selection execution and survey participation

The existing approved-field plan now carries optional `GUARDED_SELECTION_V1` bindings.
These preserve APPLICATION/SURVEY classification, provider/job, canonical identity,
source form and section identity, provider field identity, requiredness, availability,
conditional state, exact selected option/value, normalized option-set hash, current
question/form fingerprints, local approved-answer version and provider contract version.
The answer version hashes question identity, review/update timestamp, observed fingerprint,
approved value and explicit-skip fingerprint. No reusable-answer inference is introduced.

New immutable binding tables reference approval items and plan items without backfilling or
rewriting historical rows. Binding data enters the existing preparation hash only when
present, preserving legacy hashes. Membership requires a complete binding whose selected
value matches the frozen approval. Current planning, restoration begin and submission
validation recheck versions and capability support. Full applicant authorization still binds
the entire preparation hash; local question approval and a technical field plan are not
employer execution permission. Survey execution requires the existing full application root,
not a standalone preparation or legacy restoration shortcut. No second worker or submission
engine is introduced.

Providers must opt into `GuardedSelectionProviderContract` on the backend and an explicit
verified `guardedSelections` adapter capability on the worker. Ashby registers the narrow
`ASHBY_RENDERED_RADIO_V2` SINGLE_SELECT contract described below. The capability declares supported types and explicit skip
semantics. Synthetic contracts exercise SINGLE_SELECT; unknown types, conditional fields,
hidden/inactive controls, missing or ambiguous identities and unsupported skips fail closed.
Optional unanswered questions are not approved skips. An approved skip binds to the current
question fingerprint, requires independently verified provider skip semantics, and verifies
that no employer value exists; it never clears an existing selection.

Completing the canonical survey wizard triggers the existing Needs You reconciliation.
Only the exact current-session task with an approved or deliberately skipped question,
matching fingerprint and a current READY guarded selection binding is completed. Its
activity receipt is preserved. The existing local-answer continuation resumes only owning
batches, retaining pause policy and all execution checks; it creates no new applicant
permission and does not renew expired scope. Unsupported controls, changed questions,
stale sessions and unapproved answers remain unresolved. Ordinary GET progress reads do
not complete tasks or resume execution.

Ashby Yes/No preparation and captured-answer restoration recognize the provider's visible
`data-option=yes/no` buttons within the exact field entry. The worker clicks the approved
visible option and checks both `aria-pressed` states against the underlying checkbox.
Conflicting state, duplicate options, unavailable controls, submit-capable native-form
buttons and changed widget structure stop preparation. Hidden checkbox assignment is not
used as a substitute for the visible interaction.

The legacy, unverified Ashby selection candidate also supports scoped radio groups in controlled
fixtures; production uses the narrower rendered-radio contract described below. It preserves the approved option ID/value while resolving a current rendered ID.
Ephemeral prefixes may differ only under the exact provider field/ordinal ID grammar,
unchanged complete ordered values and labels, a single group name and the verified
form/section/field manifest. Labels alone cannot authorize a mapping. Post-action readback
requires exactly one matching checked option. Explicit optional skip verifies an empty
group without clicking or clearing; required skip is rejected. These primitives do not
register a live provider contract or establish complete survey submission correlation.

Controlled fixtures exercise the observed native file inputs and visible Upload File
chooser through the existing upload observer, including automatic transfer, filename before
acknowledgment, rejection and timeout. Real headed-browser fixtures exercise same-session
review, revalidation and cancellation through the existing continuous session. The production
read-only inspection entry point now retains its existing browser through the supervised
session and command channel. A claim-token-bound endpoint links the inspection to an existing
session/task record before browser contact, serializing ownership on the application row.
The compact controller directly exposes view, return, save-for-later and close actions;
inspection tasks remain visible independently of historical execution eligibility. No separate
handoff subsystem, execution permission or database migration is introduced.

Initial discovery and return-time verification remain bounded. Applicant review is untimed
while the existing command heartbeat maintains ownership. The read-only request guard stays
installed throughout; retained contexts also deny WebSocket connections. During review the
worker only handles focus/return/cancel commands and heartbeats. Return rechecks destination,
requisition, form identity, complete structure and a private in-browser state digest. Input and
change events also invalidate review, including edits subsequently reverted. Changed state is
never captured as approved answers or adopted into preparation; it requires reinspection.
Cancellation, failure and normal completion close the same browser and settle its linked task.
A recorded changed/cancelled review exposes the existing explicit read-only inspection action
again; it never retries automatically or renews employer-changing authority. Other unchanged
blocked inspections retain their existing no-automatic-repeat policy.
Worker exit cleans up its owned session. Other tasks cannot control the inspection session,
and a pending command cannot be replaced by another non-cancel command.

The shared field executor preflights all guarded selections, checks current full authorization
and provider identity/surface before each operation, uses exact option identity and performs
readback. Application fields, guarded selections, document transfers and final validation stay
in the same ordered execution plan. Mutation intent is persisted before selecting. Bounded
checkpoints contain plan-item identity, phase/state and failure category, never answer values.
A database uniqueness constraint rejects replay of a begun initial selection. Restoration uses
its existing single-use authority and progress ledger. A failed readback or interrupted session
remains uncertain and stops later work. Successful survey readback never substitutes for file
upload acceptance or final document identity checks.

The saved Ashby entry bundle was rechecked offline against the saved manifest's integrity:
`sha384-iyVSo2xCxWP4IvQL0B9BLV/8aSbSqZW1o6zIM4jAyJoKTpWhiWDsT+ylc+jVV8FP`.
Its shared renderer emits `data-field-entry-id` and `data-field-path`. The current verified
inspection manifest binds those entries to sourceFormDefinitionId, section context and field
path. Section position alone is not execution identity. The saved submit call supplies the
main render/action/definition identifiers and `surveyIdentifiers` containing each survey's
render/action/definition identifiers. Its success union selects only `_`; successful survey
results do not include independently correlatable form IDs. Both saved entry bundles were
rechecked against their own integrity manifests. The saved live observations have three
optional radio questions in one survey source form: question/context and ordered option
values/labels agree across observations, while rendered option IDs change. That structural
evidence does not certify stable live group mapping or aggregate receipt correlation. Client-side `every(success)` does
not establish that the provider returned every expected form or prove a positional identity
contract. An exact live option widget mapping and optional-skip participation contract are also
not established for the saved Turquoise Health form.

`AshbyGuardedSelections` registers `ASHBY_RENDERED_RADIO_V2` for classified native
survey radio groups. Read-only public inspection of the [Turquoise Health Brand Designer
form](https://jobs.ashbyhq.com/turquoise-health/2bdb55b3-a515-467f-83db-9a16a10db814/application)
established the rendered structure: `.ashby-survey-form-container`, an inner application
container and section containers, exact `data-field-entry-id`/`data-field-path`, a radio
fieldset, a question title and associated option labels. The inspected inputs have a shared
render-entry name and IDs ending in `_<field>-labeled-radio-<ordinal>`. They have no explicit
value attribute, so exact associated labels supply their values. No applicant controls were
changed during inspection.

Source-form identity comes from the verified hydration classification, never a fabricated
DOM source-form attribute. Execution matches every rendered field entry in that survey to
the current manifest and checks its section, question wording, requiredness, group name,
complete ordered labels/values, enabled visibility and unique option identity. Stable option
IDs retain the field and ordinal while excluding only the verified ephemeral render UUID.
A changed label, option, section, conditional marker, mixed widget, missing manifest or
navigation invalidates execution before selection. Exact checked-state readback follows
interaction. Optional approved skips require an empty group and never clear an existing value.

Optional and required radio answers use the existing approved-field, restoration, upload,
and submission path under current full-application authorization. Application confirmation
uses the existing visible receipt rules; separate survey transport receipts are not certified.
Within this Ashby survey contract, searchable dropdowns, multiselects, conditional widgets
and unverified radio structures remain unsupported. Legacy native-select fixture primitives stay
UNVERIFIED and are not a production dropdown capability. Historical records and the locally
approved answers in snapshot 10469 are unchanged.

Submission contracts carry expected form participation derived from the approved snapshot.
Structured per-form receipts require exact verified form identities; positional/count-only
survey success does not certify those identities. Separately, the Ashby browser verifier
accepts a new, visible application-specific success message at the same employer/requisition
after the active application controls disappear. That public confirmation is sufficient to
record application receipt without GraphQL response data or separate survey receipts. It
does not assert independently verified survey participation. Stale, hidden, generic and
wrong-requisition messages do not qualify. Missing confirmation remains unconfirmed and
cannot authorize another submission. Existing authorization and single-interaction gates
still apply; this is not a historical-status query and inspection permissions are unchanged.

Upload completion may likewise be established by a visible accepted attachment state or
the exact selected filename rendered in its upload widget, with no pending action,
progress or error. A native file input value alone is only file selection. Transport
observations remain supplementary evidence; they are not required for visible completion.

Survey controls outside the verified rendered-radio contract remain blocked. Historical
restrictions and current explicit applicant authorization apply independently. No
employer contact is needed to exercise controlled fixtures or inspect saved client evidence.

### Canonical selections and automatic local recovery

Applicant SINGLE_SELECT review persists the exact option value. The execution boundary
resolves that value to exactly one active option in the current verified question. It
freezes the resulting option ID and value in `SelectionExecutionBinding`; it does not
rewrite the saved answer. The reviewed option-set digest must match the observation,
including IDs, values and labels (order is immaterial). Missing/duplicate values, changed
IDs or sets, stale approval/fingerprint, cross-form identity and unsupported controls
remain non-executable. A legacy structured answer is accepted only as an exact ID/value
pair validated against the same option set. Bindings and explicit skips still require a
verified adapter contract and normal applicant authorization. This repair does not
certify live Ashby survey execution.

`LocalWorkflowRecoveryService` is a local consistency layer around existing preparation,
task and continuation services, not an employer retry engine. The companion's existing
continuation contract invokes a consistency check. Merely opening a page, having paused
work, lacking applicant input, or encountering an unsupported provider does not create a
repair. A positive allowlisted invariant failure is required:

| Recovery class | Supported behavior |
| --- | --- |
| A | Refresh a stale stored continuation projection, rebuild an inert approved-plan preview, or recalculate a pending local material task's derived presentation. |
| B | Rebind one pending local upload-review task to its exact current approved session, with intact canonical references, no execution lineage attached to the task chain, and no active execution. |
| C | Stop on unknown schemas/structures, ambiguous task chains or ownership, changed approvals/documents, active or expired execution permissions, and unrecognized failures. No attempt replacement is implemented. |

Historical uncertainty, confirmed submission, existing drafts, uncertain uploads and
unsupported survey behavior remain independent execution blocks. An unrelated Class A/B
repair may succeed without clearing any of them. Original operations, grants,
reconciliation assessments and applicant decisions are preserved. No grant issuer,
provider client or launcher is available to the recovery service. Rebuilt previews are
not `approved_field_plans`, execution contracts or delegated permissions.

A failure fingerprint binds tenant, applicant, application, relevant task/session,
classification, failed invariant, canonical state digest and strategy version. A durable
unique claim is committed before repair. One claim per fingerprint is allowed; reloads,
duplicate deliveries and process restarts do not replenish its budget. A three-claim
per-hour ceiling also covers correlated applications for the same tenant/applicant and
requisition. There is no escalation to increasingly invasive repairs. An abandoned claim
older than two minutes is recorded as interrupted and requires developer investigation.

Activation reacquires the application lock, verifies principal/ownership and canonical
versions, locks relevant canonical rows, stages the replacement view, applies only the
allowlisted local task transition, and verifies preserved applicant work and documents.
Projection activation and the verified outcome commit together. Failure rolls back the
local transition and projection while the durable claim receives a bounded failure
classification. Previous task references and projection versions are retained in the
transition audit. No answer values or document contents enter diagnostics. Successful
repairs return to the freshly calculated authoritative continuation; they do not add a
window, reset wizard, Start Fresh action, or applicant-visible technical recovery state.
An unresolved local failure offers the existing Save for Later and Return to CareerOS
controls. Historical reconciliation remains the primary applicant blocker when relevant.

**Ownership deployment prerequisite.** This feature does not introduce authentication
into the existing desktop application. Automatic writes require a trusted server
`Principal`, an administrator-provisioned `local_workflow_principals` membership, and an
exact `local_workflow_owners` tenant/applicant/application binding. Request-body ownership
claims and browser headers are not trusted identity sources. An unauthenticated or
unregistered caller receives ordinary canonical continuation without automatic writes.
No legacy applications, PRIMARY profile ownership or historical operations are backfilled.
Application 9354 is not registered or repaired as part of development. Deployments must
provision ownership from their authenticated application-creation path before enabling
this facility; arbitrary applicant self-registration is intentionally unavailable.

`HistoricalExecutionInheritanceService` additionally correlates registered applications
using tenant/applicant ownership, employer identity and the stable job, normalized
requisition URL or verified external form key. Relevant historical activity on another
application blocks upload/full-execution/submission readiness and current execution.
Changing local task, attempt or application IDs cannot clear that block. Matching employer/requisition history with unknown ownership also blocks execution; it
is not assumed to belong to a different applicant. Known distinct tenant/applicant
ownership remains isolated. Absent verified requisition identity, local recovery cannot
invent clearance; existing same-application historical protections remain authoritative.

Operational monitoring uses `local_workflow_recovery_attempts` plus bounded application
logs. Inspect classification, invariant, strategy/version, before/after digests, local
transition references, outcome, verification, duration and escalation flag. Investigate
interrupted claims, frequency limits or repeated validation failures before any manual
intervention. Do not delete claims to replenish retry budgets, alter canonical answers to
satisfy a projection, renew permissions through repair, or treat a synthetic success as
historical employer evidence. No support contact is displayed unless separately configured.

Controlled verification includes review-save-approve-database-reload selection tests,
PostgreSQL local repair/concurrency/rollback/crash scenarios, and the actual 420 × 680
companion against an isolated backend. The browser fixture supplies test-only trusted
identity and synthetic shell metadata; question review, persistence, recovery and next-step
contracts are real. External requests and employer execution remain prohibited.

### Applicant recovery and controlled workflow verification

The canonical continuation projection separates unresolved history, reviewed existing drafts,
current-form review after independently verified no-change evidence, final authorization,
execution and verified outcomes. These are projections of existing evidence and execution
records, not a second workflow engine. Existing drafts have no automatic resume capability.
No-change review still requires current inspection, compatibility, approvals and fresh consent.

The applicant recovery endpoint (`historical-reconciliation/{operation}/applicant`) returns
only a review summary, saved applicant information and a copyable employer inquiry. Its
intake accepts evidence type, file or description and optional reference/date. CareerOS records
all such intake as unresolved pending independent review; a file is never authenticated by
uploading it. Review is unavailable unless a separate authorized reviewer is configured.
The original audit GET requires `X-Reconciliation-Reviewer`; complete append-only events,
original scope, hashes and execution timeline remain available there. Applicant downloads
continue to verify stored evidence integrity. Neither projection nor intake issues authority.

Applicant continuation no longer requires Review Recovery Evidence or Resolve Previous Attempt.
The conservative evidence intake remains available internally; unresolved actions are described
as specific attachment or submission checks. Technical audit history and outcome classification
are absent from ordinary applicant presentation. Supplemental
saved information may use a disclosure; workflow actions, Save for Later and Return to
CareerOS remain directly accessible in the existing compact controller. Final consent shows
the employer, role, application/survey answer counts and exact selected filenames before
Authorize & Submit. Detailed approved values remain available for review.

Disposable PostgreSQL/browser fixtures exercise persisted review, evidence intake, consent
and verified outcome reporting. The controlled browser journey uses saved approvals and
selected material bytes through the existing execution APIs, field plan, upload authority,
journal and retained supervised session. It verifies native field readback, exact survey
option identities, ordinary file selection and a separate Choose File/Upload interaction.
Filename visibility is checked before completion; a correlated upload acknowledgment and
visible completed state are required afterward. Review retains the same page and session.
A detached control causes another observation/review pass without repeating either upload.
Existing explicit final authorization gates one submission, followed by visible confirmation
correlated to the application and all expected main/survey forms. Employer responses and
applicant review commands are synthetic; the browser cannot contact a live employer.

Native field preparation fails closed on changed values or conditional control structure.
Successful empty HTTP responses are accepted without attempting JSON parsing. Updates to
an existing supervised session serialize on its row so concurrent heartbeats cannot erase
newer applicant commands; command-version acknowledgment remains required. These changes
use the existing schema and protocols, without a separate browser recovery subsystem.
Such fixtures certify local integration only; they neither establish a live provider contract
nor reconcile any historical employer interaction. Unregistered live survey capabilities,
uncertain mutations and incomplete receipts continue to fail closed without replay.

### Current approved-answer continuation

A newer waiting preparation with ready required fields and an unresolved historical upload
can expose Continue to pre-filled application rather than inheriting an older applicant-led browser.
The button discloses and grants scoped preparation consent in one click. Ordinary navigation
grants no authority. Explicit preparation consent binds the current plan hash,
creates an existing preparation approval and single-use field execution authorization, and
uses the existing worker. An older applicant-led browser can be retired only when it belongs
to superseded preparation and has no manual final-submission consent. Other active owners
and in-flight mutations remain blockers.

This exception path establishes the existing companion controller and readiness before
launch or authorization consumption. The guarded preparation engine verifies employer
identity and surface, fills supported approved fields, and reads them back. Unsupported
optional surveys remain saved and do not prevent supported required fields; no optional
answer is silently claimed as executed. The same browser remains available for specific
attachment/survey assistance. Return Control rechecks its identity and required controls;
it does not replay uploads or manufacture submission authority. A separate upload or
submission authorization is still required before either action. Historical INDETERMINATE
records remain unchanged, and a blank current form does not reconcile earlier effects.
Normal fully authorized automation retains its existing path without controller readiness.

Scoped supervised preparation can now use explicit consent for supported approved answers
and the selected documents together. The continuation validates the current plan hash and
selected document identities/names, creates current preparation approval, and delegates to
the existing scoped upload operation and worker. The existing delivery filename rules,
byte capabilities, field readback and browser-visible attachment verification still apply.
The session pauses for review without submission authority. Manual completion remains an
explicit fallback and does not replace this prepared-browser entry.

A fresh upload may be independent of an old INDETERMINATE operation only when durable
reconciliation records a pre-interaction contact failure with no document/submission
authority, the old execution permission has expired, and its journal contains no field,
provider-mutation, material-interaction or successful-completion event. Any associated
material authorization or historical-review event prevents this exception. The old record
remains unchanged; this rule neither clears historical uncertainty nor permits replay or
submission. A blank current form is not evidence for this decision.

The prepared-browser continuation discloses selected filenames before its authorization
button. That same explicit click accepts readiness for the newly authorized preparation
session after the existing companion is established; there is no second preparation
consent page. Current plan, document selection, session ownership and launch checks remain
in force. Manual fallback retains its separate readiness prompt.

After verified preparation, the existing Human Finalization boundary presents prepared
review instructions, handback and applicant outcome reporting in the same controller.
Comments are stored as applicant feedback in the existing intervention journal, including
when the applicant reports an outcome. Explicit manual final-submission consent remains
separate from preparation; CareerOS does not click Submit in this path. Supported passive
provider observation can record confirmation independently. An applicant report of accepted
submission uses the existing manual-submission handler to record Applied with the current
date and close the owned browser. An uncertain report does not mark Applied. User reports
and independently observed confirmations retain their distinct provenance.

The editor's current-action projection remains authoritative for Start, Continue and
status review. A CHECK_STATUS or REVIEW action cannot fall through to a new batch start.
A proven read-only terminal failure can offer Start a New Attempt through the existing
retry service, preserving its prior session and requiring fresh scoped authorization.
Unknown employer mutations do not qualify. A failed or expired browser retains its
recovery explanation rather than reporting a usable handback or a successful completion.

Apply Entirely Myself is the explicit full-form fallback in the existing supervised
browser, not a promise of prefilled answers or attachments. Mark as Applied is directly
available in Application Progress for saved/preparing applications. Its existing manual
submission dialog requires the applicant to choose the actual date and optionally add
confirmation notes. This records USER provenance, prevents further automated submission
and preserves historical operations; it does not reconcile an indeterminate upload.

A failed pre-interaction preparation can restore a saved review checkpoint through the
existing preparation lifecycle. Recovery requires durable failure journals, no field-result
or upload/submission action records, expired prior execution permissions, and no active
browser, inspection, execution or unresolved manual-submission consent. Every earlier
operation must satisfy the existing no-interaction proof. Missing or contradictory evidence
keeps automatic retry blocked and explains the current failure rather than selecting an
older historical recovery screen.

Checkpoint restoration appends a retry session linked to the failed session and copies the
saved form model with its original observation timestamp and fingerprint. It does not
reconfirm the employer identity or claim a new inspection. Failed sessions, operations,
authorizations and journals remain unchanged. The next explicit preparation click binds
current answers and document identities, creates new approval/execution lineage, and
revalidates the live form through the guarded session-specific adapter before interaction.
It grants no submission authority. The original companion review and manual-outcome
controls remain available after verified preparation.

### Needs You activity completion and controller handoff

The companion controller uses one activity-completion receipt for accepted local
assistance, verified CAPTCHA or field handback, read-only review, and confirmed
submission. Completing assistance does not mark an application Applied. Submission
continues to use the existing finalization and application-status handlers; the
outcome provenance distinguishes applicant reports from independently observed
provider confirmation. Explicit provider rejection remains separate from an
unknown outcome, and conflicting visible receipts remain uncertain.

Completion is recoverable from the existing task and intervention journal.
A resolved task alone is insufficient: the read-only receipt requires accepted
local/handback evidence, verified intervention completion, an ended read-only
review, or a confirmed finalization with Applied status. Cancellation, task
removal, feedback, and deferral do not establish completion. Applicant comments
remain scoped to their application and task and do not grant execution authority.
Pending comments must be saved before controller completion or closure proceeds.

The next-task drawer derives candidates from the canonical Needs You queue and
preserves its ordering. An application lock protects selection; pending state,
current preparation lineage, cancellation, and active ownership are rechecked
before the existing task-start transition. Navigation creates no employer-action
authorization and launches no employer browser. The same controller navigates
only after the applicant selects the next task. Otherwise its visible ten-second
deadline closes the companion, with a manual-close explanation if the browser
blocks scripted closure. An empty drawer is never displayed.

Deliberate applicant-led entry uses the existing controller-presence and readiness
acknowledgment without asking the same readiness question again. Batch
interruptions retain readiness and deferral. Fully automated execution does not
require the companion controller.

### Missing job context after form observation

Job context is conditional: reuse a saved description or a current, identity-compatible
job-context observation. Only if neither exists may the observation adapter read the
posting description. Greenhouse reads its unique posting-description container, excludes
applicant controls, and supplies the source URL and title for shared canonical-posting
validation. Existing applicant-edited descriptions are not replaced.

The existing preparation continuation can also acquire context after a form observation
has been saved. It requires the latest application's waiting session, latest snapshot,
matching checkpoint fingerprint and unchanged posting URL. This path does not create
another snapshot or session. Employer execution/upload records, prior field authority,
active supervised sessions and submitted or locked applications prevent this local
recovery path from being used to bypass employer-operation reconciliation.

The existing observation worker has a context-only mode: public GET/HEAD requests,
no applicant field interaction and no execution authority. Unsupported or unverifiable
context becomes an application-specific Job Details task. On successful local recovery,
the existing failed batch item can return to its queue, retaining its original failure
event. Current batch scope is reused; expired scope requires the existing explicit
batch authorization and is never renewed by context capture. Other applications do not
share the context-recovery lock.

Cover-letter selection in the application editor uses the writing selection projection
independently of Needs You or preparation computation. Selection, employer upload and
submission evidence remain separate. Context recovery grants no provider execution
capability; final submission requires the provider's independently verified adapter
and submission policy.

### URL-only job intake

The tracker’s Add Application drawer offers Paste Details, Paste URL and Enter
Manually. Paste URL calls `/api/jobs/url-intake` with `collectOnly`; the existing
intake session retains the capture until local completeness checks finish. The shared
`OfficialJobPostingSource` port supplies read-only discovery before an application
exists. Ashby uses its existing official-posting source; hosted Greenhouse and
Lever provide public posting adapters through that same port. This does not add
Lever application execution or grant preparation/submission authority.

Paste Details uses a conservative local text parser, retains the full original text
and source link, and treats the result as applicant-provided information. It does not
certify employer identity or applicant eligibility. Manual entry reuses the existing
Job form; contextual entry for an existing job reuses the Application form in the
same drawer. Both save through the existing canonical intake/application services.
No additional persistence model or browser engine is involved.

The parser recognizes labeled and employer/title-first headers, contextual workplace
statements and geographic restrictions. References to remote skills, hybrid job duties,
stipends or project budgets do not establish work arrangement or base compensation.
It retains exact, one-sided and ranged compensation without annualizing it. Missing
bounds stay null; unspecified currency uses XXX in the existing non-null currency
field instead of assuming USD. Original units and wording remain in salary notes.
Different compensation statements or explicit identity alternatives produce focused
questions rather than a general review screen. The original description is unchanged.

Pasted and URL-discovery drafts retain separate source links and per-method duplicate
choices. Source revisions invalidate obsolete asynchronous results. Inputs are disabled
while saving, failed saves retain drafts, and successful saves clear completed intake
state. The drawer owns embedded session polling; the standalone companion retains
its existing polling and controller-presence responsibilities.

Complete extraction saves without another review screen. Missing employer, title,
description, salary or work arrangement produces only the unresolved questions.
Not listed compensation remains null; its units remain in compensation notes when
provided. Not specified work arrangement remains UNKNOWN. A restricted or ended
browser capture offers Paste Details with its original URL and captured values retained.
Opening, switching or closing the drawer does not create an application.

Discovery uses GET-only official endpoints on a fixed hostname allowlist, public
DNS-address checks, HTTPS certificate verification, time/response-size bounds and
no redirect following. Credentials, private/local destinations and custom ports
are rejected. Unknown public sites use the guarded read-only intake worker described
above. Intake scope cannot be used to bypass application execution permission.
Authentication restrictions, malformed data and unavailable postings return a
retryable applicant result; no placeholder job is fabricated.

Provider job identity unifies posting/application suffixes, tracking queries, and
Greenhouse hosted aliases. A short transaction serializes matching URL intake and
reuses canonical Job/Application services. New records start Saved/Not Approved.
Date Applied remains blank. Confident duplicates reveal the existing record without
overwriting it; ambiguous matches require a focused choice. An applicant may explicitly
identify a different text-only opportunity without inventing a URL. Matching URL saves
share the same transaction claim across pasted and official-source requests.
Existing application statuses, documents, authorization and applicant corrections
are preserved. Reobserved official text is appended through the existing context
observation store without triggering execution or reopening historical work.

Verified structured fields populate the canonical job. Missing compensation stays
null; an unspecified arrangement stays UNKNOWN. Ashby `isRemote` alone is not used
because it also covers hybrid work. Employer HTML sections remain in the saved
plain-text description, including required/preferred qualifications and benefits.
The existing remote-only eligibility policy evaluates new records and preserves
search-wide requirements and application exceptions. Geographic/work-authorization
facts remain available in employer text; intake does not claim they have all been
resolved or infer them from headquarters. Eligibility coverage is not a blanket
certification of applicant eligibility.

The existing editor remains the correction workspace. Official source text,
URL, timestamp and fingerprint remain separate from applicant corrections.
An unchanged deferred official capture retains its original source and observation
timestamp. Corrections use applicant-reviewed provenance instead of being represented
as independently observed employer data.
Duplicate intake preserves existing canonical values rather than overwriting
applicant information with a new extraction. Controlled headed tracker tests use
real canonical services with isolated public-source responses for all three
providers; they do not establish compatibility with every hosted, embedded or
authentication-protected job source.

## Applicant information and question readiness

Applicant Profile is the reusable-information workspace. Its collapsible sections
present the existing profile form, approved-answer CRUD, applicant knowledge and
material summary without merging their storage. General `/questions` and
`/approved-answers` navigation redirects to `/profile#answers`; application-specific
question links retain the existing question review. Profile fields own personal
information, Approved Answers owns reusable approved wording, Applicant Knowledge
owns structured experience, and application question versions retain employer-specific
responses and approval history.

The optional profile `date_of_birth` is a PostgreSQL DATE and Java LocalDate, transported
as an ISO calendar date. Existing profiles remain valid with null DOB; null DOB is
omitted from the profile response to preserve existing authority serialization.
Profile save validates calendar dates, rejects future dates and dates more than 130
years before the current UTC date, and uses existing verification/versioning. There
is no minimum age for maintaining a profile. DOB is not inferred from other fields.

Plain age-threshold questions resolve dynamically from a verified profile version
and the current UTC decision date. Threshold anniversaries use calendar arithmetic;
a February 29 birthday reaches a non-leap-year anniversary on March 1. This is an
arithmetic convention, not a universal legal-adulthood rule. Ambiguous legal questions
and future-start-date wording without verified date context require clarification.
Derived authority contains the Boolean result, threshold, profile version and decision
date, not the DOB. It does not create a separately stored authoritative age or rewrite
historical answers. Conflicting approved values remain reviewable. Saving a DOB does
not authorize sending it to an employer.

Factual readiness is distinct from control readiness. A raw custom selection control
cannot itself establish that the factual answer is unknown. Question review first
resolves valid profile, derived, reusable and application-specific information, then
uses existing observed options and selection contracts to evaluate execution. Plain
Boolean results match only unique observed Yes/No or True/False choices; no option
identifiers are invented. Missing age facts can be approved locally through Yes/No
controls even when employer options have not been observed. That approval does not
prove employer selection, grant mutation authority, or mark the field entered.

Opening Needs You waits for the existing bounded, authorized option-discovery/open
operation before loading question review. Existing snapshot freshness, expiration,
uncertainty and active-session guards still apply; opening a controller grants no new
employer permissions. While investigation runs the controller reports that it is
checking requirements. Known answers with unverified controls remain interaction
items rather than repeated factual questions. Counts distinguish available answers,
factual review and pending employer interactions, and local approval alone does not
close a controller that still needs interaction assistance.

An available application-owned supervised session delegates assistance in place to
the existing HumanReviewPanel. Its ownership, task, authorization, focus and verified
handback checks remain authoritative. No alternate browser/controller is created.
Without an available owned session, question review explains the browser limitation
and exposes existing form refresh instead of promising a handback. Control discovery
and a passing synthetic selection fixture do not establish live-provider compatibility.

## Application workspace and authorized continuation

The tracker editor retains canonical Job/Application editing and exposes one Application
Workspace drawer for detailed progress, cover-letter work and résumé assistance. The
drawer uses the existing Add Application dialog styling, expands without remounting its
children, and preserves drafts when closed. Tracker progress links open the same drawer.
Opening, resizing or closing it grants no authority and cancels no operation. Existing
Needs You companion ownership and handback remain separate browser security boundaries.

ApplicationProgress remains the execution-progress polling owner in that workspace.
Its activity indicator uses the existing CareerOS mark and supports reduced motion.
Labels and descriptions follow persisted batch queue/claim and execution-stage evidence;
no percentage or elapsed-time stage is invented. Failed progress reads stop the activity
indicator and report unavailable updates. Thirty seconds without changed evidence is
reported as an unconfirmed progress update, without inferring a stopped worker or advancing
a stage. Paused work and expired execution authority
are not shown as active. Selected files remain distinct from verified employer attachments.
Manual Applied recording stays a secondary action using the existing dated-submission
contract. The Profile heading uses the actual last-verified timestamp in a compact line;
the informed profile-save disclosure remains with the save action.

An explicit single-application retry uses the existing batch-create contract with an
optional retryPreparation flag. Under the existing transaction and application lock,
it validates non-mutation evidence, initializes a fresh preparation checkpoint and records
the current bounded full-execution/writing scope together. Failure rolls back the whole
transaction. Ordinary batch-create requests retain their existing contract. Batch start
and resume do not renew that consent unless explicitly requested. Existing competing-owner,
claim, plan/version/hash, expiration, upload and single-use submission checks remain binding.

Initial read-only inspection assistance is scoped to its preparation session. A task from
an older session stays in history but is excluded from current assistance when a newer
session exists; execution/upload uncertainty is never excluded by this rule. Persisted
form observation publishes the existing preparation-readiness signal, which uses the
existing continuation listener. Explicit pauses, absent/expired scope and genuine remaining
requirements still prevent resumption. At an internal review result under current full
scope, batch reporting permits one existing reconciliation check per item. An unchanged
checkpoint cannot loop through repeated automatic requeues. Subsequent readiness changes
still use the normal readiness listener and fresh claims.

Question-task visibility uses the underlying preparation boundary, so the broader applicant
action label “Review remaining requirements” cannot hide a specific unresolved question.

The continuation presenter defers to an authoritative active-processing decision rather
than offering another preparation-only authorization. Narrow supervised-preparation consent,
changed documents/answers, restricted writing, expired or revoked scope and uncertain
outcomes retain their existing consent/recovery boundaries. No drawer-side effect dispatches
execution, and no new approval store, scheduler, browser engine or lifecycle is introduced.

Read-only Needs You projections can construct existing job context without writing the
context cache. Cache persistence remains in ordinary write transactions; rendering
context grants no writing, upload or submission authority.
