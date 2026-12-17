#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT INT TERM
: "${CXX:=g++}" "${JAVAC:=javac}" "${JAVA:=java}"
src=client/quest/app/src/main/java/com/metashare/client
"$JAVAC" -encoding UTF-8 -Xlint:all -Werror -d "$work" "$src/VideoFeedback.java" "$src/VideoReorder.java" "$src/StreamTimings.java" "$src/VideoProgress.java" tests/latency/FeedbackReplay.java tests/latency/DeadlineReplay.java tests/latency/VideoContinuityReplay.java
"$JAVA" -ea -cp "$work" com.metashare.client.FeedbackReplay > "$work/records"
"$JAVA" -ea -cp "$work" com.metashare.client.DeadlineReplay
"$JAVA" -ea -cp "$work" com.metashare.client.VideoContinuityReplay
"$CXX" -std=c++20 -Wall -Wextra -Werror -I src/streamer tests/latency/feedback_test.cpp -o "$work/feedback"
"$work/feedback" < "$work/records"
"$JAVAC" -encoding UTF-8 -Xlint:all -Werror -cp "$work" -d "$work" "$src/SecureTransport.java" \
    "$src/PeerRoute.java" "$src/RtpReceiver.java" client/quest/tests/media/android/os/SystemClock.java \
    client/quest/tests/media/android/util/Log.java tests/latency/EncryptedReplay.java
"$JAVA" -ea -cp "$work" com.metashare.client.EncryptedReplay
python3 -B tests/latency/test_optical.py
python3 -B tests/latency/joins.py --selftest
python3 -B tests/latency/test_audio_terminal.py
