#!/usr/bin/env bash
# Reproducible connection-pool probe. No Maven, no network, no real DB.
# Requires a JDK 21+ for the virtual-thread arm. Set JAVA_HOME if needed.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
M2="${HOME}/.m2/repository"

HIKARI="${M2}/com/zaxxer/HikariCP/5.0.1/HikariCP-5.0.1.jar"
H2="${M2}/com/h2database/h2/1.4.200/h2-1.4.200.jar"
SLF4J="${M2}/org/slf4j/slf4j-api/2.0.9/slf4j-api-2.0.9.jar"
SLF4J_SIMPLE="${M2}/org/slf4j/slf4j-simple/1.7.26/slf4j-simple-1.7.26.jar"

for j in "$HIKARI" "$H2" "$SLF4J" "$SLF4J_SIMPLE"; do
  if [ ! -f "$j" ]; then
    echo "missing jar: $j" >&2
    echo "See README for the dependency list." >&2
    exit 3
  fi
done

CP="${HIKARI}:${H2}:${SLF4J}:${SLF4J_SIMPLE}"

if [ -n "${JAVA_HOME:-}" ]; then
  JAVAC="${JAVA_HOME}/bin/javac"
  JAVA="${JAVA_HOME}/bin/java"
else
  JAVAC="javac"
  JAVA="java"
fi

echo "== compiler =="
"$JAVAC" -version 2>&1
"$JAVAC" -cp "$CP" -d "$HERE" "$HERE/PoolProbe.java"

# Pool=8, burst=60 tasks. Each case holds a connection for holdMs and waits
# up to connTimeoutMs to borrow. The platform arm is bounded to 8 threads
# (== pool size); the virtual arm is unbounded.
echo
echo "== case 1: platform, hold 150ms / timeout 2000ms =="
"$JAVA" -cp "$HERE:$CP" PoolProbe platform 8 60 150 2000 8 2>/dev/null

echo
echo "== case 2: virtual, hold 150ms / timeout 2000ms =="
"$JAVA" -cp "$HERE:$CP" PoolProbe virtual 8 60 150 2000 8 2>/dev/null

echo
echo "== case 3: platform, hold 800ms / timeout 500ms =="
"$JAVA" -cp "$HERE:$CP" PoolProbe platform 8 60 800 500 8 2>/dev/null

echo
echo "== case 4: virtual, hold 800ms / timeout 500ms (52 timeouts) =="
"$JAVA" -cp "$HERE:$CP" PoolProbe virtual 8 60 800 500 8 2>/dev/null

echo
echo "== case 5: platform, hold 800ms / timeout 2000ms =="
"$JAVA" -cp "$HERE:$CP" PoolProbe platform 8 60 800 2000 8 2>/dev/null

echo
echo "== case 6: virtual, hold 800ms / timeout 2000ms (36 timeouts) =="
"$JAVA" -cp "$HERE:$CP" PoolProbe virtual 8 60 800 2000 8 2>/dev/null
