## Release Notes

The reader is an **end user** of the Negotiator: a researcher, a biobank representative, or an **in-app administrator** (a user role that works in the UI). The report is a draft entry for `docs/release-information.md`: the maintainer edits it, may add media, and pastes it in. Write what a user can now do or will notice, in plain language, readable in about a minute. Everything an operator does to deploy or configure the instance belongs to the Migration Notes report and stays out of this one.

The code at the head ref is the truth. PR descriptions, issues and docs go stale; when they disagree with the code, follow the code (`git show <head-sha>:<path>`).

### Step 1: Triage every change

Go through `prs.md` row by row, then the `no PR` commits in `commits.tsv`, and give each one exactly one **kind**. Read `prs/<number>.md` first: the description, the changed files and the closing issues decide the kind. When a PR has an empty description and no closing issue, read its diff to find what a user sees.

| Kind | When |
|---|---|
| **Highlight** | A new thing a user can now do: a new workflow or capability, one you would demo or lead an announcement with. At most three per release; none is normal for a minor release. When unsure, it is an Improvement. |
| **Improvement** | A smaller change a user sees or receives: UI, wording, layout, email notifications. |
| **Bug Fix** | A fault that a user of the base release could hit. A bug introduced and fixed within this Compare Range is left out: users of the base release never saw it. |
| **Maintenance** | Dependency bumps, library swaps, and anything with a **security signal**: a Dependabot security PR, a CVE or GHSA id, or a PR or issue that describes a vulnerability. |
| **Left out** | Refactors, tests, CI, build tooling, docs-only changes, and changes only an operator sees: properties, env vars, images, migrations, API endpoints. |

Merge changes to the same user-visible behaviour into one item and cite all of them.

Step 1 is done when every row of `prs.md` and every `no PR` commit has a kind.

### Step 2: Write the items

- **Highlight:** a `###` title, then 1–3 sentences on what the user can now do and why it helps, with the key phrase in **bold**.
- **Improvement:** one line.
- **Bug Fix:** one sentence on what the user now sees or can do where the fault was, naming the screen or area where the user meets it, e.g. *"In the access form editor, Edit Access Form now saves a changed form name."*
- **Feature flags:** when a Highlight or Improvement only works with a feature flag on, describe the feature without the flag and end with *"Available where enabled by your Negotiator administrators."* A flag shows up as a new `FEATURE_FLAG_*` in `frontend/start.sh` or a `v-if` on a flag in the `.vue` files.
- **User language:** name screens, buttons and roles the way a user sees them (Requester, Representative, Collaborator, Network Manager, Administrator). Class names, endpoints and config keys stay out.
- **Citation:** end every item with a hidden comment naming its PRs and closing issues, e.g. `<!-- #1250, #1243 -->`. Cite a `no PR` commit by short SHA. Items carry no visible PR or issue links.

### Step 3: Assemble the report

The header comes from the README's **Release facts**:

- **Title:** `# Negotiator <head>`, with ` (unreleased)` added when the head ref kind is `branch`.
- **Release Date:** the month and year the GitHub release was published; when the release is `none`, the month and year of the head commit date. Written out, e.g. `October 2026`.
- **Detailed Release Notes:** the release URL exactly as Release facts gives it. When the release is `none`, leave the line out.

Use this layout:

```markdown
# Negotiator <head>

**Release Date:** <Month YYYY>  
**Full Changelog:** [<base>...<head>](https://github.com/BBMRI-ERIC/negotiator/compare/<base>...<head>)  
**Detailed Release Notes:** [GitHub release <head>](<release URL>)

## Highlights

### <Highlight title>

You can now **<key phrase>**. <Why it helps.> <!-- #n -->

## Improvements

- <one line> <!-- #n -->

## Bug Fixes

- <one sentence> <!-- #n -->

This release also includes maintenance updates.

*Thank you to all contributors who made this release possible!*
```

- Keep the two trailing spaces after the header lines: they are Markdown line breaks.
- Leave out an empty Highlights, Improvements or Bug Fixes section.
- **Maintenance line:** *"This release also includes maintenance updates."* When a Maintenance change carries a security signal, write *"This release also includes maintenance and security updates."* instead. The line names no libraries, versions, counts or vulnerability ids.

Before writing the file, check the draft:

- Every row of `prs.md` and every `no PR` commit has a kind, and every Highlight, Improvement and Bug Fix is in the report with its citation comment.
- Highlights number three or fewer, and each is a new capability rather than a tweak.
- Every line reads for an end user: no flag names, property names, endpoints, class names or operator steps.
- The Release Date and the Detailed Release Notes line match Release facts.

The report is done when all four checks hold.
