#!/usr/bin/env bash
set -euo pipefail
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
cat > "$work/bin/mvn" <<'MOCK'
#!/usr/bin/env bash
set -eu
n=$(cat "$MOCK_COUNT")
n=$((n+1)); echo "$n" > "$MOCK_COUNT"
[[ "$*" == '-B -ntp -U clean test-compile' ]] || exit 99
if [[ "$MOCK_MODE" == compile ]]; then
  echo '[ERROR] Compilation failure'; exit 7
fi
if [[ "$MOCK_MODE" == recover && "$n" == 3 ]]; then exit 0; fi
echo '[ERROR] Could not transfer artifact p from/to central (https://repo.maven.apache.org/maven2): status code: 429, reason phrase: Too Many Requests (429)'
exit 8
MOCK
cat > "$work/bin/sleep" <<'MOCK'
#!/usr/bin/env bash
printf '%s\n' "$1" >> "$MOCK_DELAYS"
MOCK
chmod +x "$work/bin/"*
export PATH="$work/bin:$PATH" RUNNER_TEMP="$work"
export MOCK_COUNT="$work/count" MOCK_DELAYS="$work/delays"
run_case() {
  export MOCK_MODE="$1"
  echo 0 > "$MOCK_COUNT"; : > "$MOCK_DELAYS"
  local rc=0
  bash "$script_dir/rm-maven-preflight.sh" > "$work/output" 2>&1 || rc=$?
  [[ "$rc" == "$2" && "$(cat "$MOCK_COUNT")" == "$3" ]]
  [[ "$(wc -l < "$MOCK_DELAYS")" -eq $(($3-1)) ]]
  local delay base=30
  while read -r delay; do
    (( delay >= base && delay <= base + 15 ))
    base=$((base*2))
  done < "$MOCK_DELAYS"
}
run_case recover 0 3
run_case exhausted 8 4
run_case compile 7 1
printf 'Maven preflight: 3/3 mock cases passed\n'
