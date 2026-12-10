# CareerOS

CareerOS imports job opportunities, matches approved applicant information and materials,
and processes supported applications through preparation, submission and confirmation.
It is automation-first: **Needs You** collects exceptions such as verification challenges,
missing decisions, unsupported controls and uncertain outcomes. The existing supervised
browser and companion controller let applicants assist or explicitly finish manually.

Provider coverage is capability-specific. A readable job page does not imply that its
uploads, surveys or submission confirmation are supported. A submission click is not a
confirmed application. The target of 50–100 eligible applications per day is a product
goal, not a measured throughput claim.

Applicant Profile brings personal information, reusable answers, experience and materials
into collapsible sections. General answer-library links reach Profile; employer-specific
questions remain in Needs You. See [applicant information and readiness](docs/provider-architecture.md#applicant-information-and-question-readiness).

Application editing keeps saved details separate from the expandable **Application Workspace**,
which presents current progress, materials and relevant assistance using the existing execution
services. See [workspace and continuation](docs/provider-architecture.md#application-workspace-and-authorized-continuation).

## Repository and execution flow

| Directory | Responsibility |
| --- | --- |
| `frontend/` | React/TypeScript tracker, unified application editor and companion controller |
| `backend/` | Java 21/Spring Boot API, canonical records, authorization, lifecycle and execution journals |
| `careeros-worker/` | Node/Playwright browser observation and authorized actions through shared capabilities and adapters |
| `backend/src/main/resources/db/migration/` | Flyway-managed PostgreSQL schema and compatibility history |
| `scripts/` | Development launchers and isolated connected-test harnesses |
| `docs/` | Implemented architecture and writing-authority contracts |

The frontend calls `/api`; Vite proxies those requests to the backend on port 8080.
The backend persists state and launches scoped worker subprocesses. Workers call the API
to check ownership and action authority, then report observed results. The UI reads that
persisted evidence. Individual and batch execution use the same execution architecture.
See the [source ownership map](docs/provider-architecture.md#source-ownership-and-dependencies)
for the relevant services and modules.

The tracker’s **Add Application** drawer accepts **Paste Details**, **Paste URL** and
**Enter Manually**. Complete extracted details save directly; unresolved details appear
as focused questions. These actions save a local, unsubmitted application and grant no
employer execution authority. See [application intake](docs/provider-architecture.md#url-only-job-intake)
for provenance, duplicate handling and restricted-page recovery.

## Local setup

Prerequisites: Node.js 22 LTS, Java 21, Docker with Compose, and npm. The disposable database
test harness also needs native PostgreSQL tools (`pg_config`, `initdb`, `pg_ctl`, `psql`).
Use a desktop session for headed browser tests.

From the repository root:

```sh
npm --prefix frontend ci
npm --prefix careeros-worker ci
(cd careeros-worker && npx playwright install chromium)
npm --prefix careeros-worker run build

docker compose up -d postgres
```

`compose.yaml` provides the local database settings used by
`backend/src/main/resources/application.properties`. Override them with
`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`
when using another database. Flyway applies migrations at backend startup; Hibernate
validates the schema. Preserve the existing volume when upgrading an existing checkout.

Set `JAVA_HOME` to your Java 21 installation. Start the backend in one terminal:

```sh
node scripts/dev-backend.mjs
```

The launcher uses the Maven wrapper, disables DevTools restart, and sets the worker Node
executable to its own Node runtime. It reads server-side `CAREEROS_INTELLIGENCE_*` settings
from an optional, uncommitted `.env.local`; externally supplied environment values take
precedence. Do not put provider credentials in frontend configuration or committed files.
Assisted writing requires its configured provider; ordinary local UI development does not
require a live model call. Material storage defaults to `~/.careeros/materials` and can be
configured with `CAREEROS_MATERIALS_STORAGE_ROOT`.

Start the frontend in another terminal:

```sh
npm --prefix frontend run dev
```

Open the local URL printed by Vite (normally `http://localhost:5173`). Check backend health:

```sh
curl --fail http://localhost:8080/actuator/health
```

The backend launches workers as needed; there is no additional permanent worker server to
start. Rebuild `careeros-worker` after changing its TypeScript. Fully stop and restart the
backend after changing runtime dependencies; hot restart cannot reliably refresh the JVM
classpath. Do not start a second backend on the same development database.

## Verification

Frontend and worker checks:

```sh
npm --prefix frontend run test:run -- --maxWorkers=3
npm --prefix frontend run lint
npm --prefix frontend run build
npm --prefix careeros-worker test -- --maxWorkers=2 --testTimeout=15000
npm --prefix careeros-worker run lint
npm --prefix careeros-worker run build
```

Run database-backed backend tests against a **disposable fixture database**, not applicant
data. This harness creates its own PostgreSQL instance and material directory and removes
only those resources afterward:

```sh
export CAREEROS_WORKER_NODE="$(command -v node)"
bash scripts/automatic-verification-fixture-db.sh \
  bash -c 'cd backend && ./mvnw test'
```

Connected browser tests also require the built worker and the Vite frontend on port 5173.
They start a test backend on a random port and use controlled employer fixtures. Some tests
explicitly require a database name beginning with `career_os_dry_run_`. A plain Maven test
invocation otherwise inherits the configured datasource; do not point it at preserved
applicant records. Synthetic acceptance establishes integration behavior, not live-provider
compatibility. Live observations or employer mutations require their own authorized scope.

Package without repeating tests after verification:

```sh
(cd backend && ./mvnw -DskipTests package)
git diff --check
```

## Extending existing capabilities

- Put ordinary DOM observation in `BrowserObservation.ts` or `SharedFormObservation.ts`.
  Keep those modules independent of the top-level worker coordinator.
- Put provider-specific control identities, protocols and acknowledgments behind adapters
  in `careeros-worker/src/adapters/`. `AtsAdapterRegistry` resolves declared capabilities;
  it does not grant authorization.
- Keep canonical lifecycle, current-action decisions, ownership and action authorization
  in backend services. Frontend presentation consumes those decisions.
- Preserve the distinction between selected documents and verified employer attachments,
  and between attempted, applicant-reported and independently confirmed submission.
- Intake permission is read-only and cannot authorize application preparation or submission.
  Full execution consent remains bounded to its approved application scope; uploads and
  submission retain distinct technical checks and single-use protections.

## Source formatting

Production TypeScript and TSX use the shared root Prettier configuration: two spaces,
semicolons, double quotes and a 100-column target. Both packages pin the same development-only
formatter version. ESLint also requires braces around production control-flow bodies.

```sh
npm --prefix frontend run format
npm --prefix frontend run format:check
npm --prefix frontend run lint
npm --prefix careeros-worker run format
npm --prefix careeros-worker run format:check
npm --prefix careeros-worker run lint
```

Java uses Spotless with pinned Google Java Format in four-space AOSP style. Long-string
reflow is disabled so formatting does not rewrite SQL or message construction. Checkstyle's
single `NeedBraces` rule checks conditional and loop bodies; add missing braces before
formatting. These tools are development commands, not application runtime dependencies:

```sh
(cd backend && ./mvnw spotless:apply)
(cd backend && ./mvnw spotless:check checkstyle:check)
```

Formatting targets `frontend/src`, worker production TypeScript and `backend/src/main/java`.
Tests, worker fixtures, migrations, dependencies and build output are excluded from this pass.
Formatting checks complement lint and regression tests; they do not establish real-employer
compatibility. Keep logic changes separate from mechanical formatting commits.

## Architecture references

- [ATS provider architecture](docs/provider-architecture.md)
- [Application controller](docs/provider-architecture.md#application-controller)
- [Employer-form inspection and recovery](docs/provider-architecture.md#explicit-employer-form-inspection-and-structural-diagnostics)
- [Guarded survey execution contracts](docs/provider-architecture.md#guarded-selection-execution-and-survey-participation)
- [Historical evidence reconciliation](docs/provider-architecture.md#evidence-backed-historical-reconciliation)
- [Workflow action and blocking-state rules](docs/provider-architecture.md#global-workflow-action-and-blocking-state-rules)
- [Canonical selections and local recovery](docs/provider-architecture.md#canonical-selections-and-automatic-local-recovery)
- [Application writing authority](docs/application-writing-authority.md)
