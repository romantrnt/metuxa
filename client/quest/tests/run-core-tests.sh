#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/build/core-tests"
mkdir -p "$OUT"
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
SRC="$ROOT/app/src/main/java/com/metashare/client"
"$JAVAC" -encoding UTF-8 -Xlint:all -d "$OUT" "$SRC/DiscoveryBudget.java" "$SRC/LanDiscoveryOffer.java" "$SRC/HostEndpoint.java" "$SRC/InputState.java" "$SRC/PointerPolicy.java" "$SRC/InputDiagnostics.java" "$SRC/KeyboardQueue.java" "$SRC/InputLifecycle.java" "$SRC/InputOptions.java" "$SRC/PointerOwnership.java" "$SRC/HardwareKeyLedger.java" "$SRC/SurfaceLifetime.java" "$SRC/MonitorGeometry.java" "$SRC/DesktopOrientation.java" "$SRC/PanelVisibility.java" "$ROOT/tests/CoreTests.java" "$ROOT/tests/MonitorUiTests.java" "$ROOT/tests/LanDiscoveryOfferTests.java"
"$JAVA" -ea -cp "$OUT" com.metashare.client.CoreTests
"$JAVA" -ea -cp "$OUT" com.metashare.client.LanDiscoveryOfferTests
"$JAVAC" -encoding UTF-8 -Xlint:all -Werror -d "$OUT" "$SRC/ConnectionFailure.java" "$SRC/TrustedChannel.java" "$SRC/PairingCode.java" "$SRC/SecureTransport.java" "$ROOT/tests/ConnectionFailureTests.java"
"$JAVA" -ea -cp "$OUT" com.metashare.client.ConnectionFailureTests
"$JAVA" -ea -cp "$OUT" com.metashare.client.MonitorUiTests
python3 "$ROOT/tests/static-checks.py"

bash "$ROOT/tests/run-update-tests.sh"

bash "$ROOT/tests/run-media-lifecycle-tests.sh"
