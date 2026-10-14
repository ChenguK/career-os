# ATS provider architecture

CareerOS Core owns applicant consent, approved application snapshots, scope
validation, durable execution state, idempotency, task and batch ownership,
recovery decisions, and verified lifecycle transitions. Provider adapters own
form inspection, exact field identities, upload protocols, submission controls,
and interpretation of provider acknowledgments.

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
recovery reuses the same operation only when the delegated worker was neither
acknowledged nor begun, the scope remains unchanged, and consent is unexpired.
Expired sessions, partial transfers, acknowledged crashes, and unknown outcomes
require reconciliation. Confirmed files are never blindly transferred again.

Status reconciliation reads durable evidence. It is not an implicit browser
restart or provider replay. An unknown submission outcome blocks another submit
interaction. If provider/session durability cannot establish a safe continuation,
CareerOS leaves the exception open rather than reconstructing an unverified state.
A safe startup retry is available; automatic continuation after confirmed partial
uploads or a lost provider browser is not assumed.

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

Greenhouse hosted forms currently compose native observation, preparation, and
single-file upload capabilities. Their submission capability is absent. The
employer-credential Job Board API is not an applicant-side execution path. Generic
HTML also omits submission without a deterministic provider acceptance contract.
The full-operation review remains blocked for unsupported answer or document
types without an exact execution path. Supported selected optional documents
are included in the same disclosure, transfer scope and final verification;
legacy upload-only operations retain their original required-document scope.

Adding an ATS normally requires its adapter, capability declarations, registry
entry, sanitized fixtures, and provider tests. Core changes require a new reusable
capability, not a provider-specific selector, widget, or endpoint.

## Historical compatibility

Historical upload-only operations retain their original permission and distinct
recovery UI. They cannot become submission authority. Unresolved legacy effects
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
