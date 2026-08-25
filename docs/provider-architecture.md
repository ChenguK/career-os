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
