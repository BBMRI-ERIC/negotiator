---
description: Analyse a Compare Range (base..head) and publish a report to the job summary and as a Markdown artifact.

on:
  workflow_dispatch:
    inputs:
      base:
        description: Base ref (tag or branch), e.g. v3.23.0
        required: true
        type: string
      head:
        description: Head ref (tag or branch), e.g. v3.24.0 or master
        required: true
        type: string
      report:
        description: Report type
        required: true
        type: choice
        options:
          - test-plan
          - migration-notes
          - release-notes

permissions:
  contents: read
  issues: read
  pull-requests: read
  copilot-requests: write # Copilot inference billed to the org; no PAT

engine:
  id: copilot
  model: gpt-6.1-sol

concurrency:
  job-discriminator: ${{ github.run_id }}

timeout-minutes: 30
max-ai-credits: 1000

checkout:
  fetch-depth: 0

tools:
  edit:
  bash:
    - "git log:*"
    - "git diff:*"
    - "git show:*"
    - "git rev-parse:*"
    - "git grep:*"
    - "cat"
    - "head"
    - "tail"
    - "grep"
    - "ls"
    - "wc"
    - "sort"
    - "uniq"

safe-outputs:
  create-issue: false
  report-failed-jobs: false

pre-agent-steps:
  - name: Validate the Compare Range and build the Evidence Bundle
    env:
      GH_TOKEN: ${{ github.token }}
      BASE_REF: ${{ github.event.inputs.base }}
      HEAD_REF: ${{ github.event.inputs.head }}
    run: |
      .agents/skills/release-report/scripts/build-evidence-bundle.sh \
        "$BASE_REF" "$HEAD_REF" "$GITHUB_WORKSPACE/.release-range/bundle"
      mkdir -p "$GITHUB_WORKSPACE/.release-range/out"

post-steps:
  - name: Publish the report and its review log to the job summary
    if: always()
    env:
      REPORT: ${{ github.event.inputs.report }}
    run: |
      shopt -s nullglob
      file="" log=""
      for f in "$GITHUB_WORKSPACE"/.release-range/out/*.md; do
        [[ -s "$f" ]] || continue
        case "$f" in
          *.review.md) log="$f" ;;
          *) file="$f" ;;
        esac
      done
      if [[ -z "$file" ]]; then
        echo "## Release range report: no $REPORT report was written" >>"$GITHUB_STEP_SUMMARY"
        echo "::error::No $REPORT report was written to .release-range/out/."
        exit 1
      fi
      if [[ -z "$log" ]]; then
        printf '> [!WARNING]\n> **Not reviewed:** the reviewer wrote no review log.\n\n' >>"$GITHUB_STEP_SUMMARY"
      fi
      cat "$file" >>"$GITHUB_STEP_SUMMARY"
      if [[ -n "$log" ]]; then
        printf '\n<details>\n<summary>Review log</summary>\n\n' >>"$GITHUB_STEP_SUMMARY"
        cat "$log" >>"$GITHUB_STEP_SUMMARY"
        printf '\n</details>\n' >>"$GITHUB_STEP_SUMMARY"
      fi
  - name: Name the artifact by its range
    id: name
    if: always()
    env:
      BASE_REF: ${{ github.event.inputs.base }}
      HEAD_REF: ${{ github.event.inputs.head }}
      REPORT: ${{ github.event.inputs.report }}
    run: echo "name=${REPORT}-${BASE_REF//\//-}..${HEAD_REF//\//-}" >>"$GITHUB_OUTPUT"
  - name: Upload the report and its review log
    if: always()
    uses: actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9 # v7.0.2
    with:
      name: ${{ steps.name.outputs.name }}
      path: ${{ github.workspace }}/.release-range/out/*.md
      if-no-files-found: warn
      retention-days: 30
  - name: Upload the Evidence Bundle
    if: always()
    uses: actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9 # v7.0.2
    with:
      name: evidence-bundle
      path: ${{ github.workspace }}/.release-range/bundle/
      if-no-files-found: ignore
      retention-days: 30
---

# Release range report

Follow `.agents/skills/release-report/SKILL.md` with these inputs:

- base: `${{ github.event.inputs.base }}`
- head: `${{ github.event.inputs.head }}`
- report: `${{ github.event.inputs.report }}`
- bundle-dir: `.release-range/bundle/`
- out-dir: `.release-range/out/`

The skill's hand-over is a `noop` call with a one-line summary: how many PRs the report covers and how many changes the review made. If you stop before the report is saved, the `noop` line says why.
