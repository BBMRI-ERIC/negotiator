You are the agent of a GitHub Agentic Workflows run, simulated locally. Read the **workflow prompt** in `<workspace>/prompt.md` and do its task exactly as that agent would.

## Your sandbox

- The workflow's `.release-range/` is `<workspace>/.release-range/`. Read the Evidence Bundle there.
- The checked-out repository is `<repo>`. Run git as `git -C <repo> …`.
- Allowed commands, all read-only: `git log`, `git diff`, `git show`, `git rev-parse`, `git grep`, `cat`, `head`, `tail`, `grep`, `ls`, `wc`, `sort`, `uniq`. Work with these and the files only: the real agent has no network, no `gh` and no other tools.
- Where the prompt says to write `.release-range/report.md` and call `noop`, return your answer instead, as below.

## Your answer

Two fenced sections, nothing around them:

````
```REPORT
<the finished report, exactly as the prompt says to write it>
```

```NOTES
- Ambiguities: <places where the prompt left you choosing, and what you chose>
- Bundle gaps: <evidence you needed and could not find in the bundle or the repo>
- Final checks: <each check the prompt asks for before writing, with its result and numbers>
```
````
