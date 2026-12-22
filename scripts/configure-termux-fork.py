#!/usr/bin/env python3
"""Apply the small, documented Termux build-property fork surface for BODIX."""
from pathlib import Path
import re
import sys

if len(sys.argv) != 2:
    raise SystemExit("usage: configure-termux-fork.py /path/to/termux-packages/scripts/properties.sh")

path = Path(sys.argv[1])
text = path.read_text()
replacements = {
    "TERMUX__NAME": '"BODIX"',
    "TERMUX_APP__PACKAGE_NAME": '"com.bodix.terminal"',
}
for name, value in replacements.items():
    pattern = rf"(?m)^{re.escape(name)}=.*$"
    text, count = re.subn(pattern, f"{name}={value}", text, count=1)
    if count != 1:
        raise SystemExit(f"Expected exactly one {name} definition in {path}, found {count}")
path.write_text(text)

# Validate the actual derived values by sourcing the upstream properties file.
import subprocess
check = subprocess.run(
    ["bash", "-c", f'source "{path}"; printf "%s\\n%s\\n%s\\n" "$TERMUX_APP__PACKAGE_NAME" "$TERMUX_APP__DATA_DIR" "$TERMUX__PREFIX"'],
    check=True, text=True, capture_output=True,
)
lines = check.stdout.strip().splitlines()
expected = [
    "com.bodix.terminal",
    "/data/data/com.bodix.terminal",
    "/data/data/com.bodix.terminal/files/usr",
]
if lines[-3:] != expected:
    raise SystemExit(f"BODIX Termux path validation failed: {lines[-3:]!r}")
print("Configured Termux package identity:")
print("  package: com.bodix.terminal")
print("  data:    /data/data/com.bodix.terminal")
print("  prefix:  /data/data/com.bodix.terminal/files/usr")
