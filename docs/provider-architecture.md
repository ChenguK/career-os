# ATS provider architecture

CareerOS Core owns authorization, immutable preparation, execution safety,
generic evidence, lifecycle state, and the submission boundary. Provider
adapters own provider DOM details, transport protocols, API semantics, and
verification mechanics.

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
