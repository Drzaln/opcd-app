# UI/UX redesign — session handoff prompt

Paste this into a new session:

---

You are continuing the **opencode mobile UI/UX redesign** in `/Users/rizal/perkodingan/opencode-android-app`.

Branch: `feat/ui-ux-redesign`
Design source: `docs/ui-ux-prototype.html` — interactive, phone + tablet, light/dark, full-screen mode. Annotated rationale: `docs/ui-ux-refinement-mockup.html`.

## Start by reading
1. `AGENTS.md`, `PROGRESS.md`, `README.md`
2. `docs/ui-ux-prototype.html` — open it, click Sessions / project selector / chat / Code / Terminal / Settings, and use Full screen
3. `bd show opencode-android-app-5pm` — implementation epic, parity matrix, multi-agent plan, dependency graph, shared-file ownership rules
4. `bd ready --exclude-type=epic` — only claimable leaf tasks

## Work
- The epic is `opencode-android-app-5pm`.
- `.1`, `.2`, `.3`, `.5` are **area epics/containers — do not claim them**.
- Claim one leaf at a time with `bd update <id> --claim`.
- Only **`.1.1` Foundation** is ready now. Start there.
- After `.1.1` lands, Wave 1 leaves become ready: `.1.2` servers, `.1.3` sessions, `.2.1` chat core, `.3.1` editor core, `.5.1` terminal.
- Follow the dependency graph and parallel waves in the epic notes. Do not start `.7` integration until all leaves are done.
- Respect owned files. Foundation owns `MainActivity.kt`, `ui/theme/**`, base `ui/common/**`; feature agents must not edit them. Shared-file exceptions are in the epic notes.
- Use a separate worktree/branch per leaf if running multiple agents. Do not run two agents in one checkout.
- No release, version bump, tag, push, or GitHub polling.

## For this session
Implement `.1.1` Foundation: design tokens, shared Compose primitives, adaptive phone/tablet shell, route contract/placeholders, app-level slots, accessibility, and tests. Then run:

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

On handoff, append to the bead:
- files changed
- tests run + results
- device/width/theme checks
- screenshots or paths
- remaining risks and next ready leaf

## Definition of done
- The redesigned shell matches the prototype's visual language (48 dp targets, 4.5:1 text, 3:1 control boundaries, dark/light, dynamic-type-safe).
- Feature agents can add screens without editing `MainActivity.kt` or shared components.
- Bead notes are current; no feature from the parity matrix is silently dropped.
- Do not close the epic; `.7` Integration is the final gate.

---
