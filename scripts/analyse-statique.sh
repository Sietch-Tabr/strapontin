#!/bin/bash
set -euo pipefail

# analyse-statique.sh — l'analyse statique bloquante de la pipeline, en local : Checkstyle, PMD et
# Spotless et SpotBugs sur les sept modules Java, puis ESLint et stylelint sur le front. S'arrête à la
# première violation. Les tests de scripts du même job se rejouent par rejouer-scripts-ci.sh.
# Usage, depuis n'importe où : bash scripts/analyse-statique.sh

racine="$(cd "$(dirname "$0")/.." && pwd)"

echo "== Java : Checkstyle, PMD, Spotless"
PMD_JAVA_DISABLE_AUX_CLASSPATH_WARNINGS=true mvn -f "$racine/java/pom.xml" \
  -pl core,sources,web,worker,exploitation-commun,mise-a-jour,exploitation-controle -am compile checkstyle:check pmd:check pmd:cpd-check spotless:check spotbugs:check -DskipTests

echo "== Front : ESLint et stylelint"
(cd "$racine/front" && npm run lint && npm run lint:css)

echo "analyse statique : aucune violation"
