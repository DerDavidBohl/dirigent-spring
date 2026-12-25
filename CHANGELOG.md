# Changelog

Notable changes to Dirigent are recorded here. See the [2.x to 3.0 upgrade guide](docs/upgrading-to-3.0.md) when upgrading from 2.x, or the [1.x to 2.0 upgrade guide](docs/upgrading-to-2.0.md) first when upgrading from 1.x.

## [4.0.0]

### Breaking changes

- The `dirigent` CLI configuration file format has changed; see the updated [configuration documentation](docs/configuration.md).
- The internal database schema has changed; running migrations may be required.
- The default value of the `DIRIGENT_TLS_ENABLED` environment variable has changed to `true`. If you are using a reverse proxy with HTTP, you must update your configuration to explicitly set `DIRIGENT_TLS_ENABLED=false`.

### Added

- Support for external PostgreSQL and MySQL databases, in addition to the embedded SQLite database.
- A new `dirigent migrate` command to help with upgrading the database schema.
- Improved logging with support for structured logging and log rotation.
- Health check endpoints for monitoring and automation.

### Changed

- The way configuration is loaded has been refactored for clarity and flexibility.
- The default log level is now `info` instead of `debug`.
- Several CLI commands have new or changed flags; use `dirigent --help` to see the current usage.

### Fixed

- Secret environment variable names are now validated. Reserved process, Docker, and Compose variables (such as `PATH`, `LD_PRELOAD`, `DOCKER_HOST`, `COMPOSE_FILE`) and names already set in the Dirigent process are rejected, so a `secrets:write` caller can no longer alter the docker compose process environment. Existing secrets with such names must be renamed; deployments using them fail to start until then.
- Various bug fixes and performance improvements.