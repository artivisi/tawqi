#!/bin/sh
# Renders every docs/manual/diagram/*.mmd to an SVG next to it. The SVG files are committed;
# the manual build only copies them. Needs Mermaid CLI (mmdc) and a Chrome or Chromium binary:
#   MERMAID_CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" ./render.sh
set -eu
: "${MERMAID_CHROME:?set MERMAID_CHROME to a Chrome or Chromium executable}"
command -v mmdc >/dev/null || { echo "mmdc (Mermaid CLI) not found" >&2; exit 1; }
dir=$(cd "$(dirname "$0")" && pwd)
config=$(mktemp)
trap 'rm -f "$config"' EXIT
printf '{"executablePath": "%s", "headless": "new"}\n' "$MERMAID_CHROME" > "$config"
for src in "$dir"/*.mmd; do
    mmdc -q -p "$config" -c "$dir/mermaid.json" -b white -i "$src" -o "${src%.mmd}.svg"
done
