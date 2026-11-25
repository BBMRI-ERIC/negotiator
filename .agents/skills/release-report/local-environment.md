Read the task in `<workspace>/prompt.md` and carry it out. It was written for a GitHub Actions run; here it runs on a local machine, which differs in three ways:

- `.release-range/` is `<workspace>/.release-range/`.
- The repository is `<repo>`; run git as `git -C <repo> …`.
- Write the report to `<workspace>/.release-range/report.md`. In place of `noop`, end with the one-line summary as your reply.
