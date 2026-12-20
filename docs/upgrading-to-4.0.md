# Upgrading from Dirigent 3.x to 4.0

Stop or quiesce every instance before upgrading. The safer rollout is to stop all 3.x instances, then upgrade and verify every instance before restarting federation or reconciliation.

## Image-update workflow and existing 4.0 installs

The initial 4.0 upgrade removed update rows and stripped `updates:read` / `updates:write` from existing machine tokens without changing token values, expiry, or revocation state. Update-only tokens remained valid but permissionless. Image-update discovery, application, API routes, UI, notifications, and federation support have since been restored. On an installation already migrated to 4.0, update rows and removed token scopes are not reconstructed automatically. Create replacement tokens with `updates:read` and/or `updates:write` as needed, update integrations to use them, and revoke the old tokens. This also applies if an earlier restart removed update permissions. Restoring an old pre-4.0 database backup is not required and may discard later database changes. Private-registry credentials remain available to deployment pulls and image-update discovery/application.

## Secret migration and backup

Before upgrade, create a protected consistent database backup and retain the existing 16-character 3.x encryption key separately. On first 4.0 startup, Dirigent creates a pre-migration database backup before any mutation. If backup creation or migration fails, startup stops and the backup is restored before it is retained for retry. A matching database and key are required for rollback.

Dirigent uses an automatically created 32-byte key in `data/secrets.key` by default. An operator may set `DIRIGENT_SECRETS_STORAGE_KEY_FILE` to a separately managed key file. The old key is supplied as `DIRIGENT_SECRETS_MIGRATION_LEGACY_KEY` (the legacy `DIRIGENT_SECRETS_ENCRYPTION_KEY` remains a migration compatibility input). Do not silently remove or replace recovery files.

Legacy decryption is unauthenticated; migration success does not prove that a 3.x ciphertext or key was unchanged. Verify affected services after upgrade.

If the old key is unavailable or decryption fails, startup stops and never invents secret values. As an explicit one-time migration option, set `DIRIGENT_SECRETS_MIGRATION_WITHOUT_VALUES=true`. It discards legacy values while preserving secret names, environment-variable names, and deployment associations. Those values are marked missing, block associated deployment starts, and remain recoverable only through database rollback or operator re-entry. The option must not be retained for later normal 4.0 secret writes.

## Key rotation

Stop Dirigent before offline key rotation:

```bash
java -jar app.jar --spring.profiles.active=production --rotate-secrets-key /secure/new-secrets.key
```

Back up both the database and old key first. Rotation re-encrypts every stored value and retains a rotation backup. On failure, it restores the database backup and does not restart deployments.

## Upgrade hints and recovery

While the pre-upgrade backup exists, the selected instance dashboard shows its location and rollback guidance. Remove the backup only after rollback is no longer needed. Backups and matching 3.x keys remain sensitive and must be retained separately from the application volume.

A post-migration secret verification hint asks operators to verify affected services. Acknowledging the hint does not establish correctness.

If the hub manages a remote instance, its existing machine token does not gain permissions during migration. To acknowledge the reminder through federation, create a replacement token on that remote with its existing required permissions plus `system:write`, update the corresponding `DIRIGENT_FEDERATION_INSTANCES_<n>_TOKEN` value on the hub, and restart or recreate the hub so it loads the new token. `system:write` also permits creating tokens whose permissions are a subset of the caller's and revoking any token on the remote, so grant it only to trusted integrations. Without that scope, the remote rejects the acknowledgment and the hub reports a gateway error.

## TLS and federation

Federation requires HTTPS, conventional certificate validation, hostname and certificate checks, and pinned or CA-trusted server identity. The JDK 27 stack permits TLS 1.2/1.3 and may negotiate hybrid key exchange when both peers support it. Hybrid key exchange alone does not authenticate the server post-quantum; authentication remains conventional.

Federation between 3.x and 4.0 is unsupported. Upgrade all instances and configure trust before use. External HTTPS listeners require TLS 1.2 or newer, prefer TLS 1.3, and never retry failed verification with weaker trust settings.

Restore or change a reverse proxy, Docker registry, Git/SSH, or Docker socket trust boundary separately; this guide does not claim that those separately managed connections inherit Dirigent's TLS policy.
