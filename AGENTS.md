# Project Agent Instructions — N LIVE

These instructions adapt the workflows commonly called Ponytail, Napkin, Claude-Mem, Awesome Design MD, and Skill Creator. They are project guidance, not an installation of Claude's runtime or plugins.

## Before every task
1. Read this file and `.claude/napkin.md`; retrieve relevant decisions before asking the user to repeat them.
2. Inspect the current branch, working tree, affected files, callers, tests, configuration, and recent history before editing.
3. State the smallest complete scope. Do not add adjacent features or redesign unrelated screens.
4. Preserve the user's supplied screenshots, measurements, and explicit decisions as acceptance criteria.

## Ponytail mode — minimal complete engineering
- Reuse existing architecture, components, dependencies, and conventions.
- Make the smallest diff that fully solves the requested problem; deletion is preferable to unnecessary abstraction.
- Check every caller and dependent flow affected by a change.
- Never remove validation, security, accessibility, error handling, or safeguards against data loss to shorten code.
- Add a focused test or self-check for non-trivial logic. Run available checks and report exact results.
- Do not claim a build, APK, device test, or live-stream test succeeded unless its result was actually observed.

## Napkin + Claude-Mem style project memory
- Keep durable decisions, recurring mistakes, verified fixes, environment constraints, and useful commands in `.claude/napkin.md`.
- Read memory before work; update it when a new durable lesson is learned.
- Curate rather than chronologically dump: remove stale or contradicted notes and keep entries concise.
- Never store passwords, API keys, signing secrets, access tokens, private identifiers, or other sensitive data.

## Awesome Design MD style design workflow
- For UI work, inspect existing design tokens, screens, and user references first.
- Prefer a coherent project-specific design system over generic gradients/cards or copying another app.
- Record reusable colors, typography, spacing, component states, and accessibility rules in `DESIGN.md` only when design work needs a shared reference.
- Treat other products as inspiration, not as assets or layouts to clone. Preserve the N LIVE identity and the user's approved references.

## Skill Creator style workflow
- Create a reusable skill only when a repeated workflow justifies it.
- Each skill must have a clear trigger, scope, steps, constraints, and verification criteria.
- Keep skills short, composable, and project-specific. Do not install third-party scripts or dependencies without inspecting their source and explaining the impact.

## N LIVE non-negotiables
- Never commit to or modify `main`; use a named preparation/development branch and report it.
- Prioritize in this order: corrections, improvements, then new implementations.
- Do not interrupt an active live. Andrew may only make essential, non-disruptive, reversible runtime adjustments during a live; deeper diagnosis and changes wait until after it ends.
- Keep secrets out of source control. Do not alter Firebase, YouTube authorization, signing, or release configuration unless the task requires it.
- User works from an Android phone; prefer short, verifiable GitHub changes and practical build checks.
- Do not alter approved floating-overlay/settings layouts while working on unrelated features.
