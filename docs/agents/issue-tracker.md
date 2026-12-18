# GitHub Issues

Use `gh` for issues and specs in `starterset/43`. Verify the target with
`gh repo view --json nameWithOwner` before filing the first issue in a session.

Publish with `gh issue create`. Fetch with `gh issue view <number> --comments`.
Use `gh issue list` to filter by state and label. Use `gh issue edit` to change
labels or assignees. Explain the resolution with `gh issue comment` before closing.

Use GitHub sub-issues and dependencies where available. Otherwise, record
`Part of #<parent>` and `Blocked by: #<number>` in the child issue body.
Work can start when all blockers are closed.

**PRs as a request surface: no.**

## Wayfinder

Label the map `wayfinder:map` and each child `wayfinder:<type>` using research,
prototype, grilling or task. Claim the first open, unblocked, unassigned child
in map order with `gh issue edit <number> --add-assignee @me`.
Comment with the answer, close the child and link the decision from the map.
