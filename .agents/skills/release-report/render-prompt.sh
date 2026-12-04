#!/usr/bin/env bash
# Renders the release range report prompt the way gh-aw does, from the working tree.
#
# Usage: render-prompt.sh <base> <head> <report>   prints the rendered prompt
#        render-prompt.sh --reports                prints the report types, one per line
#
# Takes the workflow body below the frontmatter, substitutes
# ${{ github.event.inputs.base|head|report }}, keeps only the
# {{#if github.event.inputs.report == '<report>'}} block of the chosen report
# and inlines its {{#runtime-import <path>}} files. Inline sub-agent blocks
# (## agent: ... ## end agent:) are left out: gh-aw extracts them from the
# prompt, and the skill runs the reviewer as its own subagent.
set -euo pipefail

ROOT=$(git rev-parse --show-toplevel)
WORKFLOW="$ROOT/.github/workflows/release-range-report.md"

# The `report` input's options in the frontmatter.
list_reports() {
  awk '
    /^---$/ { fm++; next }
    fm != 1 { next }
    /^      report:/ { in_report = 1; next }
    in_report && /^      [a-z]/ { in_report = 0 }
    in_report && /^          - / { sub(/^          - /, ""); print }
  ' "$WORKFLOW"
}

if [[ "${1:-}" == "--reports" ]]; then
  list_reports
  exit 0
fi

BASE="${1:?base ref required}"
HEAD="${2:?head ref required}"
REPORT="${3:?report type required}"

list_reports | grep -qx -- "$REPORT" \
  || { echo "Unknown report type '$REPORT'. Options: $(list_reports | paste -sd' ')" >&2; exit 1; }

awk -v base="$BASE" -v head="$HEAD" -v report="$REPORT" -v root="$ROOT" '
  /^---$/ && fm < 2 { fm++; next }
  fm < 2 { next }
  /^\{\{#if github\.event\.inputs\.report == / {
    match($0, /'\''[^'\'']*'\''/)
    keep = (substr($0, RSTART + 1, RLENGTH - 2) == report)
    in_if = 1
    next
  }
  in_if && /^\{\{\/if\}\}/ { in_if = 0; next }
  in_if && !keep { next }
  /^\{\{#runtime-import\??[ ]/ {
    path = $0
    sub(/^\{\{#runtime-import\??[ ]+/, "", path)
    sub(/[ ]*\}\}[ ]*$/, "", path)
    file = root "/" path
    while ((getline line < file) > 0) print line
    close(file)
    next
  }
  {
    gsub(/\$\{\{ github\.event\.inputs\.base \}\}/, base)
    gsub(/\$\{\{ github\.event\.inputs\.head \}\}/, head)
    gsub(/\$\{\{ github\.event\.inputs\.report \}\}/, report)
    print
  }
' "$WORKFLOW" | awk '
  /^## agent: / { skip = 1; next }
  skip && /^## end agent: / { skip = 0; next }
  !skip
'
