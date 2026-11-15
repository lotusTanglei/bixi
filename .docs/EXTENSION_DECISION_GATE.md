# Stage-three extension decision gate (2026-11-15)

No optional ecosystem extension is selected for this Bixi cycle. This is an
explicit scope decision, not an implementation result.

## Out of scope until approved

- mobile/H5, WeChat/official-account and payment adapters;
- report/dashboard products and XXL/Elastic-style scheduler replacements;
- K8s/Helm/HPA, sharding, Seata, domestic-database adapters and remote hot
  loading;
- template marketplace or an independent extension runtime;
- ActBox, WebDeck and OpsPilot, which are paused and are not part of this
  project.

## Approval record required before 3.6

An extension may enter implementation only when a maintainer records all of
the following in a dated decision entry:

1. user problem and measurable outcome;
2. owner, budget and target environment;
3. data owner, tenant boundary and retention policy;
4. provider/callback contract and credential handling;
5. cloud/single API and business-module placement;
6. idempotency, audit, failure compensation and rollback boundary;
7. L2/L3 acceptance commands and cleanup evidence.

Until that entry exists, no placeholder module, empty page, dependency-only
change or provider credential is allowed to count as 3.6 delivery.

**建议，待确认**：leave 3.6 blocked and keep all unselected capabilities
disabled. The current cycle can complete release, recovery and observability
governance without inventing an extension requirement.
