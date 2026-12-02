#!/usr/bin/env bash
# Reproduces every row of the behaviour table in the companion article.
#
# Each case is one Maven test run (one forked JVM, one embedded Tomcat).
# The test calls HttpServletResponse.sendRedirect("/target") over real HTTP
# and reads the Location header without following the redirect. That is the
# exact code path governed by server.tomcat(.servlet).use-relative-redirects.
set -u
cd "$(dirname "$0")" || exit 2

need() { command -v "$1" >/dev/null 2>&1 || { echo "missing: $1"; exit 2; }; }
need java
need mvn
need python3
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; else echo "set JAVA_HOME to a JDK 17+"; exit 2; fi

OUT=verification-output
EVID=evidence
rm -rf "$OUT"
mkdir -p "$OUT/evidence" "$EVID"
rm -f "$EVID"/*.log

PASS=0
FAIL=0

echo "== cases: Spring Boot 4.1.2 =="
run_412() {
  local id="$1" expect="$2"; shift 2
  local log="$OUT/evidence/$id.log"
  mvn -f pom-412.xml -B -q test -Dprobe.case="$id" -Dprobe.expect="$expect" "$@" > "$log" 2>&1
  local code=$?
  if [ "$code" -eq 0 ]; then printf '  PASS  %-34s exit=0\n' "$id"; PASS=$((PASS+1));
  else printf '  FAIL  %-34s exit=%s\n' "$id" "$code"; FAIL=$((FAIL+1)); fi
}
run_420() {
  local id="$1" expect="$2"; shift 2
  local log="$OUT/evidence/$id.log"
  mvn -f pom-420.xml -B -q test -Dprobe.case="$id" -Dprobe.expect="$expect" "$@" > "$log" 2>&1
  local code=$?
  if [ "$code" -eq 0 ]; then printf '  PASS  %-34s exit=0\n' "$id"; PASS=$((PASS+1));
  else printf '  FAIL  %-34s exit=%s\n' "$id" "$code"; FAIL=$((FAIL+1)); fi
}

run_412 01-412-default          absolute
run_412 02-412-oldkey-false     absolute -Dserver.tomcat.use-relative-redirects=false
run_412 03-412-newkey-true      absolute -Dserver.tomcat.servlet.use-relative-redirects=true
run_420 04-420-default          relative
run_420 05-420-newkey-false     absolute -Dserver.tomcat.servlet.use-relative-redirects=false
run_420 06-420-oldkey-false     absolute -Dserver.tomcat.use-relative-redirects=false
run_420 07-420-newkey-true      relative -Dserver.tomcat.servlet.use-relative-redirects=true
run_420 08-420-both-conflict    absolute -Dserver.tomcat.use-relative-redirects=true -Dserver.tomcat.servlet.use-relative-redirects=false

echo "== cross-cutting checks =="
check() {
  local id="$1" label="$2" pattern="$3"
  if grep -qF -- "$pattern" "$OUT/evidence/$id.log"; then
    printf '  PASS  %-34s %s\n' "$id/$label" "$pattern"; PASS=$((PASS+1))
  else
    printf '  FAIL  %-34s %s (missing)\n' "$id/$label" "$pattern"; FAIL=$((FAIL+1))
  fi
}
check 01-412-default       version   "boot=4.1.2"
check 04-420-default       version   "boot=4.2.0"
check 03-412-newkey-true   supplied  "newKey=true"
check 06-420-oldkey-false  supplied  "oldKey=false"
check 08-420-both-conflict supplied  "oldKey=true newKey=false"
for id in 01-412-default 02-412-oldkey-false 03-412-newkey-true 04-420-default 05-420-newkey-false 06-420-oldkey-false 07-420-newkey-true 08-420-both-conflict; do
  check "$id" control "PROBE control-location=https://public.example.org/target"
done

# Silence: the flip must not be announced by a WARN/ERROR that names the property.
for id in 01-412-default 04-420-default 03-412-newkey-true; do
  if grep -iE 'WARN|ERROR' "$OUT/evidence/$id.log" | grep -qiE 'redirect|tomcat'; then
    printf '  FAIL  %-34s a warning names the redirect setting\n' "$id/silent"; FAIL=$((FAIL+1))
  else
    printf '  PASS  %-34s no warning about the redirect\n' "$id/silent"; PASS=$((PASS+1))
  fi
done

echo "== sanitize evidence =="
python3 - <<'PY'
import pathlib, re
src = pathlib.Path("verification-output/evidence")
dst = pathlib.Path("evidence")
for p in sorted(src.glob("*.log")):
    text = p.read_text(errors="replace")
    text = re.sub(r"\d{2}:\d{2}:\d{2}\.\d{3}", "<time>", text)
    text = re.sub(r"localhost:\d+", "localhost:<port>", text)
    text = re.sub(r"/Users/[^/\s]+/[^/\s]+", "<workdir>", text)
    text = re.sub(r"file:///[^/\s]+/[^/\s]+", "file://<workdir>", text)
    (dst / p.name).write_text(text)
PY

echo ""
echo "  checks passed: $PASS   failed: $FAIL"
if [ "$FAIL" -eq 0 ]; then echo "  all cases match the recorded behaviour"; else exit 1; fi
