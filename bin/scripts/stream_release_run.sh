#!/usr/bin/env bash
# Streams roseGram upstream-release workflow progress into release_run.log.
set -uo pipefail
cd /d/Sources/Kotlin/roseGram
REPO_API="repos/RevEngine3r/roseGram"
LOG=release_run.log
TOK=$(printf "protocol=https\nhost=github.com\n\n" | git credential fill | grep '^password=' | cut -d= -f2-)
NOW=$(date -u +%Y-%m-%dT%H:%M:%SZ)
api() { curl -s -H "Authorization: Bearer $TOK" "https://api.github.com/$1"; }

# Newest queued/active dispatch of our workflow (started just before this script).
RUN=$(api "$REPO_API/actions/runs?event=workflow_dispatch&per_page=10" | python -c "
import json,sys
for r in json.load(sys.stdin)['workflow_runs']:
    if r['path'].endswith('upstream-release.yml') and r['status'] != 'completed':
        print(r['id']); break")
if [ -z "$RUN" ]; then
  RUN=$(api "$REPO_API/actions/runs?event=workflow_dispatch&per_page=10" | python -c "
import json,sys
for r in json.load(sys.stdin)['workflow_runs']:
    if r['path'].endswith('upstream-release.yml'):
        print(r['id']); break")
fi
[ -z "$RUN" ] && { echo "no $NOW: dispatched run of upstream-release.yml found" > "$LOG"; exit 1; }
echo "=== streaming since $NOW run=$RUN ===" > "$LOG"

prev_steps=""
offsets=""
while :; do
  st=$(api "$REPO_API/actions/runs/$RUN" | python -c "import json,sys; r=json.load(sys.stdin); print(r['status'], r['conclusion'])")
  steps=$(api "$REPO_API/actions/runs/$RUN/jobs" | python -c "
import json,sys
for j in json.load(sys.stdin)['jobs']:
    for s in j.get('steps',[]):
        print(j['id'], s['number'], s['name'], s['status'], s['conclusion'] or '')")
  if [ "$steps" != "$prev_steps" ]; then
    comm -13 <(echo "$prev_steps") <(echo "$steps") 2>/dev/null |
      sed 's/^/step: /' >> "$LOG"
    prev_steps=$steps
  fi
  # append fresh log lines from every job (works mid-run too)
  for jid in $(echo "$steps" | awk '{print $1}' | sort -u); do
    off=$(echo "$offsets" | grep -o "job$jid:[0-9]*" | cut -d: -f2)
    curl -sL -H "Authorization: Bearer $TOK" \
      "https://api.github.com/$REPO_API/actions/jobs/$jid/logs" > /tmp/job_$jid.log 2>/dev/null
    size=$(wc -c < /tmp/job_$jid.log)
    if [ "${off:-0}" -lt "$size" ]; then
      { echo "--- job $jid @ $(date +%H:%M:%S) ---"
        tail -c +"$((off+1))" /tmp/job_$jid.log; } >> "$LOG"
      offsets="$offsets job$jid:$size"
    fi
  done
  case "$st" in completed*) echo "=== run completed: $st ===" >> "$LOG"; break;; esac
  sleep 45
done
