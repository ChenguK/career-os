# CareerOS product direction

CareerOS is automation-first. The target is approximately 50–100 eligible applications per day, with supported, authorized applications filled, uploaded, submitted, verified and recorded automatically. This is a product target, not a claim of current throughput.

- Needs You is an exception queue. Request only the assistance needed for CAPTCHA, authentication, unsupported controls/questions, ambiguous outcomes or applicant decisions. Revalidate after handback and resume supported automation.
- Fully manual supervised completion is an explicit fallback in the existing browser/session/controller infrastructure. Do not make it the default or require a companion controller for ordinary fully automated execution.
- A blocked application must not block eligible batch peers. Preserve bounded explicit batch authorization, provider capability checks, action-specific authorization and duplicate-submission protections.
- Reuse approved answers while question identity, scope and provenance remain valid. Request approval again only when materially necessary.
- Record reusable provider/control blockers. Distinguish attempts, submissions, independently confirmed submissions, failures, skips and Needs You outcomes. A submission attempt is not confirmation.
- Keep orchestration provider-neutral, with provider-specific behavior behind adapters. Preserve existing automated and supervised capabilities; do not introduce parallel browser/controller or recovery systems.

# Browser-first execution

Start with observable employer-page evidence. Read labels, field types, choices, instructions and DOM relationships. Match approved applicant information, verify the intended action, execute only within its authorization, and observe the result. Use shared browser capabilities for ordinary forms and provider adapters where the page or its acknowledgments require a verified provider contract. Use visual evidence where supported. Route material uncertainty to focused applicant assistance.

# Reporting

Display increment, completion, implementation and verification reports directly in chat. Do not create, save or commit report files in the project or architecture documentation unless the user explicitly requests a file for that task. Architecture documentation belongs in `docs/` and describes verified behavior.
