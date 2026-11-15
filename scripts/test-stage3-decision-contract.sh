#!/bin/sh
set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
MATRIX="$ROOT/.docs/COMPATIBILITY_MATRIX.md"
GATE="$ROOT/.docs/EXTENSION_DECISION_GATE.md"

require_text() {
    file="$1"
    needle="$2"
    grep -F -- "$needle" "$file" >/dev/null \
        || { echo "stage3 decision contract missing in $file: $needle" >&2; exit 1; }
}

require_text "$MATRIX" 'MySQL 8.4.3 (`library/mysql:8.4.3`)'
require_text "$MATRIX" 'L1 verified for local Compose contract'
require_text "$MATRIX" 'MariaDB, PostgreSQL, SQL Server, Oracle and other databases'
require_text "$MATRIX" 'Unsupported / unverified'
require_text "$MATRIX" 'does not certify a production upgrade or recovery'
require_text "$GATE" 'No optional ecosystem extension is selected for this Bixi cycle.'
require_text "$GATE" 'ActBox, WebDeck and OpsPilot'
require_text "$GATE" 'no placeholder module, empty page, dependency-only'
require_text "$GATE" 'leave 3.6 blocked'

echo 'stage3 compatibility and extension decision contract passed (L0 scope gate)'
