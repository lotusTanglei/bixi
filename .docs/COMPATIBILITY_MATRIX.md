# Bixi compatibility matrix (2026-11-15)

This is the stage-three compatibility decision record. A row is support only
when the required environment, schema, business-flow, permission and rollback
evidence exists at the stated level. A source build or a successful database
connection is not compatibility evidence.

## Current matrix

| Database/runtime | Deployment mode | Status | Evidence level | Evidence and limit |
| --- | --- | --- | --- | --- |
| MySQL 8.4.3 (`library/mysql:8.4.3`) | cloud and single | **L1 verified for local Compose contract** | L1 | Current Compose image, phase-two migration ledger, tenant/Generator/Workflow local runs and backend CI. This does not certify a production upgrade or recovery. |
| MySQL 8.0 | cloud and single | **Historical/targeted evidence only** | L0/L1, current matrix not re-certified | Existing migration harnesses and older evidence mention MySQL 8.0. Re-run the current dirty worktree against a pinned 8.0 image before declaring support for this candidate. |
| MariaDB, PostgreSQL, SQL Server, Oracle and other databases | cloud and single | **Unsupported / unverified** | — | Initialization SQL, migration ordering, Flowable schema and provider-specific behavior have not been validated for these engines. Do not advertise them as compatible. |
| Native Ubuntu 24.04 x86_64 | cloud and single | **Runbook only** | L0 | `deploy/native/README.md` and release-package contracts describe the procedure; no target-host installation or rollback was executed. |
| Docker Compose release overlay | cloud and single | **Contract verified locally** | L0 | `scripts/bixi-release.test.sh`, `scripts/test-release-package.sh` and `make runtime-config-check` verify fail-closed release preconditions. Registry digests and target health remain unverified. |

## Required evidence to promote a row

For each approved database/environment combination, record the exact image or
server version, charset/collation, JDBC driver, schema hash, migration output,
permission seed, cloud and single business assertions, backup/restore result,
measured RPO/RTO, and rollback result. A failed or skipped step keeps the row
`unverified` and stops promotion of that combination.

## Current decision

**建议，待确认**：keep MySQL 8.4.3 as the only actively exercised local
baseline. Treat MySQL 8.0 as a separate re-certification task and keep all
other databases and target environments unsupported until an owner, test
window and rollback procedure are approved.
