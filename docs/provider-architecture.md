# ATS provider architecture

CareerOS Core owns authorization, immutable preparation, execution safety,
generic evidence, lifecycle state, and the submission boundary. Provider
adapters own provider DOM details, transport protocols, API semantics, and
verification mechanics.

The scaling model is:

```text
CareerOS Core
    ↓
Application Preparation Coordinator
    ↓
Capability Registry
    ↓
Provider Adapter
    ├── Observation
    ├── Field Preparation
    ├── Material Upload
    ├── Provider Verification
    ├── Draft Persistence (optional)
    └── Submission (separately authorized)
```

The coordinator consumes immutable preparation lineage and provider-neutral
requirements. It can execute only deterministic steps for which an existing
authorization is represented, carries completed requirement identities in a
bounded resumable checkpoint, and emits bounded human-input requests for
contextual or written responses. Application-only answers and answers reusable
with explicit approval remain distinct; answering once never silently creates a
global reusable answer. Preparation readiness never grants submission authority.

Worker orchestration selects one adapter at the edge and dispatches through its
explicit, optional capabilities: observation, field preparation, single-file
upload, provider verification, draft persistence, and submission. Upload never
implies submission. Providers without reliable verification return
`PROVIDER_STATE_INDETERMINATE`.

The generic HTML adapter supports exact `id:` and `name:` identities for native
controls without depending on React, Vue, Angular, server rendering, or another
site implementation framework. It does not guess from labels or visual order.
Unknown sites use only deterministic declared capabilities and otherwise pause
for manual handling. The fallback is bound to the initially approved HTTPS
origin so cross-origin navigation still fails closed.

Adding an ATS should normally require an adapter, capability implementations, a
registry entry, sanitized fixtures, and provider tests. Core changes are
appropriate only when a provider reveals a genuinely new reusable capability.
Provider diagnostics must remain bounded and allowlisted; raw payload or
response persistence is not an extension mechanism.

A provider-specific implementation detail is not, by itself, justification for
a new Core abstraction. A new provider should not require coordinator changes
unless it demonstrates a genuinely new generic capability that the current
capability model cannot represent safely.

The durable user workflow is:

```text
Approved Application → Preparation Coordinator → authorized deterministic steps
→ Human Input Requests → Resume → separate Material Authorization when required
→ Provider Verification → Manual Review → READY_FOR_SUBMISSION
→ separate Submission Authorization
```

Coordinator state is reconstructed from durable sessions, observations,
approvals, field results, material verification, reviews, and lineage-bound user
responses; a process-local checkpoint is never required for correctness.
Provider adapters do not own user decisions, and user decisions do not own
provider mechanics. Current response rows are application/session/snapshot
scoped; a future authenticated-user foreign key can be added at that ownership
seam without changing Job/Application or provider logic.

A generated review package and a completed human review are different facts.
CareerOS records explicit manual-review completion against the same immutable
application/session/snapshot/approval lineage. Only that confirmation can move
the user workflow from `READY_FOR_REVIEW` to `READY_FOR_SUBMISSION`; it never
creates submission authorization or submits an application.

Backend material authorization follows the same boundary. Generic services
validate application/session/snapshot/approval/plan/material lineage, digest,
one-use limits, permission isolation, and immutable external-control identity.
A capability-oriented provider policy decides whether that immutable
observation supports a single-file upload and validates provider-owned bounded
diagnostic origins. The core does not branch on provider names, selectors,
widget structure, request protocols, or endpoints. Historical `ResumeUpload*`
Java and database names remain compatibility names; their runtime contract is a
provider-neutral `SINGLE_FILE_UPLOAD` capability.

Final submission is a separate `FINAL_SUBMISSION` capability and authorization
boundary. Core decides whether immutable reviewed preparation is complete,
issues one short-lived single-interaction authorization after explicit user
acknowledgement, records the interaction, and changes lifecycle/lock state only
after deterministic provider-owned acceptance evidence. An HTTP success or DOM
interaction alone is never acceptance. Selectors, finalization protocols, and
confirmation semantics stay inside the provider capability.

Ashby exposes the bounded public-applicant finalization interaction and verifies
the public `ApiSubmitMultipleFormsAction` response inside its provider module.
Acceptance requires `FormSubmitSuccess` for the application and every returned
survey; returned `FormRender`, GraphQL errors, timeout, and unknown unions map to
safe provider-neutral outcomes. No variables, response bodies, form values, or
provider IDs leave transient adapter memory. Greenhouse hosted forms currently compose the generic
native-control observation, preparation, and single-file upload capabilities;
submission is intentionally absent. Greenhouse's employer Job Board submission
API requires employer credentials and is not an applicant-side CareerOS path.
Generic HTML also omits submission because an arbitrary submit control cannot
provide a provider-owned, deterministic acceptance contract.

Preparation execution permission covers one bounded run. The user-facing
workflow creates a short-lived authorization; the worker—not the UI or an
operator—owns the internal `/begin` transition. After begin, CareerOS persists
provider-neutral execution evidence in this order: worker attempt started,
provider-interaction boundary crossed, and terminal outcome. The provider
boundary marker is committed before adapter construction or browser launch.
Recovery decisions use this durable evidence and never infer safety merely from
the absence of field results. Pre-V37 authorizations have incomplete historical
execution evidence and cannot be recovered automatically.

An eligible pre-V37 consumed authorization can be closed only through an
explicit provider-neutral legacy reconciliation. The append-only
`LEGACY_EXECUTION_ABANDONED_UNCERTAIN` record preserves the consumed
authorization, original `begunAt`, approval, plan, and any field results. It
creates no execution attempt and makes no claim about whether provider
interaction occurred. The historical session becomes terminal, and any later
execution requires a new session with its own session-bound observation,
approval, and authorization.
# Application writing authority

Provider observation, application-writing meaning, and provider execution are separate authority layers:

1. A provider adapter observes bounded controls and application-level or question-level instruction evidence.
2. The provider-neutral writing layer classifies semantic question intent.
3. Bounded employer/application instructions establish an employer writing policy; absence of evidence remains `UNKNOWN`.
4. Answer provenance records whether text is user-authored, imported user-authored, AI-assisted, AI-generated, or historically unknown.
5. The user explicitly approves the exact response.
6. Preparation approval separately freezes the current plan and snapshot.
7. Execution authority separately permits exact provider interactions.
8. Submission authority remains an independent final boundary.

Provider adapters determine how CareerOS interacts with a site. They do not determine what an application question means, whether AI-written prose is permitted, or whether the user has approved an answer.

Historical text is never inferred to be user-authored merely because it exists. Employer-interest generation requires bounded employer context; qualification evidence alone is not an employer-interest answer. Explicit user-authorship requirements prevent generated submission prose while still permitting the user to enter and explicitly approve exact text.
