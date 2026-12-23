#!/bin/bash
# Copyright 2026 Brian Lantz
# SPDX-License-Identifier: Apache-2.0

# What CI runs for a commit, from a checkout of that commit: the whole check (Spotless, Error
# Prone, every test, PMD, the coverage gate), then the runnable jar, which must start and answer.
# Works from a bare environment (a service's, say): it finds a JDK itself. The tests need git and
# a POSIX shell.
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ -z ${JAVA_HOME:-} && -d $HOME/.sdkman/candidates/java/current ]]; then
  export JAVA_HOME=$HOME/.sdkman/candidates/java/current
fi
[[ -n ${JAVA_HOME:-} ]] && PATH=$JAVA_HOME/bin:$PATH
export PATH=$PATH:/opt/homebrew/bin:/usr/local/bin
# No Gradle daemon: one started here must not outlive the job or serve anyone's own builds.
export GRADLE_OPTS="-Dorg.gradle.daemon=false ${GRADLE_OPTS:-}"

command -v java >/dev/null || { echo "check: no java found (set JAVA_HOME)" >&2; exit 1; }
command -v git >/dev/null || { echo "check: no git found (the tests build a repository)" >&2; exit 1; }
echo "check: $(git rev-parse --short HEAD 2>/dev/null || echo 'no git') with java $(java -version 2>&1 | head -1 | cut -d'"' -f2)"

./gradlew --console=plain clean check bootJar

jar=
for candidate in build/libs/api-compat-mcp-*.jar; do
  [[ -f $candidate ]] && jar=$candidate
done
[[ -n $jar ]] || { echo "check: no jar was built" >&2; exit 1; }
# The jar must answer an MCP initialize on its own, with nothing else on the classpath, and carry
# the licence it is distributed under.
answer=$(printf '%s\n' '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"check","version":"0"}}}' \
  | java -jar "$jar" 2>/dev/null | head -1)
case $answer in
  *'"name":"api-compat-mcp"'*) echo "check: $jar starts and answers" ;;
  *) echo "check: $jar did not answer an initialize: ${answer:0:200}" >&2; exit 1 ;;
esac
for file in META-INF/LICENSE META-INF/NOTICE; do
  unzip -l "$jar" "$file" >/dev/null 2>&1 || { echo "check: $jar has no $file" >&2; exit 1; }
done
echo "check: $jar carries LICENSE and NOTICE"
