[![Build Docker Image](https://github.com/DerDavidBohl/dirigent-spring/actions/workflows/build.yml/badge.svg)](https://github.com/DerDavidBohl/dirigent-spring/actions/workflows/build.yml)

<p align="center">
  <img src="assets/icon-background.svg" alt="Dirigent logo" width="96">
</p>

# Dirigent

Dirigent is a self-hosted GitOps control plane for Docker Compose. It keeps deployment configuration in Git, coordinates deployments on one Docker host, and provides an operator dashboard for lifecycle actions, secrets, image updates, authentication, notifications, and optional multi-instance federation.

> **Release 4.0:** Upgrading from a 3.x installation is a breaking change. Read the [4.0 upgrade guide](docs/upgrading-to-4.0.md) and [changelog](CHANGELOG.md) before changing an existing installation.

## Overview

- Repository-backed `deployments.yml` configuration
- Docker Compose start, stop, state, and reconciliation workflows
- Startup, scheduled, and webhook-triggered synchronization
- Authenticated, missing-aware encrypted secret management
- Local account and optional OIDC browser authentication
- Expiring, least-privilege machine tokens
- On-demand and scheduled container image discovery
- Operator-triggered image pulls and service recreation
- Optional Gotify deployment and update notifications
- Native HTTPS with persistent generated certificates
- Optional federation across multiple 4.0 Dirigent instances
- Angular operator dashboard with light and dark themes

Each Dirigent instance manages one Docker host and its persistent application data. Its backend remains the authority for deployment state and Docker operations.

## Screenshots

![Dirigent dashboard](assets/screenshots/dashboard.png)

## Quick start

### Docker Compose

The container needs access to Docker, a durable database directory, the deployment checkout directory, and its configuration repository.

```yaml
volumes:
  config:
  deployments:
  data:

services:
  dirigent:
    image: ghcr.io/derdavidbohl/dirigent-spring:4
    container_name: dirigent-app
    restart: unless-stopped
    environment:
      - DIRIGENT_DEPLOYMENTS_GIT_URL=https://github.com/example/deployments.git
      - DIRIGENT_GIT_AUTHTOKEN= # optional private-repository token
      - DIRIGENT_INSTANCENAME=homelab
      - DIRIGENT_AUTH_COOKIE_SECURE=true
    ports:
      - "8443:8443"
    volumes:
      - config:/app/config
      - deployments:/app/deployments
      - data:/app/data
      - /var/run/docker.sock:/var/run/docker.sock
```

Then create the first local administrator:

```bash
docker exec -it dirigent-app java -jar /app/app.jar \
  --spring.profiles.active=production \
  --create-admin operator
```

The password is prompted without echo. Open `https://<host>:8443` and sign in with the account. There is no public registration or default password.

### Docker CLI

```bash
docker run -d \
  --name dirigent-app \
  --restart unless-stopped \
  -p 8443:8443 \
  -e DIRIGENT_DEPLOYMENTS_GIT_URL=https://github.com/example/deployments.git \
  -e DIRIGENT_INSTANCENAME=homelab \
  -v dirigent-config:/app/config \
  -v dirigent-deployments:/app/deployments \
  -v dirigent-data:/app/data \
  -v /var/run/docker.sock:/var/run/docker.sock \
  ghcr.io/derdavidbohl/dirigent-spring:4
```

## Deployment configuration

Create `deployments.yml` in the Git repository configured by `DIRIGENT_DEPLOYMENTS_GIT_URL`:

```yaml
deployments:
  - name: homepage
    source: https://github.com/example/homepage.git

  - name: database
    source: https://github.com/example/database.git
    order: 10

  - name: application
    source: https://github.com/example/application.git
    ref: main
    order: 20
```

Fields:

| Field | Required | Meaning |
|---|---:|---|
| `name` | Yes | Stable deployment identifier used by the API and dashboard |
| `source` | Yes | Git repository clone URL |
| `order` | No | Lower groups start before higher groups; omitted values default to `0` |
| `ref` | No | Repository ref; omitted or null values are passed as `HEAD` |

Each deployment repository should contain the Docker Compose file and any tracked files used by that deployment. Dirigent passes `DIRIGENT_DEPLOYMENT_DIR` to Compose commands so compose files can reference the checked-out deployment directory:

```yaml
services:
  application:
    volumes:
      - ${DIRIGENT_DEPLOYMENT_DIR}/config:/var/lib/application
```

If the host path of the deployments volume differs from `/app/deployments` inside the container, set:

```text
DIRIGENT_HOST_DEPLOYMENTS_DIR=/path/to/the/docker/volume/data
```

## Synchronization

Dirigent supports four reconciliation entry points:

- Application startup
- A configurable recurring schedule
- A Gitea-compatible repository webhook
- An explicit dashboard or API action

Startup and scheduled reconciliation are independent settings:

| Variable | Default | Meaning |
|---|---:|---|
| `DIRIGENT_START_ALL_ON_STARTUP` | `true` | Start all configured deployments after startup reconciliation |
| `DIRIGENT_DEPLOYMENTS_SCHEDULE_ENABLED` | `true` | Enable scheduled reconciliation |
| `DIRIGENT_DEPLOYMENTS_SCHEDULE_CRON` | `0 */5 * * * *` | Six-field cron expression |

These properties control runtime reconciliation; they are separate from `startAllOnStartup` in deployment YAML.

## Dashboard workflows

The dashboard exposes:

- Deployment counts, failed deployments, and selected-instance health
- Explicit start and stop confirmations
- Secret metadata and value-status management without displaying stored values
- On-demand image-update discovery and per-service application
- Machine-token creation and revocation
- Instance selection for federation
- Persistent 4.0 migration and recovery guidance
- Light and dark themes

State changes are shown as text plus icons or badges. Command endpoints acknowledge requests; operators observe final state and messages by polling.

## Authentication

### Local accounts

Create, reset, or remove local administrator accounts through the server-side CLI:

```bash
# Create
docker exec -it dirigent-app java -jar /app/app.jar \
  --spring.profiles.active=production --create-admin operator

# Reset
docker exec -it dirigent-app java -jar /app/app.jar \
  --spring.profiles.active=production --reset-admin-password operator

# Delete
docker exec -it dirigent-app java -jar /app/app.jar \
  --spring.profiles.active=production --delete-local-account operator
```

Password prompts do not accept the password as a command-line argument. The final local administrator cannot be deleted.

Local password login is enabled by default. It can be disabled without deleting accounts:

```text
DIRIGENT_AUTH_LOCAL_LOGIN_ENABLED=false
```

Configure and verify OIDC before disabling local login.

### OpenID Connect

```text
DIRIGENT_OIDC_ENABLED=true
DIRIGENT_OIDC_CLIENT_ID=<client-id>
DIRIGENT_OIDC_CLIENT_SECRET=<client-secret>
DIRIGENT_OIDC_ISSUER_URI=https://identity.example.com
DIRIGENT_OIDC_SCOPE=openid,profile,email
DIRIGENT_OIDC_REQUIRED_GROUP=dirigent-operators
DIRIGENT_OIDC_GROUPS_CLAIM=groups
```

The issuer must use HTTPS. Register this callback URL with the provider:

```text
https://<dirigent-host>/login/oauth2/code/dirigent
```

Without `DIRIGENT_OIDC_REQUIRED_GROUP`, every successfully authenticated identity from the issuer receives administrator access. With it, the provider must include the configured claim, and only identities containing the required group are allowed.

### Machine tokens

Machine tokens authenticate API integrations and never create browser sessions. Create one in **Machine tokens** or through the CLI:

```bash
docker exec -it dirigent-app java -jar /app/app.jar \
  --spring.profiles.active=production \
  --create-machine-token gitea-webhook \
  --token-permissions webhooks:trigger \
  --token-expires-at 2027-01-01T00:00:00Z
```

The raw token is printed once. Store it securely and send it as:

```text
Authorization: Bearer <token>
```

Supported permissions:

| Scope | Access |
|---|---|
| `deployments:read` | Read deployment configuration and state |
| `deployments:write` | Start or stop deployments |
| `secrets:read` | Read secret metadata and status |
| `secrets:write` | Create, update, and delete secrets |
| `system:read` | Read system/upgrade information and token metadata |
| `system:write` | Create/revoke tokens and acknowledge legacy-secret verification |
| `updates:read` | Read image-update status |
| `updates:write` | Request scans and apply image updates |
| `webhooks:trigger` | Submit repository webhook events |

Tokens require an expiry no more than 366 days after creation. Use the dedicated `webhooks:trigger` permission for Gitea rather than unrelated API permissions.

## Secrets

Dirigent stores secret values with versioned authenticated encryption. The 4.0 storage key is generated automatically for a fresh installation or can be supplied through a key file; the database and matching key are sensitive recovery assets.

- Secret list responses never contain stored values.
- `MISSING` is different from an intentionally stored empty string.
- Missing legacy values block all start paths for associated deployments.
- Restoring a value, deleting the secret, or removing its association removes the block.
- A secret's environment variable name must match `[A-Za-z_][A-Za-z0-9_]*` and must not be a reserved process, Docker, or Compose control variable (for example `PATH`, `LD_*`, `DOCKER_*`, `COMPOSE_*`, proxy variables) or a variable already set in the Dirigent process. The API rejects such names with HTTP 400, and deployments still associated with an existing secret that uses one fail to start until it is renamed.
- Key rotation is an offline server-side operation and must be performed while Dirigent is stopped.

Never expose the Docker socket or secret storage directory to untrusted workloads.

## Image updates

By default, Dirigent discovers newer images every three hours and automatically downloads discovered images for the affected Compose service. Automatic pulling does not recreate or restart containers.

Open **Updates** to scan, review each new image's configuration digest and available OCI version label, and explicitly apply an update. The label is omitted when unavailable. An update requested during an automatic download is queued until the download succeeds; a failed or timed-out download remains visible and does not apply the update. Timed-out downloads can be retried on a later scan. Applying pulls and recreates only the selected service. Successful applications are removed from the update list; failed applications remain visible with an error.

| Variable | Default | Meaning |
|---|---:|---|
| `DIRIGENT_UPDATES_DISABLED` | `false` | Disable requested and scheduled discovery |
| `DIRIGENT_UPDATES_AUTO_PULL` | `true` | Download discovered images automatically |
| `DIRIGENT_UPDATES_PULL_TIMEOUT_SECONDS` | `900` | Maximum time in seconds for automatic registry logins and the image download together; must be positive |
| `DIRIGENT_UPDATE_RATE` | `3` | Discovery interval in hours |

The machine-token scopes are `updates:read` and `updates:write`. Existing installations that completed 4.0 migration do not automatically regain update records or scopes removed during that migration; grant them explicitly when needed.

## Private registries

Configure registry credentials with matching indexes:

```yaml
services:
  dirigent:
    environment:
      - DIRIGENT_REGISTRIES_0_HOST=gitea.example.com
      - DIRIGENT_REGISTRIES_0_USERNAME=deploy-user
      - DIRIGENT_REGISTRIES_0_PASSWORD=<token>
      - DIRIGENT_REGISTRIES_1_HOST=ghcr.io
      - DIRIGENT_REGISTRIES_1_USERNAME=<username>
      - DIRIGENT_REGISTRIES_1_PASSWORD=<token>
```

Registry hostnames are matched against image references. Store credentials outside Git and rotate them independently.

## Webhooks

Configure a Gitea webhook with:

```text
POST https://<dirigent-host>/api/v1/gitea
Authorization: Bearer <webhook-token>
```

Use a machine token with only `webhooks:trigger`. The endpoint expects JSON containing `ref` and `repository.clone_url`.

- A clone URL equal to the deployment-list repository requests reconciliation.
- Other clone URLs trigger matching deployment source/ref starts.
- Repeated requests are processed repeatedly; no webhook deduplication is performed.

Use HTTPS and restrict network reachability. Payload HMAC signatures are not required or verified.

## Native HTTPS

Dirigent serves HTTPS on port `8443` by default. On a fresh installation it generates a self-signed certificate and private key under `/app/data/tls`, protects its key material, and reuses it after restarts.

Set `DIRIGENT_TLS_HOSTNAMES` before first start if clients use configured DNS names or IP addresses:

```text
DIRIGENT_TLS_HOSTNAMES=dirigent.example.com,192.0.2.10
```

Generated certificates rotate automatically before expiry. Bring-your-own PKCS#12 certificates are also supported:

```text
SERVER_SSL_KEY_STORE=file:/run/secrets/dirigent.p12
SERVER_SSL_KEY_STORE_PASSWORD=<password>
SERVER_SSL_KEY_STORE_TYPE=PKCS12
```

For a trusted TLS-terminating reverse proxy, set:

```text
DIRIGENT_TLS_ENABLED=false
```

and keep the HTTP upstream on port `8080` unreachable from untrusted networks.

## Federation

Federation can let one dashboard select and operate several Dirigent 4.0 instances. Add one remote entry per instance:

```text
DIRIGENT_FEDERATION_INSTANCES_0_ID=office
DIRIGENT_FEDERATION_INSTANCES_0_BASE_URL=https://office.example.com:8443
DIRIGENT_FEDERATION_INSTANCES_0_TOKEN=<remote-machine-token>
DIRIGENT_FEDERATION_INSTANCES_0_CERTIFICATE_SHA256=<optional-leaf-fingerprint>
```

Create the remote token with only the workflows it needs. A normal remote workflow credential should include:

- `deployments:read` and `deployments:write`
- `secrets:read` and `secrets:write`
- `system:read`
- `updates:read` and `updates:write` where image updates are used

A federation credential can create remote tokens only within its own permission set. It can revoke remote tokens only when `system:write` is granted. Mixed 3.x/4.0 federation is unsupported. Local account and OIDC administration remain on each instance.

For a generated self-signed certificate, obtain and configure the leaf SHA-256 fingerprint only after verifying it through trusted access to the remote host. Updating or replacing the remote certificate requires a secure pin update.

## Notifications

Configure Gotify for deployment and image-update notices:

```text
DIRIGENT_GOTIFY_BASEURL=https://gotify.example.com
DIRIGENT_GOTIFY_TOKEN=<application-token>
DIRIGENT_INSTANCENAME=homelab
```

Notices identify the originating instance and are sent for deployment state changes and discovered, applied, or failed image updates. Dirigent also sends one hourly notice listing expired, non-revoked machine tokens when any exist.

## Upgrade and migration

Before upgrading to 4.0:

1. Stop the existing service.
2. Retain a copy of the database and the existing 3.x secret key.
3. Back up the `/app/data` volume and `/app/deployments` configuration/checkouts.
4. Review [upgrading from 3.x to 4.0](docs/upgrading-to-4.0.md).
5. Start 4.0 and verify dashboard login, deployments, secrets, image updates, and integrations.

On first 4.0 startup, Dirigent creates a protected database backup before migration, migrates secrets, and completes recovery work before serving HTTP or scheduling reconciliation. The backup remains until an operator explicitly removes it. If migration cannot decrypt legacy values, it fails closed by default; a documented one-time migration-without-values option marks affected values missing and blocks every applicable deployment start.

The legacy key setting `DIRIGENT_SECRETS_ENCRYPTION_KEY` remains compatible with 3.x migration only. 4.0 uses generated or operator-managed authenticated-encryption storage keys for normal secret operations.

Older installations upgrading to 4.0 should keep native HTTPS reverse-proxy behavior in mind: set `DIRIGENT_TLS_ENABLED=false` explicitly if the proxy continues to terminate TLS at the HTTP backend.

## Configuration reference

### Core

| Variable | Default | Meaning |
|---|---:|---|
| `DIRIGENT_DEPLOYMENTS_GIT_URL` | required | Deployment-list Git repository URL |
| `DIRIGENT_GIT_AUTHTOKEN` | unset | Token for private Git repositories |
| `DIRIGENT_INSTANCENAME` | `Unknown Instance` | Human-readable instance name |
| `DIRIGENT_COMPOSE_COMMAND` | `docker compose` | Compose command used for orchestration |
| `DIRIGENT_HOST_DEPLOYMENTS_DIR` | Docker volume-derived path | Host path used by Compose mount variables |

### Synchronization and updates

| Variable | Default | Meaning |
|---|---:|---|
| `DIRIGENT_START_ALL_ON_STARTUP` | `true` | Start configured deployments during startup reconciliation |
| `DIRIGENT_DEPLOYMENTS_SCHEDULE_ENABLED` | `true` | Enable scheduled reconciliation |
| `DIRIGENT_DEPLOYMENTS_SCHEDULE_CRON` | `0 */5 * * * *` | Reconciliation schedule |
| `DIRIGENT_UPDATES_DISABLED` | `false` | Disable image-update discovery |
| `DIRIGENT_UPDATES_AUTO_PULL` | `true` | Pull discovered images automatically |
| `DIRIGENT_UPDATES_PULL_TIMEOUT_SECONDS` | `900` | Timeout in seconds for automatic pull authentication and download |
| `DIRIGENT_UPDATE_RATE` | `3` | Discovery interval in hours |

### Authentication

| Variable | Default | Meaning |
|---|---:|---|
| `DIRIGENT_AUTH_COOKIE_SECURE` | `true` | Mark browser session/CSRF cookies Secure |
| `DIRIGENT_AUTH_LOCAL_LOGIN_ENABLED` | `true` | Allow local password login |
| `DIRIGENT_OIDC_ENABLED` | `false` | Enable OIDC login |
| `DIRIGENT_OIDC_CLIENT_ID` | unset | OIDC client ID |
| `DIRIGENT_OIDC_CLIENT_SECRET` | unset | OIDC client secret |
| `DIRIGENT_OIDC_ISSUER_URI` | unset | HTTPS OIDC issuer URL |
| `DIRIGENT_OIDC_SCOPE` | `openid,profile,email` | Requested OIDC scopes |
| `DIRIGENT_OIDC_REQUIRED_GROUP` | unset | Optional required provider group |
| `DIRIGENT_OIDC_GROUPS_CLAIM` | `groups` | Claim containing provider groups |

### HTTPS

| Variable | Default | Meaning |
|---|---:|---|
| `DIRIGENT_TLS_ENABLED` | `true` | Enable native HTTPS |
| `DIRIGENT_TLS_HOSTNAMES` | `localhost,127.0.0.1` | Names/IPs on the generated certificate |
| `DIRIGENT_TLS_ROTATION_ENABLED` | `true` | Rotate generated certificates automatically |
| `DIRIGENT_TLS_ROTATION_RENEW_BEFORE_DAYS` | `30` | Renewal window |
| `SERVER_SSL_KEY_STORE` | generated | Optional PKCS#12 keystore path |
| `SERVER_SSL_KEY_STORE_PASSWORD` | unset | Keystore password |
| `SERVER_SSL_KEY_STORE_TYPE` | `PKCS12` | Keystore type |

Dirigent-owned TLS requires JDK 27 compatible behavior. Federation uses TLS 1.3 and prefers the JDK's standard `X25519MLKEM768` key-exchange group when the peer supports it, while retaining verified classical fallback for compatible peers.

## Security

- Docker socket access grants broad host container control; deploy Dirigent only where that authority is trusted.
- The dashboard and APIs require an administrator session or a scoped machine token.
- Use HTTPS and restrict direct network reachability.
- Keep Git, registry, OIDC, Gotify, federation, database, backup, and encryption credentials in a secret manager.
- Treat `/app/data` and the 3.x secret key as sensitive, recoverable assets.
- Avoid including machine tokens in URLs, Git repositories, shell history, logs, or shared shell output.
- Federation credentials can expose every scope granted to them; grant least privilege and rotate credentials before expiry.
- Reverse-proxy deployments must protect the HTTP upstream and should not publish it to untrusted networks.

## API

Dirigent provides a versioned REST API for automation. Commands acknowledge acceptance and do not imply that the Compose operation has finished.

### Authentication

| Method | Path | Meaning |
|---|---|---|
| `GET` | `/api/v1/auth/options` | Report enabled sign-in methods |
| `POST` | `/api/v1/auth/login` | Establish a local browser session |
| `GET` | `/api/v1/auth/csrf` | Obtain CSRF cookie/header values |
| `GET` | `/api/v1/auth/me` | Return the current identity |
| `POST` | `/api/v1/auth/logout` | End the browser session |

Machine tokens use `Authorization: Bearer <token>` and the permission named by the protected operation.

### Deployments

| Method | Path | Scope |
|---|---|---|
| `GET` | `/api/v1/deployments` | `deployments:read` or administrator |
| `POST` | `/api/v1/deployments/{name}/start` | `deployments:write` or administrator |
| `POST` | `/api/v1/deployments/{name}/stop` | `deployments:write` or administrator |
| `POST` | `/api/v1/deployments/all/start` | `deployments:write` or administrator |
| `GET` | `/api/v1/deployment-states` | `deployments:read` or administrator |

Lifecycle commands accept `forceRecreate=true` where supported. Observe final progress through `GET /api/v1/deployments`.

### Secrets

| Method | Path | Scope |
|---|---|---|
| `GET` | `/api/v1/secrets` | `secrets:read` or administrator |
| `PUT` | `/api/v1/secrets/{key}` | `secrets:write` or administrator |
| `DELETE` | `/api/v1/secrets/{key}` | `secrets:write` or administrator |

List responses use `valueStatus` (`STORED` or `MISSING`) and set `value` to null. Secret update and deletion requests may include `restartDeployments=true`. Updates with an invalid or reserved `environmentVariable` return HTTP 400.

### Image updates

| Method | Path | Scope |
|---|---|---|
| `GET` | `/api/v1/deployment-updates` | `updates:read` or administrator |
| `GET` | `/api/v1/deployment-updates/check/status` | `updates:read` or administrator |
| `POST` | `/api/v1/deployment-updates/check` | `updates:write` or administrator |
| `POST` | `/api/v1/deployment-updates/run` | `updates:write` or administrator |

Only one discovery scan runs per instance. Apply responses acknowledge the operation; poll the update list for final outcome.

### Webhooks and system information

| Method | Path | Scope |
|---|---|---|
| `POST` | `/api/v1/gitea` | `webhooks:trigger` |
| `GET` | `/api/v1/system-information` | `system:read` or administrator |

## Development

### Prerequisites

- JDK 27
- Maven
- Node.js and npm
- Git
- Docker with Compose
- GNU Make

### Commands

| Command | Purpose |
|---|---|
| `make dev` | Run the backend on `127.0.0.1:8080` and frontend on `http://localhost:4200` |
| `make scenario` | Load a scenario from `dev/scenarios`; default: `basic` |
| `make reset` | Remove local database, secrets, tokens, checkouts, and test scenario state |
| `make test` | Run backend tests, frontend lint/tests, and the frontend production build |

The dev profile creates `admin / admin` only for the local test environment. Test state is stored under `dev/.state` and is not included in the production image. Backend tests that require Docker need Docker running.

Fresh local start:

```bash
make reset
make dev
```

Stop `make dev` before running `make reset`.

## Repository structure

```text
backend/   Spring Boot service, APIs, persistence, orchestration
frontend/  Angular operator dashboard
assets/    Screenshots and branding assets
context/   Normative project requirements and architecture context
docs/      Upgrade and operational guides
dev/       Local scenarios and development helpers
```

## Roadmap

Delivered capabilities include authentication, machine-token scopes, 4.0 federation and instance versions, native HTTPS, image-update discovery/application, deployment and image-update notifications, and the automated test/release gate.

Remaining improvements, with scope to be defined before implementation, include:

- Improve certificate-rotation operator experience
- Add notification destinations beyond Gotify
- Reduce the initial frontend bundle size
- Add backup and restore support beyond the protected 4.0 upgrade backup
- Validate deployment configuration and provide safe recovery from invalid changes

Detailed scope and acceptance criteria must be agreed before these features are implemented.

## Contributing

Before substantial changes:

1. Review the relevant records under `context/`.
2. Preserve documented security, upgrade, and operator-workflow constraints.
3. Add or update tests with behavior changes.
4. Run `make test` and review generated documentation.

See [CHANGELOG.md](CHANGELOG.md) for release notes and the upgrade guides under `docs/` for breaking-release migrations.
