#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
javac --release 17 -d "$OUT" src/main/java/com/hms/exception/*.java src/main/java/com/hms/model/*.java src/main/java/com/hms/service/BillingRules.java tests/offline/BillingRulesSmoke.java
java -cp "$OUT" BillingRulesSmoke
