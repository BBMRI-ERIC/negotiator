---
name: release-report
description: Generate a release range report (e.g. a Test Plan) for base..head locally, the way the release-range-report gh-aw workflow does.
disable-model-invocation: true
argument-hint: <base> <head> [report]
---

Runs the `.github/workflows/release-range-report.md` workflow locally: same Evidence Bundle script, same prompt from the working tree, a subagent in place of the gh-aw agent. The saved report is a deliverable; the **simulation notes** beside it are a tuning aid.

## 1. Settle the inputs

- `base`, `head`: each a tag or a branch, base first (`/release-report v3.23.0 v3.24.0`).
- `report`: one of `.agents/skills/release-report/render-prompt.sh --reports`. With a single option, it is the default.
- The repo is `owner/name` from `git remote get-url origin`.

Run `git fetch origin --tags --quiet` so tags and `origin/<branch>` are current. Resolve each ref as `refs/tags/<ref>`, then `refs/remotes/origin/<ref>`, and check `git merge-base --is-ancestor <base> <head>`.

**Ask the user** whenever an input is unclear, then continue with their answer: no GitHub origin, a ref that resolves as neither tag nor branch, a reversed range (offer the swap), an unknown report type, or arguments with two plausible readings. Done when repo, both refs and the report type are each pinned to exactly one value.

## 2. Build the Evidence Bundle

Make a fresh workspace: a new directory in the session's scratchpad (or `mktemp -d`). Then:

```bash
GITHUB_REPOSITORY=<owner/name> .github/release-range-reports/build-evidence-bundle.sh \
  <base> <head> <workspace>/.release-range/bundle
```

It needs `gh` logged in and takes a few minutes (one API call per commit). On exit 1, show its message and ask the user, as in step 1. Done when `<workspace>/.release-range/bundle/README.md` exists.

## 3. Render the prompt

```bash
.agents/skills/release-report/render-prompt.sh <base> <head> <report> >"<workspace>/prompt.md"
```

It reads the workflow and the report's prompt file from the working tree, so uncommitted prompt edits are what gets run.

## 4. Generate the report

Spawn one subagent (`general-purpose`, session model: omit `model`). Its prompt is [simulate.md](simulate.md) with `<workspace>` and `<repo>` (the repository root) filled in. It returns two fenced sections, `REPORT` and `NOTES`.

Save `REPORT` to `<workspace>/.release-range/report.md` and `NOTES` to `<workspace>/.release-range/simulation-notes.md`. Done when `report.md` starts with the report's `#` heading.

## 5. Hand over

Tell the user:

- the paths of `report.md` and `simulation-notes.md`,
- the bundle counts from its README and a three-line summary of the report,
- the simulation notes that point at a prompt or bundle fix.
