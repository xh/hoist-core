---
name: xh-upgrade-notes
description: Verify, finalize, and write upgrade documentation for a major Hoist Core release. Use when preparing a release, verifying or finalizing the changelog, writing upgrade notes, or any task involving release readiness for a major version (e.g. "prepare for release", "verify the changelog", "write upgrade notes for v38", "we're releasing today"). Produces a finalized CHANGELOG entry, a detailed upgrade-notes document with before/after code examples, and updates all doc indexes.
argument-hint: "[version, e.g. v38 or 38.0.0] (optional — auto-detected from CHANGELOG SNAPSHOT)"
---

# Upgrade Notes Skill

Verify, finalize, and write upgrade documentation for a major Hoist Core release. This skill
produces two artifacts: a CHANGELOG entry and a detailed upgrade-notes document.

**Version:** $ARGUMENTS

## Phase 0: Setup

1. **Determine the target version.** If `$ARGUMENTS` provides a version, normalize to `vNN` short
   form and `NN.x.x` full form. If no argument is provided, read the topmost heading in
   `CHANGELOG.md`. If it is a `-SNAPSHOT` heading, use that version as the target.
2. Identify the **prior major version** by reading `CHANGELOG.md` to find the entry immediately
   before the target version (e.g. if target is v38, prior is v37.x).
3. Determine the **git range** for diffing. If the prior version has been tagged, use the tag
   range `v{prior}..HEAD` (or `v{prior}..v{target}` if the target is also tagged). List available
   tags with `git tag -l 'v*'` to find exact tag names. If no prior tag exists, use
   `git log --oneline` to identify the boundary commit.
4. Read [template.md](template.md) for the upgrade notes document template.
5. Read [`docs/changelog-format.md`](../../../docs/changelog-format.md) for CHANGELOG entry
   conventions.

## Phase 1: Research

Gather all information needed to write accurate documentation.

### 1a. Git History Analysis

- Run `git log --oneline {range}` to see all commits in the release.
- Run `git diff --stat {range}` to understand scope of changes.
- Run `bin/changelog preview` to read the unreleased entries, assembled from the fragments in
  `changelog.d/`, and see what is already documented. Note which fragment holds each entry.

### 1b. Targeted Source Analysis

Let the git diff guide what to read — do not blindly read a fixed list of source files. Focus on:

- `build.gradle` — always check for dependency version changes
- Files touched by commits that aren't already reflected in the CHANGELOG
- Source files for any breaking changes (to verify accuracy of class/method/prop names)

The goal is to verify CHANGELOG accuracy and find gaps, not to read the entire codebase.

### 1c. Sample App Upgrade Analysis

Review upgrade commits in sample applications to understand real-world app-level changes required.
These apps are available locally (see CLAUDE.local.md for paths):

- **Toolbox** (`../toolbox`) — canonical reference app, always upgraded first
- Additional sample/customer applications listed in `CLAUDE.local.md`

For each app, search git log for commits referencing the target version:
```bash
git -C ../toolbox log --oneline --all --grep="v{NN}\|{NN}.0\|hoist.*{NN}"
```
This is a fuzzy search — filter results to find the actual upgrade commit(s).

Read the key files from upgrade commits: `build.gradle`, `gradle.properties`,
`settings.gradle`, `Dockerfile`, `LogbackConfig`, `application.groovy`, and any files touching
changed APIs.

**Important:** Only reference Toolbox by name in the upgrade notes (it's the public demo app).
Do not mention other sample or customer applications by name — use them only for research and
abstracted patterns.

### 1d. Framework Documentation

If the upgrade involves a Grails major version change, fetch the official Grails upgrade guide
for reference (e.g. `https://docs.grails.org/{version}/guide/upgrading.html`).

## Phase 2: Verify and Finalize the CHANGELOG Entry

The entries for the target version already exist as fragments in `changelog.d/`, added by each
pull request during development. The primary task is to **audit and finalize** them, not write them
from scratch. The work has two stages:

1. **Before the release**, fix the entries in their fragments. `bin/changelog preview` shows the
   assembled result.
2. **At release** (Phase 5), `bin/changelog release` assembles the fragments into `CHANGELOG.md`.
   Then add the release-level content that fragments never hold: the difficulty rating, the
   upgrade-notes sentence, any `####` topic groups, and the final bullet order.

### Audit the Existing Entry

Cross-reference every commit in the release range against the CHANGELOG entry. For each commit,
determine whether it's already covered, should be added, or is appropriately omitted (trivial
internal changes, formatting, tooling).

Evaluate the entry against these criteria:

- [ ] **Completeness**: All commits that affect behavior, APIs, or configuration are accounted for
- [ ] **Structure**: Uses standard emoji-prefixed section headers (💥 Breaking Changes,
  🎁 New Features, 🐞 Bug Fixes, ⚙️ Technical, 🤖 AI Docs + Tooling, 📚 Libraries) — see
  [`docs/changelog-format.md`](../../../docs/changelog-format.md)
- [ ] **Breaking Changes**: All required app changes are listed as individual bullets (not buried
  in prose under Technical or other sections)
- [ ] **Section placement**: Each entry is in the most appropriate section
- [ ] **Accuracy**: Class names, method names, file paths are correct
- [ ] **Tense**: Past-tense, action-driven voice ("Enhanced", "Fixed", "Added") — exception:
  developer instructions use imperative ("Update", "Adjust")
- [ ] **Conciseness**: Each bullet is 1-3 lines; detailed instructions belong in upgrade notes
- [ ] **Libraries section**: Present for major version bumps with `old → new` format

### Present Findings Before Making Changes

Present the audit findings to the user before editing the CHANGELOG. This is important because
the user has context about what's significant, where entries belong, and how much detail is
appropriate. Typical findings include:

- **Missing entries** — commits not reflected in the changelog
- **Section placement issues** — entries that belong in a different section
- **Wording or length concerns** — entries that are too verbose or too terse
- **Difficulty rating** — proposed rating for the Breaking Changes section

Wait for the user's feedback before making edits. The user may redirect decisions about section
placement, entry length, or what to include/exclude.

### Apply Changes

After the user confirms, edit the fragments in `changelog.d/` following the format in
[`docs/changelog-format.md`](../../../docs/changelog-format.md). Add a new fragment for any missing
entry. Run `bin/changelog check` when done. Record the agreed difficulty rating for Phase 5. Key
principles for the finished release:

- Breaking Changes section should have a difficulty rating and list every required app change
- Include a link to the upgrade notes file: `docs/upgrade-notes/v{NN}-upgrade-notes.md`
- Include a link to the relevant framework upgrade guide (if applicable)
- Libraries section lists major dependency version bumps in `old → new` format

## Phase 3: Write the Upgrade Notes

Create `docs/upgrade-notes/v{NN}-upgrade-notes.md` following the template in
[template.md](template.md).

### Content Requirements

Each upgrade step must include:

1. **What** to change — explicit file paths from project root
2. **Before/after** code blocks — with appropriate language tags (`groovy`, `properties`,
   `dockerfile`, `sql`, etc.)
3. **Search commands** — `grep -r "pattern" path/` to help developers find affected files
4. **Why** — brief explanation of what changed and why (one sentence is usually enough)
5. **Verification** — how to confirm the step was done correctly (where applicable)

### Writing Guidelines

- Be specific and concrete. Name exact files, classes, methods, and property names.
- Use code blocks generously. Developers copy-paste from upgrade guides.
- Before/after examples should show realistic code, not pseudocode.
- Reference Toolbox as the canonical example where helpful (it's the public demo app).
- Do not mention sample or customer applications by name, with the exception of Toolbox.
- Keep prose minimal between code blocks — this is a recipe, not an essay.
- Steps should be ordered logically (build system first, then source code, then cleanup).
- The verification checklist at the end should cover all critical functionality.

### Update the docs/README.md Index

Add a row to the **Upgrade Notes** table in `docs/README.md` for the new version. The table
uses this format — add the new row at the top (most recent first):

```markdown
| [v{NN}.x.x](./upgrade-notes/v{NN}-upgrade-notes.md) | {brief summary of key changes} |
```

### Update the MCP Doc Registry

Add an entry to the `entries` array in `docs/doc-registry.json` so the new upgrade notes are
discoverable via `hoist-core-search-docs`. Place the entry after the last existing upgrade-notes
entry, following this pattern:

```json
{
    "id": "docs/upgrade-notes/v{NN}-upgrade-notes.md",
    "title": "v{NN} Upgrade Notes",
    "mcpCategory": "devops",
    "viewerCategory": "upgrade",
    "description": "Upgrade guide from v{PRIOR}.x to v{NN}. {Difficulty} difficulty.",
    "keywords": ["v{NN}", "upgrade", "migration", "breaking changes", "v{PRIOR}"]
}
```

**Keyword policy:** Only add keywords beyond the standard set for **dead-end names** — APIs,
classes, or config keys that were removed or renamed in this version and no longer exist elsewhere
in the codebase (e.g. `@Access`, `MetricsService.namespace`). These help agents discover upgrade
notes when they encounter stale references. Do not add active class or feature names (e.g.
`ClusterService`, `TraceService`, `Cache`) — those would cause upgrade notes to surface as noise
when agents search for routine API guidance on those components.

## Phase 4: Dry-Run Validation

For **MEDIUM or HIGH difficulty** upgrades, launch an independent validation agent after writing
both artifacts. This agent stress-tests the upgrade notes by simulating a real upgrade.

For **LOW or TRIVIAL difficulty** upgrades, skip this phase — the sample app analysis in Phase 1c
provides sufficient validation. The user can always request a dry-run explicitly.

### Agent Setup

Launch a subagent (subagent_type: "general-purpose") with these instructions:

> You are an "App Upgrade Advisor" agent. Your job is to evaluate upgrade documentation by
> simulating its use against a real application.
>
> 1. **Setup:** Check out Toolbox (at `../toolbox`) at a commit BEFORE the target hoist-core
>    version was applied. Use `git log --oneline` to find the last commit before the upgrade.
>    Create a temporary branch for the dry run.
>
> 2. **Dry run:** Working solely from the upgrade notes file at
>    `docs/upgrade-notes/v{NN}-upgrade-notes.md` and the app's current source, walk through each
>    step as if advising on a real upgrade. For each step, evaluate:
>    - Is the instruction clear and unambiguous?
>    - Does the "Before" code match what's actually in the app?
>    - Are there files or patterns in the app not covered by the guide?
>    - Would a developer know exactly what to do?
>
> 3. **Report:** Produce a structured report with:
>    - **Gaps**: Steps or changes not covered by the guide
>    - **Ambiguities**: Instructions that could be misinterpreted
>    - **Inaccuracies**: Before/after examples that don't match reality
>    - **Suggestions**: Ways to improve clarity
>    Rate each finding as HIGH / MEDIUM / LOW priority.
>
> 4. **Cleanup:** Restore Toolbox to its original state (checkout original branch, delete temp
>    branch). Do NOT leave any changes behind.
>
> IMPORTANT: Do NOT modify any files in the upgrade notes or CHANGELOG — only report findings.

### Handling the Report

Review the agent's findings. Address all HIGH and MEDIUM priority items by updating the upgrade
notes and/or the changelog fragments. LOW priority items are at your discretion.

## Phase 5: Finalize

1. **Assemble the release** once the user confirms the release date. Run
   `bin/changelog release {NN}.0.0 --date YYYY-MM-DD`. It writes the `## {NN}.0.0 - YYYY-MM-DD`
   block into `CHANGELOG.md`, deletes the fragments, and rolls the snapshot heading forward to the
   next major. Then curate the block with the `/xh:curate-changelog` skill from the `xh` plugin,
   and add the difficulty rating and the upgrade-notes sentence to the Breaking Changes section,
   and order the bullets. Set the same date in:
   - Upgrade notes banner (`**Released:** YYYY-MM-DD`)
   - `docs/README.md` upgrade notes table (if date is shown there)
   Until the date is confirmed, leave the fragments in place.
2. Re-read both artifacts one final time to check for consistency between the CHANGELOG entry
   and the upgrade notes (same version numbers, same list of changes, matching links).
3. Verify all doc indexes are updated (docs/README.md, doc-registry.json).
4. Present a summary to the user of what was created/changed and offer to commit.

## Important Notes

- This skill produces documentation — it does NOT modify application source code.
- **Client-side dependencies are out of scope.** Hoist-core upgrade notes must never instruct
  developers to edit `package.json` or run `npm install`/`yarn install`. When a hoist-core
  release is paired with a hoist-react version, the upgrade notes should note the required pairing
  (e.g. "requires `@xh/hoist >= 83.0`"), verify the app meets that requirement, and link to the
  hoist-react upgrade notes — but not directly touch client-side deps.
- **Database migrations:** This skill must NEVER execute SQL statements against any database. When
  an upgrade requires schema changes, the upgrade notes should clearly document the required SQL
  and relay it to the developer to review and execute at their discretion. Note that Grails/GORM
  will typically auto-update schemas for new columns if `dbCreate = "update"` is configured and the
  app's service account has DDL privileges — upgrade notes should mention this and clarify that
  manual SQL is only required in environments where auto-updates are disabled or unavailable.
- The CHANGELOG is a consolidated file prepended to on each release. Balance completeness with
  conciseness. The upgrade notes file is where expanded detail lives.
- Always verify code examples against actual source files. Never guess at class names, method
  signatures, or file paths.
