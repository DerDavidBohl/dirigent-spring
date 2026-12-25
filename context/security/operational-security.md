# Operational security

### Secret values must be protected at rest

**ID: SEC-001**

The system protects sensitive deployment values at rest with versioned AES-256-GCM authenticated encryption, a fresh random nonce for every encryption, and a 128-bit authentication tag. Each ciphertext is authenticated against its secret identifier. Decryption failures fail closed. Secret values are exposed only to the runtime process that requires them.

**Rationale:** Deployment secrets are high-value operational data and must not be stored in plain text where the database or backup material could expose them.

**Constraints:** Fresh installations generate a random 256-bit key automatically and persist it with restrictive file permissions in durable application storage; an operator may supply a compatible key file instead. Existing installations must never silently replace a missing key. Database backups and their matching keys are paired sensitive recovery assets. A key stored on the same volume as the database does not protect against theft of the whole volume. Offline key rotation must preserve a recoverable database/key pair across interruption and must not run deployment actions. Legacy 3.x ciphertext was unauthenticated; migration cannot establish that its contents were unmodified or that a provided legacy key was correct. When explicitly configured for one-time 3.x migration without values, legacy values are discarded and marked missing while names and associations remain. This option never applies to later 4.0 values.

**Dependencies:** REQ-003, REQ-024, REQ-025, ADR-005

**Verification expectation:** Tests verify encryption format and key size, nonce uniqueness across encryptions, secret-ID associated-data enforcement, tamper rejection, secure key creation and missing-key behavior, legacy migration failure handling, key rotation/recovery, and absence of plaintext/key material from diagnostics.

### Registry authentication must be scoped to the configured host and credentials

**ID: SEC-002**

Credentials for private container registries are handled only for explicitly configured registry hosts and are used for the specific operations requiring registry access.

**Rationale:** The project supports private registry images, and registry credentials must not be over-broadened beyond the configured host or used as a general-purpose secret leak.

**Constraints:** Registry credentials are a trusted operator input. The system must not aggregate credentials from arbitrary or untrusted image sources.

**Dependencies:** REQ-001, ADR-001, ADR-003

**Verification expectation:** Security review confirms credential usage is limited to the configured registry host and runtime login operations.

### Docker socket access imposes a privileged trust boundary

**ID: SEC-003**

The system assumes a trusted host environment for Docker socket access and treats deployment execution as privileged operator-controlled behavior.

**Rationale:** Container orchestration requires direct access to Docker runtime control, which creates a privileged trust boundary that cannot be fully isolated from the host operator.

**Constraints:** The system must not imply that untrusted repository content is safe to execute with unrestricted host access; the trust boundary is explicit and operator-managed.

**Dependencies:** ADR-001, REQ-001

**Verification expectation:** Operational guidance and security review must make clear that host privileges and Docker socket access are required for deployment execution.

### Gitea webhook requests require a dedicated machine-token permission

**ID: SEC-004**

Gitea webhook requests are accepted only when authenticated with a valid, unexpired, unrevoked machine token granted the dedicated `webhooks:trigger` permission. The webhook does not require a payload HMAC signature. HTTPS and network restriction remain defense in depth.

**Rationale:** A forged webhook can trigger privileged deployment operations. A dedicated, revocable, least-privilege machine token gives the integration a distinct identity and avoids coupling webhook access to a human credential or broader API token.

**Constraints:** The token must be sent in the `Authorization: Bearer` header, kept confidential, and issued without unrelated permissions where possible. Missing, invalid, expired, revoked, or incorrectly scoped tokens are rejected before request processing. Operators should restrict endpoint reachability and use HTTPS. Token authentication does not prevent replay of a previously captured valid request; event-type validation and deduplication remain outside this control.

**Dependencies:** ADR-001, REQ-001, SEC-003

**Verification expectation:** Tests verify rejection of anonymous and incorrectly scoped callers and acceptance of a valid `webhooks:trigger` token. Deployment guidance explains bearer-token configuration, secure storage, expiry/revocation, HTTPS, and network restriction.

### Dashboard and REST API require application authentication

**ID: SEC-005**

All dashboard and REST API access requires an authenticated administrator session or an authorized machine token. Unauthenticated access is denied by default. Network restriction remains defense in depth and does not replace application authorization.

**Rationale:** The API can trigger privileged deployment operations and manage sensitive configuration, so network location alone is not a sufficient identity or authorization boundary.

**Constraints:** Browser sessions use secure cookie attributes and CSRF protection for state-changing requests. Authorization is deny-by-default. Operator access remains highly privileged because the supported human role can control deployments and secrets.

**Dependencies:** ADR-001, ADR-002, SEC-003, CLR-002

**Verification expectation:** Security tests verify anonymous denial, authenticated access, authorization enforcement, CSRF protection, and safe session invalidation. Operator guidance recommends TLS and network restriction as additional controls.

### Sensitive values and credentials are excluded from diagnostics

**ID: SEC-006**

Diagnostics must not disclose plaintext deployment secrets, secret-storage keys, machine tokens, registry credentials, or backup contents. Process output and exception text remain sensitive and must not be surfaced as secret values in API responses or operator-facing errors.

**Rationale:** Diagnostics are often retained and shared more broadly than the secret stores they describe; they must not become an alternate credential disclosure channel.

**Constraints:** Existing command and exception logging paths require review and redaction. Treat logs and diagnostic output as sensitive until tested. Do not log plaintext secrets or old/new key material during upgrade or rotation.

**Dependencies:** SEC-001, SEC-002, SEC-005, QUA-002, QUA-013

**Verification expectation:** Tests assert secret values and key material are absent from migration logs, exceptions, and API responses; review confirms process output is not logged at normal levels unless necessary to diagnose a command failure.

### Local and OIDC identities use separate authorization controls

**ID: SEC-007**

Local accounts use a one-way password hash suitable for password storage and are created only by an operator through the server-side CLI. OIDC identities are authorized after successful authentication by the configured HTTPS issuer without per-user provisioning. Operators may optionally require membership in a configured provider group claim; when set, users missing that group are denied. There is no public local-account signup.

**Rationale:** Local credentials and federated identity have different lifecycle controls. Trusting the issuer avoids duplicate per-user provisioning; an optional group restriction narrows the trusted identity-provider population when required.

**Constraints:** OIDC client secrets, group claims, and local credentials are sensitive. The issuer must use HTTPS. With no group configured, all authenticated users of that issuer receive administrator access. Local passwords must never be logged or supplied as CLI arguments. Operators may disable local password login; this must reject direct login attempts without removing accounts or affecting other authentication methods. The deployment must retain a documented local-account recovery path, including re-enabling local login when disabled.

**Dependencies:** REQ-014, REQ-016, ADR-007

**Verification expectation:** Tests establish password-hash storage, rejection of local password login when disabled, acceptance of authenticated OIDC users without per-user provisioning, optional group enforcement, and that credentials do not appear in logs or command arguments.

### OIDC discovery requires a secure issuer transport

**ID: SEC-009**

OIDC issuer metadata and authentication endpoints must use HTTPS. The configured issuer must be validated as an absolute HTTPS URL before provider discovery; plaintext HTTP issuers are rejected.

**Rationale:** OIDC metadata, authorization codes, and tokens cross a security boundary and must not be exposed to network interception or modification.

**Constraints:** No HTTP exception is provided for local or private identity providers. Operators must make their test provider available over HTTPS when exercising OIDC.

**Dependencies:** REQ-014, ADR-007

**Verification expectation:** Tests reject HTTP, relative, and malformed issuer values and accept a valid HTTPS issuer.

### Machine tokens are scoped and stored as hashes

**ID: SEC-008**

Machine tokens are generated from cryptographically secure random data, stored only as a non-reversible verifier, granted only the permissions selected at issuance, and revocable by an administrator or a caller with `system:write`. Expiring tokens are rejected after expiry. The complete token is disclosed only once at creation.

**Rationale:** Leaked automation credentials must not expose human passwords or grant broader API access than the integration requires.

**Constraints:** Token permissions must be enforced for every protected API operation, including the dedicated `webhooks:trigger` operation and image-update reads/writes. `updates:read` permits update listing; `updates:write` permits discovery and application. `system:read` may list token metadata but never token values. `system:write` may create tokens only with permissions already held by the machine-token caller and may revoke any token; administrators may create tokens with any supported permissions. Every token has a mandatory expiry within 366 days and is rejected after expiry or revocation. Token values and verifiers are sensitive and must not appear in logs or ordinary API responses. The time of a token's last successful authentication is recorded (at most once per minute) and exposed in token metadata; expired-token notices contain only token names and expiry. Server-side CLI issuance applies the same permission, expiry, storage, and one-time disclosure controls; its output is the only CLI disclosure of the raw token.

**Dependencies:** REQ-015, REQ-022, ADR-007

**Verification expectation:** Tests verify high-entropy issuance, verifier-only persistence, one-time disclosure, metadata-only listing, permission checks, scope-bounded delegation, expiry, and revocation including authorization to revoke any token.

### Local login attempts are rate limited

**ID: SEC-010**

Repeated failed local login attempts from one client address are rate limited. The control must limit guessing without trusting caller-supplied forwarding headers unless they are supplied by a configured trusted proxy.

**Rationale:** Publicly reachable password login is vulnerable to automated password guessing and credential stuffing.

**Constraints:** Rate-limit state may be process-local for the supported single-instance deployment. Operators must apply corresponding controls at a trusted reverse proxy when multiple instances or distributed attack resistance is required. Authentication failures must continue to use generic responses that do not disclose account existence.

**Dependencies:** REQ-014, ADR-005, QUA-005

**Verification expectation:** Tests verify the configured failure threshold blocks subsequent login attempts for the defined window, successful login clears or expires the applicable state, and ordinary protected routes are unaffected.

### Local configuration secrets are excluded from build artifacts

**ID: SEC-011**

Local development configuration, credentials, encryption keys, databases, and other operator-local secret material must be excluded from container build contexts and distributable application artifacts. Production secrets are supplied through runtime secret/configuration mechanisms rather than copied into the image.

**Rationale:** A secret excluded from version control can still be disclosed if copied into a container image, build cache, or packaged JAR.

**Constraints:** Build exclusions must not remove safe configuration templates or required application resources. If a local secret has been included in an artifact, operators must treat it as disclosed and rotate it.

**Dependencies:** SEC-001, SEC-006, ADR-001, ADR-005

**Verification expectation:** Build review confirms local-only files are excluded, and an image/JAR inspection finds no local credentials or encryption keys.

### Test credentials exist only in the non-production test environment

**ID: SEC-012**

**Status:** Proposed.

**Basis:** QUA-007 and the maintainer request for a ready-to-use test account; SEC-007 and SEC-011 are the controls it must not weaken.

The manual test environment may create a fixed, well-known local administrator account and a throwaway encryption key so that testing needs no manual setup. This is the only exception to creating local accounts solely through the operator CLI (SEC-007). It applies only when an explicit test-environment mode is enabled, is never active in production configuration or the production image, and is reachable from the local machine only.

**Rationale:** Convenience credentials are acceptable for disposable local data only if they cannot be activated or reached in a real deployment.

**Constraints:** Test-environment configuration, databases, and tooling are excluded from distributable artifacts (SEC-011). Production startup never creates accounts automatically.

**Dependencies:** SEC-007, SEC-011, QUA-005, QUA-007

**Verification expectation:** Tests or review show that without the test-environment mode no account is created automatically, and that the production image and run configuration do not enable it.

### CI workflow inputs and publication permissions are constrained

**ID: SEC-013**

Workflow dispatch inputs and repository-dispatch payloads are untrusted data. They must not be interpreted as shell source, and values used as release versions or Git references must be validated against their allowed format before use. Workflow jobs receive only the permissions required for their task; package publication and branch updates are restricted to the jobs that perform those operations. Secrets and write-capable credentials are not exposed to pull-request code.

**Rationale:** CI workflows can hold repository write credentials, signing material, and package-publishing access. Unsafe input handling or unnecessarily broad permissions can turn a workflow trigger into credential exposure or unauthorized publication.

**Constraints:** Repository settings and branch protections remain part of the trust boundary. Pull-request validation must remain available without write-capable credentials. Release credentials are maintained as protected repository secrets and must be scoped to the repository operations they require. Repository automation must not automatically synchronize branches.

**Dependencies:** SEC-006, SEC-011, QUA-004

**Verification expectation:** Review confirms untrusted values are validated before use, are not interpolated into shell programs, and write permissions are limited to jobs requiring them. Pull-request jobs have read-only repository permissions and no publication credentials. Repository workflows do not automatically synchronize branches.

### Federation credentials and outbound requests are constrained

**ID: SEC-014**

The federation hub treats remote instance URLs and machine tokens as sensitive operator-provided configuration. It accepts only absolute HTTPS URLs without embedded user information, query, or fragment; redirects are not followed. Tokens are used only for the explicitly allowlisted 4.0 operations on that configured instance and must never be logged, returned to callers, or persisted in application data. Federation requests use TLS 1.3, validated server identity, bounded timeouts, and failures isolated by instance.

**Rationale:** The hub holds credentials capable of reading operational metadata from multiple hosts, and unrestricted outbound URLs or token leakage could expose other services or instances.

**Constraints:** Remote instances must be reachable using the hub's normal TLS trust store or the explicitly configured exact certificate pin, with hostname and certificate validity checks retained. Hybrid `X25519MLKEM768` key exchange is preferred when both TLS 1.3 peers support it; verified classical TLS 1.3 remains allowed. No failed handshake may be retried with weaker settings or without peer verification. Tokens require only the permissions needed for the selected workflows. `system:read` permits token metadata listing; `system:write` permits token creation and revocation and legacy-secret verification acknowledgment, and should be granted only when needed. Machine-token delegation remains limited to the caller's existing permissions, while revocation may target any remote token, including the federation credential. The hub relays only explicitly allowed routes and does not persist or log newly issued token values. `updates:read` and `updates:write` authorize image-update operations and are sent only to the configured remote origin. Tokens remain expiring and revocable under SEC-008. Federation across 3.x and 4.0 is unsupported. Remote authorization failures do not terminate the hub browser session.

**Dependencies:** ADR-009, ADR-011, REQ-015, REQ-020, SEC-008, SEC-016, SEC-017

**Verification expectation:** Tests reject non-HTTPS/malformed URLs and redirects, ensure authorization headers go only to the configured origin, establish bounded actual HTTP exchanges, verify no token or secret leakage, enforce token-management scope limits, reject unallowlisted routes including remote account-management routes, and test certificate validation and hybrid/classical TLS negotiation.

### Federated secret values are transient and excluded from diagnostics

**ID: SEC-015**

Secret values handled through federation are forwarded only to the selected remote instance over HTTPS. The hub does not persist, cache, or include secret values in logs, audit records, error messages, or response metadata beyond the API response required by the operator workflow. Audit records for remote writes identify the authenticated hub operator, target instance, operation, timestamp, and outcome without recording request bodies or credentials.

**Rationale:** A central control plane increases the impact of a secret disclosure and must not become a second secret store or diagnostic leak path.

**Constraints:** The remote instance remains responsible for its existing secret encryption and lifecycle controls (SEC-001). This control does not eliminate the risk of hub process/host compromise or the existing diagnostic risks described by SEC-006.

**Dependencies:** ADR-009, REQ-020, SEC-001, SEC-006, SEC-014

**Verification expectation:** Tests verify secret request bodies are sent only to the selected remote, do not appear in hub persistence/logging/returned error text, and write audit metadata excludes bodies and bearer tokens.

### Native HTTPS and pinned self-signed certificates preserve peer identity

**ID: SEC-016**

Dirigent-owned external HTTPS connections require TLS 1.2 or newer and prefer TLS 1.3 with hybrid key exchange when supported. Native HTTPS remains enabled by default. On first startup, Dirigent creates and persists transport identity material; operators may supply a compatible key file or the existing PKCS#12 keystore. A federation client may trust one remote leaf certificate by its SHA-256 fingerprint. Hostname verification and certificate validity-period checks remain enabled; a pin mismatch, expired certificate, or hostname mismatch fails closed. Without a pin, the JVM's ordinary certificate trust rules apply.

**Rationale:** Direct HTTPS protects browser credentials, federation tokens, and remote secret values while preserving validated peer identity.

**Constraints:** TLS 1.3 is required for federation. Dirigent-owned clients prefer `X25519MLKEM768` and may negotiate a verified classical TLS 1.3 group when a peer does not support hybrid key exchange. Direct browser/API and external HTTPS integrations require TLS 1.2 or newer; TLS 1.2 classical negotiation is allowed only with normal peer verification. Failed handshakes are not retried with weaker protocol versions, groups, or trust rules. JDK 27 JSSE supplies TLS 1.3 hybrid key exchange by default, but hybrid exchange does not make certificate authentication post-quantum. Generated identity material uses restrictive permissions and durable storage. Self-signed certificates require explicit pinning or managed trust; BYOC PKCS#12 compatibility is retained. Automatic renewal must not weaken trust. HTTP mode is only acceptable behind a trusted TLS-terminating proxy or for loopback-only local development. Git/SSH, Docker-to-registry traffic, and proxy-terminated connections are separate trust boundaries and are not claimed to satisfy this TLS policy. OIDC issuer, audience, signatures, expiry, and protocol-state validation remain required independently of transport encryption.

**Dependencies:** ADR-010, ADR-011, REQ-021, SEC-005, SEC-014, SEC-017

**Verification expectation:** Tests use actual TLS handshakes to assert TLS versions, negotiated named groups with hybrid-capable and classical-only peers, certificate-chain and hostname validation, failed-handshake non-fallback, fingerprint pinning, and native HTTPS client/server behavior. Documentation states the conventional-authentication limitation and each excluded trust boundary.

### Hybrid TLS key exchange is preferred without claiming post-quantum authentication

**ID: SEC-017**

For Dirigent-owned TLS 1.3 client connections, use the standard JDK 27 JSSE hybrid group `X25519MLKEM768` as the preferred key exchange when supported by both peers. Conventional X.509 server authentication and normal trust validation remain mandatory. Classical TLS 1.3 key exchange may be used for incompatible peers only after a normal verified handshake; a failed hybrid-capable handshake is not retried with weaker or permissive settings.

**Rationale:** JDK 27 delivers a standard TLS 1.3 implementation of the hybrid group without an application-defined cryptographic protocol, while keeping peer identity validation intact.

**Constraints:** The hybrid group is key establishment only and does not provide post-quantum certificate authentication. Other HTTPS APIs and peers outside the standard group interoperability set must be verified rather than assumed. Do not pin only the hybrid group because verified classical peers are permitted.

**Dependencies:** REQ-021, SEC-014, SEC-016, ADR-011, QUA-013

**Verification expectation:** A real handshake test observes `X25519MLKEM768` with compatible peers and a verified classical group with a peer that supports only classical TLS; it also asserts conventional certificate validation and no retry after handshake failure.

### Secret environment variable names cannot alter the deployment process

**ID: SEC-018**

The environment variable name of a secret must be a valid POSIX-style name (`[A-Za-z_][A-Za-z0-9_]*`) and must not be a reserved process, Docker or Docker Compose control variable, nor a variable already present in the Dirigent process environment. Reserved names include `PATH`, `HOME`, `DIRIGENT_DEPLOYMENT_DIR`, proxy and TLS-trust variables, and any name with the prefixes `LD_`, `DYLD_`, `COMPOSE_`, `DOCKER_`, `BUILDKIT_`, or `XDG_`. Comparison is case-insensitive for reserved names. The rule applies when a secret is saved and again when a deployment's environment is built, so previously stored invalid entries cannot reach the deployment process.

**Rationale:** The `secrets:write` permission must manage deployment data only; it must not let a caller redirect the Docker daemon or change how the host docker compose process executes, which would require `deployments:write` or administrator authority and could expose other secrets.

**Constraints:** A rejected save changes nothing and starts nothing. A deployment associated with a secret that violates this rule is not started; its state is `FAILED` and the message identifies the secret key but not its value. Operators must rename such secrets. Existing deployments are not stopped.

**Dependencies:** REQ-003, REQ-010, SEC-005, SEC-006, SEC-008

**Verification expectation:** Tests verify rejection of malformed, reserved, prefixed, case-variant and host-present names and acceptance of ordinary application names, HTTP 400 for rejected saves without persistence or restart, and a failed deployment state without a compose invocation for a stored invalid name.
