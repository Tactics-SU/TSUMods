#!/usr/bin/env bash
# Independent simulator build; no Minecraft libraries or archived JARs needed.
set -euo pipefail
cd "$(dirname "$0")"
root=$PWD
mkdir -p build
work=$(mktemp -d "$root/build/simulator.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
mkdir "$work/classes" "$work/test" "$work/docs"
app="$work/TSUGeology-Industrial-0.14.0.jar"
javac --release 25 -encoding UTF-8 -d "$work/classes" core/*.java simulator/*.java simulator/api/*.java simulator/industrial/*.java
# Freeze the original simulator resources without the later in-game quarry flag.
cp -r profiles "$work/"
cp tests/industrial/debug.properties "$work/profiles/playable/debug.properties"
cp LICENSE "$work/"
(
    cd "$work"
    jar --create --file "$app" --date=2026-12-30T00:00:00Z --main-class tsu.geology.sim.IndustrialApp -C classes tsu LICENSE profiles/standard.properties profiles/region.properties profiles/transport.properties profiles/exploration.properties profiles/playable profiles/industrial
)
javac --release 25 -encoding UTF-8 -cp "$app" -d "$work/test" tests/*.java tests/industrial/*.java
cd "$work"
run(){ java -Djava.awt.headless=true -Xmx640m -cp "$app:test" "tsu.geology.sim.$1" "${@:2}"; }
for t in Checks RegionChecks SupplyChecks WorldChecks Shapes Channels Views Horizons DepthSignal DrillChecks ProfileChecks DrillViews; do run "$t"; done
run Blind > blind.txt
run DrillTrials > trials.txt
echo 'b0c3bdd03b8601dd0e589fcec764ab339ff45660c0334915850352e1ddf85ab6  blind.txt' | sha256sum -c -
echo 'bf5289de59e716ab0cab8cff1fe993dedb6041e60f1859aa436e7e66dde5afc3  trials.txt' | sha256sum -c -
cp "$app" "$root/build/"
sha256sum "$root/build/${app##*/}"
