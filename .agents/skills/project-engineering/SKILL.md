---
name: project-engineering
description: >
  Apply the user's cross-project engineering workflow: minimal complete code changes,
  persistent per-repository lessons, context recall, design-system consistency, and
  safe creation of reusable skills. Use before coding, debugging, reviewing, UI work,
  or when the user asks to audit or improve a project.
---

# Project Engineering Skill

This skill combines five adapted workflows. It is repository guidance for compatible coding agents; it does not install Claude Code, Claude-Mem services, or hidden ChatGPT capabilities.

## 1. Ponytail — smallest complete solution
1. Inspect the task, existing implementation, affected callers, tests, configuration, and project conventions.
2. Ask whether the requested code already exists or can use an existing platform feature/dependency.
3. Choose the smallest change that completely solves the request.
4. Do not remove validation, security, accessibility, data-loss protection, or necessary error handling.
5. Check every affected caller and add a focused test/self-check for non-trivial logic.
6. Report what was not tested and any known limitation.

## 2. Napkin — continuously curated lessons
1. Read `.claude/napkin.md` before starting.
2. Record durable corrections, recurring mistakes, verified fixes, environment quirks, and stable user decisions.
3. Keep the file concise and organized by priority; it is a runbook, not a chronological transcript.
4. Remove stale or contradicted guidance.
5. Never store passwords, tokens, API keys, signing material, private identifiers, or sensitive personal data.

## 3. Claude-Mem-inspired recall — project context
1. Search existing project memory and recent decisions before asking the user to repeat information.
2. Retrieve only context relevant to the current task.
3. Separate project memories; never mix facts between repositories.
4. Cite or identify the source of uncertain historical facts and verify them against current code before relying on them.
5. Do not claim that Claude-Mem's worker, hooks, database, or background observer is installed. This skill provides file-based recall only.

## 4. Awesome Design MD — design-system discipline
1. For UI tasks, inspect existing screens, tokens, components, and user-supplied references first.
2. Reuse the project's design language; avoid generic UI and unnecessary redesign.
3. Define reusable color roles, typography, spacing, component states, responsive behavior, and accessibility only when needed.
4. Use other products as broad inspiration, not as material to clone.
5. Create/update `DESIGN.md` only when the project needs a shared design specification. Do not invent brand assets or claim pixel-perfect matching without visual verification.

## 5. Skill Creator — reusable workflow design
Create a new skill only when a workflow is repeated or complex enough to justify it. Each skill must include:
- a unique lowercase name and a concise trigger description;
- a narrow purpose and explicit scope;
- ordered steps and constraints;
- validation criteria and expected output;
- no unnecessary scripts, dependencies, network calls, or permissions.

Inspect third-party source, license, dependencies, and requested permissions before importing. Prefer adapting instructions over running unknown installers.

## Required close-out
- Summarize files changed and why.
- List checks actually run and their observed results.
- Separate verified outcomes from assumptions and untested behavior.
- Mention important skipped checks and remaining risks.
