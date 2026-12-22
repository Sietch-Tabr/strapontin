#!/bin/bash
# rejouer-scripts-ci.sh : joue sous Linux, comme la CI, les tests de scripts et la restauration avec le
# JAR construit (Docker requis, JAR de `mvn package`). Porte sur le dernier commit, pas sur les fichiers modifiés.
set -euo pipefail
cd "$(dirname "$0")/.."

# eclipse-temurin:27, image désignée par son condensat.
IMAGE="eclipse-temurin@sha256:aa7488aba88894cbf34bd8f278353741e7382aaa8e53599a21b74dde45bf5351"
# Le nom vient de la version du pom : un ancien JAR resté dans target ne doit jamais être essayé.
revision=$(sed -n 's:.*<revision>\(.*\)</revision>.*:\1:p' java/pom.xml | head -1)
jar="$PWD/java/exploitation-controle/target/exploitation-controle-$revision.jar"
[ -f "$jar" ] || { echo "JAR $revision absent : mvn -f java/pom.xml -pl exploitation-controle -am package" >&2; exit 1; }
entree=$(mktemp -d)
trap 'rm -r "$entree"' EXIT
git archive --format=tar HEAD > "$entree/depot.tar"

docker run --rm -v "$entree":/entree:ro -v "$jar":/controle.jar:ro "$IMAGE" bash -ec '
    apt-get update -qq >/dev/null
    apt-get install -y -qq git unzip python3 >/dev/null
    mkdir /depot && cd /depot && tar xf /entree/depot.tar
    git init -q && git add -A && git -c user.name=ci -c user.email=ci@invalid commit -qm depot
    bash scripts/tester-scripts.sh
    JAR_CONTROLE=/controle.jar bash scripts/tester-sauvegardes.sh
'
echo "scripts de la CI rejoués : aucun échec"
