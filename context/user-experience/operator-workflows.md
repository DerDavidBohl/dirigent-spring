# Operator workflows

### Operators must have a clear deployment view

**ID: UX-001**

The deployments page lists configured deployments with source, state, and message. Operators can search by deployment name, filter by state, sort columns, and open source links. Search, filter, and sort are kept in the URL so views are linkable and survive reload. On narrow viewports the table becomes stacked cards.

**Rationale:** Self-hosted operational tools depend on readable and actionable views so administrators can quickly assess and act on infrastructure state.

**Constraints:** The interface must remain focused on operational clarity and not become a general-purpose configuration editor.

**Dependencies:** REQ-002, ADR-002

**Verification expectation:** Tests confirm the list fields and search/filter/sort controls. The page polls deployment data every two seconds, pauses while the browser tab is hidden, and shows explicit loading, error, and last-refreshed states.

### Operators must be able to trigger lifecycle actions explicitly

**ID: UX-002**

The deployments page provides Start and Stop actions. Start opens a dialog where the operator confirms and may request force recreation. Stop opens a confirmation dialog and invokes the API only after the operator confirms. Deployment state is refreshed by periodic polling rather than a visible manual refresh action. The dashboard offers no lifecycle actions.

**Rationale:** Infrastructure workflows depend on the operator making intentional decisions rather than implicit side effects.

**Constraints:** The start dialog exposes the force-recreate choice. Both dialogs can be cancelled with a cancel button or the Escape key without sending a request.

**Dependencies:** REQ-002, ADR-003

**Verification expectation:** Tests verify the start dialog, the stop confirmation, and that cancelling sends no request.

### Operators can manage deployment secrets without seeing stored values

**ID: UX-003**

Operators can create, update, associate, and remove deployment secrets. The interface identifies each secret and its deployment/environment-variable associations without displaying the stored secret value; entering a replacement value is an explicit action. Each secret clearly shows whether its value is stored or missing.

**Rationale:** Operators need to manage runtime configuration while reducing accidental disclosure during routine review.

**Constraints:** Secret list responses do not include stored values. Missing and stored states are non-secret metadata; empty values are stored, not missing. The editor provides explicit value retention/replacement behavior. Missing values identify deployments that are blocked from starting and require re-entry, deletion, or association removal. Associations may name deployments not currently configured. Restarting associated deployments is optional. Deletion requires confirmation.

**Dependencies:** REQ-003, REQ-010, REQ-025, SEC-001, QUA-002

**Verification expectation:** Tests confirm list values are hidden, status is shown without value disclosure, empty values are distinct from missing values, and blocked deployment guidance is visible.

### Operators receive deployment notifications when configured

**ID: UX-004**

When a Gotify base URL and token are configured, notices are sent for deployment state changes and image updates discovered, applied, or failed. Additionally, every hour one notice lists all machine tokens that are expired and not revoked; nothing is sent when there are none. Every notice title identifies the originating instance by its configured instance name.

**Rationale:** Notifications let operators learn about operational changes without continuously watching the dashboard.

**Constraints:** The implementation has one Gotify destination configured by base URL and token. Event categories are fixed; operators cannot select destinations or event types. Retry behavior is not explicitly configured or guaranteed.

**Dependencies:** REQ-002, QUA-001

**Verification expectation:** Current notification behavior can be reviewed through the configured Gotify request. No notification integration test verifies delivery, filtering, or retries.

### Dashboard states and consequential actions are accessible and explicit

**ID: UX-005**

The dashboard, deployments, Instances, secrets, and machine-token pages show explicit loading, error, and last-refreshed states where data is polled. Status changes are announced to assistive technology through live regions, and state is never conveyed by colour alone. Consequential lifecycle and secret actions provide clear pending and outcome feedback.

**Rationale:** Clear system feedback and reversible decision points help operators distinguish current state from stale or incomplete information.

**Constraints:** Start/force recreation and Stop use dialogs, secret deletion uses confirmation, secret-triggered restart is a checkbox, and image-update application provides pending and final outcome feedback. The target is WCAG 2.2 AA: visible focus, a skip link, labelled controls, and sufficient contrast in both themes. No formal accessibility audit is recorded.

**Dependencies:** UX-001, UX-002, UX-003, UX-007, UX-008, REQ-002, REQ-006

**Verification expectation:** Tests cover loading, error, populated, and consequential-action states; manual review checks keyboard use and contrast in both themes.

### Operators authenticate and manage integration access explicitly

**ID: UX-006**

Operators can sign in with a local account or the configured OIDC provider without a separate per-user provisioning step. The signed-in header should show a human-readable provider username when one is supplied, falling back through display name and email before using the provider subject. If an optional OIDC group restriction is configured, only members of that provider group can sign in. There is no public local-account registration. Operators manage local account recovery through the server-side CLI and machine tokens through the dashboard using tables and dialog workflows consistent with the rest of the application. For instances managed through configuration or federation without routine browser access, an operator can also issue a machine token through the server-side CLI by supplying its name, explicit permissions, and expiry. A newly issued CLI token is printed once for secure capture. The token expiry in the dashboard is chosen with a calendar date input; the token expires at 00:00 UTC on that date, which the form states, and the token table shows expiry dates in UTC. A newly created dashboard token is presented prominently upon creation so the operator can copy it before dismissal, while the table immediately reflects the new token metadata. The token table shows each token's last usage (or that it was never used) and hides revoked tokens by default; a control lets operators include them. Operators can revoke tokens and end their browser session. Signing out ends the browser session and returns to the login view; failures are communicated without falsely implying the session ended.

**Rationale:** Authentication must fit both standalone self-hosting and existing identity-provider setups while making privileged access and one-time credentials understandable.

**Constraints:** All human accounts are administrators initially. Local account creation, password reset, and deletion are operator-controlled through server-side CLI operations; the final local administrator cannot be deleted. OIDC authorization follows the configured issuer and optional group restriction without per-user CLI provisioning. Gitea is configured with a machine token carrying the dedicated `webhooks:trigger` permission; that token is separate from interactive login and should not carry unrelated API permissions. In the token interface, every permission must show its exact scope identifier alongside its plain-language meaning, both when selecting permissions and when reviewing an issued token. A `system:read` token can review token metadata without token values; a `system:write` token can create tokens within its own permission set and revoke any token.

The login view presents only enabled sign-in methods and explains when no sign-in method is available. Local login is enabled by default and may be disabled by an operator; account recovery includes re-enabling it.

**Dependencies:** REQ-014, REQ-015, REQ-016, REQ-017, REQ-022, SEC-005, SEC-007, SEC-008, ADR-007

**Verification expectation:** Manual or automated checks cover local and OIDC login without per-user provisioning, readable OIDC display-name selection, optional group acceptance/rejection, successful and failed logout behavior, local account recovery, token creation with a calendar-date expiry sent as 00:00 UTC of the chosen date, scope identifier and meaning display during selection and review, revocation, and one-time token presentation without exposing credentials in list views. The login form remains aligned and usable on desktop and narrow viewports.

### The start page is a read-only operational dashboard

**ID: UX-007**

After sign-in, operators land on a dashboard at `/`. It shows deployment-state counts linked to filtered deployments, failed deployments and messages, pending image updates with an action to check for updates, and the selected instance's name, Git source, and backend version. While the protected 4.0 migration backup exists, the selected instance dashboard shows persistent recovery guidance. When legacy secret values were migrated, a one-time hint asks operators to verify affected services and replace incorrect secrets without showing any value. The dashboard offers no deployment lifecycle actions and presents explicit loading and error states.

**Rationale:** Operators need an at-a-glance health overview and actionable upgrade guidance without risking accidental actions or secret disclosure.

**Constraints:** Backup guidance explains location, sensitivity, the matching v3 key, and explicit removal after rollback is no longer needed. Removing the backup clears its hint. The verification hint does not establish that legacy ciphertext was correct; acknowledging it does not prove correctness. The dashboard's image-update panel links to the Updates workflow.

**Dependencies:** UX-001, UX-005, UX-006, UX-009, UX-010, REQ-024, REQ-026

**Verification expectation:** Tests confirm dashboard version rendering, pending image-update content, backup-present/removed guidance, one-time verification hint, and selected-instance scoping without deployment lifecycle actions.

### The interface follows the logo palette and supports light and dark themes

**ID: UX-008**

The visual design is dense and operational and uses the logo colours: blue (`#4A90E2`, `#357ABD`) as the primary accent, cyan (`#00BFFF`) as the secondary accent, and orange-red (`#F1502F`) for emphasis and failure. A light and a dark theme are provided. The initial theme follows the system preference, and a header toggle switches it and remembers the choice. Deployment states are shown as badges combining colour, icon, and text, in four tones: running, transitional (starting, stopping, updated), stopped (stopped, removed, unknown), and failed.

**Rationale:** A consistent, accessible visual language lets operators read state quickly in any lighting and ties the interface to the product identity.

**Constraints:** Contrast meets WCAG 2.2 AA in both themes (UX-005). Colour is never the only state signal.

**Dependencies:** UX-005, REQ-002, COD-005

**Verification expectation:** Tests confirm theme initialisation, toggling, and persistence; manual review confirms contrast in both themes.

### Operators can compare deployment health across instances

**ID: UX-009**

When federation is configured, operators can select the local instance or a configured remote and use supported deployment, image-update, secret, and machine-token workflows against that instance. The selected instance is clearly identified throughout those workflows and is reflected in the frontend URL (`instance` query parameter), so a URL can be bookmarked and restores the selection. The dashboard and Instances view show each instance's reported version; a reachable instance without version information shows `Unknown`, and an unreachable or incompatible instance shows `Unavailable`. Switching instances invalidates stale data and pending actions cannot target a different instance. The Instances view shows isolated connection errors by reason category without suppressing other results.

**Rationale:** Operators need to locate which host owns a deployment and understand whether instances are connected and running compatible releases.

**Constraints:** Only 4.0 federation is supported; 3.x/4.0 mixed-version federation is incompatible. Account/OIDC administration remains local to each instance. Changing the selected instance immediately invalidates data, pending forms, and displayed one-time credentials from the previous instance. Late responses must not replace the new instance's state.

**Dependencies:** ADR-009, REQ-019, REQ-020, REQ-026, UX-001, UX-005

**Verification expectation:** Frontend tests cover local/remote version states, instance selection including the dropdown after a bookmarked URL is reloaded and the instance list arrives, unavailable and unknown versions, stale-data invalidation, and prevention of actions against a changed target.

### Operators can discover and apply image updates

**ID: UX-011**

The Updates page at `/updates` lists discovered image updates for the selected instance with deployment, service, image, and operation status. By default, Dirigent automatically downloads discovered images; the page distinguishes images that are available, pulling, pulled, and pull-failed. Operators can request a discovery scan and explicitly apply an update to its selected service. The Check for updates button remains disabled while the selected instance reports an active scan, including after the command acknowledgment returns. Applying recreates the service; automatic pulling alone does not affect running containers. Successfully applied updates disappear from the page; failed apply outcomes remain visible with actionable errors. The dashboard shows pending updates and links to the Updates page. Update data follows the selected instance and cannot display stale results after switching instances.

Each update shows the new image digest and the OCI version label when available. Operators can request an update during downloading; the page indicates that application is queued until the download completes, and shows a download failure if it cannot proceed.

**Rationale:** Operators need to evaluate and explicitly apply newer images without changing deployment repository configuration, while retaining clear feedback about each action.

**Constraints:** Discovery and image pulling are operator-triggered or scheduled; service recreation is never automatic. Operators can disable automatic image pulling through the documented environment setting. The interface polls while update data is visible, pauses when the browser tab is hidden, and presents loading, error, and last-refreshed feedback. All status is conveyed with text and is announced to assistive technology. Applying an update does not imply success until the backend reports its final outcome.

**Dependencies:** REQ-006, REQ-011, REQ-015, REQ-019, REQ-020, UX-005, UX-007, UX-009

**Verification expectation:** Frontend tests cover listing, pull status, scan-button disabled state while the selected instance reports a scan, apply actions, success removal, retained failures, errors, polling, selected-instance refresh/invalidation, dashboard navigation, and scope-aware API behavior.

### Operators can recover and verify a 4.0 upgrade without exposing values

**ID: UX-010**

Operators receive a clear startup error when backup creation, secret migration, or automatic restoration fails. A retained migration backup produces a warning in logs and persistent guidance on the selected instance dashboard. If legacy values were discarded, the UI identifies missing values and the deployments they block, and explains how to re-enter them. After migration, a one-time dashboard hint asks operators to verify affected services and replace incorrect secrets without showing any secret value. Removing the automatic backup clears its dashboard hint.

The dashboard may show a warning that `DIRIGENT_SECRETS_ENCRYPTION_KEY` is being used only for v3 migration compatibility. The warning does not display the key and clears once migration recovery is complete and the legacy setting is no longer needed.

**Rationale:** A security-sensitive upgrade must make failure, recovery, missing configuration, and verification actionable without disclosing secrets.

**Constraints:** The UI never exposes backup contents, old or new keys, plaintext secret values, or raw cryptographic errors. Acknowledging a verification hint does not certify legacy ciphertext integrity. Per-instance state must not leak between federated instances.

**Dependencies:** REQ-024, REQ-025, SEC-001, ADR-005, UX-003, UX-007, UX-009

**Verification expectation:** Frontend tests cover backup-present/removed states, per-instance isolation, migration verification acknowledgement, missing-secret presentation, blocked deployment guidance, and no secret/key disclosure.
