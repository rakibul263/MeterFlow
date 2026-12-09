#!/usr/bin/env bash
set -euo pipefail

# Runs Maven verification (unit tests, Spring Modulith/ArchUnit verification, and Testcontainers ITs)
./mvnw -B clean verify
