#!/usr/bin/env bash
# Ubuntu-ready happy/failure curls for the job-queue API.
# Usage:
#   chmod +x scripts/test-cases-ubuntu.sh
#   ./scripts/test-cases-ubuntu.sh              # run all
#   ./scripts/test-cases-ubuntu.sh H1 F1       # run selected cases
#   BASE=http://127.0.0.1:8080 ./scripts/test-cases-ubuntu.sh

set -euo pipefail

BASE="${BASE:-http://127.0.0.1}"
export BASE
need() { command -v "$1" >/dev/null || { echo "missing dependency: $1"; exit 1; }; }
need curl
need python3
need date

json_field() {
  local file="$1" field="$2"
  python3 -c "import json; print(json.load(open('$file')).get('$field') or '')"
}

wait_run_status() {
  local run_id="$1"
  local want="$2"
  local seconds="${3:-30}"
  local i
  for i in $(seq 1 "$seconds"); do
    curl -s "$BASE/api/v1/jobs/$run_id" > /tmp/wait-run.json
    local got
    got=$(json_field /tmp/wait-run.json status)
    if [[ "$got" == "$want" ]]; then
      return 0
    fi
    sleep 1
  done
  echo "Timed out waiting for run $run_id status=$want (last=$(json_field /tmp/wait-run.json status))"
  cat /tmp/wait-run.json; echo
  return 1
}

http_code() {
  curl -s -o /tmp/last_body.json -w "%{http_code}" "$@"
}

section() { echo; echo "======== $* ========"; }

# ---------- Happy ----------

H1() {
  section "H1 ONCE success (P1)"
  curl -s "$BASE/api/v1/dispatcher"; echo
  curl -s -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d '{
    "name":"h1-once-ok",
    "priority":"P1",
    "scheduleType":"ONCE",
    "maxRetries":1,
    "timeoutMs":3000,
    "payload":{"durationMs":200,"message":"h1-ok"}
  }' | tee /tmp/h1.json
  echo
  RUN=$(json_field /tmp/h1.json runId)
  wait_run_status "$RUN" "SUCCEEDED" 30
  cp /tmp/wait-run.json /tmp/h1-status.json
  curl -s "$BASE/api/v1/jobs/$RUN/logs"; echo
  python3 - <<'PY'
import json
s=json.load(open("/tmp/h1-status.json"))
assert s["status"]=="SUCCEEDED", s
print("PASS H1")
PY
}

H2() {
  section "H2 ONCE success with worker affinity w2"
  curl -s -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d '{
    "name":"h2-affinity",
    "priority":"P2",
    "scheduleType":"ONCE",
    "workerId":"w2",
    "maxRetries":1,
    "timeoutMs":3000,
    "payload":{"durationMs":150,"message":"h2-w2"}
  }' | tee /tmp/h2.json
  echo
  RUN=$(json_field /tmp/h2.json runId)
  wait_run_status "$RUN" "SUCCEEDED" 30
  cp /tmp/wait-run.json /tmp/h2-status.json
  curl -s "$BASE/api/v1/jobs/$RUN/logs" | tee /tmp/h2-logs.json
  echo
  python3 - <<'PY'
import json
s=json.load(open("/tmp/h2-status.json"))
logs=json.load(open("/tmp/h2-logs.json"))["logs"]
assert s["status"]=="SUCCEEDED", s
assert any("w2" in (l.get("message") or "") for l in logs), logs
print("PASS H2")
PY
}

H3() {
  section "H3 SCHEDULED success (~20s)"
  WHEN=$(date -u -d '+20 seconds' +"%Y-%m-%dT%H:%M:%SZ")
  curl -s -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d "{
    \"name\":\"h3-scheduled\",
    \"priority\":\"P1\",
    \"scheduleType\":\"SCHEDULED\",
    \"scheduledAt\":\"$WHEN\",
    \"maxRetries\":1,
    \"timeoutMs\":3000,
    \"payload\":{\"durationMs\":100,\"message\":\"h3-scheduled-ok\"}
  }" | tee /tmp/h3.json
  DEF=$(json_field /tmp/h3.json definitionId)
  echo "scheduledAt=$WHEN definitionId=$DEF"
  curl -s "$BASE/api/v1/definitions/$DEF"
  echo
  sleep 35
  curl -s "$BASE/api/v1/definitions/$DEF/runs" | tee /tmp/h3-runs.json
  echo
  python3 - <<'PY'
import json,urllib.request,os
base=os.environ.get("BASE","http://127.0.0.1")
runs=json.load(open("/tmp/h3-runs.json"))
assert len(runs)>=1, runs
run_id=runs[0]["runId"]
status=json.load(urllib.request.urlopen(f"{base}/api/v1/jobs/{run_id}"))
assert status["status"]=="SUCCEEDED", status
print("PASS H3", run_id)
PY
}

H4() {
  section "H4 CRON 2 fires within ~1 min"
  # Every 15s over a ~22s window fits at most 2 fires (API rejects if estimated > maxRuns).
  START=$(date -u -d '+8 seconds' +"%Y-%m-%dT%H:%M:%SZ")
  END=$(date -u -d '+30 seconds' +"%Y-%m-%dT%H:%M:%SZ")
  curl -s -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d "{
    \"name\":\"h4-cron\",
    \"priority\":\"P1\",
    \"scheduleType\":\"CRON\",
    \"cronExpression\":\"0/15 * * * * *\",
    \"scheduleStartAt\":\"$START\",
    \"scheduleEndAt\":\"$END\",
    \"maxRuns\":2,
    \"maxRetries\":1,
    \"timeoutMs\":3000,
    \"payload\":{\"durationMs\":100,\"message\":\"h4-cron-ok\"}
  }" | tee /tmp/h4.json
  echo
  DEF=$(json_field /tmp/h4.json definitionId)
  echo "def=$DEF start=$START end=$END"
  if [[ -z "$DEF" ]]; then
    echo "H4 submit failed (see JSON above). Likely estimated cron fires > maxRuns."
    exit 1
  fi
  # wait until definition completes or we have 2 runs
  for i in $(seq 1 50); do
    curl -s "$BASE/api/v1/definitions/$DEF" > /tmp/h4-def.json
    RC=$(json_field /tmp/h4-def.json runCount)
    ST=$(json_field /tmp/h4-def.json status)
    if [[ "$RC" == "2" || "$ST" == "COMPLETED" ]]; then
      break
    fi
    sleep 1
  done
  curl -s "$BASE/api/v1/definitions/$DEF" | tee /tmp/h4-def.json
  echo
  curl -s "$BASE/api/v1/definitions/$DEF/runs" | tee /tmp/h4-runs.json
  echo
  python3 - <<'PY'
import json
d=json.load(open("/tmp/h4-def.json"))
runs=json.load(open("/tmp/h4-runs.json"))
assert d["runCount"]==2, d
assert d["status"]=="COMPLETED", d
assert len(runs)==2, runs
assert all(r["status"]=="SUCCEEDED" for r in runs), runs
print("PASS H4")
PY
}

H5() {
  section "H5 ONCE fail once then succeed"
  curl -s -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d '{
    "name":"h5-retry-ok",
    "priority":"P1",
    "scheduleType":"ONCE",
    "maxRetries":2,
    "timeoutMs":3000,
    "payload":{"durationMs":100,"failUntilAttempt":1,"message":"h5-recovered"}
  }' | tee /tmp/h5.json
  echo
  RUN=$(json_field /tmp/h5.json runId)
  wait_run_status "$RUN" "SUCCEEDED" 45
  cp /tmp/wait-run.json /tmp/h5-status.json
  curl -s "$BASE/api/v1/jobs/$RUN/logs"; echo
  python3 - <<'PY'
import json
s=json.load(open("/tmp/h5-status.json"))
assert s["status"]=="SUCCEEDED", s
assert s["retryCount"]==1, s
print("PASS H5")
PY
}

# ---------- Failure ----------

F1() {
  section "F1 ONCE forceFail maxRetries=0 -> FAILED"
  curl -s -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d '{
    "name":"f1-force-fail",
    "priority":"P1",
    "scheduleType":"ONCE",
    "maxRetries":0,
    "timeoutMs":3000,
    "payload":{"durationMs":100,"forceFail":true}
  }' | tee /tmp/f1.json
  echo
  RUN=$(json_field /tmp/f1.json runId)
  wait_run_status "$RUN" "FAILED" 30
  cp /tmp/wait-run.json /tmp/f1-status.json
  python3 - <<'PY'
import json
s=json.load(open("/tmp/f1-status.json"))
assert s["status"]=="FAILED", s
assert "Transient error" in (s.get("currentError") or ""), s
print("PASS F1")
PY
}

F2() {
  section "F2 ONCE retries exhausted -> FAILED"
  curl -s -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d '{
    "name":"f2-retries-exhausted",
    "priority":"P2",
    "scheduleType":"ONCE",
    "maxRetries":1,
    "timeoutMs":3000,
    "payload":{"durationMs":80,"forceFail":true}
  }' | tee /tmp/f2.json
  echo
  RUN=$(json_field /tmp/f2.json runId)
  wait_run_status "$RUN" "FAILED" 45
  cp /tmp/wait-run.json /tmp/f2-status.json
  curl -s "$BASE/api/v1/jobs/$RUN/logs" | tee /tmp/f2-logs.json
  echo
  python3 - <<'PY'
import json
s=json.load(open("/tmp/f2-status.json"))
logs=json.load(open("/tmp/f2-logs.json"))["logs"]
assert s["status"]=="FAILED", s
assert s["retryCount"]==1, s
assert any("retries exhausted" in (l.get("message") or "") for l in logs), logs
print("PASS F2")
PY
}

F3() {
  section "F3 ONCE timeout -> FAILED"
  curl -s -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d '{
    "name":"f3-timeout",
    "priority":"P1",
    "scheduleType":"ONCE",
    "maxRetries":0,
    "timeoutMs":200,
    "payload":{"durationMs":2000,"message":"too-slow"}
  }' | tee /tmp/f3.json
  echo
  RUN=$(json_field /tmp/f3.json runId)
  wait_run_status "$RUN" "FAILED" 30
  cp /tmp/wait-run.json /tmp/f3-status.json
  curl -s "$BASE/api/v1/jobs/$RUN/logs" | tee /tmp/f3-logs.json
  echo
  python3 - <<'PY'
import json
s=json.load(open("/tmp/f3-status.json"))
logs=json.load(open("/tmp/f3-logs.json"))["logs"]
assert s["status"]=="FAILED", s
assert any("timed out" in (l.get("message") or "").lower() for l in logs) or "timed out" in (s.get("currentError") or "").lower(), (s, logs)
print("PASS F3")
PY
}

F4() {
  section "F4 CRON missing scheduleEndAt -> 400"
  CODE=$(http_code -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d '{
    "name":"f4-cron-no-end",
    "priority":"P3",
    "scheduleType":"CRON",
    "cronExpression":"0/10 * * * * *",
    "maxRuns":3,
    "payload":{"durationMs":50}
  }')
  echo "HTTP $CODE"
  cat /tmp/last_body.json; echo
  python3 - <<PY
code=int("$CODE")
assert code==400, code
print("PASS F4")
PY
}

F5() {
  section "F5a SCHEDULED in the past -> 400"
  PAST=$(date -u -d '-2 minutes' +"%Y-%m-%dT%H:%M:%SZ")
  CODE=$(http_code -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d "{
    \"name\":\"f5a-past\",
    \"priority\":\"P2\",
    \"scheduleType\":\"SCHEDULED\",
    \"scheduledAt\":\"$PAST\",
    \"payload\":{\"durationMs\":50}
  }")
  echo "HTTP $CODE (past schedule)"
  cat /tmp/last_body.json; echo
  python3 - <<PY
assert int("$CODE")==400, "$CODE"
print("PASS F5a")
PY

  section "F5b CRON too many fires for maxRuns -> 400"
  START=$(date -u +"%Y-%m-%dT%H:%M:%SZ")
  END=$(date -u -d '+2 minutes' +"%Y-%m-%dT%H:%M:%SZ")
  CODE=$(http_code -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d "{
    \"name\":\"f5b-cron-too-many\",
    \"priority\":\"P3\",
    \"scheduleType\":\"CRON\",
    \"cronExpression\":\"0/5 * * * * *\",
    \"scheduleStartAt\":\"$START\",
    \"scheduleEndAt\":\"$END\",
    \"maxRuns\":2,
    \"payload\":{\"durationMs\":50}
  }")
  echo "HTTP $CODE (too many fires)"
  cat /tmp/last_body.json; echo
  python3 - <<PY
assert int("$CODE")==400, "$CODE"
print("PASS F5b")
PY
}

F6() {
  section "F6 queue-wait SLA -> P1_DLQ (no time to process)"
  # Occupy every worker with a long pinned job so the victim cannot be claimed in time.
  curl -s "$BASE/api/v1/workers" > /tmp/f6-workers.json
  python3 - <<'PY'
import json, urllib.request, os, time
base = os.environ["BASE"]
workers = json.load(open("/tmp/f6-workers.json"))
assert workers, "no workers configured"
for w in workers:
    body = {
        "name": f"f6-block-{w['id']}",
        "priority": "P1",
        "scheduleType": "ONCE",
        "workerId": w["id"],
        "maxRetries": 0,
        "timeoutMs": 30000,
        "queueWaitTimeoutMs": 60000,
        "payload": {"durationMs": 20000, "message": "blocking"},
    }
    req = urllib.request.Request(
        f"{base}/api/v1/jobs",
        data=json.dumps(body).encode(),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req) as resp:
        print("blocked", w["id"], resp.read().decode())

# Wait until workers are busy (or timeout)
for _ in range(30):
    ws = json.load(urllib.request.urlopen(f"{base}/api/v1/workers"))
    if all(not w.get("idle", True) for w in ws):
        print("all workers busy")
        break
    time.sleep(0.2)
else:
    print("warning: not all workers reported busy; continuing anyway")
PY

  curl -s -X POST "$BASE/api/v1/jobs" -H 'Content-Type: application/json' -d '{
    "name":"f6-dlq-victim",
    "priority":"P1",
    "scheduleType":"ONCE",
    "maxRetries":0,
    "timeoutMs":5000,
    "queueWaitTimeoutMs":2000,
    "payload":{"durationMs":50,"message":"should-dlq"}
  }' | tee /tmp/f6.json
  echo
  RUN=$(json_field /tmp/f6.json runId)
  if [[ -z "$RUN" ]]; then
    echo "F6 victim submit failed"
    exit 1
  fi
  wait_run_status "$RUN" "DLQ" 20
  cp /tmp/wait-run.json /tmp/f6-status.json
  curl -s "$BASE/api/v1/queues" | tee /tmp/f6-queues.json
  echo
  python3 - <<'PY'
import json
s = json.load(open("/tmp/f6-status.json"))
assert s["status"] == "DLQ", s
assert "no time to process" in (s.get("currentError") or ""), s
queues = json.load(open("/tmp/f6-queues.json"))["queues"]
dlq = next(q for q in queues if q["name"] == "P1_DLQ")
ids = {j["jobId"] for j in dlq["jobs"]}
run_id = s["jobId"]
assert run_id in ids, (run_id, dlq)
assert dlq["depth"] >= 1, dlq
print("PASS F6 — victim in P1_DLQ:", run_id)
PY
}

ALL=(H1 H2 H3 H4 H5 F1 F2 F3 F4 F5 F6)

export BASE
if [[ $# -eq 0 ]]; then
  for c in "${ALL[@]}"; do "$c"; done
else
  for c in "$@"; do "$c"; done
fi

echo
echo "All requested cases finished against BASE=$BASE"
