"""Check bird_fish STL shadows under ideal axial point lights. No slicer or printer simulation."""
from pathlib import Path
import math
import re
import struct
import sys

if len(sys.argv) != 2:
    raise SystemExit("Usage: python scripts/verify_point_light.py <bird_fish.stl>")
stl = Path(sys.argv[1]).read_bytes()
if len(stl) < 84 or b"bird_fish" not in stl[:80]:
    raise SystemExit("Expected a ShadowSculpt bird_fish binary STL")
count, = struct.unpack_from("<I", stl, 80)
assert len(stl) == 84 + count * 50 and count > 0
faces = [struct.unpack_from("<9f", stl, 96 + 50*i) for i in range(count)]
# The 18 active rows of this exhibit occupy 60 mm. STL uses (X, -Z, Y - minY).
polished = b"polished=true" in stl[:80]
mm_match = re.search(rb"(\d+)mm", stl[:80])
mm = int(mm_match[1]) if mm_match else 80
height = max(max(face[2::3]) for face in faces)
assert abs(height - mm * 18/24) < (mm * 0.4/24 if polished else 0.01)
print(f"polished={polished} mm={mm} height={height:.2f}")
root = Path(__file__).resolve().parents[1]
catalog = (root / "app/src/main/java/com/bykite/shadowsculpt/shadowcore/PresetCatalog.kt").read_text("utf8")
samples = 12
scale = 24 * samples / mm

def raster(wall, distance):
    pixels = set()
    for face in faces:
        tri = []
        for x,y,z in zip(face[::3], face[1::3], face[2::3]):
            u, depth = (x, -y) if wall == "BIRD" else (-y, -x)
            k = scale / (1 - depth / distance)
            tri.append((k*u, k*(z-mm*9/24)))
        (a,b),(c,d),(e,f) = tri
        area = (c-a)*(f-b) - (d-b)*(e-a)
        if abs(area) < 1e-6:
            continue
        for i in range(math.floor(min(a,c,e)), math.ceil(max(a,c,e))):
            for j in range(math.floor(min(b,d,f)), math.ceil(max(b,d,f))):
                x, y = i+0.5-a, j+0.5-b
                s = (x*(f-b) - y*(e-a))/area
                t = ((c-a)*y - (d-b)*x)/area
                if s >= -1e-6 and t >= -1e-6 and s+t <= 1.000001:
                    pixels.add((i,j))
    return pixels

for wall in ("BIRD","FISH"):
    mask = re.findall(r'"([.#]{24})"',catalog.split(wall+"_ASCII = listOf(",1)[1].split(")",1)[0])
    assert len(mask)==24
    target = {(x*samples+i, y*samples+j) for y,row in enumerate(reversed(mask),-12)
              for x,ch in enumerate(row,-12) if ch=="#" for i in range(samples) for j in range(samples)}
    for dist in (math.inf, 250, 500, 1000, 1500, 2000):
        shadow = raster(wall, dist)
        if math.isinf(dist):
            if polished:
                assert len(target & shadow)/len(target | shadow) > 0.90
            else:
                assert shadow == target, (wall,len(shadow ^ target))
        print(f"{wall} distance_mm={dist} iou={len(target & shadow)/len(target | shadow):.4f}")
