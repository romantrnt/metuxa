#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT INT TERM
: "${CXX:=g++}" "${JAVAC:=javac}" "${JAVA:=java}"
"$CXX" -std=c++20 -Wall -Wextra -Werror -Wstrict-aliasing=2 -pthread -Isrc/common -Isrc/streamer \
    tests/routing/route_test.cpp src/common/secure_transport.cpp src/common/trusted_devices.cpp src/common/signaling.cpp \
    src/streamer/signaling_server.cpp src/streamer/rtp_server.cpp src/streamer/rtp_packetizer.cpp \
    $(pkg-config --cflags --libs openssl) -o "$work/route"
src=client/quest/app/src/main/java/com/metashare/client
"$JAVAC" -encoding UTF-8 -Xlint:all -Werror -d "$work" tests/routing/RouteReplay.java \
    "$src/ConnectionFailure.java" "$src/PairingClient.java" "$src/PairingCode.java" "$src/SecureTransport.java" "$src/PeerRoute.java" "$src/RtpReceiver.java" "$src/StreamTimings.java" "$src/VideoProgress.java" \
    "$src/VideoReorder.java" "$src/VideoFeedback.java" \
    client/quest/tests/media/android/os/SystemClock.java client/quest/tests/media/android/util/Log.java
"$JAVA" -ea -cp "$work" com.metashare.client.RouteReplay "$work/route"
