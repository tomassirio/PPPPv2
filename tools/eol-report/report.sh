#!/usr/bin/env bash
# The End of Life Report, from prod's Redis to out/report.pdf. See README.md for what has to be running first.
set -euo pipefail
cd "$(dirname "$0")"
[ -d .venv ] || { python3 -m venv .venv && .venv/bin/pip install -q -r requirements.txt && .venv/bin/playwright install chromium; }
PY=".venv/bin/python -I"
$PY dump.py
$PY art.py
$PY analyze.py
$PY build.py
$PY render.py
