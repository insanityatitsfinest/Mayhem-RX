"""Reads the recorder's files with the dashboard's own captures.py, on a copy (quality() writes into the side file).
python3 read_with_dashboard.py <dashboard folder> <folder of recordings>"""
import json, shutil, sys, tempfile
from pathlib import Path

sys.path.insert(0, sys.argv[1])
import captures

with tempfile.TemporaryDirectory() as t:
    for f in Path(sys.argv[2]).iterdir():
        shutil.copy(f, t)
    for p in sorted(Path(t).glob("*.cs8"), key=lambda p: p.name.split("_")[-2]):
        assert captures.told(p), p.name
        q = captures.quality(p, 2_000_000)
        print(p.name, json.dumps({k: q[k] for k in ("secs", "lost", "near", "whole", "lost_at", "started", "mhz", "board", "gain", "ended")}))
        print("  kept():", captures.kept(p, 2_000_000))
