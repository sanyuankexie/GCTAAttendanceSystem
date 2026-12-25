#!/usr/bin/env bash
set -euo pipefail

docker run --rm \
  -v "$PWD:/workspace" \
  -w /workspace \
  eclipse-temurin:21-jdk \
  bash -c "chmod +x ./gradlew && ./gradlew bootJar --no-daemon"
