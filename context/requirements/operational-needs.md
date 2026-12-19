# Operational requirements

### GitOps deployment management must be repository-driven

**ID: REQ-001**

Dirigent manages Docker Compose deployments from a repository-backed deployment configuration, allowing operators to define and update deployments in version control rather than by ad hoc host commands.

**Rationale:** The project’s purpose is to simplify deployment coordination for self-hosted infrastructure by changing infrastructure state through Git-driven configuration.

**Constraints:** Repository definitions are read from YAML with `deployments` entries containing `name`, `source`, `order`, and optional `ref`. The implementation does not validate required/non-empty fields or duplicate names. An omitted numeric `order` is zero; a null `ref` is passed as `HEAD`. Configuration read/parse failures are propagated; no last-known-good fallback is provided. Host-specific actions are still required for Docker runtime access and local secrets.

**Dependencies:** ADR-001, ADR-002

**Verification expectation:** The operator can configure deployment sources and observe deployment actions through the system without direct shell-based orchestration.

### Operators can serve Dirigent over native HTTPS

**ID: REQ-021**

The embedded server serves HTTPS by default. On first startup, Dirigent generates a self-signed certificate and private key, stores them persistently with restrictive permissions, and reuses them on subsequent starts; operators can instead configure compatible key files or the existing PKCS#12 keystore. Generated certificates identify configured advertised hostnames and IP addresses, renew automatically before expiry, and can be immediately rotated by an operator through the server-side CLI. Federation callers validate the remote identity using the JVM trust store or an explicitly configured SHA-256 certificate fingerprint.

**Rationale:** HTTPS protects browser sessions, machine tokens, and federated secret operations without requiring certificate-generation expertise or a reverse proxy.

**Constraints:** Dirigent-owned external HTTPS connections require TLS 1.2 or newer and prefer TLS 1.3. Federation uses TLS 1.3 and prefers the standard hybrid `X25519MLKEM768` key-exchange group when both peers support it. Certificate-chain, validity, and hostname verification remain mandatory; pinning does not bypass these checks. Verified classical key exchange is allowed when hybrid is unavailable, but a failed handshake is never retried with weaker settings or disabled verification. Hybrid key exchange does not provide post-quantum certificate authentication. Automatically generated transport identity keys/certificates are backed up with application data and protected by restrictive permissions; operators supplying files retain responsibility for their secure storage, backup, and renewal. HTTP mode is only for a trusted TLS-terminating reverse proxy or loopback-only development. Git/SSH, Docker-to-registry traffic, and proxy-terminated connections are separately managed trust boundaries. Upgrade the runtime/build to JDK 27 and verify dependencies and deployment compatibility.

**Dependencies:** ADR-009, ADR-010, ADR-011, SEC-005, SEC-014, SEC-016, SEC-017

**Verification expectation:** Tests exercise actual TLS handshakes, negotiated groups, certificate validation, authorization, generated identity persistence/renewal, and interoperability with compatible and classical-only peers. Documentation describes hybrid exchange, conventional authentication, peer compatibility, key recovery, and excluded connection boundaries.

### Operators can provision machine tokens without browser access

**ID: REQ-022**

An operator with server access can issue a machine token through the server-side CLI for an instance that is managed through configuration or federation rather than its dashboard. The command requires an explicit token name, one or more supported permissions, and an expiry instant. It uses the instance's persistent application database, applies the same issuance rules as dashboard token creation, and prints the token value only once after successful creation.

**Rationale:** Headless and federation-target instances need a way to provision their own least-privilege integration credentials without enabling routine browser administration.

**Constraints:** The token must follow REQ-015 and SEC-008, including mandatory expiry within 366 days, supported explicit permissions, verifier-only persistence, and one-time token disclosure. The command does not start HTTP serving or deployment synchronization. It must not print the token in application logs or accept the token value as input.

**Dependencies:** REQ-015, SEC-008, SEC-014, UX-006, QUA-005

**Verification expectation:** CLI tests verify required arguments, permission and expiry validation, token persistence through the shared issuance service, one-time token output, and that CLI mode exits without starting HTTP serving or deployment synchronization.

### Deployment lifecycle control must cover start, stop, and state visibility

**ID: REQ-002**

The system must expose a clear lifecycle for managed deployments, including starting, stopping, and reporting current deployment state and messages to operators.

**Rationale:** A deployment manager must provide enough operational transparency for users to understand what is active, what failed, and what action is pending.

**Constraints:** The state vocabulary is `UNKNOWN`, `RUNNING`, `STOPPED`, `FAILED`, `UPDATED`, `REMOVED`, `STARTING`, and `STOPPING`. A configured deployment without a persisted state is presented as `UNKNOWN`. Start failures returned as non-zero Compose results set `FAILED` with stderr; start exceptions set `FAILED` with the exception message. `UPDATED` is published when the Git checkout changes, before the start attempt. A stop publishes `STOPPED` after the Compose command returns without checking its exit code. Removed deployments are marked `REMOVED` after cleanup completes. State messages may therefore describe the latest event rather than independently verified runtime health.

**Dependencies:** ADR-003, UX-001

**Verification expectation:** Acceptance testing confirms the UI and API expose the deployment state and allow explicit lifecycle actions.

### Secret handling must protect environment-sensitive values

**ID: REQ-003**

Sensitive values used by deployments, including secret-bearing environment variables, must be stored using authenticated encryption and supplied only to the deployment process that needs them. A secret may be explicitly marked missing when its legacy value cannot be migrated; an intentionally empty string is a stored value.

**Rationale:** Infrastructure automation is exposed to credential and configuration risk; secret handling is central to safe self-hosted operation.

**Constraints:** The encryption format is versioned AES-256-GCM with a fresh random nonce and 128-bit authentication tag. Each ciphertext is authenticated against the secret identifier as associated data. A random 256-bit storage key is generated automatically for fresh installations, stored with restrictive permissions in durable application storage, or supplied by the operator as a key file. Existing installations must never silently replace a missing key. Database backups and their matching keys are paired sensitive recovery assets. Null update values retain the existing value; empty strings remain valid stored values. Key rotation is an offline server-side operation and must not run deployment actions.

**Dependencies:** SEC-001, SEC-002

**Verification expectation:** Tests establish ciphertext format/version, fresh nonces, authenticated identifier binding, tamper rejection, null/empty/missing semantics, key-file handling, and offline rotation without deployment actions.

### Repository events can trigger the corresponding deployment

**ID: REQ-004**

When an operator configures a repository webhook, a change event for a managed deployment repository can trigger the corresponding deployment to synchronize and start. A change to the repository that defines the deployment list can trigger reconciliation of the managed deployment set.

**Rationale:** Repository-driven triggers reduce manual deployment steps while preserving version-controlled configuration as the source of changes.

**Constraints:** Webhook use is optional. The receiver accepts a JSON body containing `ref` and a repository object with `clone_url`; it requires a machine bearer token granted the dedicated `webhooks:trigger` permission before processing the body. A clone URL equal to the configured deployment-list repository URL requests full reconciliation. Other clone URLs publish a source/ref start request; the orchestration service acts only on configured source/ref matches. HTTPS and network restriction remain defense in depth. Payload HMAC signatures are not required.

**Dependencies:** REQ-001, ADR-001, ADR-004, SEC-004

**Verification expectation:** Tests verify rejection of anonymous and wrong-scope callers, acceptance of a `webhooks:trigger` token, deployment-list URL matching, source/ref matching, arbitrary event headers, repeated requests, malformed bodies, and empty acknowledgment responses.

**Additional constraints:** The receiver does not distinguish push events from other request types. Repeated requests publish repeated events; there is no explicit deduplication or idempotency key.

### Startup and scheduled synchronization are operator-configurable

**ID: REQ-005**

Operators can configure whether managed deployments are synchronized at application startup and on a recurring schedule.

**Rationale:** Self-hosted operators need a way to reconcile deployment state after restart and at a cadence appropriate to their environment.

**Constraints:** Startup synchronization is controlled by `dirigent.start.all.on.startup` (default true in the packaged properties). Recurring synchronization is controlled by `dirigent.deployments.schedule.enabled` and `dirigent.deployments.schedule.cron` (defaults true and every five minutes in packaged properties). These settings are separate from `startAllOnStartup` in the parsed YAML configuration, which is not the property used by the scheduler. During a 4.0 upgrade, automatic reconciliation cannot begin until backup, migration, and cleanup have completed successfully; upgrade/migration itself must never start, stop, or restart deployments or containers.

**Dependencies:** ADR-001, ADR-004, QUA-001

**Verification expectation:** Operators can enable or disable each trigger and observe reconciliation when it is enabled.

### Operators can discover and apply container image updates

**ID: REQ-006**

Dirigent discovers newer images for services in configured deployments and lets an operator explicitly apply a discovered update to its service. Discovery is available on demand and on a configurable schedule. When automatic pulling is enabled, Dirigent downloads the image for each discovered service but does not recreate or restart its containers; an operator still explicitly applies the update.

Operators can inspect the new image's configuration digest and, when available, its `org.opencontainers.image.version` label. An operator can request application while an automatic download is in progress; the request waits for the download to finish, then applies the update. A failed download leaves a visible failure instead of applying the update.

Automatic downloads and their registry authentication must not remain in progress indefinitely. When either exceeds an operator-configurable timeout, defaulting to 15 minutes, the update reports a retryable pull failure and any queued application does not proceed.

**Rationale:** Operators need to see newer images and choose when to recreate a service, independently of Git configuration changes.

**Constraints:** Discovery considers running and stopped Compose-labeled containers belonging to configured deployments. It resolves image references and compares the local image identity with the registry manifest; unresolved references and registry failures are skipped without blocking unrelated deployments. Automatic image pulling is enabled by default and can be disabled with `DIRIGENT_UPDATES_AUTO_PULL=false`. Pulling downloads the image for the selected Compose service only; it does not recreate, stop, or restart containers. A pull failure is retained as a distinct failed-pull status and may be retried on a later discovery scan. An operator-triggered apply pulls the latest image and recreates only the selected Compose service. The operation checks the Compose exit result; successful updates are deleted from persistent update records and disappear from the UI, while failed outcomes remain inspectable. Only one discovery scan runs per instance at a time; the UI can read its running status, and repeated scan requests do not start concurrent scans. Registry authentication uses only configured credentials for the matching registry. Update notifications are optional and must not block discovery, pulling, or application. The image-update permission scopes are `updates:read` and `updates:write`.

Existing installations that already completed the 4.0 migration cannot automatically recover update rows or permissions that migration removed. Operators explicitly grant update scopes to tokens as needed. The 4.0 migration remains a one-time cleanup; subsequent upgrades preserve image-update data and permissions.

**Dependencies:** REQ-001, REQ-015, REQ-024, SEC-002, SEC-008, UX-004, UX-011, ADR-009

**Verification expectation:** Tests cover scheduled and requested discovery, stopped containers, image-reference and registry failures, automatic pulling enabled and disabled, failed-pull retry, proof that pulling does not recreate containers, update-state persistence, selected-service application, nonzero Compose outcomes, token authorization, optional notification failure, and preserving update records and permissions across upgrades. Checks use local fixtures and do not require a public registry or Docker daemon.

### Removed deployments are reconciled only after stop succeeds

**ID: REQ-007**

When a deployment is removed from the configuration, reconciliation invokes Compose `down`, then recursively deletes its managed checkout and publishes `REMOVED` if the process invocation returns normally.

**Rationale:** Reconciliation removes checkouts for deployments no longer present in configuration.

**Constraints:** The Compose process exit code is not checked before deleting the checkout. A thrown I/O/interruption error aborts the removal path; a non-zero exit result does not. Reconciliation (startup, scheduled, webhook) must not attempt to start or stop deployments that are no longer configured and whose checkout directory no longer exists, and such stale persisted states must not make reconciliation fail.

**Dependencies:** REQ-001, REQ-002, ADR-003, QUA-001

**Verification expectation:** Tests cover, against a temporary deployments directory: Compose `down` precedes checkout deletion and `REMOVED` is published; a non-zero `down` exit still deletes and publishes; a thrown process error keeps the checkout and publishes no `REMOVED`; both the scheduled/startup and all-deployments start paths remove unconfigured checkouts; configured checkouts are kept; and a persisted `STOPPED` state for an unconfigured deployment without a checkout directory causes no Compose invocation or failure.

### Breaking releases must explain changes and upgrades

**ID: REQ-018**

For a release that changes an existing operator workflow or public integration contract incompatibly, release documentation must include a concise changelog entry identifying the breaking changes and a migration guide with ordered actions to upgrade and verify the installation.

**Rationale:** Operators and API consumers need to understand both what changed and what they must do to keep existing installations and integrations working.

**Constraints:** Upgrade guidance must distinguish existing installations from fresh setup and cover required account, configuration, API-client, and integration changes, along with any known data or rollback considerations. It must not imply compatibility or migration automation that the product does not provide.

**Dependencies:** REQ-004, REQ-013, REQ-014, REQ-015, SEC-005

**Verification expectation:** A breaking release has a changelog entry that explicitly marks incompatible behavior, and a linked migration guide provides a complete ordered checklist with a way to verify access and integrations after upgrade.

### The project roadmap distinguishes planned work from delivered capabilities

**ID: REQ-023**

The README roadmap must distinguish planned work from achieved capabilities and must not list delivered capabilities as though they were still outstanding. Achieved capabilities include operator authentication and scoped machine tokens (REQ-014, REQ-015), multi-host 4.0 federation and per-instance versions (REQ-019, REQ-020, REQ-026), native HTTPS and verified hybrid key exchange (REQ-021), image-update discovery and operator-triggered application (REQ-006), configured deployment notifications (UX-004), and the automated test/release gate (QUA-004).

The roadmap tracks remaining improvements to certificate rotation experience and notifications, support for additional notification destinations, reducing initial frontend bundle size, providing backup and restore support beyond the protected upgrade backup, and validating deployment configuration with safe recovery from invalid changes. Detailed scope must be specified before those features are implemented.

Image-update discovery/application, its API/UI/federation workflow, notifications, and permission scopes are supported capabilities under REQ-006, REQ-011, REQ-015, REQ-019, REQ-020, UX-004, and UX-011, not roadmap goals.

**Rationale:** Contributors and operators use the roadmap to understand project direction and should not be misled about existing capabilities or work that remains.

**Dependencies:** QUA-006, SEC-016, UX-004, UX-009, QUA-003, REQ-018, REQ-024, REQ-026, CLR-013

**Verification expectation:** Roadmap entries are checked against the current supported behavior and relevant requirements before publication.

### Upgrade migration is backed up and recoverable before mutation

**ID: REQ-024**

Before any 4.0 upgrade mutation, including schema changes, the service creates and retains a protected, consistent database backup. If backup creation fails, startup and all migration work stop before mutation. On first 4.0 startup, existing secrets migrate using the configured 3.x key and the new generated or operator-supplied key. Migration has exclusive access and completes before serving requests or scheduling reconciliation. By default, a missing legacy key or detected decryption failure stops startup with a clear error that names the one-time migration-without-values option; it does not delete secrets, create replacement values, serve requests, or start deployment synchronization. That option is limited to the one-time legacy migration and cannot bypass unrelated database errors. A detectable failure restores the pre-upgrade database before exit; after a crash during incomplete migration, the next startup restores that backup before serving or scheduling work. Restoration failure stops startup without overwriting the backup or exposing partial data. A completed migration is never automatically rolled back after normal operation resumes. The initial 4.0 upgrade cleanup removed image-update records and removed only `updates:read` and `updates:write` from existing tokens, preserving token value, remaining permissions, expiry, and revocation status. Upgrades after image-update support is restored do not repeat that cleanup. Tokens with no remaining permissions use an explicit empty permission set and authorize no protected operation.

**Rationale:** Operators need a safe retry and rollback source when a release changes encrypted data and machine-token scopes.

**Constraints:** The backup is sensitive, stays until an operator explicitly removes it, and is never deleted automatically. Each startup while it exists logs a warning and the selected instance dashboard shows persistent recovery guidance. Operators must retain the matching v3 secret key separately. Backups on the same volume do not protect against volume loss. Restoring the backup and old key may lose later database changes and does not undo deployment changes. Migration and cleanup must not start, stop, or restart deployments or containers. The initial 4.0 upgrade cleanup removed image-update records and removed only `updates:read` and `updates:write` from existing tokens, preserving token value, remaining permissions, expiry, and revocation status. That cleanup is not repeated by upgrades after image-update support is restored; existing 4.0 installations do not automatically recover removed records or grants. After initial migration, key rotation is an offline server-side operation while Dirigent is stopped; it backs up the database, re-encrypts and verifies values, and documents recovery using the matching database and key.

**Dependencies:** REQ-003, REQ-005, REQ-018, SEC-001, ADR-005, ADR-011, UX-010

**Verification expectation:** Failure-injection tests cover backup-before-write, backup failure, representative legacy data, token preservation including permissionless tokens, update-record cleanup, interruption, automatic restore, retry, rotation, completed-migration non-restoration, and no deployment process invocation during upgrade.

### Missing legacy secret values block every applicable deployment start

**ID: REQ-025**

The one-time migration-without-values option may discard legacy values only when the old key is missing or legacy decryption fails. It preserves secret names, environment-variable names, and deployment associations, and marks each affected value missing. Missing values are visible through a non-secret `valueStatus` in the API and UI. A deployment associated with one or more missing values cannot be started manually, by webhook, by scheduled or startup reconciliation, or by any other start path; the response/state identifies the missing secret. Already-running containers are not stopped. Reconciliation skips each blocked deployment and continues unrelated work. Restoring the value, deleting the secret, or removing its association removes that block; the next applicable run may start the deployment without an explicit resume action.

**Rationale:** Operators must not unknowingly start services with required credentials discarded during migration, while unaffected deployments remain operational.

**Constraints:** The migration-without-values option applies only to the one-time 3.x migration, never to later 4.0 secrets even if it remains configured, and cannot bypass unrelated database or migration errors. Empty strings are stored values, not missing values. The option warns that old values will be unavailable in 4.0. A migrated stored-status value is not proof of legacy integrity because v3 ciphertext was unauthenticated. When a start is blocked, the outcome identifies the missing secret; already-running containers are not stopped.

### Legacy secret-key configuration remains migration-compatible

**ID: REQ-027**

The legacy `DIRIGENT_SECRETS_ENCRYPTION_KEY` setting remains accepted for 3.x-to-4.0 secret migration when `DIRIGENT_SECRETS_MIGRATION_LEGACY_KEY` is not set. It is not used for normal 4.0 secret encryption and does not establish a second active storage key. When the legacy setting is present, startup logs a warning that migration compatibility is active and instructs the operator to retain or remove it only after migration and rollback needs are resolved. The selected-instance dashboard shows a non-secret warning while the legacy setting is detected and migration is still relevant.

**Rationale:** Existing deployments commonly configure the v3 key name, while 4.0 needs generated or operator-managed authenticated-encryption key storage.

**Constraints:** The compatibility value must contain exactly 16 characters and must be used only to decrypt v3 ciphertext during migration or recovery. It must never be written into the new key file, API responses, UI details, migration logs, or plaintext diagnostics. A 4.0 value remains encrypted only under the v4 storage key. Missing or invalid legacy configuration follows the existing fail-closed or explicit migration-without-values behavior.

**Verification expectation:** Tests cover old-name compatibility, explicit new-name precedence, warning emission, UI warning metadata, missing-key handling, and no plaintext/key disclosure.
