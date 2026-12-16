# Measuring Metuxa desktop latency

Keep capture freshness, packet delivery, decoder scheduling and physical display latency separate. This procedure measures **change on physical source monitor → corresponding change through the headset lens**, not controller input latency, motion-to-photon, VR pose prediction or audio synchronization. No real-device measurements are bundled.

## Hardware test

1. Place the headset in a fixture and film both the actual source monitor and one lens **in a single shot**. Aim for 240 frames/s or faster, short exposure and manual focus. Place both markers at approximately the same camera scan line. Keep unrelated desktop contents out of frame. Do not record people, badges, private status panels, pairing codes or user data. Use a synthetic scene only.
2. Set the same monitor mode, codec, bitrate ceiling, frame rate, Quest refresh and concurrent panel count across builds. Warm up both devices. Start with one physical display; repeat with your real panel count. Test LAN on a clean and a congested link separately. Alternate the base and candidate in three passes. Repeat over USB only once route evidence confirms that both TLS and actual media used USB. An attached charge cable is not proof.
3. Run `python3 tests/latency/optical.py show --count 300` on the shared monitor (requires tkinter). Start the camera, then press Space. Record the entire sequence plus tail. ID 0 is the pre-roll, not a latency sample. Keep streaming a reproducible moving background for the moving-scene pass; run a quiet desktop separately. The indicator updates every 100 ms by default. Use *observed* camera timestamps, never a nominal software timer or media PTS as a proxy for pixels.
4. For each ID, record the first unambiguous matching observation on the source and through the lens. Use camera acquisition timestamps from the same recording in microseconds, not the slow-motion playback timeline. If the file is retimed, use independently verified acquisition rate and account for dropped camera frames; otherwise reject that run. The marker row is dark calibration, 12 Gray bits, parity and light calibration. The optional `decode()` helper accepts 15 center luma samples. Cross-check ambiguous transitions against the visible number.
5. Save observations using this exact header. Always provide one row per ID including missed IDs. Leave missing timestamps empty; do not interpolate. The example is synthetic.

```csv
id,source_us,lens_us
1,100000,133333
2,204166,237500
3,300000,
4,400000,445833
```

Run `python3 tests/latency/optical.py report observations.csv --count 4` for this example (use 300 for the full run). Report p50/p95/p99 and **matched / source-unreadable / lens-missing** together. Percentiles are nearest-rank among matches. A low p95 caused by missing more events is not a win. Investigate negative deltas; the app never silently clamps them. At 240 fps the camera interval is 4.17 ms; sub-frame changes are not reliable evidence. Rolling shutter, scan direction, panel phase, persistence and exposure also matter.

## Companion instrumentation

Host measurements use a monotonic clock. `capture_seq` counts deliveries from the source, not distinct pixel values. `submitted` counts submissions under paced PTS. `repeat` counts submissions of a prior delivery, which are expected on an idle desktop. `capture_age` measures new deliveries at encode submission. `last_capture_age` includes repeated submissions. `capture_interval` tracks time between source callback samples. Samples outside the 60-second window and backwards clock observations are counted separately. Synthetic test-pattern timestamps use another epoch and are never subtracted from an actual host clock. Encode completion correlates by PTS.

Inspect queue age, send span, retransmissions, RTT and drops per monitor. An SR/RR RTT estimate is not either one-way delay. The receiver records codec queue delay, codec time, scheduled presentation target and the Android surface callback as separate observations. A [rendered Surface](https://developer.android.com/reference/android/media/MediaCodec.OnFrameRenderedListener) is not lens scanout. Do not sum p95s or subtract times from different devices. Never publish raw status-pipe output, private frames or connection credentials.

Run `sh tests/latency/run.sh` for deterministic checks. These tests do not launch the marker panel or capture the desktop.

## First picture after connecting

A Quest stream reports one `join_us` line per connection attempt. Each
value is a microsecond offset from the **same local attempt start**, not
a duration to add to another field. No host, IP, code, key, device ID or
absolute clock is recorded. The path is the explicitly chosen connection
profile, not a hardware or network quality assertion.

| Field | Event |
| --- | --- |
| RESOLVE, CONNECT | Endpoint resolved, then TCP established |
| TLS, HELLO | Handshake finished, then HELLO received |
| READY, START | Receiver bound and READY sent, then START received |
| VIDEO, UNIT | First authenticated video RTP received, first complete access unit assembled |
| OUTPUT | First non-dropped output buffer returned to the Surface |
| SURFACE | First matched Android Surface presentation timestamp, not callback delivery or photons |

UDP can beat TCP START, and the first RTP packet need not belong to the
first displayed picture. Never clamp these into an artificial sequence.
A dash means not measured, including cancellation or missing Surface
notifications. Track the count of incomplete attempts separately; treating
them as zero hides connection failures. Compare cold launch versus retries
on the same hardware and monitor count. Use the optical test for the final
source-to-headset measurement.

For each fixed test matrix cell (build, codec, refresh, panel count, cold
or reconnect), feed just the lines beginning with `join_us` to
`python3 -B tests/latency/joins.py < join-lines.txt`. No other logcat data
is accepted. The tool prints attempts, incomplete count, and per-route
p50/p95/p99 microsecond offsets with individual sample counts. Keep a
single panel per trial if measuring one connection. Three panels make
three attempts; they are not three independent headset launches.
