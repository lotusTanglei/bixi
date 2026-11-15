#!/bin/sh
set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
README="$ROOT/deploy/native/README.md"

require_text() {
    needle="$1"
    grep -F -- "$needle" "$README" >/dev/null \
        || { echo "native backup contract missing: $needle" >&2; exit 1; }
}

# The runbook must keep backup/restore as a maintenance-window operation and
# must require integrity checks before importing data. This is an L0 document
# contract; it never claims that a real database or object store was restored.
require_text '## Backup and restore rehearsal'
require_text 'stop every active Bixi unit before taking a consistent backup'
require_text 'umask 077'
require_text '--single-transaction'
require_text 'sha256sum database.sql files.tar > SHA256SUMS'
require_text 'Restore only into a separate MySQL instance and empty file/object destination.'
require_text '(cd "$BACKUP_DIR" && sha256sum -c SHA256SUMS)'
require_text 'Do **not** run `init-db.sh` or replay the Flowable SQL'
require_text 'on the restored database.'
require_text 'never against a live business database'
require_text 'checks. Calculate RPO from the last recoverable write to the interruption and'
require_text 'RTO from interruption to restored service; report measured values, not an'
require_text 'untested guarantee. After the rehearsal,'
require_text 'An application package rollback does not restore data.'

echo 'native backup/restore contract passed (L0 documentation only)'
