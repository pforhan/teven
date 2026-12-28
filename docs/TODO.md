# TODO

This document tracks planned work beyond the original Flutter conversion. The Flutter conversion record remains in the `FLUTTER-CONVERT*.md` files (including its incomplete tasks); new and non-conversion work goes here.

## The files of this plan

This file is the **checklist**: the ground rules, and every task with its checkbox. `TODO-COMPLETED.md` holds completed phases. `TODO-NOTES.md` holds implementation notes.

| File | Holds | Read it when |
|---|---|---|
| **`TODO.md`** (this file) | The ground rules and every incomplete phase and task, with checkboxes | Working a task, or deciding what is next |
| **[`TODO-COMPLETED.md`](TODO-COMPLETED.md)** | Fully completed TODO phases | Looking up decisions, history, and timing for TODO work |
| **[`TODO-NOTES.md`](TODO-NOTES.md)** | Implementation notes — the dated progress log, one entry per completed phase | Looking for what actually happened, and how it was verified |

Conversion reference (historical record; do not move tasks out of these files):

| File | Holds | Read it when |
|---|---|---|
| **[`FLUTTER-CONVERT.md`](FLUTTER-CONVERT.md)** | Conversion checklist — remaining/incomplete conversion tasks and ground rules | Checking conversion history or an incomplete conversion task |
| **[`FLUTTER-CONVERT-COMPLETED.md`](FLUTTER-CONVERT-COMPLETED.md)** | Completed conversion phases | Looking up conversion decisions/history |
| **[`FLUTTER-CONVERT-DESIGN.md`](FLUTTER-CONVERT-DESIGN.md)** | Conversion planning/design — decisions, parity matrix, backend-discrepancy survey | Wanting to know *why* the conversion was shaped this way, or what the server actually does |
| **[`FLUTTER-CONVERT-NOTES.md`](FLUTTER-CONVERT-NOTES.md)** | Conversion implementation notes/progress log | Looking for what actually happened during conversion |

Task numbers are stable across files in this plan. The `10.x`/`11.x` numbering continues from the conversion plan for continuity; do not renumber. Where a task below says "see the progress log", it means `TODO-NOTES.md`.

## Ground rules

- **Do not plan for deployment.** Docker is the deployment mechanism and it is sufficient; do not add hosting, TLS, proxy, or CI/CD work to any task. Verification is local. The single known gap is noted under *The one deployment consideration* in [`FLUTTER-CONVERT-DESIGN.md`](FLUTTER-CONVERT-DESIGN.md).
- Every task must leave the repo in a **buildable** state (`./teven verify` / `./teven verify-all` as appropriate).
- Generally, one task per commit. Commit message conventions live in `../AGENTS.md`; there is no commit-message tooling in this repo, and a conventional-commit prefix is optional rather than required.
- If completing a task leaves a whole phase completed (all tasks checked) then move the completed phase to [`TODO-COMPLETED.md`](TODO-COMPLETED.md).
- 2-space indentation, per `../AGENTS.md`.
- Run `./teven verify` before every Flutter commit (it runs analyze, format check, and tests).
- New Flutter packages must be justified in the commit message.
- **Generated code is not committed.** `*.freezed.dart` and `*.g.dart` are gitignored (`../flutter_app/.gitignore`), so `dart run build_runner build` is a required setup step after every clone, not an optional one.

---

## Needs planning
This section tracks design questions and areas that need further clarification.

- **Users in multiple organizations:** We'd like a user to be able to be a member of multiple organizations.  They should have an organization selector upon login and a picker to switch organizations.  We could use this for superadmins to be able to see a single organization as an organizer does as well. 
- **Geographic Features:**
    - Address lookup and autocomplete for events and customers.
    - Structured geo-data storage (latitude, longitude) for location-based services.
    - Simple map display for event and customer details.
    - New Map View for upcoming events (next X days).

## Work ready to go

### Phase 10 polish

- [ ] **10.34** **Consider merging StaffDetails into User.** It is effectively 1:1 with `users`, not clearly staff-specific, and adds extra schema/read/write complexity. If merged, move its fields onto `User`/related DTOs and tables (keeping `hoursWorked` derived rather than stored) and update the UI to the new structure; behaviour can remain the same (default collapsed) or be simplified (expanded) as part of the change. This is a design/architecture decision and should be settled before implementation work begins.
- [ ] **10.33** **deferred for now as not too necessary. Let authorized managers adjust other aspects of users in their organization.** Task 10.12 added deactivation (soft delete) and restore, but some account-management actions are still missing, overly restricted, or not exposed for org-scoped managers. Expand user management so people with the right permissions can maintain user accounts within their scope, while preserving 10.12’s guard rails (no self-deactivation, last-active-super-admin protection, deactivated accounts not able to authenticate/act, and org scoping).

  **Scope to decide/implement (as permitted by role):**
    - **Profile and identity edits:** allow updating fields that are not currently mutable where appropriate (notably `username`; also review `email`, `displayName`, and password reset/change flows). `UpdateUserRequest`/`UserDao.updateUser` today only apply `email`/`displayName`; adding username or credential changes requires explicit validation, uniqueness/conflict handling (including the 10.12 decision that deactivated users reserve `username`/`email`), and clear rules for active vs deactivated accounts.
    - **Org-scoped administration:** confirm which actions `MANAGE_USERS_ORGANIZATION` (within the same organization) may perform vs those reserved for `MANAGE_USERS_GLOBAL` — e.g. edit profile fields, role changes (subject to existing `CAN_ASSIGN_*` checks), and deactivation. **Decision:** org-scoped managers who can deactivate users within scope should also be able to **restore/reactivate** users within scope (see 10.36), under the same scoping and safety checks.
    - **Deactivate/restore lifecycle:** ensure deactivate and restore are available in the API and UI wherever the permission model allows, with idempotent behavior and the same safety checks (cannot restore into a uniqueness/last-admin conflict, cannot edit a deactivated account except restore/reactivation). Use the same explicit deactivated/all filter pattern as other soft-deleted entities so deactivated users do not appear in normal flows unless explicitly requested.

  **UI/API:** expose the supported edits and lifecycle actions in the user management/edit flows for authorized callers, return clear errors on conflicts (duplicate username/email, forbidden, last super-admin, etc.), and keep non-authorized callers scoped to active users/read-only behavior as today.

  Verify after: an authorized org manager can adjust the intended user attributes for users in their organization (and cannot affect users outside scope), deactivate/restore behaves per the decided permission model with 10.12’s invariants preserved, and `./teven verify-backend` and `./teven verify` pass.

- [ ] **10.72** **Highlight RSVP and inventory conflicts in event display and reports.** Follow-up to 10.29 (deleted-event restore returns RSVPs and inventory allocations as-was). Add clear conflict indicators when an event has inventory double-booked/over-allocated or staffing/RSVP inconsistencies (e.g. restored event conflicts, over-capacity inventory, or other detectable conflicts). Surface conflicts in event detail/list/calendar surfaces as appropriate and add report coverage for conflict discovery. Define conflict rules, severity/wording, and which roles can see/act on them.
- [ ] **10.79** **Audit log report screen (superadmin only for now).** Add a report/screen that displays shared audit log entries (`GET /api/audit`) for review/reporting. Keep access superadmin-only for now (`VIEW_AUDIT_GLOBAL` / global-audit permission gate in UI and existing API scope rules). Include filters for organization, entity type, entity id, action, and date/time range as appropriate; show actor (including "deleted" marker), timestamp, entity, action, and a readable summary of structured `details` (versioned JSON). Support pagination and empty/loading/error states. Do not expose secrets/tokens; render details safely (no raw HTML). Follow-up: consider org-scoped access (`VIEW_AUDIT_ORGANIZATION`) once the report UX/scope is settled.
- [ ] **10.80** **Create event as popup** take the "lightweight" (initial) create event UI and present as a popup over week / day view empty clicks.  Slot in a fake event on click to show the proposed event while the popup is up.  The popup sans fake event works for the month and list views.  Clicking more details jumps to the full event UI as we have it today.  We can keep the current create event UI if someone types the create url in directly.
- [ ] **10.81** **Authenticated password change.** Add a logged-in change-password flow (API + Flutter profile/settings UI). Require current-password verification and basic validation (minimum strength/length rules as decided). Do not allow password changes for deactivated users or without an authenticated session. Record a USER audit entry (e.g. update/password-changed details) with actor = self; never log the password, hash, or any secret.
- [ ] **10.82** **deferred on email infrastructure: Password reset / forgot-password flow (invitation-like token + email).** Add a self-service reset flow for users who cannot sign in: request reset by username/email (light challenge/rate-limit/anti-enumeration response), generate a time-limited single-use token (similar to invitation tokens, but with reset-only semantics; no role/org grant), send a reset link by email, and complete reset with token + new password. Include dev-safe email delivery plumbing/config (log/stub in dev, real provider wiring as appropriate), token expiry/one-time use, and audit entries for reset requested/completed without logging secrets/tokens/passwords.

---

### Phase 11 — Native packaging 

- [ ] **11.0** Confirm things run on a **simulator or physical device**. The device half of what 3.12 used to be. **Not started — no simulator or device is available on this machine.** Native platforms do not exist yet either; they arrive with Phase 11's `flutter create --platforms=android,ios .`, so this is really a **Phase 11 prerequisite** and should be run against that build rather than scheduled ahead of it. What to check, beyond "it renders":
    - **Touch.** Tap a rail destination, tap the hamburger, swipe the drawer closed, pick an organization in the sheet, tap Logout. The browser pass was pointer-driven at fixed widths and exercised none of this. Task 9.4 covers target *sizes*; this covers the gestures.
    - **Safe areas.** A notch or a home indicator is the most likely thing to be wrong. `AppBar` handles the top inset itself and `NavigationRail` wraps itself in a `SafeArea`, but the extended rail's trailing group and the drawer's bottom items are hand-placed — check the last item clears the home indicator.
    - **Rotation.** A device is the only place the breakpoints change *without* a window resize. Confirm a phone in landscape crosses into the tablet layout and the rail does not jump on the transition.
    - **The organization sheet with a keyboard.** It uses `MediaQuery.viewInsetsOf` under `isScrollControlled`, and the search field is `autofocus` — so the keyboard is up the moment it opens. That is the case least likely to have been thought about and the first thing likely to look wrong.
    - **Session persistence.** `flutter_secure_storage` behaves differently off-localhost, and `TokenStore.write` propagates failure deliberately, so a device build on plain HTTP is *expected* to fail loudly at login. That is task 1.13's known limitation rather than a new defect — confirm it fails the same way and not differently.
- [ ] **11.1** Add iOS and Android platforms to `../flutter_app` (`flutter create --platforms=android,ios .`). Set `applicationId` to `alphainterplanetary.teven` in `android/app/build.gradle.kts` and the matching bundle identifier in the iOS project, matching the web manifest `id` from task 0.7. Add the required platform config: Android `INTERNET` permission; Android cleartext-traffic allowance only if the known server is plain HTTP (prefer HTTPS so no exception is needed); and `url_launcher` platform entries (`pubspec.yaml` already notes this) — Android manifest `<queries>`/intent visibility for `https` and map links, iOS `LSApplicationQueriesSchemes` as needed.
- [ ] **11.2** Make the server base URL runtime-configurable for native (the key knob for "app talks to a server at a known location"), since relative URLs cannot work off-browser. Seed a default (hardcoded constant and/or `--dart-define=API_BASE_URL=<host>` build default), but allow the user to change the server address before logging in (e.g. a "Server" field/link on the login screen). Persist the override locally (`shared_preferences` is already a dep); resolve effective URL as runtime override → build default → code default. Revisit task 0.6 / `ApiConfig` (currently compile-time `String.fromEnvironment`) so `ApiClient` uses the effective runtime value; changing the server should reset/clear the stored session token for the old server. Normalize/validate the origin (scheme, no trailing-slash ambiguity) to match what `ApiConfig.resolve()` expects, and confirm login + authenticated calls work end-to-end against the configured host.
- [ ] **11.3** Revisit token storage for native. `flutter_secure_storage` works on both platforms already, so this may be a no-op — verify rather than assume (including that a failed write surfaces clearly, per `TokenStore`). If 11.2 makes the server URL runtime-configurable, confirm token/session state is scoped/reset appropriately when the server changes.
- [ ] **11.4** Re-test every screen for touch: hover-revealed actions (task 4.2) currently assume a pointer, and dialogs become bottom sheets (tasks 3.7, 5.11). Also confirm URL launching (maps/external links) works on-device with the platform config from 11.1.
- [ ] **11.5** Make outgoing invitation links valid for a native app (builds on task 5.10). `user_list_screen.dart` currently builds invite links from `Uri.base` (which degrades to a relative path on non-web). Build the shareable `/register?token=...` link from the effective configured server/frontend origin (the same runtime value from 11.2, not a separate hardcoded constant) so copied links open the real registration/web page.
- [ ] **11.6** Arrange code signing / store distribution.
- [ ] **11.7** *(Stretch goal)* Incoming deep-link handling for `/register?token=...` (open the app when installed, fall back to web otherwise). Not crucial to core app function and tricky with a user-configurable server URL: OS-verified deep links (Android App Links / iOS Universal Links) require domain-verification files hosted on the server and domain(s) known at build time. For arbitrary runtime-configured servers, prefer the web-link fallback (or a manual paste-token flow); only consider verified deep links for known build-time domains, or a custom scheme as an alternative.
- [ ] **11.8** Consider allowing horizontal swipe on event calendar on mobile; AvailableGestures.horizontalSwipe in event_calendar_screen.  Will take some testing in landscape and portrait.

