#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
mkdir -p build/classes build/test
javac --release 25 -encoding UTF-8 -d build/classes core/*.java simulator/*.java
app=TSUGeology-0.6.1.jar
jar --create --file "$app" --main-class tsu.geology.sim.Regional -C build/classes tsu LICENSE profiles/standard.properties profiles/region.properties profiles/transport.properties profiles/playable
javac --release 25 -encoding UTF-8 -cp "$app" -d build/test tests/*.java
for test in Checks RegionChecks SupplyChecks WorldChecks; do
    java -Djava.awt.headless=true -cp "$app:build/test" tsu.geology.sim.$test
done
