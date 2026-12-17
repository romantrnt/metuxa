# Media ownership regression tests

Run `JAVA_HOME=/path/to/jdk17 bash tests/run-media-lifecycle-tests.sh` from the
Quest directory. The script compiles the actual production video/audio decoder,
codec lifecycle and monitor ownership gate against small, local Android fakes.
Outputs are isolated under a temporary directory and removed on exit.

The fake codec and AudioTrack enforce a single owning thread and reject work
after release. Latches inject blocked configuration, recovery and PCM writes.
Tests cover duplicate/interrupted release, pending recovery, late callbacks,
partial initialization, release on the callback thread, audio input ownership,
and waiting/cancelled monitor replacements.

Teardown deliberately waits on the background session worker until serialized
codec cleanup completes. Activity stop never joins that worker. A truly wedged
native codec can therefore keep the replacement waiting, rather than being
unsafely reused after a timeout.

Socket shutdown regressions also verify that TLS close runs off the requesting
thread, repeated stop closes once, background cleanup waits for completion, and
interruption/IOException do not lose the completion barrier. The UI suite calls
the actual StreamSession.stop() path with a blocked close to prevent regressions
of Android's NetworkOnMainThreadException during Activity recreation.

### FIFO codec-input wake regression

`LooperWakeProbe` supplies free codec input buffers and uses a modeled input
clock for 60 seconds of repeated traffic. The adverse control queues a later
codec callback after the first arrival and adds another video unit before
the owner runs either task. A later arrival must not send the oldest drain
wake to the back of the queue, causing avoidable expiry and PLI. The separate
uncontended, real-expiry, timely-index, recovery and close controls still
apply. The model tests ordering, not Quest CPU or Wi-Fi speed.

The harness expects the fix (`LooperWakeProbe true`). For baseline numbers,
apply the test companion alone to v0.5.2 and pass `false` to that JVM entry
point. The captured baseline is 0/60 timely under the modeled backlog, the
fixed result 60/60, with both uncontended controls 60/60. Do not use these
counts as a physical performance claim.
