"""Validate public API names and produce optional, version-specific first-paragraph keys."""
import base64
import hashlib
import inspect
from pathlib import Path
import re
import sys

import torch

base = Path(__file__).resolve().parents[1] / "resources" / "hoverzh"
keys = {}
seen = set()
samples = {}
for line in (base / "torch-zh.tsv").read_text(encoding="utf-8").splitlines():
    if not line or line.startswith("#"):
        continue
    api, summary = line.split("\t")
    if api in seen or not summary or summary.count(chr(96)) % 2:
        raise ValueError(api)
    seen.add(api)
    obj = torch
    for segment in api.split(".")[1:]:
        obj = getattr(obj, segment)
    if not callable(obj):
        raise TypeError(api)
    doc = inspect.cleandoc(obj.__doc__ or "")
    for block in re.split(r"\n\s*\n", doc):
        block = block.strip()
        if not block or " -> " in block or " → " in block or block.startswith(("..", ">>>", ":")):
            continue
        text = re.sub(r":(?:\w+:)?\w+:" + chr(96), "", block).replace(chr(96), "")
        text = re.sub(r"\s+", " ", text).strip()
        if len(text) < 16 or len(text) > 1500:
            continue
        digest = hashlib.sha256(text.encode("utf-8")).hexdigest()
        key = api.rsplit(".", 1)[1] + ":" + digest
        # Avoid ambiguous boilerplate shared by two methods with the same name.
        if key in keys and keys[key] != api:
            keys[key] = None
        else:
            keys[key] = api
        samples[key] = base64.b64encode(doc[:8192].encode("utf-8")).decode("ascii")
        break

lines = [f"{key}\t{value}" for key, value in sorted(keys.items()) if value]
print(f"PyTorch {torch.__version__}: {len(seen)} callable APIs, {len(lines)} doc fingerprints")
if "--write" in sys.argv:
    (base / "torch-keys.tsv").write_text("\n".join(lines) + "\n", encoding="utf-8")
if "--sample" in sys.argv:
    target = Path(sys.argv[sys.argv.index("--sample") + 1])
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("".join(f"{value}\t{samples[key]}\n"
                              for key, value in sorted(keys.items()) if value), encoding="ascii")
