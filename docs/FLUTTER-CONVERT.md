# Flutter Conversion — Task Checklist

Rewrite of `frontend/` (React + Vite + Bootstrap SPA) into a Flutter app, **web first**.

The React app stays in place and fully functional until the Flutter app is verified working. Each task below is intended to be **one commit**. Work top to bottom; do not reorder without updating this file.

Responsive layout is in scope throughout, because the site will be viewed in mobile browsers. What is *not* in scope for Phases 0–10 is native app packaging — that is Phase 11.

## The four files of this conversion plan

This file is the **checklist**: the ground rules, and every task with its checkbox. `FLUTTER-CONVERT-COMPLETED.md` holds completed phases. The other files hold everything that is not a task:

| File | Holds | Read it when |
|---|---|---|
| **`FLUTTER-CONVERT.md`** (this file) | The ground rules and every incomplete phase and task, with checkboxes | Working a conversion task, or deciding what is next |
| **[`FLUTTER-CONVERT-COMPLETED.md`](FLUTTER-CONVERT-COMPLETED.md)** | Fully completed conversion phases | Looking up decisions, history, and timing |
| **[`FLUTTER-CONVERT-DESIGN.md`](FLUTTER-CONVERT-DESIGN.md)** | Planning and design — the resolved decisions, the parity matrix, and the survey of backend discrepancies | Wanting to know *why* the plan is shaped this way, or what the server actually does |
| **[`FLUTTER-CONVERT-NOTES.md`](FLUTTER-CONVERT-NOTES.md)** | Implementation notes — the dated progress log, one entry per completed phase | Looking for what actually happened, and how it was verified |

Task numbers are stable across all four files. Where a task below says "see the progress log", it means `FLUTTER-CONVERT-NOTES.md`; where it says "the discrepancies below", it means the table in `FLUTTER-CONVERT-DESIGN.md`.

New and non-conversion work is tracked in the [`TODO*.md`](TODO.md) files. This conversion record stays here, including its incomplete tasks, so the conversion history remains intact.

---

## Ground rules

- **Do not plan for deployment.** Docker is the deployment mechanism and it is sufficient; do not add hosting, TLS, proxy, or CI/CD work to any task. Verification is local. The single known gap is noted under *The one deployment consideration* in `FLUTTER-CONVERT-DESIGN.md`.
- Every task must leave the repo in a **buildable** state (`teven verify` clean).
- Generally, one task per commit. Commit message conventions live in `../AGENTS.md`; there is no commit-message tooling in this repo, and a conventional-commit prefix is optional rather than required.
- If completing a task leaves a whole phase completed (all tasks checked) then move all the completed phase to `FLUTTER-CONVERT-COMPLETED.md`
- 2-space indentation, per `../AGENTS.md`.
- Run `dart format .` and `flutter analyze` before every commit in `../flutter_app`.
- New Flutter packages must be justified in the commit message.
- **Generated code is not committed.** `*.freezed.dart` and `*.g.dart` are gitignored (`../flutter_app/.gitignore`), so `dart run build_runner build` is a required setup step after every clone, not an optional one. This is a deliberate departure from the freezed default of committing generated output.

---

## Phase 11 — Tests (deferred, post-conversion)

The React app had **zero** tests, so there is no existing specification to lean on — task 10.3 deletes the last of the original behaviour. Phase 1 onward therefore writes tests **as each layer is built** (see the per-task test tasks), and Phase 12 is where the integration and UI suites live.

The distinction: per-task tests cover logic whose behaviour is not obvious from reading it — response-shape handling, permission semantics, date arithmetic, query defaults. Anything whose correct behaviour is visible at the call site does not need one.

Status snapshot (2026-12-28, updated with owner decisions):

- [x] **11.1** Decide the testing scope now that the app is live and its real failure modes are known.
  - Status: done (decision recorded).
  - Decision: scope is unit tests, goldens, and the ability to drive a Chrome instance for tests. End-to-end/backend integration harness setup beyond that is not required by this decision.
- [x] **11.2** Integration tests for login → context fetch → authenticated call, per `../AGENTS.md` expectations.
  - Status: done for the decided scope (no separate integration harness).
  - Context: 11.1 scoped this to Chrome-driven tests, which 11.6 covers. The login → context fetch → authenticated call flow is already exercised in pieces by `flutter_app/test/auth_controller_test.dart`, `flutter_app/test/api_client_test.dart`, and router/widget tests that boot through the auth harness. If a single end-to-end case is wanted later, add it as a normal widget test that runs under the existing VM/Chrome suites.
- [ ] **11.3** Broaden `ApiClient` coverage beyond task 1.19 — currently the five response-shape cases only.
  - Status: not done (description stale; partial coverage exists).
  - Context: `flutter_app/test/api_client_test.dart` now has 11 cases covering success envelope unwrap, failure envelope with `data:{}` (message/details/status), non-envelope 403 rejection, 401 envelope -> `UnauthorizedException`, 401 with no parsable body, SPA `index.html` fallback rejection, malformed JSON with JSON content-type, 204 delete, 204 on a read that expected data, and connection refused -> `NetworkException`. Add tests for the remaining gaps:
    - POST/PUT request body JSON encoding and content sent to server.
    - Query parameter encoding/passing.
    - 2xx bare-string acknowledgement / raw non-envelope success path (the path accepted for non-JSON `text/plain`/bare responses).
    - 4xx/5xx non-envelope and envelope error mapping (including `mapError`).
    - Timeout/cancellation path surfaced as `NetworkException`/expected API exception.
    - `onUnauthorized` callback invoked for 401 responses.
    - `onOrganizationDisabled` callback invoked for org-disabled 403 (and no callback for ordinary 403).
- [x] **11.4** Widget tests for the permission guard and the responsive list.
  - Status: done (existing coverage is sufficient).
  - Context: `flutter_app/test/responsive_list_view_test.dart` covers `ResponsiveListView` (desktop table, mobile card, tablet, empty state, hover/revealed actions, long-content wrapping, no-actions column, sortable headers, mobile sort control) — task 4.12 coverage. `flutter_app/test/router_test.dart` has a `permission guard` group covering missing-permission redirect and either-scope access for `/users/create` and `/users/edit`. Permission gating is router logic (`flutter_app/lib/routing/app_router.dart`), not a separate `PermissionGuard` widget.
- [ ] **11.5** Golden tests for the calendar month grid, day view, view event, and create/edit event forms.
  - Status: not done (month grid only).
  - Context: existing golden coverage is `flutter_app/test/golden/calendar_month_grid_golden_test.dart` with baseline `flutter_app/test/goldens/calendar_month_grid_june_2025.png`. Recommended missing goldens (add as deterministic fixed-viewport tests, following the month-grid pattern):
    - Event day view (`EventDayScreen`) with a few events (including overlap/empty-space case if practical).
    - Event details/view screen (`EventDetailsScreen`) in a populated state.
    - Create event form (`EventFormScreen` create mode) initial/default state.
    - Edit event form (`EventFormScreen` edit mode) loaded-populated state.
    - Optional but useful: one mobile-width variant for day view or event form if layout differs materially.
- [ ] **11.6** Ensure the suite runs on both VM and Chrome. **Partly done:** `flutter test` and `flutter test --platform chrome` both work; the socket-based tests skip on web because `dart:io`'s `HttpServer` is unavailable there — they skip explicitly rather than passing vacuously. Every widget test added in Phases 3–7 has been verified on both, and two failure classes found only on Chrome are now written down in the Phase 7 entry of `FLUTTER-CONVERT-NOTES.md`. **Not done:** a green full-suite Chrome run — see that entry for the counts and what is still unowned.
  - Status: partly done; needs a current full-suite Chrome result.
  - What needs to be done:
    1. Run the full Flutter suite on VM: `./teven verify` (or `cd flutter_app && flutter test`).
    2. Run the full Flutter suite on Chrome: `cd flutter_app && flutter test --platform chrome`.
    3. If failures appear, hook `FlutterError.onError` in the failing test/debug path as needed; Chrome can report `Test failed. See exception logs above.` with an empty stack trace (documented in `docs/FLUTTER-CONVERT-NOTES.md`, "2026-10-18 — Phase 7...", section "The Chrome run, and a bug this log has been describing for three phases without naming").
    4. Fix or explicitly skip (with reason) any remaining web-only failures; do not leave silent/vacuous passes.
    5. Record the final passing command(s) and counts in `FLUTTER-CONVERT-NOTES.md`, then mark this task done.
- [x] **11.7** Add an app-level error boundary surfacing `ApiException.details`. **Note:** `Application.kt:55-75` returns `cause.stackTraceToString()` in `error.details` on 500s, so server internals reach the client. Consider rendering `details` only behind a debug flag.
  - Status: done for current development needs.
  - Context: API errors are surfaced to users through existing UI error paths (`ErrorDisplay.fromException` in `flutter_app/lib/widgets/error_display.dart`, `FormCard`, and screen/list-specific handlers) rather than a single global Flutter error boundary. This is considered sufficient while the app is in development and server stack traces are intentionally useful. The old "9.8" reference in notes was not a checklist task; if a true global Flutter `ErrorWidget.builder`/uncaught-zone boundary is wanted later, track it as a new task.
- [ ] **11.8** Fix the known 500 stack-trace leak server-side, or suppress `details` in the UI.
  - Status: not done; keep server stack traces during development, but add a debug gate for UI detail display.
  - Context: confirmed in `backend/app/src/main/kotlin/alphainterplanetary/teven/Application.kt`: the `Throwable` handler returns `failure("Internal server error", cause.stackTraceToString())` and the 500 status handler returns `"Internal server error: who knows why"`. On the client, `ErrorDisplay.fromException` renders `details` whenever present. Practical path: keep backend stack traces for now; gate `details` rendering behind a build-time debug flag (for example `kDebugMode` or a `--dart-define=SHOW_ERROR_DETAILS=true` constant read by `ErrorDisplay`), defaulting to visible in debug/dev builds and easy to disable for release.
- [ ] **11.9** Tests for error display/details gating: an `ApiRequestException` surfaces its message, and `details` is hidden unless the debug flag is on. Also assert cancellation (9.6) does not surface an error to the user.
  - Status: not done; adjust scope to match 11.7/11.8 decisions.
  - Context: no separate "9.8" checklist task exists. With 11.7 considered done via existing error surfaces, this task should cover: `ErrorDisplay.fromException` (or the chosen common surface) shows `ApiRequestException.message`; `details` are shown only when the 11.8 debug flag is enabled; and a cancelled request (task 9.6, completed) does not surface a user-visible error in the affected flow.
- [x] **11.10** Full visual pass at all three size breakpoints, plus mobile browser widths and touch input.
  - Status: done (owner-verified during development).
  - Context: manually exercised during development; size breakpoints are considered satisfactory. Use `flutter_app/lib/core/layout/breakpoints.dart` as the reference if a future regression pass is needed.
---
