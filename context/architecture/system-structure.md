# System structure

### Backend runtime model: Spring Boot service orchestrates deployment operations

**ID: ADR-001**

The system runtime is centered on a Spring Boot backend that reads deployment configuration, manages deployment state, triggers lifecycle actions, and interacts with Docker and external repositories.

**Rationale:** This matches a self-hosted deployment manager that exposes a controlled API and background runtime logic rather than a pure client-side tool.

**Constraints:** The backend must run with access to the Docker socket and deployment directory on the host, which makes host trust and privilege assumptions explicit.

**Dependencies:** REQ-001, REQ-002, SEC-001

**Verification expectation:** Architecture review confirms the backend owns orchestration responsibilities and external integrations remain within the defined operational boundary.

### Frontend presentation layer: Angular dashboard for operator oversight

**ID: ADR-002**

The frontend is an Angular single-page application styled exclusively with Tailwind CSS. It is organized as lazy-loaded routes, one chunk per feature area: login, dashboard (start page), deployments, updates, secrets, and machine tokens. It surfaces deployment state, image-update discovery/application, secrets management, and operational actions for the operator and consumes the backend API contract.

**Rationale:** A web dashboard reduces the need for shell-based operations and supports a more controlled operational workflow for self-hosted administrators.

**Constraints:** The frontend is a presentation layer and must rely on the backend API for authoritative state and actions. When the backend hosts the frontend, requests for client-side routes (including page reloads and direct links to subroutes) must serve the application entry page; `/api/**` and existing static assets keep their normal behavior, and unknown API paths must not return the entry page. The backend must not serve its own framework-generated login page; `/login` always serves the frontend login view.

**Dependencies:** REQ-002, REQ-014, REQ-015, UX-001, UX-006

**Verification expectation:** Acceptance review confirms the frontend presents a coherent operational view without performing privileged actions beyond the API contract. Reloading a subroute such as `/deployments` on the backend-hosted frontend shows the application rather than an error page. Reloading `/login` shows the frontend login view, not a framework-generated page.

### Deployment configuration is repository-based and ordered by dependency

**ID: ADR-003**

Each deployment is described by a repository-backed source and optional numeric order metadata. When multiple deployments are started together, lower order groups are processed before higher order groups; deployments sharing an order have no guaranteed relative completion order.

**Rationale:** Automation in self-hosted environments benefits from deterministic ordering and clear dependency boundaries.

**Constraints:** Lower numeric order groups are processed before higher groups. The current orchestration iterates deployments sequentially, including those within one order group. Start failures represented by a nonzero Compose result or caught I/O/interruption/registry-auth exception are converted to state events and iteration continues; uncaught runtime exceptions may abort the current orchestration. Equal order values do not express an explicit dependency.

**Dependencies:** REQ-001, REQ-002

**Verification expectation:** Deployment operations reflect the configured order when multiple deployments are started or updated together.

### Deployment triggers converge through the backend orchestration boundary

**ID: ADR-004**

Manual API actions, configured repository webhooks, startup synchronization, and scheduled synchronization enter the backend orchestration flow; the backend remains responsible for reconciling deployment sources and invoking runtime actions.

**Rationale:** Keeping trigger sources behind one orchestration boundary gives operators a consistent deployment lifecycle regardless of how synchronization begins.

**Constraints:** Trigger availability is configuration-dependent. Webhook caller trust is governed by SEC-004.

**Dependencies:** ADR-001, REQ-002, REQ-004, REQ-005

**Verification expectation:** Review confirms each supported trigger requests the backend deployment workflow rather than performing deployment actions in the presentation layer.

### Each Dirigent instance controls one Docker host

**ID: ADR-005**

Each Dirigent instance controls one Docker host. The operator supplies Docker runtime access and durable application data. Centralized federation across instances is adopted by ADR-009; each instance remains the authority for its own operations. SQLite persistence uses explicit, ordered 4.0 startup migration before HTTP serving and automatic reconciliation.

**Rationale:** A single-host boundary makes the trust, persistence, and operational responsibilities explicit for the self-hosted deployment manager.

**Constraints:** The Docker socket and application data must be available to the service. Before the first 4.0 mutation, the service creates and retains a consistent protected database backup and runs exclusive migration. Startup stops on backup, migration, or restoration failure. Migration and cleanup occur before any scheduler/listener can invoke deployment process operations. Deployment configuration remains repository-driven and read/parse failures propagate.

**Dependencies:** ADR-001, ADR-009, SEC-001, SEC-003, REQ-001, REQ-024

**Verification expectation:** Operational review confirms the supported topology and required durable assets are documented. Tests establish backup, migration, and recovery ordering before request serving or reconciliation.

### Federation provides centralized operational management

**ID: ADR-009**

An optional federation hub connects to operator-configured Dirigent 4.0 instances over HTTPS and presents their operational state and backend build version in one dashboard. It relays the supported deployment lifecycle, image-update, secret, and machine-token workflows to a selected instance and reads system information. Each instance remains authoritative for its own state and enforces its own machine-token permissions. Local-account and OIDC administration remain local to each instance. Instance enrollment through the UI and agent-initiated connections are not part of this decision.

**Rationale:** Operators can manage deployments across independently managed Docker hosts while keeping execution and authorization at each host.

**Constraints:** Federation is disabled when no instances are configured. Mixed 3.x/4.0 federation is unsupported. Remote instance definitions and API tokens are supplied through runtime configuration, not persisted or editable in the dashboard. Tokens use only permissions needed by the selected deployment, image-update, secrets, and system operations. The hub exposes only explicit allowlisted API operations; it is not a generic proxy. Remote secret values are forwarded only in-memory over HTTPS and are not persisted by the hub. Each remote reports its own version; failure or missing information is represented as `Unavailable` or `Unknown` rather than stale data. An unavailable or invalid remote is isolated.

**Dependencies:** ADR-001, ADR-005, ADR-007, ADR-010, ADR-011, REQ-019, REQ-020, REQ-026, SEC-014, SEC-015, SEC-016, UX-009

**Verification expectation:** Architecture review confirms remote calls use HTTPS, finite timeouts, exact configured origins, and a fixed route/method allowlist; failures are isolated per configured instance and remote authorization remains authoritative.

### Standard JDK TLS provides transport policy and hybrid key exchange

**ID: ADR-011**

Use the standard JDK 27 JSSE TLS implementation for Dirigent-owned HTTPS. Configure federation connections for TLS 1.3 with the default preferred `X25519MLKEM768` group and retain standard X.509 trust, hostname verification, certificate validity checks, and existing explicit certificate pinning. Other Dirigent-owned HTTPS clients require TLS 1.2 or newer and prefer TLS 1.3. Keep hybrid and classical groups enabled in preference order so incompatible peers can negotiate a verified classical group.

**Rationale:** JDK 27 delivers the standardized hybrid TLS 1.3 group in JSSE; using the platform implementation avoids inventing protocol behavior or adding an unnecessary provider.

**Constraints:** No downgrade retry, trust-all behavior, or disabled endpoint identification. Reverse-proxy termination, Git/SSH, and Docker registry connections are external trust boundaries. Hybrid key exchange does not establish post-quantum authentication. The JDK 27 runtime and base image are required for the supported release.

**Dependencies:** SEC-014, SEC-016, SEC-017, REQ-021

**Verification expectation:** The actual runtime is JDK 27 and automated loopback integration handshakes record the negotiated TLS protocol and named group for hybrid and classical peers while verifying certificate trust and hostname behavior.

### Backend capabilities expose explicit boundaries

**ID: ADR-012**

Organize backend code around deployment management, image updates, secrets, authentication, federation, and system operations. Integrations used by multiple deployment capabilities belong at their shared boundary. Deployment state is expressed independently of its persistence representation, and federation consumes an explicit deployment overview rather than persistence internals.

Within authentication, keep local accounts, external identity, machine tokens, and login protection as identifiable capabilities. Shared web security composes those capabilities, and authentication and token administration expose separate responsibilities while retaining their existing API contracts.

**Rationale:** Capability-oriented boundaries make ownership and dependencies easier to understand without imposing a uniform layered structure on every feature.

**Constraints:** Refactoring these boundaries must preserve API contracts, authentication and authorization behavior, persisted state, and database upgrade and recovery ordering.

**Dependencies:** ADR-001, ADR-005, ADR-009, COD-002, COD-004

**Verification expectation:** Architecture review confirms dependency direction and focused tests cover deployment state, federation, registry integration, secrets, authentication, authorization, and startup migration behavior.
