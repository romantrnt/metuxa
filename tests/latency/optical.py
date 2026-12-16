#!/usr/bin/env python3
"""Metuxa source-to-lens bench. Offline, no desktop capture or network access.

Run 'show' only on a deliberately shared physical display. Film the physical
monitor and lens together. See docs/LATENCY.md for timestamp and exposure rules.
"""
import argparse
import csv
from decimal import Decimal, InvalidOperation
from pathlib import Path

BITS = 12
MAX_ID = (1 << BITS) - 1


def marker(index: int):
    """Dark reference, 12 bits of Gray code (MSB first), parity, white reference."""
    if not 0 <= index <= MAX_ID:
        raise ValueError("Test IDs are 0..4095")
    gray = index ^ (index >> 1)
    bits = tuple((gray >> i) & 1 for i in reversed(range(BITS)))
    return (0, *bits, sum(bits) % 2, 1)


def decode(pixels):
    """An optional decoder for probes sampling cell centers in a fixed shot."""
    if len(pixels) != BITS + 3:
        raise ValueError("Expected a row of 15 luma samples")
    black, white = pixels[0], pixels[-1]
    if not all(0 <= x <= 255 for x in pixels) or white - black < 48:
        return None
    middle = (black + white) / 2
    if any(abs(x - middle) < (white - black) * 0.20 for x in pixels[1:-1]):
        return None
    bits = [int(x > middle) for x in pixels[1:-1]]
    if sum(bits) & 1:
        return None
    value = previous = 0
    for bit in bits[:-1]:
        previous ^= bit
        value = (value << 1) | previous
    return value


def show(count: int, period: int):
    import tkinter as tk
    if not 1 <= count <= MAX_ID or not 50 <= period <= 1000:
        raise ValueError("count must be 1..4095, period 50..1000 ms")
    root = tk.Tk()
    root.title("Metuxa  /  Source marker")
    root.configure(bg="#212123")
    canvas = tk.Canvas(root, width=900, height=248, bg="#212123",
                       highlightthickness=0, borderwidth=0)
    canvas.pack()
    cells = [canvas.create_rectangle(30 + i * 56, 32, 82 + i * 56, 108,
                                     outline="", fill="#111112")
             for i in range(BITS + 3)]
    label = canvas.create_text(450, 166, fill="#dedee0", font=("monospace", 58, "bold"))
    hint = canvas.create_text(450, 224, fill="#bbbbbc", font=("sans-serif", 12),
                              text="Space to start     /     Esc to close")
    started = False

    def frame(n):
        for cell, bit in zip(cells, marker(n)):
            canvas.itemconfigure(cell, fill="#dedee0" if bit else "#111112")
        canvas.itemconfigure(label, text=f"{n:04d}")
        if 0 < n < count:
            root.after(period, frame, n + 1)
        elif n == count:
            canvas.itemconfigure(hint, text="Complete     /     Esc to close")

    def start(_event):
        nonlocal started
        if not started:
            started = True
            canvas.itemconfigure(hint, text="")
            root.after(1000, frame, 1)

    frame(0)
    root.bind("<space>", start)
    root.bind("<Escape>", lambda _: root.destroy())
    root.mainloop()


def percentile(values, p):
    if not values:
        return None
    ordered = sorted(values)
    return ordered[(p * len(values) + 99) // 100 - 1]


def analyze(rows, expected):
    if not 1 <= expected <= MAX_ID:
        raise ValueError("Expected source marker count must be 1..4095")
    seen = set()
    last_source = last_lens = None
    delays = []
    lost = unreadable = 0
    for row in rows:
        if len(row) != 3:
            raise ValueError("Expected id,source_us,lens_us")
        marker_id = int(row[0])
        if marker_id != len(seen)+1 or marker_id > expected:
            raise ValueError("Provide all IDs in order, including unreadable and missed IDs")
        seen.add(marker_id)
        try:
            source = Decimal(row[1]) if row[1] else None
            lens = Decimal(row[2]) if row[2] else None
        except InvalidOperation as error:
            raise ValueError("Camera timestamps must be in microseconds") from error
        for time in [source, lens]:
            if time is not None and (not time.is_finite() or time < 0 or time > 10**16):
                raise ValueError("Invalid timestamp")
        if source is not None:
            if last_source is not None and source <= last_source:
                raise ValueError("Source timestamps must increase")
            last_source = source
        if lens is not None:
            if last_lens is not None and lens <= last_lens:
                raise ValueError("Lens timestamps must increase")
            last_lens = lens
        if source is None:
            unreadable += 1
        elif lens is None:
            lost += 1
        else:
            # Negative samples are visible evidence, not numbers to clip away.
            delays.append((lens - source) / 1000)
    if len(seen) != expected:
        raise ValueError("Provide the full observation window")
    return {"total": expected, "matched": len(delays), "source_unreadable": unreadable,
            "lens_missing": lost, "negative": sum(x < 0 for x in delays),
            **{f"p{p}_ms": percentile(delays, p) for p in (50, 95, 99)}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="mode", required=True)
    panel = sub.add_parser("show")
    panel.add_argument("--period-ms", type=int, default=100)
    panel.add_argument("--count", type=int, default=300)
    report = sub.add_parser("report")
    report.add_argument("trace", type=Path)
    report.add_argument("--count", type=int, required=True)
    args = parser.parse_args()
    if args.mode == "show":
        show(args.count, args.period_ms)
    else:
        with args.trace.open("r", newline="", encoding="utf-8-sig") as stream:
            rows = csv.reader(stream)
            if next(rows, []) != ["id", "source_us", "lens_us"]:
                raise ValueError("Expected header id,source_us,lens_us")
            result = analyze(rows, args.count)
        print(" ".join(f"{name}={value if value is not None else '-'}"
                       for name, value in result.items()))


if __name__ == "__main__":
    main()
