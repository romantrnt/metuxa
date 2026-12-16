from decimal import Decimal
from optical import analyze, decode, marker

for i in range(4096):
    cells = [10 + 220 * b for b in marker(i)]
    assert decode(cells) == i
    cells[1] = 240 - cells[1]
    assert decode(cells) is None
    cells[1] = 120
    assert decode(cells) is None
assert decode([25] * 15) is None
trace = [(str(i), str(i*100000), str(i*100000 + i*1000)) for i in range(1, 101)]
values = analyze(trace, 100)
assert [values[f"p{n}_ms"] for n in (50,95,99)] == [50,95,99]
values = analyze([("1","0.25","1000.50"), ("2","2000",""), ("3","","4000"),
                  ("4", "7000", "6000")], 4)
assert values == {"total":4, "matched":2, "source_unreadable":1, "lens_missing":1,
                  "negative":1, "p50_ms":-1, "p95_ms":Decimal("1.00025"),
                  "p99_ms":Decimal("1.00025")}
for rows in ([("1","0","10")], [("1","0","10"),("1","1","11")],
             [("1","0","10"),("2","1","nan")], [("1","0","10"),("2","1","9")],
             [("2","0","10"),("3","1","11")], [("1","0","10"),("2","0","11")]):
    try:
        analyze(rows, 2)
    except ValueError:
        continue
    raise AssertionError("invalid observations accepted")
print("Optical ID round-trip: 4096 codes, parity, missing events and timing checks passed")
