# Engineering decisions and operating guide

## Workflow

```mermaid
flowchart TD
  R[Requirement and optional AI review] --> Q{Clear?}
  Q -->|No| C[Human clarification]
  C --> R
  Q -->|Yes| D[Design approval]
  D --> I[Inspect previous Java module]
  I --> G[Generate or edit and diff]
  G --> T[Compile and run checks]
  G --> P[Verify policy]
  G --> W[Write documentation]
  T --> J[Join and seal evidence]
  P --> J
  W --> J
  J --> A{Release decision}
  A -->|Stale base| R
  A -->|Rejected| S[Safe stop]
  A -->|Approved| L[Activate validated version]
  L --> B[Reviewer rollback]
```

Flow stores one folder per revision. The authored request, base, parent, host and lifetime determine the plan. A changed upstream plan creates a new revision and discards inherited approvals. The scheduler selects nodes whose dependencies passed. Virtual threads run independent tasks and a join waits for them. Each stage gets one retry on I/O exceptions. Other failures stop execution. The active pointer stays on the last release during generation. Control operations serialize on a single process. The first request after activation recompiles the approved template and may experience higher latency.

A generated domain module supplies new short codes, HTTPS destination validation, an optional host restriction, deadlines and redirect eligibility. An existing module must match the approved template before edits. The brownfield transformation preserves other constants. Human-readable line changes and impacted signatures are saved with the run. The test JVM has a cleared environment, a private work directory, an eight-second wait and a 64 MB heap. Compilation runs in the server process. These boundaries do not provide an OS sandbox. Arbitrary model-generated Java is excluded.

## Incident procedure

1. Check the run history, source diff, proof and current release. If a released rule is faulty, use reviewer rollback on the active run. Confirm the prior rule on a new link. Links already issued need separate remediation.
2. An interrupted RUNNING job is marked STOPPED at startup. Investigate before revising the failed request. Submit a child revision and repeat both approvals. A stopped execution with a failure timestamp contributes to MTTR when its direct replacement ships.
3. For an integrity mismatch stop writes and preserve the run directory. Restore known-good evidence with its original audit key. Reassess all approvals. Without the audit secret, signatures are unkeyed checksums. HMAC covers each run's history, state and design and evidence digests. A local administrator can replace files or restore older snapshots. There is no external immutable log.
4. If analytics lag, inspect pending rows, broker availability, group relay and the dead-letter topic. Retried events use the same SQL primary key. Redis failure falls back to SQL. SQL failure can interrupt a redirect because analytics recording is synchronous at the database boundary.

## Metrics and residual risks

GET /metrics reports releases divided by releases plus stops, mean request-to-release duration including review, retries per outcome, rollback fraction and mean release-to-rollback duration. MTTR uses failed execution to directly linked recovery release. Unobserved timings are omitted. A rejection counts as a stop. These are workflow measurements, independent of customer-facing service availability.

The local filesystem, active pointer and release journal lack a shared transaction. Multiple replicas require durable locking, transactional orchestration state and an external audit sink. Bearer keys identify roles, not individual people. Before external use add identity-provider integration, transport security, reviewer accountability, abuse screening, strict tenant isolation, bounded queues, secrets management, dependency scanning and load tests. HTTPS alone cannot prevent phishing. The supplied compose credentials are disposable development defaults.
