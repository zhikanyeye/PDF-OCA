"""Fetch the Apache-licensed Droid Sans Fallback used for editable scan text."""
from hashlib import sha256
from pathlib import Path
from urllib.request import urlopen

url = "https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-4.4_r1/data/fonts/DroidSansFallback.ttf"
digest = "05d71b179ef97b82cf1bb91cef290c600a510f77f39b4964359e3ef88378c79d"
target = Path(__file__).resolve().parents[1] / "app/src/main/assets/fonts/scan-edit.ttf"
if not target.exists() or sha256(target.read_bytes()).hexdigest() != digest:
    with urlopen(url, timeout=45) as stream:
        data = stream.read(5_000_000)
    if sha256(data).hexdigest() != digest:
        raise SystemExit("Scan font checksum mismatch")
    target.parent.mkdir(parents=True, exist_ok=True)
    temporary = target.with_suffix(".tmp")
    temporary.write_bytes(data)
    temporary.replace(target)
