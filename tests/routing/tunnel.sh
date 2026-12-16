#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT INT TERM
: "${CXX:=g++}" "${JAVAC:=javac}" "${JAVA:=java}"
src=client/quest/app/src/main/java/com/metashare/client
"$CXX" -std=c++20 -Wall -Wextra -Werror -pthread -Isrc/common -Isrc/streamer \
    tests/routing/tunnel_test.cpp src/streamer/rtp_packetizer.cpp -o "$work/tunnel"
"$work/tunnel"
"$JAVAC" -encoding UTF-8 -Xlint:all -Werror -d "$work" tests/routing/TunnelReplay.java "$src/TunnelEndpoint.java"
"$JAVA" -ea -cp "$work" com.metashare.client.TunnelReplay
