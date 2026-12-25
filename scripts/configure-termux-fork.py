#!/usr/bin/env python3
"""Apply BODIX identity overrides to upstream Termux build properties."""
from pathlib import Path
import re
import subprocess
import sys

if len(sys.argv) != 2:
    raise SystemExit("usage: configure-termux-fork.py /path/to/termux-packages/scripts/properties.sh")

path = Path(sys.argv[1])
text = path.read_text()


def replace_property(source: str, name: str, value: str) -> str:
    # Accept plain assignments and optional export/readonly/declare prefixes,
    # while allowing whitespace differences in upstream properties.sh.
    pattern = re.compile(
        rf"(?m)^(?P<prefix>[ \t]*(?:(?:export|readonly)\s+|declare\s+-x\s+)*)"
        rf"{re.escape(name)}\s*=.*$"
    )
    matches = list(pattern.finditer(source))
    if len(matches) != 1:
        lines = source.splitlines()
        candidates = [
            f"  {index + 1}: {line}"
            for index, line in enumerate(lines)
            if name in line
        ]
        nearby = "\n".join(candidates[:12]) or "  (no lines containing the variable name)"
        raise SystemExit(
            f"Expected exactly one active {name} definition in {path}, found {len(matches)}. "
            f"Nearby matching lines:\n{nearby}"
        )
    match = matches[0]
    replacement = f"{match.group('prefix')}{name}={value}"
    return source[:match.start()] + replacement + source[match.end():]


replacements = {
    "TERMUX__NAME": '"BODIX"',
    "TERMUX_APP__PACKAGE_NAME": '"com.bodix.terminal"',
}
for name, value in replacements.items():
    text = replace_property(text, name, value)

path.write_text(text)

# Validate the derived paths by sourcing the modified upstream properties.
check = subprocess.run(
    [
        "bash", "-c",
        f'source "{path}"; printf "%s\\n%s\\n%s\\n" '
        '"$TERMUX_APP__PACKAGE_NAME" "$TERMUX_APP__DATA_DIR" "$TERMUX__PREFIX"',
    ],
    check=True,
    text=True,
    capture_output=True,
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
