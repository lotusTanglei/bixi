#!/usr/bin/env bash
# Reproducible two-service Seata AT rollback demo.
#
# Requires: bash, JDK 17, Maven, Docker + Docker Compose, curl.
# Without Docker/MySQL/Seata Server this script prints SKIPPED and exits 0;
# it never pretends the rollback was verified.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "${ROOT}"

MYSQL_PORT="${SEATA_DEMO_MYSQL_PORT:-3307}"
SEATA_PORT="${SEATA_DEMO_SEATA_PORT:-18091}"
ORDER_PORT=18081
STOCK_PORT=18082
MYSQL_PASSWORD=seata-demo
KEEP="${SEATA_DEMO_KEEP:-0}"

if [[ "$(uname -s)" == "Darwin" && -x /usr/libexec/java_home ]]; then
	export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
fi

missing=()
command -v docker >/dev/null 2>&1 || missing+=("docker")
command -v curl >/dev/null 2>&1 || missing+=("curl")
command -v java >/dev/null 2>&1 || missing+=("java")
command -v "${MVN:-mvn}" >/dev/null 2>&1 || missing+=("mvn")
if ((${#missing[@]} > 0)); then
	echo "SKIPPED: missing ${missing[*]}; cannot run the Seata rollback demo."
	exit 0
fi
if ! docker compose version >/dev/null 2>&1; then
	echo "SKIPPED: Docker Compose is unavailable; cannot run the Seata rollback demo."
	exit 0
fi
if ! docker info >/dev/null 2>&1; then
	echo "SKIPPED: Docker daemon is not running; cannot run the Seata rollback demo."
	exit 0
fi

order_pid=""
stock_pid=""
cleanup() {
	status=$?
	trap - EXIT INT TERM
	if [[ -n "${order_pid}" ]]; then kill "${order_pid}" 2>/dev/null || true; fi
	if [[ -n "${stock_pid}" ]]; then kill "${stock_pid}" 2>/dev/null || true; fi
	wait "${order_pid}" "${stock_pid}" 2>/dev/null || true
	if [[ "${KEEP}" != "1" ]]; then
		docker compose down -v >/dev/null 2>&1 || true
	fi
	exit "${status}"
}
trap cleanup EXIT INT TERM

compose() {
	docker compose "$@"
}

mysql_exec() {
	compose exec -T mysql mysql -uroot -p"${MYSQL_PASSWORD}" -N -B -e "$1" 2>/dev/null
}

count_table() {
	mysql_exec "SELECT COUNT(*) FROM $1" | tr -d '\r'
}

truncate_tables() {
	mysql_exec "TRUNCATE TABLE bixi_seata_order.demo_order; TRUNCATE TABLE bixi_seata_stock.demo_stock;"
}

wait_tcp() {
	local port="$1"
	local name="$2"
	for _ in $(seq 1 60); do
		if (echo >"/dev/tcp/127.0.0.1/${port}") >/dev/null 2>&1; then
			return 0
		fi
		sleep 1
	done
	echo "Timed out waiting for ${name} on 127.0.0.1:${port}" >&2
	return 1
}

mysql_ready=false
echo 'Starting MySQL and Seata Server containers...'
compose up -d mysql seata-server
for _ in $(seq 1 90); do
	if compose exec -T mysql sh -c \
		'MYSQL_PWD=seata-demo mysqladmin ping -h 127.0.0.1 -uroot --silent' >/dev/null 2>&1; then
		mysql_ready=true
		break
	fi
	sleep 1
done
if [[ "${mysql_ready}" != "true" ]]; then
	echo 'MySQL did not become ready' >&2
	compose logs --tail=80 mysql >&2 || true
	exit 1
fi
wait_tcp "${SEATA_PORT}" 'Seata Server'

echo 'Building demo jar...'
"${MVN:-mvn}" -q -DskipTests package

export MYSQL_HOST=127.0.0.1
export MYSQL_PORT
export MYSQL_USERNAME=root
export MYSQL_PASSWORD
export SEATA_SERVER_ADDR="127.0.0.1:${SEATA_PORT}"

jar="target/bixi-seata-demo-1.0.0.jar"
echo 'Starting stock service...'
java -jar "${jar}" --spring.profiles.active=stock >target/stock.log 2>&1 &
stock_pid=$!
echo 'Starting order service...'
java -jar "${jar}" --spring.profiles.active=order >target/order.log 2>&1 &
order_pid=$!

wait_tcp "${STOCK_PORT}" 'stock service'
wait_tcp "${ORDER_PORT}" 'order service'

truncate_tables

echo 'Positive control: /order/commit must commit both writes.'
commit_code="$(curl -s -o target/commit.out -w '%{http_code}' -X POST "http://127.0.0.1:${ORDER_PORT}/order/commit")"
if [[ "${commit_code}" != "200" ]]; then
	echo "Expected /order/commit to return 200, got ${commit_code}" >&2
	cat target/commit.out >&2 || true
	compose logs --tail=80 seata-server >&2 || true
	tail -80 target/order.log >&2 || true
	tail -80 target/stock.log >&2 || true
	exit 1
fi
commit_order="$(count_table bixi_seata_order.demo_order)"
commit_stock="$(count_table bixi_seata_stock.demo_stock)"
if [[ "${commit_order}" != "1" || "${commit_stock}" != "1" ]]; then
	echo "Positive control failed: demo_order=${commit_order}, demo_stock=${commit_stock}, expected 1/1" >&2
	exit 1
fi
echo "PASS positive control: demo_order=${commit_order}, demo_stock=${commit_stock}"

truncate_tables

echo 'Rollback case: /order/rollback writes both tables, stock throws, both must roll back.'
rollback_code="$(curl -s -o target/rollback.out -w '%{http_code}' -X POST "http://127.0.0.1:${ORDER_PORT}/order/rollback")"
if [[ "${rollback_code}" != "500" ]]; then
	echo "Expected /order/rollback to return 500, got ${rollback_code}" >&2
	cat target/rollback.out >&2 || true
	tail -80 target/order.log >&2 || true
	tail -80 target/stock.log >&2 || true
	exit 1
fi
rollback_order="$(count_table bixi_seata_order.demo_order)"
rollback_stock="$(count_table bixi_seata_stock.demo_stock)"
if [[ "${rollback_order}" != "0" || "${rollback_stock}" != "0" ]]; then
	echo "Rollback failed: demo_order=${rollback_order}, demo_stock=${rollback_stock}, expected 0/0" >&2
	tail -80 target/order.log >&2 || true
	tail -80 target/stock.log >&2 || true
	exit 1
fi
echo "PASS rollback: demo_order=${rollback_order}, demo_stock=${rollback_stock}"
echo 'Seata AT rollback demo passed.'
