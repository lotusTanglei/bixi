#!/bin/sh
set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
METRICS="$ROOT/scripts/workflow-performance-metrics.mjs"
METRICS_TEST="$ROOT/scripts/workflow-performance-metrics.test.mjs"
OPERATIONS="$ROOT/.docs/workflow/OPERATIONS.md"
EVIDENCE="$ROOT/.docs/workflow/EVIDENCE-3B.md"

require_text() {
    file="$1"
    needle="$2"
    grep -F -- "$needle" "$file" >/dev/null \
        || { echo "observability contract missing in $file: $needle" >&2; exit 1; }
}

# This gate protects the local observability contract and evidence boundaries.
# It does not claim that a target environment, production SLO, or HA result was
# observed.
require_text "$METRICS" 'export function createSecretSanitizer'
require_text "$METRICS" 'export function parsePerformanceConfig'
require_text "$METRICS" 'export function parseRabbitQueueJson'
require_text "$METRICS" 'export function summarizePerformance'
require_text "$METRICS" 'export function mergeBacklogPeak'
require_text "$METRICS" 'export function evaluateReplicaContinuity'
require_text "$METRICS_TEST" 'central sanitizer redacts registered secrets'
require_text "$METRICS_TEST" 'performance summary uses only successful flows'
require_text "$METRICS_TEST" 'backlog peaks retain transient and dynamically appearing Rabbit queues'
require_text "$OPERATIONS" '压力/容量/浸泡、数据库 HA/跨地域以及真实第三方 AI/通知送达'
require_text "$EVIDENCE" '当前只记录故障恢复时延，不是容量或性能结论'
require_text "$EVIDENCE" '尚未按硬件、并发、延迟、错误率和积压输出性能报告'
require_text "$EVIDENCE" '不代表数据库高可用或跨地域容灾'

echo 'stage3 observability/capacity contract passed (L0 static evidence only)'
