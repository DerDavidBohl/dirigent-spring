# Clarification register

This file tracks clarification questions and their resolution status. Resolved decisions are summarized here for traceability and specified normatively in their owning context records. Open items are not permission to infer behavior from the implementation; resolve them through the context workflow before relying on an answer.

### Lifecycle state meanings and transitions

**ID: CLR-001**

Resolved against the current code by REQ-002. The implementation exposes the listed state vocabulary and persists event-driven updates. State messages describe the latest event, and stop reports `STOPPED` after the process runner returns even when its exit code is nonzero. There is no comprehensive transition test suite.

**Status:** Resolved.

**Dependencies:** REQ-002

### Dashboard and REST API access control

**ID: CLR-002**

Resolved by REQ-014 through REQ-017, SEC-004, SEC-005, SEC-007 through SEC-011, ADR-007, and UX-006. The approved model supports local accounts and optional HTTPS-only OIDC; all successfully authenticated users from the configured issuer are authorized unless an optional provider group restriction is configured. Local accounts use CLI password reset and deletion with final-local-admin protection. Machine tokens require expiry, login is rate limited, local build secrets are excluded from artifacts, and Gitea webhooks use the dedicated `webhooks:trigger` token permission.

**Status:** Resolved for the current access model.

**Dependencies:** REQ-014, REQ-015, REQ-016, REQ-017, SEC-004, SEC-005, SEC-007, SEC-008, SEC-009, SEC-010, SEC-011, ADR-007, UX-006

### Quantitative service-quality targets

**ID: CLR-003**

Resolved by QUA-004. No numeric availability, latency, recovery-time, or scale commitment is required until operational measurements and a workload definition support setting one; the question should be revisited when those measurements exist.

**Status:** Resolved for the current release policy.

**Dependencies:** QUA-004

### Deployment configuration and reconciliation rules

**ID: CLR-004**

Resolved against the current code by REQ-001, REQ-004, REQ-007, ADR-003, ADR-005, and ADR-006. YAML entries are parsed without explicit required-field or uniqueness validation; `order` defaults to zero and a null `ref` is passed as `HEAD`. Read/parse failures propagate without a last-known-good fallback. Order groups run ascending and sequentially; handled deployment failures continue, while uncaught runtime exceptions may abort orchestration. Removed checkouts are deleted after the stop process returns, without checking its exit code.

**Status:** Resolved.

**Dependencies:** REQ-001, REQ-004, REQ-007, ADR-003, ADR-005, ADR-006


### Asynchronous API completion and error reporting

**ID: CLR-005**

The described update-resource polling and apply outcomes were v3 behavior and are superseded by REQ-011, which removes those routes in 4.0. Deployment command acknowledgements and state/message reporting remain governed by REQ-008, REQ-009, and COD-004.

**Status:** Resolved for 4.0; update API retired.

**Dependencies:** REQ-008, REQ-009, REQ-011, COD-004

### Secret lifecycle and replacement semantics

**ID: CLR-006**

The 3.x behavior described below is historical and is superseded for 4.0 by REQ-003, REQ-024, REQ-025, SEC-001, and UX-003. The 4.0 contract requires authenticated encryption, explicit stored/missing status, one-time legacy migration with backup/recovery, and offline key rotation.

**Status:** Superseded for 4.0; retained as historical 3.x behavior.

**Dependencies:** REQ-003, REQ-024, REQ-025, SEC-001, UX-003

### Image-update discovery and application rules

**ID: CLR-007**

Image-update behavior originated in 3.x and is reinstated for the current product by REQ-006, REQ-011, REQ-015, REQ-019, REQ-020, UX-004, and UX-011. The initial 4.0 migration cleanup remains historical and is not repeated; existing 4.0 installations cannot recover rows or scopes already removed by that migration.

**Status:** Resolved for the restored image-update workflow; initial 4.0 cleanup remains historical.

**Dependencies:** REQ-006, REQ-011, REQ-019, REQ-020, REQ-024


### Registry and notification integration tuning

**ID: CLR-008**

The 3.x registry digest lookup and image-update diagnostic observations provide the baseline for REQ-006. Registry login for private-image deployment pulls remains supported by SEC-002. Notification delivery remains optional under QUA-003 and UX-004, including image-update notices.

**Status:** Resolved for the restored update workflow; registry authentication remains scoped to configured hosts.

**Dependencies:** SEC-002, QUA-001, QUA-003, REQ-006, UX-004

### Operator workflows and accessibility expectations

**ID: CLR-009**

The described Updates page, polling, and update controls are reinstated by UX-005, UX-007, UX-009, and UX-011. The dashboard continues to show selected-instance version and upgrade guidance alongside pending update visibility.

**Status:** Resolved for the restored image-update workflow.

**Dependencies:** UX-005, UX-007, UX-009, UX-010, REQ-006

### Installation and operational configuration contract

**ID: CLR-010**

The 3.x topology used SQLite persistence without a documented backup/restore or secret-key rotation workflow. For 4.0, startup upgrade backup, migration, restoration, and key rotation expectations are specified by REQ-024, SEC-001, ADR-005, and UX-010. Reconciliation remains repeatable but does not provide exactly-once execution.

**Status:** Resolved for 4.0 upgrade behavior; general-purpose backup/restore remains outside scope.

**Dependencies:** REQ-024, SEC-001, ADR-005, UX-010

### Measurable quality and verification expectations

**ID: CLR-011**

The listed v3 test-coverage gaps are historical. The 4.0 acceptance basis is QUA-004, QUA-013, and COD-010, including tests for migration/recovery, secret status, token preservation, real TLS handshakes, and frontend instance/version states.

**Status:** Resolved for 4.0 verification scope.

**Dependencies:** QUA-004, QUA-013, COD-010

### Implementation and compatibility standards

**ID: CLR-012**

The 3.x persistence path relied on ORM schema update behavior. For 4.0, the upgrade uses the explicit backup/recovery migration gate in ADR-005 and COD-004. Existing endpoint-specific error and asynchronous acknowledgement semantics remain unless their contract is changed.

**Status:** Resolved for 4.0 migration architecture.

**Dependencies:** COD-004, ADR-005, REQ-024, QUA-013

### Initial frontend bundle size

**ID: CLR-013**

The initial frontend bundle exceeds the 500 kB warning budget and, with the Material date picker for machine token expiry (UX-006), reached 1.06 MB. The initial error budget was raised from 1 MB to 1.2 MB as a quick fix. Open: lazy-load rarely used views, such as machine tokens and secrets, so the initial bundle shrinks and the error budget can return to 1 MB or lower.

**Status:** Open.

**Dependencies:** UX-006

### Dirigent-owned TLS compatibility and hybrid exchange

**ID: CLR-014**

Resolved by REQ-021, SEC-014, SEC-016, SEC-017, and ADR-011. Federation uses TLS 1.3 and prefers JDK 27 JSSE `X25519MLKEM768` when available; other Dirigent-owned HTTPS requires TLS 1.2 or newer and prefers TLS 1.3. Verified classical key exchange is allowed when hybrid is unavailable. No failed handshake is retried with weaker settings or without peer verification. Hybrid exchange does not provide post-quantum authentication. Git/SSH, Docker-to-registry traffic, and reverse-proxy-terminated connections remain separately managed boundaries.

**Status:** Resolved for 4.0.

**Dependencies:** REQ-021, SEC-014, SEC-016, SEC-017, ADR-011

### Upgrade backup, migration, and recovery behavior

**ID: CLR-015**

Resolved by REQ-024, REQ-025, SEC-001, ADR-005, UX-010, and QUA-013. The 4.0 upgrade creates a protected database backup before mutation, completes migration before serving or deployment synchronization, restores incomplete migrations on failure/restart, and never starts/stops/restarts deployments during migration. The backup and matching v3 key remain operator-managed recovery assets until explicitly retired.

**Status:** Resolved for 4.0.

**Dependencies:** REQ-024, REQ-025, SEC-001, ADR-005, UX-010, QUA-013