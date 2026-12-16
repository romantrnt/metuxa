#!/usr/bin/env python3
"""Summarize local attempt offsets. Input: only Metuxa join_us lines on stdin."""
import json
import re
import sys

STAGES = "RESOLVE CONNECT TLS HELLO READY START VIDEO UNIT OUTPUT SURFACE".split()
FORMAT = re.compile(r"join_us path=(LAN|USB|VPN|OTHER)" + "".join(
    rf" {s}=(-|[0-9]{{1,16}})" for s in STAGES))
MAX_ATTEMPTS = 65536


def summary(values):
    if not values:
        return {"n": 0}
    ordered = sorted(values)
    return {"n": len(ordered), **{f"p{p}": ordered[(p * len(ordered) - 1) // 100] for p in (50, 95, 99)}}


def analyze(lines):
    groups = {}
    for i, line in enumerate(lines, 1):
        if i > MAX_ATTEMPTS or len(line) > 512:
            raise ValueError("input limit exceeded")
        record = FORMAT.fullmatch(line.rstrip("\r\n"))
        if record is None:
            raise ValueError(f"line {i}: supply join_us fields only; no raw logcat")
        path, *offsets = record.groups()
        data = {name: int(value) for name, value in zip(STAGES, offsets) if value != "-"}
        # Signaling is sequential. The encrypted media plane is independent.
        # No cross-session deduplication: each reconnect is a separate attempt.
        for chain in (STAGES[:6], ["VIDEO", "UNIT", "OUTPUT"]):
            observed = [data[s] for s in chain if s in data]
            if observed != sorted(observed):
                raise ValueError(f"line {i}: non-monotonic observations")
        groups.setdefault(path, []).append(data)
    if not groups:
        raise ValueError("no attempts")
    result = {}
    for path, attempts in sorted(groups.items()):
        complete = sum("START" in a and "SURFACE" in a for a in attempts)
        result[path] = {
            "attempts": len(attempts), "start_and_surface": complete,
            "incomplete": len(attempts) - complete,
            "offset_us": {stage: summary([a[stage] for a in attempts if stage in a]) for stage in STAGES}
        }
    return result


def selftest():
    def sample(path, n):
        return f"join_us path={path}" + "".join(f" {s}={n}" for s in STAGES)
    trace = [sample("USB", i) for i in range(100, 0, -1)]
    trace += [sample("USB", "-"), sample("LAN", 0), sample("VPN", 17).replace("VIDEO=17", "VIDEO=12")]
    result = analyze(trace)
    assert result["USB"]["incomplete"] == 1
    assert result["USB"]["offset_us"]["SURFACE"] == {"n": 100, "p50": 50, "p95": 95, "p99": 99}
    assert result["LAN"]["offset_us"]["START"]["p95"] == 0
    assert result["VPN"]["start_and_surface"] == 1
    assert analyze([sample("LAN","-")])["LAN"]["offset_us"]["TLS"] == {"n": 0}
    for malformed in ([], ["log " + trace[0]], [trace[0] + " extra"], [sample("BAD", 0)],
                      [sample("LAN",-1)], [sample("USB", 1).replace("TLS=1", "TLS=0")]):
        try:
            analyze(malformed)
        except ValueError:
            continue
        raise AssertionError("invalid trace accepted")
    print("Join observations: per-route percentiles, sparse attempts and input guards OK")


if __name__ == "__main__":
    if sys.argv[1:] == ["--selftest"]:
        selftest()
    elif len(sys.argv) == 1:
        try:
            print(json.dumps(analyze(sys.stdin), indent=2))
        except ValueError as exc:
            sys.exit(str(exc))
    else:
        sys.exit("usage: joins.py [--selftest] <join-lines.txt")
