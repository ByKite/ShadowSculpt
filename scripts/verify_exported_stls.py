#!/usr/bin/env python3
"""
Independent Binary STL watertight 2-manifold & Euler-characteristic verifier.
Parses raw Binary STL files exported by ShadowSculpt (e.g. pulled from PICO Emulator)
without sharing any code with shadowcore, producing an auditable Markdown report.
"""
from __future__ import annotations

import math
import struct
import sys
from collections import defaultdict, deque
from pathlib import Path


def verify_stl(path: Path) -> dict:
    raw = path.read_bytes()
    if len(raw) < 84:
        raise ValueError(f"{path.name}: shorter than 84-byte STL header ({len(raw)} B)")

    header = raw[:80].decode("ascii", errors="replace").strip()
    if header.lower().startswith("solid"):
        raise ValueError(f"{path.name}: Binary STL header must not start with 'solid'")

    (tri_count,) = struct.unpack_from("<I", raw, 80)
    expected = 84 + tri_count * 50
    if tri_count <= 0 or len(raw) != expected:
        raise ValueError(f"{path.name}: byte size mismatch ({len(raw)} vs expected {expected}, tris={tri_count})")

    verts: dict[tuple[int, int, int], int] = {}
    half_edges: dict[tuple[int, int], list[int]] = defaultdict(list)  # (lo, hi) -> [fwd_count, bwd_count]
    vert_adj: dict[int, set[int]] = defaultdict(set)

    min_x = min_y = min_z = float("inf")
    max_x = max_y = max_z = float("-inf")
    degen_tris = 0
    bad_normals = 0
    signed_vol6 = 0.0

    def vid(x: float, y: float, z: float) -> int:
        key = (round(x * 1000.0), round(y * 1000.0), round(z * 1000.0))
        idx = verts.get(key)
        if idx is None:
            idx = len(verts)
            verts[key] = idx
        return idx

    off = 84
    for t in range(tri_count):
        vals = struct.unpack_from("<12fH", raw, off)
        off += 50
        nx, ny, nz = vals[0:3]
        x0, y0, z0 = vals[3:6]
        x1, y1, z1 = vals[6:9]
        x2, y2, z2 = vals[9:12]

        if not all(math.isfinite(v) for v in vals[:12]):
            raise ValueError(f"{path.name}: non-finite float at triangle {t}")

        for vx, vy, vz in ((x0, y0, z0), (x1, y1, z1), (x2, y2, z2)):
            min_x = min(min_x, vx); max_x = max(max_x, vx)
            min_y = min(min_y, vy); max_y = max(max_y, vy)
            min_z = min(min_z, vz); max_z = max(max_z, vz)

        e1x, e1y, e1z = x1 - x0, y1 - y0, z1 - z0
        e2x, e2y, e2z = x2 - x0, y2 - y0, z2 - z0
        cx = e1y * e2z - e1z * e2y
        cy = e1z * e2x - e1x * e2z
        cz = e1x * e2y - e1y * e2x
        area2 = math.sqrt(cx * cx + cy * cy + cz * cz)
        if area2 < 1e-7:
            degen_tris += 1
        elif cx * nx + cy * ny + cz * nz <= 0.0:
            bad_normals += 1

        signed_vol6 += (
            x0 * (y1 * z2 - z1 * y2)
            + y0 * (z1 * x2 - x1 * z2)
            + z0 * (x1 * y2 - y1 * x2)
        )

        i0, i1, i2 = vid(x0, y0, z0), vid(x1, y1, z1), vid(x2, y2, z2)
        if i0 == i1 or i1 == i2 or i2 == i0:
            degen_tris += 1
            continue

        for a, b in ((i0, i1), (i1, i2), (i2, i0)):
            lo, hi = (a, b) if a < b else (b, a)
            counts = half_edges[(lo, hi)]
            if not counts:
                counts.extend([0, 0])
            if a < b:
                counts[0] += 1
            else:
                counts[1] += 1
            vert_adj[a].add(b)
            vert_adj[b].add(a)

    open_edges = 0
    non_manifold_edges = 0
    for fwd, bwd in half_edges.values():
        if fwd == 1 and bwd == 1:
            continue
        if fwd + bwd > 2:
            non_manifold_edges += 1
        else:
            open_edges += 1

    # Connected shell count on mesh vertex graph
    visited: set[int] = set()
    shells = 0
    for v in range(len(verts)):
        if v in visited:
            continue
        shells += 1
        q = deque([v])
        visited.add(v)
        while q:
            cur = q.popleft()
            for nb in vert_adj[cur]:
                if nb not in visited:
                    visited.add(nb)
                    q.append(nb)

    v_cnt = len(verts)
    e_cnt = len(half_edges)
    f_cnt = tri_count
    euler = v_cnt - e_cnt + f_cnt
    genus = (2 * shells - euler) // 2 if (2 * shells - euler) % 2 == 0 else -1
    vol_mm3 = signed_vol6 / 6.0
    vol_cm3 = vol_mm3 / 1000.0
    watertight = (
        open_edges == 0
        and non_manifold_edges == 0
        and degen_tris == 0
        and bad_normals == 0
        and shells == 1
        and vol_mm3 > 0.0
        and abs(min_z) < 0.01
    )

    return {
        "file": path.name,
        "bytes": len(raw),
        "verts": v_cnt,
        "edges": e_cnt,
        "tris": f_cnt,
        "shells": shells,
        "open_edges": open_edges,
        "non_manifold_edges": non_manifold_edges,
        "degen_tris": degen_tris,
        "bad_normals": bad_normals,
        "euler": euler,
        "genus": genus,
        "min_z_mm": round(min_z, 3),
        "dims_mm": f"{max_x - min_x:.1f} x {max_y - min_y:.1f} x {max_z - min_z:.1f}",
        "vol_cm3": round(vol_cm3, 2),
        "watertight_2manifold": watertight,
    }


def main() -> int:
    if len(sys.argv) < 3:
        print("Usage: verify_exported_stls.py <stl_dir> <report_md>", file=sys.stderr)
        return 2

    stl_dir = Path(sys.argv[1])
    report_md = Path(sys.argv[2])
    stls = sorted(stl_dir.glob("*.stl"))
    if not stls:
        print(f"No STL files found in {stl_dir}", file=sys.stderr)
        return 1

    results = [verify_stl(p) for p in stls]
    all_ok = all(r["watertight_2manifold"] for r in results)

    lines = [
        "# Independent Binary STL Topology Verification Report",
        "",
        "Parsed directly from raw `.stl` binary files pulled from `emulator-5554` (`/storage/emulated/0/Android/data/com.bykite.shadowsculpt/files/exports/stl/`) using an independent Python half-edge verifier (`scripts/verify_exported_stls.py`).",
        "",
        f"- **Overall Verdict**: **{'PASS (100% Watertight 2-Manifold)' if all_ok else 'FAIL'}** ({sum(r['watertight_2manifold'] for r in results)}/{len(results)} files passed)",
        "- **Scope Note**: Geometry & half-edge watertight topology verified independently on exported Binary STL files; physical 3D printer slicing/printing not yet performed.",
        "",
        "| STL File | Bytes | Verts / Edges / Tris | Shells | Open Edges | Non-Manifold Edges | Degen / Inverted | Euler `V-E+F` (Genus `g`) | Build-Plate `minZ` | Bounding Box (mm) | Volume (cm³) | Verdict |",
        "| :--- | ---: | :---: | ---: | ---: | ---: | :---: | :---: | ---: | :---: | ---: | :---: |",
    ]
    for r in results:
        lines.append(
            f"| `{r['file']}` | {r['bytes']:,} | {r['verts']} / {r['edges']} / {r['tris']} | {r['shells']} | "
            f"{r['open_edges']} | {r['non_manifold_edges']} | {r['degen_tris']} / {r['bad_normals']} | "
            f"`{r['euler']}` (g={r['genus']}) | {r['min_z_mm']:.3f} mm | {r['dims_mm']} | {r['vol_cm3']:.2f} | "
            f"{'**PASS**' if r['watertight_2manifold'] else '**FAIL**'} |"
        )
    report_md.parent.mkdir(parents=True, exist_ok=True)
    report_md.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"STL Topology Report written to {report_md} (all_ok={all_ok}, files={len(results)})")
    for r in results:
        print(
            f"  {r['file']}: tris={r['tris']} shells={r['shells']} open={r['open_edges']} "
            f"nm={r['non_manifold_edges']} euler={r['euler']}(g={r['genus']}) minZ={r['min_z_mm']} vol={r['vol_cm3']}cm3 ok={r['watertight_2manifold']}"
        )
    return 0 if all_ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
