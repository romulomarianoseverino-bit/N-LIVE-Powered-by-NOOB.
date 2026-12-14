# N LIVE — Napkin (project runbook)

## Highest-priority constraints
- Work only on `ai-skills/workflow-2026-12-14` or a specifically approved preparation branch; never touch `main`.
- User develops from an Android phone; keep workflows practical and commits grouped.
- Report only verified results. No build/APK/device-test claims without evidence.

## Product decisions to preserve
- Product name: N Live. Visual identity: dark surfaces with orange/red/purple accents; do not copy XRecorder, OBS, or Prism.
- Floating bubble: compact, circular, dark interior, gradient ring, timer during live; no channel logo and no improvised letter/mascot.
- Floating controls follow the user's supplied reference layout. Settings panel is a separate approved reference and must not be casually redesigned.
- Live HUD and chat are independent draggable elements; viewer count must be real API data, never fabricated.
- Google sign-in and YouTube channel authorization were already working; do not reopen them as presumed defects.
- Old YouTube quotaExceeded report is historical, not a current diagnosis.
- Andrew: deeper diagnosis and code changes after the live; during a live, only essential non-disruptive changes that cannot interfere.

## Engineering lessons
- Audit current source and branch before changing overlay code; prior visual regressions came from replacing approved elements with improvised drawings.
- Do not infer successful compilation from a commit. Check the actual Actions run and artifact.
- Avoid unrelated edits to settings panels, broadcast lifecycle, and overlay while fixing one component.

## Update policy
Add only durable decisions, verified fixes, repeatable failures, or environment discoveries. Never put credentials, tokens, signing keys, or private account data here.
