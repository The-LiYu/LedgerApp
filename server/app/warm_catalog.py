"""One-shot precompute. Run only after verifying the fixed model is still free."""
import argparse
import asyncio
import getpass
import json
import os
import tempfile
import time
from pathlib import Path

from .ai import classify_siliconflow


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    key = getpass.getpass("SiliconFlow key (hidden): ")
    if not key.strip():
        raise SystemExit("empty credential")
    start = time.monotonic()
    try:
        catalog, usage = asyncio.run(asyncio.wait_for(classify_siliconflow(key), timeout=60))
    except Exception as exc:
        # No provider response, exception detail, headers or credentials are printed.
        detail = str(exc) if isinstance(exc, ValueError) else ""
        safe = ("provider HTTP ", "provider response too large", "provider returned unexpected model",
                "incomplete provider response", "incorrect number of labels", "invalid catalog",
                "wrong catalog version or model")
        reason = detail if any(detail.startswith(prefix) for prefix in safe) else type(exc).__name__
        raise SystemExit("catalog generation failed: " + reason) from None
    finally:
        key = None
    dst = args.output
    dst.parent.mkdir(parents=True, exist_ok=True)
    fd, temp = tempfile.mkstemp(prefix=".catalog-", dir=dst.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(catalog, f, ensure_ascii=False, sort_keys=True)
            f.flush()
            os.fsync(f.fileno())
        os.replace(temp, dst)
    finally:
        if os.path.exists(temp):
            os.unlink(temp)
    print(json.dumps({"generated": len(catalog["labels"]), "seconds": round(time.monotonic() - start, 2),
                      "usage": usage}, ensure_ascii=False))


if __name__ == "__main__":
    main()
