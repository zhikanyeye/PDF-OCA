"""Fetch and verify the official PP-OCRv6 Tiny models at build time."""
from pathlib import Path
import hashlib
import io
import json
import tarfile
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "ocr-engine" / "MODELS.json"
ASSETS = ROOT / "ocr-engine" / "src" / "main" / "assets" / "models"
BASE_URL = "https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model/paddle3.0.0/"


def valid_file(path, expected):
    return path.is_file() and path.stat().st_size == expected["bytes"] and hashlib.sha256(path.read_bytes()).hexdigest() == expected["sha256"]


def prepare():
    manifest = json.loads(MANIFEST.read_text())
    for stage in ("det", "rec"):
        expected = {name: metadata for name, metadata in manifest["files"].items() if name.startswith(stage + "/")}
        if all(valid_file(ASSETS / name, metadata) for name, metadata in expected.items()):
            print(f"PP-OCRv6 Tiny {stage}: verified")
            continue
        url = BASE_URL + f"PP-OCRv6_tiny_{stage}_onnx_infer.tar"
        for attempt in range(3):
            try:
                with urllib.request.urlopen(url, timeout=120) as response:
                    payload = response.read()
                break
            except (OSError, TimeoutError):
                if attempt == 2:
                    raise
                time.sleep(2)
        with tarfile.open(fileobj=io.BytesIO(payload), mode="r:*") as archive:
            for name, metadata in expected.items():
                target = ASSETS / name
                member_name = f"PP-OCRv6_tiny_{stage}_onnx_infer/{target.name}"
                member = archive.getmember(member_name)
                if not member.isfile():
                    raise ValueError(f"Unexpected model archive member {member_name}")
                data = archive.extractfile(member).read()
                if len(data) != metadata["bytes"] or hashlib.sha256(data).hexdigest() != metadata["sha256"]:
                    raise ValueError(f"Model checksum mismatch for {name}")
                target.parent.mkdir(parents=True, exist_ok=True)
                temporary = target.with_suffix(target.suffix + ".download")
                temporary.write_bytes(data)
                temporary.replace(target)
        print(f"PP-OCRv6 Tiny {stage}: downloaded and verified")


if __name__ == "__main__":
    prepare()
