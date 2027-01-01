#!/usr/bin/env bash
# Proves the local setup end to end: starts the service with runLocal, places an order, pays it under a known trace id
# and waits until Tempo holds that trace with the server span of the payment and the consumer span of its event.
# The containers must be up (startLocal); stopping them (stopLocal) is left to the caller.
set -euo pipefail

cd "$(dirname "$0")/../.."

api=http://127.0.0.1:8080
# Grafana of grafana/otel-lgtm 0.44.0 allows anonymous access and provisions its Tempo data source with the uid `tempo`.
traces=http://127.0.0.1:3000/api/datasources/proxy/uid/tempo/api/traces
trace_id=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')

fail() {
    echo "verify-trace: $1" >&2
    exit 1
}

# A service that already listens would take the order and the payment below. Only a refused connection (curl exit 7)
# shows that nothing does.
probe=0
curl --silent --max-time 5 --output /dev/null "$api" || probe=$?
[ "$probe" -eq 7 ] || fail "$api is not free (curl exit $probe): stop what listens there, nothing was started"

log=$(mktemp)

# main() ignores its arguments: this one only tells the service of this run from any other.
./gradlew :reference-service:app:runLocal --args="verify-$trace_id" >"$log" 2>&1 &
service=$!

finish() {
    status=$?
    # The service is a child of the Gradle daemon, not of this shell, so it is found by its command line.
    pkill -f "MainKt verify-$trace_id" || true
    kill "$service" 2>/dev/null || true
    if [ "$status" -ne 0 ]; then
        echo "--- output of runLocal ---"
        cat "$log"
    fi
    rm -f "$log"
}
trap finish EXIT

# Both waits are bounded by time, not by tries: a try takes anything up to the limit of its curl.
deadline=$((SECONDS + 300))
while true; do
    kill -0 "$service" 2>/dev/null || fail "runLocal ended before the service listened"
    # Only the log of this run counts: while Gradle builds, something else can take the port and answer on it.
    grep --quiet "Listening on port ${api##*:}" "$log" && break
    [ "$SECONDS" -lt "$deadline" ] || fail "the service did not log that it listens on $api within 5 minutes"
    sleep 2
done

order='{"customerId":"3c9d8b0e-2a3b-4f55-8f6a-9b2d4c1e7a20","lines":[{"sku":"SKU-1","quantity":1,"unitPrice":{"minorUnits":100,"currency":"EUR"}}]}'
location=$(
    curl --silent --show-error --fail --max-time 30 --output /dev/null --dump-header - "$api/orders" \
        --header 'Content-Type: application/json' --header "Idempotency-Key: verify-$trace_id" --data "$order" |
        tr -d '\r' | sed -n 's/^[Ll]ocation: //p'
)
[ -n "$location" ] || fail "placing the order answered no Location header"

# Only a payment has a consumer: the event of a placed order is skipped.
curl --silent --show-error --fail --max-time 30 --output /dev/null --request POST "$api$location/payment" \
    --header "Idempotency-Key: pay-$trace_id" --header "traceparent: 00-$trace_id-00f067aa0ba902b7-01"

deadline=$((SECONDS + 120))
while [ "$SECONDS" -lt "$deadline" ]; do
    # 404 until the first span of the trace arrived.
    trace=$(curl --silent --fail --max-time 10 --header 'Accept: application/json' "$traces/$trace_id" || true)
    if [[ $trace == *SPAN_KIND_SERVER* && $trace == *SPAN_KIND_CONSUMER* ]]; then
        echo "verify-trace: trace $trace_id holds the server and the consumer span"
        exit 0
    fi
    sleep 2
done
fail "trace $trace_id lacked the server or the consumer span after 2 minutes; last answer of Tempo: ${trace:-none}"
