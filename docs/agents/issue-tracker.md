# GitHub Issues

Use `gh` for issues and specs in `starterset/43`. Verify the target with
`gh repo view --json nameWithOwner` before filing the first issue in a session.

Publish with `gh issue create`. Fetch with `gh issue view <number> --json title,state,labels,body,comments`.
Use `gh issue list` to filter by state and label. Use `gh issue edit` to change
labels or assignees.

Use GitHub sub-issues and dependencies where available. Otherwise, record
`Part of #<parent>` and `Blocked by: #<number>` in the child issue body.
Work can start when all blockers are closed.

**PRs as a request surface: no.**

## Closing an issue

**Implementation sub-tickets** (child issues under a parent slice): verify the ticket's acceptance criteria and
`bash ./gradlew testClasses test check`, then close via commit keyword (`Fixes #<n>`) or a short comment without
updating `docs/PLAN.md` or `docs/verification/` per sub-ticket.

**Parent slices and milestones:**

1. Check each acceptance criterion. Distinguish passed checks, explicit waivers and outstanding work.
   Record who accepted each waiver and what remains unverified. Keep unmet requirements open unless
   explicitly waived or transferred to a linked follow-up by agreement.
2. Update the [PRD](../PRD.md) for product requirements, the [contract](../CONTRACT.md) for behavior,
   and the relevant guide for workflow changes. Use the ADR process for architectural decisions.
3. Update the [delivery plan](../PLAN.md) when status, dependencies, acceptance gates or remaining work
   change. Distinguish implementation, acceptance and release readiness.
4. Preserve shared milestone evidence in [verification](../verification/) and link it from the plan.
   Include revision, environment, commands or browser flows, outcomes and limitations. Follow any
   milestone-specific reporting requirements, including
   the [media release checks](../frontend/README.md#media-evidence-before-f8).
5. Before closing, use `gh issue comment` to explain the resolution. Link the implementation, evidence,
   exceptions and follow-ups. Keep ticket-specific troubleshooting on the issue. Avoid `fix #<parent>` auto-close on
   code-fix commits until acceptance evidence is recorded.
6. Close the issue and check which dependents are ready. Update the plan if readiness changed.

When reconciling closed issues, correct stale guidance and preserve the original acceptance record.
Date later changes to scope or verification. A closed issue alone does not establish that a check passed.

## Wayfinder

Label the map `wayfinder:map` and each child `wayfinder:<type>` using research,
prototype, grilling or task. Claim the first open, unblocked, unassigned child
in map order with `gh issue edit <number> --add-assignee @me`.
Comment with the answer, close the child and link the decision from the map.
