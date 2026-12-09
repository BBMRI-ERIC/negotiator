#!/usr/bin/env bash
# Builds the Evidence Bundle for a Compare Range (base..head).
#
# Usage: build-evidence-bundle.sh <base-ref> <head-ref> <out-dir>
#   <base-ref>, <head-ref>: a tag or a branch name (resolved as origin/<branch>).
# Needs: a full-history checkout, gh (authenticated via GH_TOKEN), jq.
# Env:   GITHUB_REPOSITORY (owner/name), GITHUB_STEP_SUMMARY (optional).
#
# Fails before any AI cost when a ref is unknown, base is not an ancestor of
# head, or the range is empty.
set -euo pipefail

BASE_INPUT="${1:?base ref required}"
HEAD_INPUT="${2:?head ref required}"
OUT="${3:?output dir required}"
REPO="${GITHUB_REPOSITORY:?GITHUB_REPOSITORY required}"
OWNER="${REPO%%/*}"
NAME="${REPO##*/}"

fail() {
  echo "::error::$1" >&2
  if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
    printf '## Release range report: invalid Compare Range\n\n%s\n' "$1" >>"$GITHUB_STEP_SUMMARY"
  fi
  exit 1
}

# Resolve a tag first, then a remote branch. Prints the commit SHA.
resolve_ref() {
  local ref="$1"
  git check-ref-format --allow-onelevel "$ref" >/dev/null 2>&1 \
    || fail "\`$ref\` is not a valid tag or branch name."
  local sha
  for candidate in "refs/tags/$ref" "refs/remotes/origin/$ref"; do
    if sha=$(git rev-parse --verify --quiet "$candidate^{commit}"); then
      echo "$sha"
      return
    fi
  done
  fail "\`$ref\` is neither a tag nor a branch of $REPO."
}

BASE_SHA=$(resolve_ref "$BASE_INPUT")
HEAD_SHA=$(resolve_ref "$HEAD_INPUT")
# resolve_ref tries tags first, so head is a tag exactly when this resolves.
HEAD_KIND="branch"
git rev-parse --verify --quiet "refs/tags/$HEAD_INPUT^{commit}" >/dev/null && HEAD_KIND="tag"

git merge-base --is-ancestor "$BASE_SHA" "$HEAD_SHA" \
  || fail "\`$BASE_INPUT\` is not an ancestor of \`$HEAD_INPUT\`. Swap them or pick refs on the same line of history."

COMMIT_COUNT=$(git rev-list --count "$BASE_SHA..$HEAD_SHA")
[[ "$COMMIT_COUNT" -gt 0 ]] || fail "\`$BASE_INPUT..$HEAD_INPUT\` contains no commits."

RANGE="$BASE_SHA..$HEAD_SHA"
mkdir -p "$OUT/prs" "$OUT/diffs"

# --- Commits and their PRs -------------------------------------------------
# commits.tsv: sha, date, author, pr (or "no PR"), subject
#
# GitHub links a commit to every PR whose branch contained it, including PRs
# merged after the head ref existed (a commit pushed straight to master can
# later ride along in another PR). Only PRs merged before the head commit
# (plus a little clock slack) count.
MERGED_BY=$(($(git log -1 --format=%ct "$HEAD_SHA") + 120))
printf 'sha\tdate\tauthor\tpr\tsubject\n' >"$OUT/commits.tsv"
declare -A PR_SEEN=() PR_HUMAN_COMMIT=()
PR_ORDER=()
while IFS=$'\t' read -r sha date author subject; do
  pr=$(gh api "repos/$REPO/commits/$sha/pulls" | jq -r --argjson by "$MERGED_BY" '
    [.[] | select(.merged_at != null and (.merged_at | fromdateiso8601) <= $by)]
    | sort_by(.merged_at) | .[0].number // empty')
  pr_col="no PR"
  [[ -n "$pr" ]] && pr_col="#$pr"
  printf '%s\t%s\t%s\t%s\t%s\n' "${sha:0:10}" "$date" "$author" "$pr_col" "$subject" >>"$OUT/commits.tsv"
  if [[ -n "$pr" && -z "${PR_SEEN[$pr]:-}" ]]; then
    PR_SEEN[$pr]=1
    PR_ORDER+=("$pr")
  fi
  if [[ -n "$pr" && ! "$author" =~ \[bot\]$ ]]; then
    PR_HUMAN_COMMIT[$pr]=1
  fi
done < <(git log --reverse --format='%H%x09%as%x09%an%x09%s' "$RANGE")

# --- PR details with closing issues (one hop) ------------------------------
# shellcheck disable=SC2016 # GraphQL variables, not shell expansions
PR_QUERY='query($owner:String!,$name:String!,$number:Int!){
  repository(owner:$owner,name:$name){
    pullRequest(number:$number){
      number title url body mergedAt
      author{login __typename}
      labels(first:20){nodes{name}}
      files(first:100){totalCount nodes{path additions deletions}}
      closingIssuesReferences(first:10){nodes{
        number title url body
        labels(first:20){nodes{name}}
      }}
    }
  }
}'

printf '| PR | Title | Author | Bot | Closing issues |\n|---|---|---|---|---|\n' >"$OUT/prs.md"
BOT_COUNT=0
BOT_HUMAN_COUNT=0
for pr in "${PR_ORDER[@]}"; do
  json=$(gh api graphql -f query="$PR_QUERY" -F owner="$OWNER" -F name="$NAME" -F number="$pr" \
    --jq '.data.repository.pullRequest')
  is_bot=$(jq -r '(.author.__typename == "Bot") or (.author.login // "" | test("\\[bot\\]$|^dependabot$|^renovate$"))' <<<"$json")
  bot="no"
  if [[ "$is_bot" == "true" ]]; then
    BOT_COUNT=$((BOT_COUNT + 1))
    bot="yes"
    if [[ -n "${PR_HUMAN_COMMIT[$pr]:-}" ]]; then
      BOT_HUMAN_COUNT=$((BOT_HUMAN_COUNT + 1))
      bot="yes, human-modified"
    fi
  fi
  issues=$(jq -r '[.closingIssuesReferences.nodes[] | "#\(.number)"] | join(", ")' <<<"$json")
  jq -r --arg bot "$bot" --arg issues "$issues" \
    '"| #\(.number) | \(.title | gsub("\\|"; "\\|")) | \(.author.login // "ghost") | \($bot) | \($issues) |"' \
    <<<"$json" >>"$OUT/prs.md"

  # Bot descriptions (dependabot changelogs) are long; their head lists the bumps.
  body_lines=100000
  [[ "$is_bot" == "true" ]] && body_lines=40
  {
  jq -r --arg bot "$bot" --argjson lines "$body_lines" '
    "# PR #\(.number): \(.title)\n",
    "- URL: \(.url)",
    "- Author: \(.author.login // "ghost")",
    "- Bot: \($bot)",
    "- Merged: \(.mergedAt)",
    "- Labels: \([.labels.nodes[].name] | join(", "))",
    "\n## Description\n",
    (.body // "" | if . == "" then "_(empty)_" else
      (split("\n") | if length > $lines then (.[:$lines] + ["", "_(truncated)_"]) else . end | join("\n"))
    end),
    "\n## Changed files (\(.files.totalCount))\n",
    (.files.nodes[] | "- `\(.path)` (+\(.additions) -\(.deletions))"),
    (if .files.totalCount > 100 then "- … more files; run `git diff --stat` for the full list" else empty end),
    "\n## Closing issues\n",
    (if (.closingIssuesReferences.nodes | length) == 0 then "_(none)_" else
      (.closingIssuesReferences.nodes[] |
        "### Issue #\(.number): \(.title)\n",
        "- URL: \(.url)",
        "- Labels: \([.labels.nodes[].name] | join(", "))\n",
        (.body // "" | if . == "" then "_(empty)_" else . end),
        "")
    end)
  ' <<<"$json"
  printf '\n## Commits in range\n\n'
  awk -F'\t' -v pr="#$pr" '$4 == pr { printf "- `%s` %s: %s\n", $1, $3, $5 }' "$OUT/commits.tsv"
  } >"$OUT/prs/$pr.md"
done

# --- Diffs: everything as a stat, fact sources in full ---------------------
git diff --stat=200 "$RANGE" >"$OUT/diffs/stat.txt"
git diff "$RANGE" -- 'backend/src/main/resources/db/migration/' >"$OUT/diffs/migrations.diff"
git diff "$RANGE" -- 'backend/src/main/resources/application*.yaml' 'backend/src/main/resources/application*.yml' \
  'backend/src/main/resources/application*.properties' >"$OUT/diffs/application-config.diff"
mapfile -t PROPS_FILES < <(
  { git grep -l '@ConfigurationProperties' "$BASE_SHA" -- 'backend/src/main' || true
    git grep -l '@ConfigurationProperties' "$HEAD_SHA" -- 'backend/src/main' || true
  } | sed 's/^[0-9a-f]*://' | sort -u
)
if ((${#PROPS_FILES[@]})); then
  git diff "$RANGE" -- "${PROPS_FILES[@]}" >"$OUT/diffs/configuration-properties.diff"
else
  : >"$OUT/diffs/configuration-properties.diff"
fi

TEMPLATES_DIR='backend/src/main/resources/templates/'
EMAIL_CONTEXT='backend/src/main/java/eu/bbmri_eric/negotiator/notification/EmailContextBuilder.java'
PDF_CONTEXT='backend/src/main/java/eu/bbmri_eric/negotiator/negotiation/pdf/PdfContextBuilder.java'
git diff "$RANGE" -- "$TEMPLATES_DIR" "$EMAIL_CONTEXT" "$PDF_CONTEXT" >"$OUT/diffs/templates.diff"
git diff "$RANGE" -- 'backend/Dockerfile' 'frontend/Dockerfile' 'frontend/start.sh' \
  'frontend/src/config/featureFlags.js' 'frontend/nginx.conf' 'backend/pom.xml' >"$OUT/diffs/runtime.diff"
git diff "$RANGE" -- 'backend/src/main/java/eu/bbmri_eric/negotiator/common/configuration/security/oauth2/' \
  >"$OUT/diffs/auth.diff"

# --- Facts: flags for the Migration Notes report, no interpretation ----------
# Prints the lines read from stdin, or "- none" when there are none.
or_none() {
  local lines
  lines=$(cat)
  if [[ -n "$lines" ]]; then printf '%s\n' "$lines"; else echo "- none"; fi
}

changed_yes_no() {
  if git diff --quiet "$RANGE" -- "$1"; then echo "no"; else echo "yes"; fi
}

TEMPLATE_FACTS=$(git diff --name-status "$RANGE" -- "${TEMPLATES_DIR}*.html" | awk -F'\t' '
  { kind = ($1 == "A") ? "added" : ($1 == "D") ? "deleted" : ($1 ~ /^R/) ? "renamed" : "modified"
    printf "- %s `%s`\n", kind, $NF }' | or_none)

UI_PARAMETER_MIGRATIONS=$(
  git diff --name-only --diff-filter=A "$RANGE" -- 'backend/src/main/resources/db/migration/' \
    | while read -r file; do
        if git grep -qi 'ui_parameter' "$HEAD_SHA" -- "$file"; then echo "- \`$file\`"; fi
      done | or_none
)

# @Value / @Profile / @ConditionalOnProperty / @Scheduled lines added or removed
# in backend Java: keys and profiles that live outside the yaml.
CONFIG_USAGE_FACTS=$(git diff -U0 "$RANGE" -- 'backend/src/main/java' | awk '
  /^--- / { old = substr($0, 7); next }
  /^\+\+\+ / { new = substr($0, 7); next }
  /^[+-]/ && /@Value\(|@Profile\(|@ConditionalOnProperty|@Scheduled\(/ {
    sign = substr($0, 1, 1)
    line = substr($0, 2)
    gsub(/^[ \t]+|[ \t]+$/, "", line)
    if (sign == "+") printf "- added in `%s`: `%s`\n", new, line
    else printf "- removed from `%s`: `%s`\n", old, line
  }' | or_none)

# --- Release facts: for the Release Notes header -----------------------------
# A published (non-draft) GitHub release for a head tag, or "none".
HEAD_DATE=$(git log -1 --format=%cs "$HEAD_SHA")
RELEASE_FACT="none"
if [[ "$HEAD_KIND" == "tag" ]]; then
  if release=$(gh release view "$HEAD_INPUT" --repo "$REPO" --json url,publishedAt,isDraft 2>/dev/null); then
    RELEASE_FACT=$(jq -r 'if .isDraft or .publishedAt == null then "none"
      else "\(.url), published \(.publishedAt[:10])" end' <<<"$release")
  fi
fi

# --- Index ------------------------------------------------------------------
NO_PR_COUNT=$(awk -F'\t' 'NR > 1 && $4 == "no PR"' "$OUT/commits.tsv" | wc -l)
cat >"$OUT/README.md" <<EOF
# Evidence Bundle: \`$BASE_INPUT..$HEAD_INPUT\`

- Base: \`$BASE_INPUT\` = \`$BASE_SHA\`
- Head: \`$HEAD_INPUT\` = \`$HEAD_SHA\`
- Commits: $COMMIT_COUNT ($NO_PR_COUNT without a PR)
- Merged PRs: ${#PR_ORDER[@]} ($BOT_COUNT opened by bots, of which $BOT_HUMAN_COUNT have commits by people)

| File | Contents |
|---|---|
| \`commits.tsv\` | Every commit in the range, oldest first: short SHA, date, author, PR (or \`no PR\`), subject. |
| \`prs.md\` | Every merged PR in the range: number, title, author, bot flag (\`no\`, \`yes\`, or \`yes, human-modified\` when people added commits), closing issues. |
| \`prs/<number>.md\` | Every PR: description (cut to 40 lines for bot PRs), labels, changed files, each closing issue's title, labels and body, and the PR's commits in the range. |
| \`diffs/stat.txt\` | \`git diff --stat\` of the whole range. |
| \`diffs/migrations.diff\` | Flyway migrations (\`backend/src/main/resources/db/migration/\`). |
| \`diffs/application-config.diff\` | \`backend/src/main/resources/application*.yaml\`. |
| \`diffs/configuration-properties.diff\` | Classes annotated \`@ConfigurationProperties\`. |
| \`diffs/templates.diff\` | Default HTML templates (\`$TEMPLATES_DIR\`) and the template context builders (\`EmailContextBuilder\`, \`PdfContextBuilder\`). |
| \`diffs/runtime.diff\` | Images and runtime: \`backend/Dockerfile\`, \`frontend/Dockerfile\`, \`frontend/start.sh\`, \`frontend/src/config/featureFlags.js\`, \`frontend/nginx.conf\`, \`backend/pom.xml\`. |
| \`diffs/auth.diff\` | OAuth2 / JWT configuration (\`common/configuration/security/oauth2/\`). |

Any other diff: \`git diff $BASE_SHA..$HEAD_SHA -- <path>\`.

## Admin UI facts

Default templates changed (\`templates/*.html\`):

$TEMPLATE_FACTS

Template context builders changed:

- \`EmailContextBuilder\`: $(changed_yes_no "$EMAIL_CONTEXT")
- \`PdfContextBuilder\`: $(changed_yes_no "$PDF_CONTEXT")

New migrations that mention \`ui_parameter\` (their SQL is in \`diffs/migrations.diff\`):

$UI_PARAMETER_MIGRATIONS

## Config usage facts

\`@Value(\`, \`@Profile(\`, \`@ConditionalOnProperty\` and \`@Scheduled(\` lines added or removed in \`backend/src/main/java\`:

$CONFIG_USAGE_FACTS

## Release facts

- Head ref kind: $HEAD_KIND
- Head commit date: $HEAD_DATE
- GitHub release for the head ref: $RELEASE_FACT (\`none\` for a branch, a draft, or a tag without a release)
EOF

echo "Evidence Bundle written to $OUT: $COMMIT_COUNT commits, ${#PR_ORDER[@]} PRs ($BOT_COUNT bots, $BOT_HUMAN_COUNT human-modified)."
