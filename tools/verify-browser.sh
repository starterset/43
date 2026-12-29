#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root"

if [ -n "${STAFF_LOGIN:-}" ] && [ -z "${STAFF_PASSWORD:-}" ]; then
    echo "STAFF_PASSWORD must be set in the environment when STAFF_LOGIN is provided." >&2
    exit 1
fi
if [ -z "${STAFF_LOGIN:-}" ] && [ -n "${STAFF_PASSWORD:-}" ]; then
    echo "STAFF_LOGIN must be set in the environment when STAFF_PASSWORD is provided." >&2
    exit 1
fi

if [ -z "${JAVA_HOME:-}" ] && [ -d "$HOME/.sdkman/candidates/java/current" ]; then
    export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
fi

BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
BOOT_RUN_LOG="${BOOT_RUN_LOG:-/tmp/43-bootRun.log}"
export SPRING_PROFILES_ACTIVE="${SPRING_PROFILES_ACTIVE:-local}"
export INQUIRY_SUBMISSION_SECRET="${INQUIRY_SUBMISSION_SECRET:-local-dev-only-secret-at-least-32-bytes}"

server_pid=""
used_setsid=false
cleanup() {
    if [ -n "$server_pid" ]; then
        if [ "$used_setsid" = true ]; then
            kill -TERM "-$server_pid" 2>/dev/null || true
        else
            kill -TERM "$server_pid" 2>/dev/null || true
        fi
        wait "$server_pid" 2>/dev/null || true
    fi
}
trap cleanup EXIT

if [ "${SKIP_BOOT_RUN:-0}" != "1" ]; then
    if command -v pg_isready >/dev/null 2>&1; then
        if ! pg_isready -h "${PGHOST:-localhost}" -p "${PGPORT:-5432}" >/dev/null 2>&1; then
            echo "PostgreSQL is not ready at ${PGHOST:-localhost}:${PGPORT:-5432}." >&2
            exit 1
        fi
    fi

    if curl --silent --max-time 2 --output /dev/null "$BASE_URL/staff/login"; then
        echo "A server is already responding at $BASE_URL. Stop it or pass SKIP_BOOT_RUN=1." >&2
        exit 1
    fi

    if command -v setsid >/dev/null 2>&1; then
        used_setsid=true
        setsid bash ./gradlew bootRun --no-daemon >"$BOOT_RUN_LOG" 2>&1 &
    else
        bash ./gradlew bootRun --no-daemon >"$BOOT_RUN_LOG" 2>&1 &
    fi
    server_pid=$!

    ready=false
    for _ in $(seq 1 45); do
        if ! kill -0 "$server_pid" 2>/dev/null; then
            echo "Server exited early during startup. Last 40 lines of $BOOT_RUN_LOG:" >&2
            tail -n 40 "$BOOT_RUN_LOG" >&2 || true
            exit 1
        fi
        if curl --silent --max-time 2 --output /dev/null "$BASE_URL/staff/login"; then
            ready=true
            break
        fi
        sleep 2
    done

    if [ "$ready" != true ]; then
        echo "Timed out waiting for $BASE_URL/staff/login. Last 40 lines of $BOOT_RUN_LOG:" >&2
        tail -n 40 "$BOOT_RUN_LOG" >&2 || true
        exit 1
    fi
fi

BASE_URL="$BASE_URL" node tools/verify-browser.mjs
