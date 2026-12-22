#!/usr/bin/env python3
"""Builds app/src/main/assets/booster_boxes.json, the list of booster boxes and their pack counts.

Source: https://github.com/mtgjson/mtg-sealed-content (MIT). Run it again when new sets come out:

    git clone --depth 1 https://github.com/mtgjson/mtg-sealed-content /tmp/sealed
    pip install pyyaml
    python3 tools/build_box_catalog.py /tmp/sealed
"""
import json
import sys
from pathlib import Path

import yaml

LOADER = getattr(yaml, "CSafeLoader", yaml.SafeLoader)
OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/booster_boxes.json"


def boxes(source: Path):
    for path in sorted((source / "data/products").glob("*.yaml")):
        data = yaml.load(path.read_text(encoding="utf-8"), LOADER)
        for name, product in (data.get("products") or {}).items():
            if not product or product.get("category") != "BOOSTER_BOX":
                continue
            sealed = (product.get("contents") or {}).get("sealed") or []
            # Box toppers are a bonus on top of the boosters, so they are counted separately.
            toppers = sum(s["count"] for s in sealed if "topper" in s["name"].lower())
            packs = sum(s["count"] for s in sealed) - toppers
            if packs < 1:
                print(f"skipped, no pack count: {name}", file=sys.stderr)
                continue
            mcm_id = (product.get("identifiers") or {}).get("mcmId")
            yield {
                "name": name,
                "set": data["code"].upper(),
                "released": str(product.get("release_date") or ""),
                "packs": packs,
                "toppers": toppers,
                "mcmId": int(mcm_id) if mcm_id else None,
            }


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    result = sorted(boxes(Path(sys.argv[1])), key=lambda b: b["name"])
    result.sort(key=lambda b: b["released"], reverse=True)
    lines = ",\n".join(json.dumps(b, ensure_ascii=False) for b in result)
    OUT.write_text(f"[\n{lines}\n]\n", encoding="utf-8")
    print(f"{len(result)} boxes written to {OUT}")


if __name__ == "__main__":
    main()
