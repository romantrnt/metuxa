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

For a freeze, record a quiet start and at least 60 seconds of interaction.
Do not infer a timeout just from the second the symptom appears. Compare the
following **independent** measurements over that interval:

- Linux's selected fps paces submissions. Capture count and repeat deltas
  distinguish fresh source deliveries from repeat submissions, not unique
  pixel content. Also inspect encoder time, send span, repair and drop counts.
- Quest `VideoDecoder` logs decoded outputs (`ready`), buffers handed to the
  Surface (`released`) and matched render notifications (`surface`).
  `behind` counts outputs more than 50 ms behind the latest submitted input
  PTS; `superseded` means a fresher output really was ready before handoff.
  `non_forward` is a duplicate or out-of-order PTS. `handoff` measures
  callback-to-release, overlapping the scheduling and Surface intervals.
  Render notifications can be batched or absent.
- Quest `MetuxaPanel` records TextureView buffer updates and Android's
  reported display Hz. The app display may be virtual; neither is the
  physical panel refresh, number of unique images, nor motion-to-photon.
- Each cadence uses the most recent 128 positive intervals for rate, while
  event counts, worst completed gap and gaps over 50 ms are cumulative.
  A single freeze can disappear from p99 but not the gap maximum. A complete
  stop may leave neither a next event nor a completed interval. Slow, regular
  cadence can also count many completed gaps over 50 ms.

The Quest `MetuxaProgress` companion samples those workers independently
every 250 ms after TCP START, and stops with the attempt. It writes one
line on a silence/recovery transition or every five seconds. The
`*_age_ms` values are time since the latest local progress event; a
dash is unseen, and `TEXTURE_age_ms=n/a` is hidden, unavailable, or warming
up. `first_silent` is the first observed stage without new activity
for at least 750 ms, not a diagnosis: receiver scheduling can stop
packet evidence even when the host keeps sending. Follow
`PACKET → UNIT → SUBMITTED → READY → RELEASED → TEXTURE` to decide what
to inspect next. `SURFACE_CALLBACK` is evidence only and cannot label
an otherwise flowing stream stalled. `released_pts_debt_us` is the
latest submitted PTS minus the PTS of the last successfully handed-off
frame (on the same sender timeline); read it with `RELEASED_age_ms`.
A growing debt with steady cadence is different from a stopped stream.
No restart, buffering or signing behavior changes. Records contain
only relative durations, a panel slot and stage names.

For a repeatable comparison, keep one panel, codec, bitrate cap and
refresh fixed and use 12 seconds still → 60 seconds of the same motion →
8 seconds still. If media stops but signaling remains connected, keep
sampling the tail rather than waiting for the next frame. Align runs to
the synthetic phase or a single recording, not by subtracting clocks
from two computers. Compare each first-silent stage against host
capture/repeat/send deltas. Also compare completed gaps, missing optical
markers, and relative debt slopes; none is a proxy for the others.
Trim logs to these records without media, endpoints or credentials.

Run `sh tests/latency/run.sh` for deterministic checks. The continuity
replay adds known low cadence, short recovered gaps, growing PTS debt
and each possible terminal cut. Those tests do not launch the marker
panel, measure photons or capture a desktop.

## Separate passive video from Quest control

Lag reported after several seconds does not identify which end the person
was using. In the next authorized headset bench, run the same repeatable
scene twice with matching codec, cap, refresh, panel count and link:

1. **Passive host motion:** replay the motion on the host with Quest input
   disabled. Read host capture/encode/send, the Quest continuity records,
   and source-screen → lens latency.
2. **Quest-controlled motion:** produce the same scene changes with small,
   scripted-equivalent controller/mouse actions on the test fixture. Keep
   input-to-host response separate from host-screen → lens. A single
   recording may include a visible input trigger, the host marker, and
   the lens so those intervals share one acquisition clock. The host
   action receipt alone is not visible motion.

`MetuxaInput` describes local input queue and **completed** TLS writes.
It cannot show that the host applied the action, and an indefinitely
stalled write may produce no next report. During a suspected transport
stall correlate an independent input offer/claim observer or the host
action receipt with the recording. Do not subtract raw headset/host
timestamps, replay a real user's clicks or add an input permission to
collect this evidence.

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
