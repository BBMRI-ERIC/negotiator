---
name: release-report
description: Generate a release range report (e.g. a Test Plan) for base..head locally, the way the release-range-report gh-aw workflow does.
disable-model-invocation: true
argument-hint: <base> <head> [report]
---

Runs the task of the `.github/workflows/release-range-report.md` workflow locally: the same Evidence Bundle script and the same prompt, read from the working tree, handed to a subagent.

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

Spawn one subagent (`general-purpose`, session model: omit `model`) with this prompt, `<workspace>` and `<repo>` (the repository root) filled in:

```text
Read the task in <workspace>/prompt.md and carry it out. It was written for a GitHub Actions run; here it runs on a local machine, which differs in three ways:
- .release-range/ is <workspace>/.release-range/.
- The repository is <repo>; run git as `git -C <repo> …`.
- Your reply is the output: in place of writing .release-range/report.md and calling `noop`, reply with the full report, starting at its `#` heading, and nothing else.
```

Save the subagent's reply with `Write` as `<workspace>/<report>-<base>..<head>.md`, each `/` in a ref replaced by `-` (e.g. `release-notes-v3.24.2..v3.25.0-rc4.md`). Done when that file exists and starts with the report's `#` heading.

## 5. Hand over

Tell the user:

- the path of the saved report,
- the bundle counts from its README and a three-line summary of the report.
