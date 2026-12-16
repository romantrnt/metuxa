#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT INT TERM
: "${CXX:=g++}" "${JAVAC:=javac}" "${JAVA:=java}"
src=client/quest/app/src/main/java/com/metashare/client
"$CXX" -std=c++20 -Wall -Wextra -Werror -Wstrict-aliasing=2 -Isrc/streamer tests/routing/usb_test.cpp -o "$work/usb"
"$work/usb"
"$JAVAC" -encoding UTF-8 -Xlint:all -Werror -d "$work" tests/routing/UsbReplay.java "$src/HostEndpoint.java" "$src/UsbEndpoint.java" "$src/UsbOffers.java"
"$JAVA" -ea -cp "$work" com.metashare.client.UsbReplay
if pkg-config --exists gio-2.0 && command -v dbus-run-session >/dev/null; then
    "$CXX" -std=c++20 -Wall -Wextra -Werror -pthread -Isrc/streamer -DMETUXA_AVAHI_DBUS \
        tests/routing/mdns_test.cpp $(pkg-config --cflags --libs gio-2.0) -o "$work/mdns"
    timeout 10 dbus-run-session -- sh -ec 'export DBUS_SYSTEM_BUS_ADDRESS="$DBUS_SESSION_BUS_ADDRESS" METUXA_ISOLATED_BUS=1; exec "$1"' sh "$work/mdns"
else
    echo "No GIO development files or isolated dbus launcher; mDNS not tested."
fi
