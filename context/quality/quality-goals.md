# Quality goals

### Deployment orchestration must be reliable enough for operator trust

**ID: QUA-001**

The system behaves predictably when handling deployment lifecycle actions, private-registry pulls, and configuration refreshes so operators can rely on the dashboard and backend as the source of operational truth.

**Rationale:** Deployment automation depends on correctness and predictable handling; unclear or flaky behavior undermines self-hosted operations.

**Constraints:** Reliability is constrained by Docker, host configuration, repositories, and registries. A nonzero Compose `up` result marks a deployment failed; stop and reconciliation behavior is defined by REQ-002 and REQ-007. Automatic image pulls must target only the discovered service, retain pull failures for retry, and never recreate or restart containers. Image-update application must check the Compose result, reliably complete its running state, and retain an inspectable final outcome.

**Dependencies:** REQ-001, REQ-002, REQ-006, ADR-001

**Verification expectation:** Tests cover deployment process invocation, private-registry authentication for deployment and automatic image pulls, automatic-pull enable/disable behavior, no container recreation during pull, apply completion from running to terminal state, reconciliation triggers, and failures without relying on a public registry or local Docker daemon. Caught Docker container-list and registry lookup failures include their exception in warning logs for diagnosis, while exceptions and registry response bodies are not copied into API update messages.

### Secret and registry handling must minimize accidental exposure

**ID: QUA-002**

Secret-list API responses omit stored values and expose only non-secret value status. Registry login supplies the password through stdin. Secret-key material, plaintext values, and ciphertext contents must not be written to logs, API responses, or operator-facing errors.

**Rationale:** Secret exposure would undermine the trust model for a deployment orchestration tool and compromise the infrastructure it manages.

**Constraints:** Complete prevention depends on secure host practices and runtime configuration; the project defines intended handling boundaries and verifies application-controlled paths. Legacy 3.x ciphertext is unauthenticated and migration success cannot prove it was unchanged.

**Dependencies:** REQ-003, REQ-010, SEC-001, SEC-002, QUA-013

**Verification expectation:** Tests verify redacted secret-list responses, stored/missing status, and that key material and plaintext do not appear in migration logs or errors. Cryptographic acceptance tests are specified in QUA-013.

### Optional integrations must not become hidden prerequisites

**ID: QUA-003**

Failure or absence of a Gotify destination does not prevent deployment lifecycle operations. Notification send attempts are guarded by a try/catch and failures are logged. A private `@Retryable` method with no explicit retry parameters is invoked internally; effective retry behavior is not verified. Destination and event type are fixed rather than operator-selectable.

**Rationale:** Operators must be able to distinguish a failed deployment from an unavailable auxiliary notification service.

**Constraints:** Quantitative availability, latency, and recovery targets are deferred until supported by operational measurements and a defined workload; see the [clarification register](../clarifications.md) for the revisit condition.

**Dependencies:** REQ-002, UX-004, ADR-001

**Verification expectation:** Code inspection shows notification exceptions are caught and logged. There are no notification tests establishing retry count/backoff or configurable filtering.

### Release evidence covers each supported operator workflow

**ID: QUA-004**

The backend suite covers process invocation, registry authentication/properties/client behavior, image-update discovery/application and outcomes, local-account and machine-token services, authorization-filter/method-security behavior, webhook contracts, deployment lifecycle and reconciliation, secret lifecycle and migration, startup backup/recovery, system-information and federation contracts, and token-permission migration. Frontend services, guard, routing, theme handling, dashboard, Updates page, Instances view, secrets, and operator interactions are covered by test-first Vitest tests (COD-010).

**Rationale:** Independent reconstruction and change review require evidence that behavior works across component boundaries, not only that individual utilities compile.

**Constraints:** Backend tests in the required `make test` suite must not depend on public registries or a locally running Docker daemon; integration tests that need external services must manage their own fixtures or remain outside the default gate. Spring-context tests should use only the application configuration needed for the behavior under test. Pull requests and image-build workflows run `make test` for the exact ref being built. The manual release workflow passes the same suite before version changes or tagging. No numerical availability, latency, or recovery promise is defined.

**Dependencies:** QUA-001, QUA-002, QUA-003, COD-002, SEC-006, QUA-013

**Verification expectation:** Pull-request and image-build workflows run `make test` against the same resolved ref that is built; the image job depends on successful tests. Image tags identify the resolved branch, pull request, or release tag, including repository-dispatch targets, and image revision metadata identifies the tested commit even for detached checkouts. The manual publish job runs `make test` before committing version changes or creating a tag. The default suite passes without public registry access or a local Docker daemon.

### Authentication and authorization behavior is covered by focused tests

**ID: QUA-005**

Authentication changes must include focused backend tests for local login, OIDC issuer authentication with and without the optional required group, OIDC administrator access to token management, anonymous access denial, administrator authorization, login rate limiting, API-token permission/mandatory expiry/revocation, webhook `webhooks:trigger` authorization, local-account CLI lifecycle operations, and machine-token CLI issuance. Frontend verification covers readable identity display, logout success/failure states, responsive login presentation, token creation dialog and immediate token table presentation, and a successful Angular production build.

**Rationale:** Authentication is a security boundary around privileged deployment and secret operations; compilation alone cannot demonstrate correct access policy.

**Constraints:** External OIDC tests must use a deterministic local test provider or mocked protocol responses and must not depend on a live identity service. Test credentials are non-production and must not be committed as reusable secrets.

**Dependencies:** REQ-014, REQ-015, REQ-016, REQ-017, REQ-022, SEC-004, SEC-005, SEC-007, SEC-008, SEC-009, SEC-010

**Verification expectation:** The focused backend and frontend checks cover both allowed and denied cases; failures must not be accepted as a passing authentication verification.

### Operator documentation matches supported runtime behavior

**ID: QUA-006**

README setup, configuration, security, and usage guidance must describe capabilities and defaults that match the supported implementation. Changes affecting those areas require a documentation consistency review as part of verification.

**Rationale:** Operators rely on the README to configure and secure a self-hosted deployment; stale guidance can undermine otherwise correct implementation and security controls.

**Constraints:** Documentation review complements executable tests and does not replace behavior tests for security-sensitive changes. The README should not promise behavior that depends on unverified deployment-specific configuration.

**Dependencies:** COD-006, COD-004, ADR-001, ADR-002, SEC-005

**Verification expectation:** Review confirms documented environment variables, defaults, CLI commands, API authentication, and deployment examples correspond to the implementation; test commands or example snippets syntactically where practical.

### Federation status is isolated and bounded

**ID: QUA-009**

Federation requests have finite network timeouts and report each configured instance independently so a slow or failed remote does not block the local dashboard or other instances. Status reads tolerate a cold first connection by retrying once before an instance is reported offline. Remote deployment lifecycle and secret operations use bounded timeouts. A remote instance must serve the parallel read requests of a federation hub reliably: concurrent authenticated requests wait for SQLite write locks for a bounded time instead of failing with a "database is busy" error. Remote writes and secret forwarding are tested against the explicit 4.0 federation allowlist.

**Rationale:** A central view is useful only if failures at one site do not degrade visibility into all other sites.

**Constraints:** No numeric latency or availability target is defined. Tests use local/mocked remote responses; no real federation service is required. Image-update operations use the same bounded, per-instance isolation guarantees.

**Dependencies:** ADR-009, REQ-019, REQ-020, SEC-014

**Verification expectation:** Focused backend tests cover successful aggregation, HTTP and timeout failures, malformed responses, allowed/rejected method-path pairs, origin-bound credentials, redirects not followed, secret bodies excluded from audit/error output, and successful results alongside a failed instance. At least one bounded-timeout test uses an actual local HTTP exchange. Frontend tests cover selected-instance reads/writes, pending/error states, stale-data invalidation, and target safety.

### Native TLS trust fails closed

**ID: QUA-010**

HTTPS bootstrap must create and persist certificate material safely on first startup, and federation certificate pinning must reject invalid trust rather than silently falling back to plaintext or permissive certificate handling.

**Rationale:** TLS protects browser credentials, federation tokens, and remote secret values; a fallback that appears successful could expose all of them.

**Constraints:** Tests are deterministic and use temporary local directories/certificate fixtures; they require no public network access. HTTP compatibility mode is explicit and tested separately from the HTTPS default.

**Dependencies:** ADR-010, REQ-021, SEC-016

**Verification expectation:** Tests cover first-start generation, permission-restricted persistent reuse (including the stored password file and keystore-missing recovery), BYOC override, HTTPS default, explicit HTTP compatibility, successful pinned certificates, wrong pins, expiry, hostname mismatch, and default trust-store behavior when no pin is configured. At least one client test exercises actual HTTP exchanges for redirect refusal and bounded response time rather than only checking helper values.

### A manual test environment runs the current code with authentication

**ID: QUA-007**

**Status:** Proposed.

**Basis:** Maintainer request for a professional, repeatable manual test setup that runs the current code locally; QUA-004; QUA-005.

A maintainer can start the backend and the web dashboard from the working tree with one documented command and sign in with a non-production test account, without preparing a database, encryption key, or operator account by hand. The environment exercises the same authentication and authorization behavior as production (REQ-014, SEC-004), is clearly distinguishable from a production deployment, and never touches real deployments, operator data, or production configuration.

**Rationale:** Manual testing of authentication-protected workflows is otherwise slow and error-prone, and unrepeatable setups weaken release evidence.

**Constraints:** The environment runs as host processes of the working tree and uses the toolchain and Docker/Compose the project already requires. It reports a clear message when a prerequisite is missing. Test credentials follow SEC-012. If native TLS is disabled to support the local frontend proxy, the backend must bind to loopback only.

**Dependencies:** QUA-004, QUA-005, QUA-006, SEC-012, REQ-014, COD-007

**Verification expectation:** From a clean checkout, the documented start command yields a reachable dashboard where the test account can sign in and anonymous API access is denied.

### Manual test scenarios and data reset are repeatable

**ID: QUA-008**

**Status:** Proposed.

**Basis:** Maintainer request for quick test scenarios and data wiping; QUA-001; QUA-004.

The manual test environment provides named, self-contained scenarios (for example a deployments configuration with several sample deployments) that need no external Git hosting or credentials, and loads one with a single documented command. The environment always has a scenario available: starting it without a loaded scenario loads the default one. A single documented command resets the environment to an empty state, removing all state the environment created (database, secrets, tokens, cloned configuration and deployments, scenario data) and leaving committed files and anything outside the environment untouched. Resetting and reloading a scenario always yields the same starting state.

**Rationale:** A deterministic starting state is needed to reproduce defects and to judge lifecycle, secret, token, and webhook behavior.

**Constraints:** Reset affects only the test environment's own state and refuses to run while the environment is running. Scenarios contain no real credentials or secrets.

**Dependencies:** QUA-007, QUA-001, SEC-012, COD-007

**Verification expectation:** After reset the dashboard shows no deployments, secrets, or tokens and the test account is recreated on next start; after loading a scenario its documented deployments appear.

### Operational logs surface only relevant events

**ID: QUA-011**

**Status:** Proposed.

**Basis:** Maintainer request to make logs easier to scan; QUA-001; SEC-006.

At the default level the application log shows only what an operator needs to act on: state changes and their outcomes (deployment started, stopped, changed, failed; update found or applied; certificate rotated; federation instance unreachable), warnings, and errors. Routine periodic work that changes nothing (scheduled sync checks, skipped unchanged deployments, repository pulls, command start and finish) is not logged above debug level; a scheduled cycle may produce a single summary line. Framework and library output (Spring, Hibernate, Tomcat) is limited to warnings and errors by default. Raw output of external commands appears only when a command fails or when trace logging is explicitly enabled. Operators can raise verbosity per package through standard Spring logging properties.

**Rationale:** When every cycle emits many lines, failures and real changes are hard to find.

**Constraints:** Failures must never be demoted below warning. Log content follows SEC-006.

**Dependencies:** QUA-001, SEC-006, COD-007

**Verification expectation:** A scheduled cycle with no changes produces no more than one INFO line; a changed or failed deployment produces INFO or WARN lines naming the deployment; the start of every deployment run that executes Compose logs one INFO line naming the deployment and whether it was forced or triggered by an update; command output is absent at default and debug levels unless the command failed.

### Upgrade, secret, and transport changes have end-to-end evidence

**ID: QUA-013**

The 4.0 verification suite covers representative 3.x database data and proves backup-before-mutation, token permission preservation, obsolete update-data cleanup, secret migration, missing-key failure, explicit migration without values, detected failure restoration, crash recovery, retry, and post-migration startup gating. It verifies missing-secret status and all deployment start paths, including unaffected reconciliation work and later resumption. It also exercises actual TLS client/server handshakes for hybrid and classical peers, certificate-chain and hostname validation, failed-handshake non-fallback, and the federation authorization boundary.

**Rationale:** These changes alter persistent data, privileged operations, and network trust; configuration assertions or compilation alone cannot establish safe upgrade behavior.

**Constraints:** Tests are deterministic and local; they do not depend on public registries, external federation instances, or Internet services. Actual TLS negotiation must be observed using the same JDK/provider version shipped at runtime. Tests must demonstrate that migration does not start, stop, or restart deployments or containers.

**Dependencies:** REQ-024, REQ-025, REQ-026, SEC-001, SEC-014, SEC-016, SEC-017, ADR-011

**Verification expectation:** Focused backend and frontend tests plus the repository's full `make test` gate pass. Test reports retain evidence of negotiated protocol/group and injected recovery outcomes; skipped external interoperability checks are reported separately.
