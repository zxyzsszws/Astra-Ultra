"""Generate independent local Compose credentials without replacing an existing .env."""
import base64
import os
import secrets
from pathlib import Path

root = Path(__file__).resolve().parent.parent
lines = (root / ".env.example").read_text(encoding="utf-8").splitlines()
for index, line in enumerate(lines):
    if line.endswith("="):
        value = (base64.b64encode(secrets.token_bytes(32)).decode("ascii")
                 if line == "ASTRA_LLM_KEY_SECRET=" else secrets.token_hex(32))
        lines[index] += value

try:
    fd = os.open(root / ".env", os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
except FileExistsError:
    raise SystemExit("Existing .env left unchanged.")
with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as output:
    output.write("\n".join(lines) + "\n")
