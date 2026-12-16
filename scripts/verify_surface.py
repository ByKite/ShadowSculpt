"""Compare genuine facet breaks on two sets of exported binary STL files, independent of shading."""
import math
from pathlib import Path
import struct
import sys


def changes(path):
    data = path.read_bytes()
    count, = struct.unpack_from("<I", data, 80)
    assert count > 0 and len(data) == 84 + count*50
    edges = {}
    sharp = total = squared = 0.0
    for tri in struct.iter_unpack("<12fH", data[84:]):
        a, b, c = tri[3:6], tri[6:9], tri[9:12]
        u = [x-y for x, y in zip(b, a)]
        v = [x-y for x, y in zip(c, a)]
        n = [u[i-2]*v[i-1] - u[i-1]*v[i-2] for i in range(3)]
        length = math.hypot(*n)
        assert length > 0
        n = tuple(x/length for x in n)
        for x, y in ((a, b), (b, c), (c, a)):
            other = edges.pop((y, x), None)
            if other is None:
                assert (x, y) not in edges
                edges[x, y] = n
            else:
                cosine = sum(x*y for x, y in zip(n, other))
                angle = math.degrees(math.acos(min(1, max(-1, cosine))))
                w = math.dist(x, y)
                total += w
                squared += w * angle**2
                if angle >= 45:
                    sharp += w
    assert not edges and total > 0
    return math.sqrt(squared/total), sharp*100/total


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("Usage: verify_surface.py baseline_dir candidate_dir")
    baseline, candidate = map(Path, sys.argv[1:])
    files = sorted(baseline.glob("*.stl"))
    assert files
    print("model  rms_before_deg  rms_after_deg  >=45_before_pct  >=45_after_pct")
    for file in files:
        a, b = changes(file)
        c, d = changes(candidate/file.name)
        print(f"{file.stem} {a:.3f} {c:.3f} {b:.3f} {d:.3f}")
