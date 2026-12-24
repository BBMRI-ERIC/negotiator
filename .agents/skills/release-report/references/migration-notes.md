## Migration Notes

The reader is the **operator** who upgrades a running Negotiator instance from base to head: they set properties and env vars, deploy the backend and frontend images, and act in the admin UI. They want to know what breaks unless they act, and exactly what to do. Write in sysadmin wording: keys, values, files, UI paths. Leave out feature descriptions; those belong in the Release Notes.

### Certainty

A claim is **diff-backed** when a line in a bundle diff, or in `git diff <base-sha>..<head-sha>`, shows it. Breaking and Manual steps hold diff-backed items only. Database migrations and Deployment may also hold items known only from PR or issue text; end each such line with `⚠ from PR text, not in the diff`. The code at the head ref beats PR descriptions, issues and docs when they disagree.

### Step 1: Collect the facts

Work through each source and note every change it shows. The README's **Admin UI facts** and **Config usage facts** are flags pointing into the diffs: open the diff behind each one and read what actually changed.

| Source | Look for |
|---|---|
| `diffs/application-config.diff` | Keys added, removed or renamed, and changed defaults. Only `application.yaml` and `application-prod.yaml` count: production runs those two (`spring.profiles.default: prod`). Changes to other profiles are dev and test only. |
| `diffs/configuration-properties.diff`, **Config usage facts** | Keys and profiles read in Java: `@Value("${key:default}")` (no `:` means no default), `@Profile`, `@ConditionalOnProperty`, `@Scheduled`. A key read in Java but absent from the yaml is still a key the operator can set. |
| `diffs/runtime.diff` | Frontend flags and their defaults (`frontend/start.sh` holds the only default of each `FEATURE_FLAG_*`; `featureFlags.js` names the placeholder it reads). The image contract (`Dockerfile`s, `nginx.conf`): port, UID, volumes, healthcheck path, required env. Dependencies removed from `backend/pom.xml`. |
| `diffs/auth.diff` | Changes the identity provider must match: token claims, audience, scopes, redirect URIs, introspection. |
| `diffs/migrations.diff` | Every new migration file, and what it does to existing rows. |
| `diffs/templates.diff`, **Admin UI facts** | What changed in each default template; template variables (`variables.put("…")` in `EmailContextBuilder` / `PdfContextBuilder`) removed or renamed; each `ui_parameter` statement in the listed migrations. |

Then read `prs.md` and the `prs/<number>.md` files of PRs that touch these areas, for the reason behind each change and for anything the diffs don't show: a library swap that changes how mounted templates or a mounted logback config behave, a new database requirement.

Step 1 is done when every source above has been read and every flag in Admin UI facts and Config usage facts has been traced to its diff.

### Step 2: Sort each change

A change is **breaking** when the upgrade fails, or behaviour changes, unless the operator acts:

- A property or env var (backend or frontend) is removed or renamed.
- A new key has no default.
- Any default changes, including a frontend flag default in `frontend/start.sh`. A changed `logging.level.*` default changes only the log output: list it in the Service configuration `Info:` line.
- The image contract changes: port, UID, volumes, healthcheck path, required env.
- A library is removed that operator config may reference, e.g. a logback appender used in a mounted logback config.
- A new database requirement: a Postgres extension or a minimum version.
- A template variable is removed or renamed: customised templates that use it break.
- An unguarded `ui_parameter` `UPDATE` overwrites stored values.

Each change then goes to its section:

**Manual steps → Service configuration.** One item per action:

- Removed or renamed key: the old name, the new name.
- New key with no default: what to set it to.
- Changed default: old → new, and the property or env var that keeps the old value.
- Backend and frontend flags that only work together: name both and say they must be set as a pair.
- Identity provider side: the claim, audience, scope or redirect URI to configure there.

New optional keys and opt-in profiles with safe defaults need no action: list them in one `Info:` line after the items.

**Manual steps → In the application UI.** One item per action, written as what changed · where to act · what to do if customised. Take menu and section labels from `frontend/src/views/AdminSettingsPage.vue` and `frontend/src/components/AdminSettingsUiConfiguration.vue` at the head SHA.

- **Changed default template** (`EMAIL`, `EMAIL_FOOTER`, `LOGO`, `PDF_NEGOTIATION_SUMMARY`): at startup the instance replaces every template that was never customised with the new default, so only customised copies need action. Summarise what changed in the template, then: "Reset Template discards your edits. If you customised *NAME*, click **Reset Template**. To keep your edits, merge the change by hand."
- **Removed or renamed template variable:** name it: "Customised templates using `${x}` will break; replace it with …". This is breaking.
- **`ui_parameter` migration** (Admin Settings → UI Configuration → *section*, e.g. Login page Settings), by statement:
  - `INSERT`: "New setting, default *Y*. Review it."
  - `UPDATE … WHERE … AND value = '<old>'` (guarded): "The default changed from A to B. The migration updated the value if you kept the old default. If you customised the value, decide if you adopt B."
  - `UPDATE` without a value guard: "**The migration overwrote your value with B.** Re-apply your customisation." This is breaking.
  - `DELETE`: one `Info:` line, no action.

When Admin UI facts lists no changed template, no changed context builder and no `ui_parameter` migration, this subgroup is empty.

**Database migrations.** One line per new migration file: its version, and what it does to existing data in operator terms: adds, rewrites or deletes rows, and which. Operators take backups and the project has no database rollback, so the line stops there.

**Deployment.** Only what the operator owns:

- The image contract.
- Operator-supplied files: a mounted logback config, templates mounted in `/app/config/templates` (e.g. a new PDF engine renders them differently).
- Database requirements.

Plain Java, Node, Yarn and base-image bumps, and library swaps that don't touch operator files, belong to other reports.

REST API and webhook changes, and drift between docs and config, are outside this report.

Every Manual steps item ends with an evidence line: `Evidence: <file> (<PR link>)`, e.g. `Evidence: frontend/start.sh ([#1309](https://github.com/BBMRI-ERIC/negotiator/pull/1309))`. Cite a `no PR` commit by short SHA.

Step 2 is done when every change noted in step 1 sits in exactly one section or has been judged as needing no operator action.

### Step 3: Assemble the report

Use this layout:

```markdown
# Migration Notes: `<base>..<head>`

Breaking: N · Manual steps: N (x config, y UI) · Migrations: N

## Breaking

- <one line: what breaks> → [<target heading>](#<anchor>)

## Manual steps

### Service configuration

- **<key or flag>**: <what to do>.
  Evidence: <file> (<PR link>)

Info: <new optional keys and opt-in profiles, comma-separated>

### In the application UI

- **<template or setting>**: <what changed>. Open <menu path>. <What to do if customised>.
  Evidence: <file> (<PR link>)

## Database migrations

- `V<n>`: <what it does to existing data> (<PR link>)

## Deployment

- <change and what the operator does> (<PR link>)
```

- **Breaking** is an index: each item is one line linking to the manual step or section that holds the detail. The detail lives there only.
- Leave out empty sections and subgroups, and their counts in the verdict line. When every section is empty, the whole report is the heading followed by "No action needed."

Before writing the file, check the draft:

- Every Breaking item links to a heading that exists in the report.
- Every Breaking and Manual steps item is diff-backed and has its evidence line.
- Every new migration file in `diffs/migrations.diff` has exactly one line under Database migrations.
- Every changed default, removed key and change that matches a breaking case above is listed as breaking.

The report is done when all four checks hold.
