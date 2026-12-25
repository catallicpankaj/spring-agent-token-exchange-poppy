#!/bin/sh
# Runs the JMH benchmark and saves the raw output, the machine and the command in results/.
# Close other programs first. It takes about a minute.
set -e
cd "$(dirname "$0")/.."
JAVA="${JAVA_HOME:?Set JAVA_HOME to a JDK 25}/bin/java"
./mvnw -q -pl mandate-support test-compile dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
CLASSPATH="mandate-support/target/test-classes:mandate-support/target/classes:$(cat mandate-support/target/classpath.txt)"
export CLASSPATH
{
  echo "Date:    $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "Command: java org.openjdk.jmh.Main MandateCheckBenchmark -rf json -rff results/mandate-check.json"
  echo "OS:      $(uname -srm)"
  if [ "$(uname)" = Darwin ]; then
    echo "CPU:     $(sysctl -n machdep.cpu.brand_string), $(sysctl -n hw.ncpu) cores"
    echo "Memory:  $(($(sysctl -n hw.memsize) / 1073741824)) GB"
  else
    echo "CPU:     $(grep -m1 'model name' /proc/cpuinfo | cut -d: -f2), $(nproc) cores"
    echo "Memory:  $(grep MemTotal /proc/meminfo)"
  fi
  echo "JDK:"
  "$JAVA" -version 2>&1
} > results/environment.txt
"$JAVA" org.openjdk.jmh.Main MandateCheckBenchmark -rf json -rff results/mandate-check.json > results/mandate-check.txt 2>&1
tail -40 results/mandate-check.txt
