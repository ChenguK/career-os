# CareerOS

## Backend development

After adding or changing Maven runtime dependencies, fully stop and restart the backend process. Spring Boot DevTools hot restart may not refresh the JVM dependency classpath.

## Architecture

- [ATS provider architecture](docs/provider-architecture.md)
- [Application controller](docs/provider-architecture.md#application-controller)
- [Employer-form inspection and recovery](docs/provider-architecture.md#explicit-employer-form-inspection-and-structural-diagnostics)
- [Guarded survey execution contracts](docs/provider-architecture.md#guarded-selection-execution-and-survey-participation)
- [Historical evidence reconciliation](docs/provider-architecture.md#evidence-backed-historical-reconciliation)
- [Workflow action and blocking-state rules](docs/provider-architecture.md#global-workflow-action-and-blocking-state-rules)
- [Application writing authority](docs/application-writing-authority.md)

The [local workflow recovery architecture](docs/provider-architecture.md#canonical-selections-and-automatic-local-recovery) describes exact selection resolution, ownership prerequisites, bounded local repairs and preserved employer-execution blocks.
