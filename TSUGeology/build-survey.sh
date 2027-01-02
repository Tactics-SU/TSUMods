#!/usr/bin/env bash
set -eu
out=${1:-build/survey}
mkdir -p "$out"
work=$(mktemp -d "$out/survey.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
mkdir "$work/classes"
javac -encoding UTF-8 --release 25 -d "$work/classes" core/*.java mod/deep/DeepModel.java mod/deep/Craftoria.java mod/deep/Response.java survey/*.java
jar --create --date=2026-01-01T00:00:00Z --file "$out/Survey-0.23.0.jar" --main-class tsu.geology.mod.SurveyApp -C "$work/classes" . LICENSE
javac -encoding UTF-8 --release 25 -cp "$out/Survey-0.23.0.jar" -d "$work/tests" mod/deep/FieldKernel.java mod/deep/FieldTuning.java tests/survey/*.java
cp="$work/tests:$out/Survey-0.23.0.jar"
java -Djava.awt.headless=true -jar "$out/Survey-0.23.0.jar" --check
java -ea -cp "$cp" tsu.geology.mod.Checks
java -Xmx1g -ea -cp "$cp" tsu.geology.mod.KernelChecks
if [[ ${TRIALS:-0} != 0 ]]; then
    java -Xmx1g -ea -cp "$cp" tsu.geology.mod.Trials "$TRIALS" > "$out/trials.txt"
    java -Xmx1g -ea -cp "$cp" tsu.geology.mod.Trials "$TRIALS" coarse > "$out/coarse.txt"
fi
