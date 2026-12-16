#!/bin/sh
set -eu
umask 077
cd "$(dirname "$0")/../.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT INT TERM
: "${CXX:=g++}" "${JAVAC:=javac}" "${JAVA:=java}" "${KEYTOOL:=keytool}"
"$CXX" -std=c++20 -Wall -Wextra -Werror -pthread -Isrc/common -Isrc/streamer \
    tests/trust/trust_test.cpp src/common/secure_transport.cpp src/common/trusted_devices.cpp src/common/signaling.cpp \
    src/streamer/signaling_server.cpp src/streamer/rtp_server.cpp src/streamer/rtp_packetizer.cpp \
    $(pkg-config --cflags --libs openssl) -o "$work/trust"
export TEST_PASSWORD="$(openssl rand -hex 16)"
for name in a b; do
    "$KEYTOOL" -genkeypair -keystore "$work/$name.p12" -storepass:env TEST_PASSWORD -storetype PKCS12 \
        -keyalg EC -groupname secp256r1 -alias quest -dname 'CN=Test client' -validity 1 -noprompt
done
src=client/quest/app/src/main/java/com/metashare/client
"$JAVAC" -encoding UTF-8 -Xlint:all -Werror -d "$work" tests/trust/TrustReplay.java tests/trust/RelayReplay.java \
    "$src/ConnectionFailure.java" "$src/TrustedChannel.java" "$src/PairingCode.java" "$src/SecureTransport.java"
timeout 50 "$JAVA" -ea -cp "$work" com.metashare.client.TrustReplay "$work/trust" "$work"
timeout 30 "$JAVA" -ea -cp "$work" com.metashare.client.RelayReplay "$work/trust" "$work"
