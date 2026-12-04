## Test Plan

The reader is a manual tester on a staging deployment of the head ref. They want a short, usable test plan they can work through in one sitting: concrete clicks and things to look for. Every line earns its place by telling the tester something to do.

### Step 1: Triage every change

Go through `prs.md` row by row, then the `no PR` commits in `commits.tsv`, and give each one exactly one **weight**. Read `prs/<number>.md` first: the description, the changed files, the closing issues and the commits decide the weight. When a PR has an empty description and no closing issue, read its diff (`git diff <base-sha>..<head-sha> -- <changed files>`) to find what a user sees.

| Weight | When | Goes to |
|---|---|---|
| **Scenario** | The change adds or alters behaviour a user can see and needs several steps to reach or check: a new feature, a changed workflow, a bug fix with reproduce steps. | Its feature-area section, as a scenario. |
| **Smoke line** | The behaviour change is visible but one look confirms it: a label, an icon, a layout tweak, a new column. | Its feature-area section, as a one-line check. |
| **Regression** | Behaviour stays the same on purpose, but the change puts an area at risk: a library swap, a major version bump, a rewrite of shared code (PDF generation, the frontend build, authentication, email). | The Regression section. |
| **Not covered** | Nothing for a tester to see: refactors, test-only, CI, docs, and minor or patch dependency bumps. | The Not covered counts. |

Bot PRs (`yes` in the Bot column) are routine bumps unless their file shows otherwise: a major version, a library swap, a closing issue, or `yes, human-modified`. Weigh those like any other PR.

Merge changes to the same behaviour into one scenario and cite all of them. Cite `no PR` commits by short SHA.

Step 1 is done when every row of `prs.md` and every `no PR` commit has a weight.

### Step 2: Write the lines

Write each scenario as a short run of instructions, one per sentence:

> Log in as **<role>**. Go to **<screen>**. <One action per sentence.> Make sure that <result>.

A smoke line is one action and one check: "Open the channel dropdown of a negotiation. Make sure that it shows **Request-wide**."

- **Roles** use the Negotiator's names: Requester, Representative, Collaborator, Network Manager, Administrator.
- **The code at the head ref is the truth.** PR descriptions, issues and docs go stale; when they disagree with the code, follow the code. Take button labels, screen names and who sees a control from the `.vue` files at the head SHA (`git show <head-sha>:<path>`: button text, `v-if` conditions, routes).
- **Bug fixes** take their steps from the closing issue: *How to reproduce* becomes the steps, *What should happen* becomes the "Make sure that" check.
- **Features** take their steps from the closing issue's acceptance criteria and the PR description, checked against the code.
- **Inferred steps:** when the evidence leaves the path open, write your best guess and end the scenario or smoke line with `⚠ steps inferred`.
- **Citations:** end each line with its PRs and closing issues as links, e.g. `([#1309](https://github.com/BBMRI-ERIC/negotiator/pull/1309), closes [#1201](https://github.com/BBMRI-ERIC/negotiator/issues/1201))`.
- **Regression lines** name the area, an action that runs the changed code path, and why it is at risk, e.g. "PDF export: Export a negotiation with a DOCX attachment as PDF. Make sure that the attachment shows with its layout. The project replaced the PDF library ([#1222](…))." Uploading a file doesn't exercise a converter; exporting it does.
- **Set-up:** collect every feature flag, Spring profile and data prerequisite the lines need (an API token, a webhook receiver, more than N resources). Give flags by their exact names and defaults, read at the head SHA from `frontend/src/config/featureFlags.js`, `frontend/start.sh`, `backend/src/main/resources/application.yaml` and `diffs/application-config.diff`. A scenario that needs one names it briefly ("with the collaborators flag on").

Write only the steps a tester needs to reach the change and check it. A tester reads the whole plan; brevity is what makes that happen.

### Step 3: Assemble the report

Use this layout:

```markdown
# Test Plan: `<base>..<head>`

<one or two sentences: how many scenarios, smoke lines and regression checks, and the staging build to test>

## Set-up

- `<FLAG_OR_PROPERTY>` (default `<value>`): <set it to what, for which scenarios by title>
- <data or tooling prerequisite>

## <Feature area>

- **<Scenario title>.** Log in as … Go to … Make sure that … (<citations>)
- <Action>. Make sure that … (<citations>)

## Regression

- <Area>: <action>. <Why at risk> (<citations>)

## Not covered

<PR counts per kind, e.g. "12 dependency bumps, 4 refactors, 3 CI changes, 2 test-only, 1 docs">

<commits without a PR, by short SHA and kind, e.g. "`9f7edc407b` (CI)">
```

- **Feature areas** are the parts of the product a tester navigates to: Negotiations, Access Forms, Requests, Administration, Governance, Notifications, Webhooks, and so on. Use the areas the range actually touches, ordered by how many scenarios they hold.
- Inside an area, scenarios come before smoke lines.
- Leave out sections that end up empty, apart from Not covered.

Before writing the file, check the draft:

- Every PR in `prs.md` and every `no PR` commit appears in exactly one place: cited by a line, or counted under Not covered. The cited PRs plus the Not covered PR counts equal the rows in `prs.md`.
- Every scenario and smoke line is a run of imperative sentences with at least one "Make sure that" check.
- Every flag a line relies on is listed under Set-up.

The report is done when all three checks hold.
