#!/bin/bash
# =====================================================================
# Builds the executable JAR of all four modules (docs/SPEC.md section 9).
# The Dockerfiles copy target/*.jar, so run this before
# "docker compose up --build". Tests are skipped here to keep it quick;
# run "./mvnw test" in a module (or let CI do it) to test.
#
# Usage, from the repository root:  scripts/build-jars.sh
# =====================================================================

# Stop at the first failing command.
set -euo pipefail

# The repository root: one folder above this script's folder.
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

for module in auth-service catalog-service subscription-service web-frontend; do
  echo "Building $module ..."
  # -q: quiet; -B: batch mode (no colours or progress bars).
  (cd "$ROOT/$module" && ./mvnw -q -B clean package -DskipTests)
done
echo "Done. JARs are in each module's target/ folder."
