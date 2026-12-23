#!/bin/bash
# tester-scripts.sh : tests des scripts d'exploitation, liste unique partagée par la CI et le rejeu local.
set -euo pipefail
cd "$(dirname "$0")/.."

for test in mvn-avec-reprise update exploitation verrou preparer-mise-a-jour controle systeme; do
    bash "scripts/tester-$test.sh"
done
sh scripts/tester-verifier-registre.sh
