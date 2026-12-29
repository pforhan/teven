# Flutter Conversion — Completed phases

## Phase 0 — Scaffolding and build pipeline

Establishes that a Flutter web build runs locally and survives the Docker + Ktor pipeline. **Do this first**; it de-risks the whole port.

- [x] **0.1** Create `../flutter_app` via `flutter create --org com.teven --project-name teven_app --platforms=web flutter_app`. Verify `flutter_app/.gitignore` covers `.dart_tool/` and `build/`. Native platforms are added in Phase 11, not now. **Distribution ID is `alphainterplanetary.teven`** — set in `web/manifest.json` as `id` (task 0.7); the Dart package name stays `teven_app` since that is a source identifier, not a distribution one. Reuse the same ID for native `applicationId` / bundle id in Phase 11.
- [x] **0.2** Add to root `../.gitignore`: `.dart_tool/`, `.flutter-plugins*`, `*.iml`. Note root already has `build/` at line 31, which correctly covers `flutter_app/build/`.
- [x] **0.3** Add core dependencies: `flutter_riverpod`, `dio`, `go_router`, `flutter_secure_storage`, `shared_preferences`, `intl`, `table_calendar`, `json_annotation`.
- [x] **0.4** Add dev dependencies: `build_runner`, `json_serializable`, `freezed`, `freezed_annotation`, `riverpod_generator`. **`custom_lint` and `riverpod_lint` were dropped** — see the progress log in `FLUTTER-CONVERT-NOTES.md`; the solver cannot satisfy them alongside `json_serializable`. Revisit if generator lints prove valuable.
- [x] **0.5** Set `analysis_options.yaml` with `flutter_lints`, `require_trailing_commas`, and `prefer_final_locals`. Commit any lint suppressions with an inline justification.
- [x] **0.6** Add `ApiConfig` with a `baseUrl` that is **empty (relative) on web** and from `--dart-define=API_BASE_URL` on native. Document this asymmetry in a comment.
- [x] **0.7** Add `web/index.html` customization: app title `Teven`, theme color, and the `../teven.png` favicon copied from `frontend/public/teven.png`. Also set the PWA distribution ID: `web/manifest.json` gets `"id": "alphainterplanetary.teven"`. `flutter build web` has no `--application-id` flag, so the manifest `id` is where a web distribution ID belongs.
- [x] **0.8** Add a placeholder `HomeScreen` rendering app name + build version. Wire `flutter run -d chrome` and confirm it renders.
- [x] **0.9** **Call `usePathUrlStrategy()`** from `flutter_web_plugins` in `main.dart` so paths stay `/login`, `/register` instead of `/#/login`. Without this, invite links break.
- [x] **0.10** Build with `--no-web-resources-cdn` to self-host CanvasKit. Optional for local dev — the gstatic fetch resolves on a normal connection — but it removes a third-party runtime dependency and makes the build fully self-contained. Confirm the built page renders from `build/web` served over plain HTTP on `localhost`.
- [x] **0.11** Measure `build/web` bundle size. Compare against the React baseline (596 KB JS + 246 KB CSS) and record the number in `FLUTTER-CONVERT-NOTES.md`. Expect a regression.
- [x] **0.12** Add a Flutter stage to `Dockerfile`. **Deviation:** no Flutter SDK runs in Docker at all. The registry has no image new enough, and Flutter publishes no `linux/arm64` SDK, so the stage copies a bundle built on the host. See the progress log in `FLUTTER-CONVERT-NOTES.md`.
- [x] **0.13** Parameterize the frontend source with `ARG WEB_SOURCE` (`react` | `flutter`) so **both** pipelines remain buildable during the migration.
- [x] **0.14** Verify both `docker build` variants succeed and that the Flutter variant serves correctly through Ktor `staticResources("/", "static")` (`backend/app/src/main/kotlin/.../Routing.kt:56`). **Verified** — see the progress log in `FLUTTER-CONVERT-NOTES.md`.
- [x] **0.15** **Premise did not hold — no work needed.** Flutter 3.47.2's default service worker is a 784-byte stub that unregisters itself; there is no aggressive cache to version. `--pwa-strategy` is hidden and deprecated. Verified against the SDK source; see the progress log in `FLUTTER-CONVERT-NOTES.md`.

**Exit criterion:** `docker compose up --build` serves a Flutter page from Ktor on `localhost`, with correct path-based URLs, and `flutter run -d chrome` works against the same backend.

**Status: met,** with two caveats. `docker compose up --build` with `WEB_SOURCE=flutter` serves the Flutter app from Ktor on `localhost:2022`, deep paths and `?token=` included, with API routing still taking precedence (task 0.14). Not verified: `flutter run -d chrome`, and whether the address bar actually follows in-app navigation under the path strategy — the open question from the 0.9–0.11 entry, which needs a real browser. Both are Phase 1 work; Phase 1.1 can proceed regardless.

---

## Phase 1 — Data layer

Ports `src/api/*` (425 lines) and `src/types/*` (316 lines). Mechanical, but must model the envelope defensively.

- [x] **1.1** Port `ApiResponse<T>` / `ApiError` from `src/types/api.ts`. **Note:** the server's `failure()` helper sets `data = Unit`, so error bodies carry `data: {}` rather than `data: null` — see `backend/api/.../common/ApiResponse.kt:5`. Make `data` nullable.
- [x] **1.2** Port `PaginatedResponse<T>`. Offset/limit only — **no page numbers, no cursor, no total-page count**.
- [x] **1.3** Port `src/types/common.ts`, `roles.ts`, `permissions.ts`.
- [x] **1.4** Port `src/types/auth.ts` (83 lines) — includes `UserContextResponse` with `permissions: List<String>`, the UI gating source.
- [x] **1.5** Port `src/types/customers.ts`, `inventory.ts`, `organizations.ts`.
- [x] **1.6** Port `src/types/events.ts` (77 lines) — largest type file, includes `rsvps`, `inventoryItems`, nested `customer`/`organization`.
- [x] **1.7** Port `src/types/reports.ts`.
- [x] **1.8** Port all model classes to `freezed` + `json_serializable`. Run `build_runner`.
- [x] **1.9** Add `ApiException` hierarchy replacing `src/errors/*`: `UnauthorizedException`, `ApiException(message, details)`, `NetworkException`. **Consolidate** the ~20 copy-pasted `try/catch` unwrapping blocks into these rather than porting the duplication.
- [x] **1.10** Implement `ApiClient` on `dio` with: auth header injection, JSON envelope unwrapping, 401 → `UnauthorizedException`.
- [x] **1.11** Handle the two non-conforming server responses: bare-string bodies from `AuthorizationPlugin.kt:24,31` (e.g. `"User does not have the required permission"`), and 204 empty bodies. Model as nullable.
- [x] **1.12** **Do not treat non-JSON 200 as success.** An unmatched route with a verb other than GET/POST/PUT/DELETE falls through to the SPA handler and returns `index.html` with HTTP 200 (`Routing.kt:40-58`). Sniff `content-type` before decoding, as `apiClient.ts:44` already does.
- [x] **1.13** Use `flutter_secure_storage` directly for the token. Its web backend *"only works on HTTPS or localhost environments"*, which covers all local verification. Add a brief comment noting the container is served over plain HTTP on port 2022, so a non-localhost host will need either TLS or a `shared_preferences` fallback — deferred, not handled here.
- [x] **1.14** Port `AuthService` (`src/api/AuthService.ts`): login, logout, getToken, getUserContext, getUserDetails, updateUserDetails.
- [x] **1.15** Port `UserService`, `OrganizationService`, `CustomerService`, `InventoryService`.
- [x] **1.16** Port `EventService` — note `GET /api/events` **ignores `sortBy`** server-side despite being documented. Do not rely on it.
- [x] **1.17** Port `InvitationService`, `ReportService`, `RoleService`.
- [x] **1.18** Set a small default `limit` on event queries. `EventResponse` nests rsvps + inventory + customer + organization with **no server-side compression** (`ktor-server-compression` is absent). Default to `limit: 10`; make it configurable per screen.
- [x] **1.19** Write unit tests for `ApiClient`: envelope unwrapping, bare-string body, 204, non-JSON 200, 401.
- [x] **1.20** Unit tests for the service layer and the models, using the shared `FakeApiServer` harness.
  Split across three files: `test/api_client_test.dart` (1.19), `test/services_test.dart`, `test/models_test.dart`. What each file pins is listed in the 2026-10-09 entry of `FLUTTER-CONVERT-NOTES.md`.

  **Do not test** what the type system already guarantees. The value here is in the response-shape and permission logic, not in asserting that a freezed class round-trips.

  **Double convention for the rest of the port.** Only the parsing tests bind a real socket; everything above that layer crafts responses through `StubAdapter`. Applies to all the test tasks added in Phases 3–9.

---

## Phase 2 — Auth, permissions, routing

- [x] **2.1** Port `AuthProvider` → `authControllerProvider` (`AsyncNotifier`). Reproduce the boot sequence from `AuthContext.tsx:29-59`: read token → fetch `/api/users/context` → set or clear.
- [x] **2.2** Reproduce the single-flight 401 redirect. `AuthContext.tsx:16` uses a module-level `isRedirecting` flag; in Riverpod use a provider guard so concurrent 401s don't trigger repeated navigation.
- [x] **2.3** Add `hasPermission(permission)` and `permissions` as a Riverpod provider derived from `authControllerProvider`, replacing `usePermissions()` (`AuthContext.tsx:80-92`).
- [x] **2.4** Port `OrganizationProvider` (`src/OrganizationContext.tsx`): super-admin selected-org scope, persisted under key `selectedOrganization`.
- [x] **2.5** Port `ProtectedRoute` → `go_router` route guard. **Preserve OR-semantics** for array permissions: `App.tsx:62` passes `[MANAGE_USERS_GLOBAL, MANAGE_USERS_ORGANIZATION]` and `ProtectedRoute.tsx:22-25` treats it as `.some()`.
- [x] **2.6** Port all 21 routes from `App.tsx:38-68` with matching paths and param names (`eventId`, `customerId`, `inventoryId`, `organizationId`, `userId`).
- [x] **2.7** Reproduce the unauthorized redirect target. `ProtectedRoute.tsx:27` sends users to `/events`; the catch-all `App.tsx:67` sends to `/` or `/login`.
- [x] **2.8** Reproduce the branching behavior in `App.tsx:40-65`: when `userContext` is null **only** `/login` and `/register` exist. Otherwise the `/` subtree mounts.
- [x] **2.9** Port the login screen (`src/Auth.tsx`, 71 lines). Note the current `width: '25rem'` card is desktop-tuned.
- [x] **2.10** Port `AcceptInvitationPage` (176 lines). Must read the `?token=` query param **on web via path strategy** — this is the reason for task 0.9.
- [x] **2.11** Port `AlreadyLoggedInError` (16 lines), rendered when `POST /api/invitations/accept` rejects a logged-in caller with 400.
- [x] **2.12** Tests: permission OR-semantics, both unauthenticated route branches, 401 single-flight redirect.

---

## Phase 3 — Shell and navigation

The React shell is desktop-only (`navbar-expand-lg`). This phase establishes the responsive scaffold both targets share.

- [x] **3.1** Port `MainLayout` (52 lines) to a `go_router` `ShellRoute`. Reproduce the `loading` → "Loading..." gate from `App.tsx:34-36`. **Already done in Phase 2** — the `_AuthGate` in `main.dart` plus the redirect's loading short-circuit; nothing to add here.
- [x] **3.2** Define breakpoints: mobile `< 700`, tablet `700–1100`, desktop `> 1100`. Use `LayoutBuilder`, not device checks, so web resizing behaves.
- [x] **3.3** Build the responsive chrome: `NavigationDrawer` on mobile, `NavigationRail` at tablet, extended rail or sidebar at desktop.
- [x] **3.4** Reproduce the conditional nav items from `MainLayout.tsx:22-27` — each link gated on its `VIEW_*` permission. Six items, two of which are OR-gated (`VIEW_USERS_ORGANIZATION || VIEW_USERS_GLOBAL`, line 27).
- [x] **3.5** Reproduce `isSuperAdmin` determination: `MainLayout.tsx:10` derives it from `hasPermission(VIEW_USERS_GLOBAL)`.
- [x] **3.6** Port `OrganizationSelector` (64 lines) — super-admin org switcher in the chrome.
- [x] **3.7** Port `QuickOrganizationPickerModal` (102 lines) — becomes a bottom sheet on mobile, dialog on desktop.
- [x] **3.8** Build the non-super-admin variant of the org display (`MainLayout.tsx:36`): a static org name label, no picker.
- [x] **3.9** Port the Profile nav link and Logout action.
- [x] **3.10** Replace the Bootstrap `#f8f9fa` page background and `#3174ad` primary with a Flutter `ColorScheme`, so screens land close to the current visual weight. Record chosen hex values in a comment for traceability.
- [x] **3.11** Replace icons. `react-icons/fa` gives ~6 glyphs; **the `bi bi-*` Bootstrap Icons were never installed** and currently render as empty `<i>` tags — do not attempt parity, use Material icons throughout.
- [x] **3.12** Confirm the shell renders at all three breakpoints **in a web browser**. Screenshotted at 500 / 900 / 1400 px against the live backend, signed in as a seeded user. **This pass found a layout bug every widget test had missed** — see the 2026-10-13 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **3.13** Widget tests for the responsive chrome: nav items appear and disappear at each breakpoint, and `NavigationDrawer` / `NavigationRail` / sidebar render at mobile / tablet / desktop. Pin sizes rather than relying on a real browser — 3.12's real-browser pass stays as the manual check, and it earns its place: it caught a positional bug that no presence assertion here could see.
- [x] **3.14** Fix the organization display in the sidebar — only a chevron was visible. **Fixed.** See the 2026-10-13 entry in `FLUTTER-CONVERT-NOTES.md`: `DropdownButton` has three text paths that do not agree, all three of them defaulted to the light-container ink, and the static org label had the identical bug. Pinned by a contrast-ratio test that fails at 1.0:1 without the fix.
- [x] **3.15** Double-check the vertical sidebar against React. **Answered: the React app does have an across-the-top bar, and the port's rail is a deliberate redesign rather than parity.** Cost of the trade, stated plainly: it is **not** visually faithful, and anyone comparing the two side by side will notice immediately. That is the price of reachability — the React navbar's own contents were unreachable on small screens — and it is the kind of decision worth revisiting if the team would rather match the current look and accept the responsive gap. See the 2026-10-13 entry in `FLUTTER-CONVERT-NOTES.md`.

---

## Phase 4 — CRUD list screens

Covers `TableView.tsx` (90 lines) plus six list screens (~676 lines). **Redesign, not port.** Tables become responsive lists.

- [x] **4.1** Build a shared `ResponsiveListView` replacing `TableView.tsx`: data-table layout at desktop, card layout at mobile.
- [x] **4.2** Reproduce hover-revealed row actions. `TableView.tsx:17-18` exposes `onRowMouseEnter`/`onRowMouseLeave` purely so buttons appear on hover, across 6 call sites. On mobile use always-visible trailing actions or a long-press menu; **web may keep hover** behind a `kIsWeb` branch.
- [x] **4.3** Reproduce hover tooltips (`OverlayTrigger` in 5 files). Same `kIsWeb` treatment; use `Semantics` labels for accessibility on native.
- [x] **4.4** Port `CustomerList` (134 lines): search, paginated table, create/edit/delete.
- [x] **4.5** Port `InventoryList` (144 lines). **Done** — search, sort by name or quantity, create, delete. The `events` list is capped at 3 per row with a `+N more` count, and that cap is the one place this screen is not a transcription: the list is unpaginated server-side on `GET /api/inventory` too, not only on `GET /api/inventory/{id}`. Delete uses `confirmDestructiveAction` (4.8). The server-side N+1 behind it is **10.21**. See the 2026-10-14 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **4.6** Port `OrganizationList` (134 lines), gated on `VIEW_ORGANIZATIONS_GLOBAL`. **Done**, including the one thing that is *not* shared with the other two lists: this screen is deliberately **not** scoped to the selected organization. Delete uses `confirmDestructiveAction` (4.8). See the 2026-10-14 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **4.7** Port `UserList` (264 lines) — the largest list screen. Includes role display and sort controls. **Two** delete flows (`UserList.tsx:79,94`), both via `confirmDestructiveAction` (4.8); the user one still calls an endpoint that does not exist (10.12). **Done.** The only screen in the app that renders **two** tables in one route — unused invitations above the users — and the only one whose manage-gate ORs two scopes (`UserList.tsx:25`). "Create Invitation" is **omitted**: `UserList.tsx:206` toggles an inline form (182 lines) that is task 5.7, and there is no route for it, so a button would open nothing. See the 2026-10-15 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **4.8** Port the 6 `window.confirm` delete flows as async dialogs (`CustomerList.tsx:60`, `InventoryList.tsx:60`, `OrganizationList.tsx:51`, `UserList.tsx:79,94`, plus events in Phase 7). **Done as one shared widget rather than six dialogs** — `confirmDestructiveAction` in `lib/widgets/confirm_dialog.dart`. **6 of 6 wired**: 4.4 added the customer's, 4.5 and 4.6 the inventory and organization ones, 4.7 both of the user screen's, 7.5 the event list's, and 7.6 the event details one. The *consequence* of a confirmed delete (refetch vs redirect) stays at the call site in every case, because `UserList.tsx:94` deletes an invitation and `EventDetails.tsx:49` navigates away. See the 2026-10-14 and 2026-10-20 entries in `FLUTTER-CONVERT-NOTES.md`.
- [x] **4.9** **Reopened and implemented — pagination is now real.** Originally closed as "premise did not hold": `grep` finds no pagination control in any React list, and all four fetch a single fixed page (`CustomerList.tsx:27` uses `25, 0`) with no way to reach the rest, so there was genuinely nothing to *port*. Reopened because adding paging is a **product decision**, and it was made. The page *size* stays 25 — the original's own number, now `kListPageSize` — and what is new is a way to ask for the next one. Seamless loading on scroll, with a "Load more" button as the reachable floor. Applies to all four list screens. **This is a divergence from the original, not parity:** the React app can only ever see the first 25 rows, and now this one can see all of them. See the 2026-10-15 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **4.10** Port the search-debounce pattern. The React lists use plain `useState`; pick a deliberate debounce and note the interval.
- [x] **4.11** Verify sort controls against each endpoint. **`sortBy` is silently ignored on `/api/events`**, and `GET /api/events` defaults `sortOrder` to `asc`. **Verified against every DAO rather than taken on the plan's word, and the answer is a table, not a yes/no.** Three of the five list screens agree with the server; the customer screen offers **three sort headers the server ignores** (`CustomerDao` switches on `name` alone and falls back to `id`), which is the one real mismatch and is left as-is under the parity rule. Events remain the outlier and stay **10.11**. See the 2026-10-15 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **4.12** Widget tests for `ResponsiveListView`: table layout at desktop, card layout at mobile. **Split** — the third case in the original wording (the truncated `events` list on an inventory row) needs 4.5's screen, so it is now **4.13**.
- [x] **4.14** **Stop the list flashing on every search. Done — and the retained rows were cheaper than any of the three options filed here.** A search is now **silent**, exactly as it was in React: `TableView` had no loading state at all, so there is no indicator that the rows are stale — a deliberate trade, recorded at `PagedListView.stale`. It also fixed a second divergence nobody had written down: React rendered the error banner **and** the previous table together, and the port now puts the banner above the stale rows. See the 2026-10-15 entry in `FLUTTER-CONVERT-NOTES.md`.

- [x] **4.13** Widget test for the truncated `events` list on an inventory row — 4.12's third case, held back because it needs `InventoryList` (4.5). Rides with that task. **Done with 4.5** — four cases in `inventory_list_screen_test.dart`: never used, all shown under the cap, truncated with a `+N more` count, and the cap applied **per row** rather than across the list.

---

## Phase 5 — Forms (non-event)

~640 lines across seven forms, plus `CreateInvitationForm` (182). ~70 raw HTML inputs become explicit `TextFormField`s.

- [x] **5.1** Establish a form convention: `TextFormField` + `InputDecoration` + `Form` `GlobalKey`, validators replacing HTML `required`. **No form library** — the React code has none, so this is a free choice.
- [x] **5.2** Port `CreateCustomerForm` (146 lines) and `EditCustomerForm` (139 lines).
- [x] **5.3** Port `CreateInventoryForm` (140 lines) and `EditInventoryForm` (132 lines).
- [x] **5.4** Port `CreateOrganizationForm` (59 lines) and `EditOrganizationForm` (86 lines).
- [x] **5.5** Port `CreateUserForm` (168 lines) and `EditUserForm` (153 lines).
- [x] **5.6** Port `Profile` (78 lines) and `EditProfileForm` (87 lines) to `/profile`.
- [x] **5.7** Port `CreateInvitationForm` (182 lines). **Also the first real end-to-end test of the invite link** (carried over from Phase 2): mint an invitation here, then open `${Uri.base.origin}/register?token=...` cold and accept it, confirming the account is created and the app redirects to `/login`. This is the one flow the whole `usePathUrlStrategy` decision exists to serve, and Phase 2 could not exercise it — there was no way to mint a token. The server side is already proven (`/register?token=nonsense` survives the Ktor SPA fallback and reaches `GET /api/invitations/validate` intact); what remains is the success path and the link generated by 5.10.
- [x] **5.8** Port `InventoryAssociationEditor` (143 lines) — shared component, largest in `common/`.
- [x] **5.9** Replace HTML input types with Flutter pickers: `type="date"` → `showDatePicker`, `type="time"` → `showTimePicker`, `type="number"` → numeric `TextFormField` with `FilteringTextInputFormatter`, `type="email"` → `RegExp` validator. **The date picker's range was wrong and has been fixed** — it capped the last selectable day at *today*, which made the event date impossible to set forward on both event forms, and made editing a future-dated event throw. The bound is now the end of 2100, matching the original's unbounded `<input type="date">` and the calendar's own horizon; the date-of-birth field, which genuinely wants a past-only bound, now says so at its call site. See the 2026-10-20 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **5.10** **Fix the invite-link bug surface.** `UserList.tsx:157` and `CreateInvitationForm.tsx:74` build `${window.location.origin}/register?token=`. Derive the origin from `Uri.base` — no native path needed, since invitees receive a link they open in a browser. Ensure the link is not token-dependent on any in-app state.
- [x] **5.11** Two-column `col-lg-*` layouts become single-column scrolls on mobile; modals become bottom sheets. Apply to all seven forms.
- [x] **5.12** Verify `EditUserForm` gating. `App.tsx:63` gates it on `MANAGE_USERS_GLOBAL` only, while `App.tsx:62` gates create on either global or org — this asymmetry is likely a bug; confirm intent before porting.
- [x] **5.13** Widget tests for the form convention: required-field validators reject empty input, and the invite link built in 5.10 is derived from `Uri.base` and carries the token as a query param. The forms are the largest surface in the port and the least covered, so start with one representative form rather than all seven. **Done** — and the origin derivation turned out to be wrong on every non-http scheme, which is the finding worth keeping. See the 2026-10-16 entry in `FLUTTER-CONVERT-NOTES.md`.

---

## Phase 6 — Event forms (highest risk)

`CreateEventForm.tsx` (518) + `EditEventForm.tsx` (442) = **960 lines**, the densest code in the app. Budget 5–7 days.

- [x] **6.1** Inventory every field and every conditional in both forms. **Relocated and re-scoped** — it asked for the map "in the PR description", which this repo does not have, so it lives in `FLUTTER-CONVERT-NOTES.md` instead. It was also written to be produced *before* the code, which is moot now that both forms exist; it is discharged in the Phase 6 entry of `FLUTTER-CONVERT-NOTES.md` as a **verification pass** against what was built. The pass found a real divergence — see that entry.
- [x] **6.2** Port the ~20 `useState` fields per form to `TextEditingController`s.
- [x] **6.3** Port the three nested modals in each form.
- [x] **6.4** Port cross-form logic: auto-fill event location from the selected customer's address.
- [x] **6.5** Port `locationManuallyEdited` tracking — once the user edits location, stop overwriting it from the customer address.
- [x] **6.6** Port the org-scoping cascades that refetch customers/users/inventory when the selected organization changes.
- [x] **6.7** Port `staffInvites` handling. This is the **only** mechanism for event staffing — the staff endpoints documented in `API.md:343-351` **do not exist** server-side.
- [x] **6.8** Port inventory association within the event form.
- [x] **6.9** Handle the `PUT /api/events/{id}` response, which returns `data: "Event with ID N updated"` — a **bare string, not a DTO**.
- [x] **6.10** Wire the create/edit routes to the new screens so list and calendar views refresh via navigation.
- [x] **6.11** End-to-end test the full create flow and the full edit flow, including customer-address autofill and org switching. Done: `test/event_form_test.dart` (validation, autofill, edit load/submit).

---

## Phase 7 — Calendar, list, details, RSVP

- [x] **7.1** Rebuild `EventCalendar.tsx` (329 lines) as a `table_calendar` month grid. **Explicitly dropping:** week / work-week / day / agenda views, drag-to-select slot creation, and the hover-to-reveal "Create Event" placeholder (`EventCalendar.tsx:26-68`, which needs a 100 ms mouseleave timer purely to avoid flicker). **See the Phase 7 entry in `FLUTTER-CONVERT-NOTES.md`** — tap-to-create survives (it is the `action === 'click'` branch, not drag-select), and 7.4 came along with it because a bar cannot be drawn without a colour.
- [x] **7.2** Replace drag-to-select with **long-press-a-day** to open the create form prefilled with that date. **Done, and the gesture is split by the device that made it: a mouse click creates, a finger has to long-press, and a finger's tap does nothing.** The tap is inert because there is nothing for it to open — the app has no day view, which is the gap **7.11** was filed for; when that lands, the tap opens the day and the long press stays as the create gesture. **Divergence from the original, and a deliberate one:** the React calendar had one gesture (a click) for one device class; this has two, plus one line of hint text under the grid. See the 2026-10-20 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **7.3** Add the Create Event affordance to **both** event pages. There are three in the React original, not one: the calendar header button (`EventCalendar.tsx:253`), the list-page header button (`EventListPage.tsx:168`), and the hover-to-reveal placeholder (`EventCalendar.tsx:26-68`). All three gate on `MANAGE_EVENTS_ORGANIZATION`, derived independently in each file. The placeholder is *replaced* as the original task describes — a FAB on mobile, a `+` on web — and the two buttons are *added* alongside it. **Two of the three landed with 7.1/7.5; the FAB does not** — see the progress log in `FLUTTER-CONVERT-NOTES.md`. **Both buttons intercept before navigating:** a `VIEW_USERS_GLOBAL` user with no selected organization opens `QuickOrganizationPickerModal` and navigates only after a selection, rather than landing on the create form's "Organization Required" card and having to tap through it. **Settled** on one `CreateEventButton` with a nullable `resumeUrl`, so the pending-navigation question is answered once rather than per file.
- [x] **7.4** Reproduce `eventPropGetter` / `dayPropGetter` styling, including today's `#e7f0f7` highlight. **Landed with 7.1** rather than separately: `CalendarStyle` in table_calendar 3.3.0 has no full-cell today highlight (only the `todayDecoration` dot), so the day cell is written by hand — which the colour is inseparable from.
- [x] **7.5** Port `EventListPage` (240 lines): title, date, time, description, customer, RSVP columns → responsive rows. **One deliberate divergence: a "Calendar view" button.** The React original links *out* to this list (`EventCalendar.tsx:253`) but has no way back — the only route to the calendar is the nav rail's "Events" item, which is a drawer on a phone. The port adds the missing half, beside the search box, so the two screens are mirror images; see the progress log in `FLUTTER-CONVERT-NOTES.md`.
- [x] **7.6** Port `EventDetails` (277 lines), including the two `window.confirm` flows — via `confirmDestructiveAction` (4.8), and note the delete navigates away rather than refetching — and the `RsvpWidget` (72 lines) — drop-in RSVP posting `availability: "available" | "unavailable"` as a **free-form string**, not an enum.
- [x] **7.7** Port `OtherEventsPanel` (97 lines). **The widget already existed** — it was written in Phase 6 as a supporting piece for the create and edit forms — so what was missing was everything around it, and one thing inside it that a seeded database could not have revealed. **Done**, with three deliberate divergences and one backend file touched (dev-only seed data). See the 2026-10-20 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **7.8** **Replace `moment` with `intl` + `DateTime`.** **Closed by 7.19:** the last fragile site — `create_event_screen.dart`'s dead `DateTime.tryParse('$dateParam $startTimeParam')` and the `startTime` / `endTime` / `time` query parameters it read — is gone; `?date=` stays. The port never used `moment` (`local_date.dart` formats from `DateTime` fields; `EventResponse.startAt` builds from components). The React app's `moment` usage disappears with 10.3.

- [x] **7.9** **Every timestamp on the wire is unambiguous.** Superseded by Phase 7A; **closed by 7.21** (legacy event `date`/`time` retired; event instants are offset-bearing `startsAt` + `timezone`).

  **The old wording of this task is withdrawn.** It asked for the opposite of what the app should do: *"Do not silently re-interpret as UTC; keep naive local semantics to match current behavior."* Naive-local was right **only** while the app had no way to know a better one. The rules it is replaced with are in the design doc under *Time zones → On the wire*.

  **What "closed" means, concretely:** no DTO carries a naive date-time, no column stores one, and the client has no code path that reads a timestamp without being told which zone to read it in. Phase 7A gets there in stages — 7.14 (invitations), 7.18 (events), 7.21 (the legacy event fields retired) — and **this checkbox closes when 7.21 lands.**

- [x] **7.10** Route `/events/rsvps/requested` into the UI. It is **undocumented in `API.md`** but real (`EventRoutes.kt:118`). Confirm whether the React app uses it — if not, decide whether to expose it. **Both halves are settled: the React app does *not* use it** — `RsvpWidget.tsx` was the only thing that ever fetched it, it was added in the same commit as the route (`f13ae83`), and it has never been imported by anything since. **The port exposes it**, as a card on the calendar — the app's landing page, and the place where a pending request is already marked in orange on the event's bar. What is left here is whether the card belongs there rather than somewhere else; moving it is a one-line change to the calendar screen. See the 2026-10-20 entry in `FLUTTER-CONVERT-NOTES.md`.
- [x] **7.11** **A day view for day selection.** No hourly schedule widget exists that avoids a hand-built grid, so the view reuses [OtherEventsPanel] — its fetch, stale-response guard, sort and states, plus the row render — and carries a create [FloatingActionButton] that reuses [CreateEventButton.createForDay]. Route `/events/day?date=YYYY-MM-DD` (`AppRoutes.eventDayUrlForDay`); the permission gate is the same `VIEW_EVENTS_ORGANIZATION` as the calendar. The split by device from 7.2 is unchanged: a mouse click still creates, a finger's long press still creates, and a finger's tap now opens this view; the hint names both touch gestures. Tests: `test/event_calendar_screen_test.dart` (touch-tap → day view, hint) and `test/event_day_screen_test.dart` (panel, affordance).
- [x] **7.12** Tests for the calendar's date handling, which is where the fragile logic lives: naive-local date construction (7.8/7.9), and the month grid rendering the right events on the right days. Golden tests for the grid itself are 12.5 — here it is the placement logic, not the pixels. **The placement half landed with 7.1** (`test/event_calendar_screen_test.dart`, four cases); the naive-local construction is covered by the existing `models_test.dart` case, so what is left is the golden half, which 12.5 owns. **Marked complete:** placement and date-construction coverage are in place; the calendar month-grid golden lives under task 12.5.

---

## Phase 7A — Timezones

The app has **no concept of a time zone anywhere** — not in the database, not in the API, not in the Flutter app. Every date and time is a string, read in whatever zone the reader happens to be in. This phase fixes that: **capture the zone in everything, API and backend included.**

**The model, the decisions behind it, and the order the work lands in are in [`FLUTTER-CONVERT-DESIGN.md`](FLUTTER-CONVERT-DESIGN.md) under *Time zones*.** The survey that produced these tasks is in [`FLUTTER-CONVERT-NOTES.md`](FLUTTER-CONVERT-NOTES.md) under 2026-10-21, and the per-defect inventory is in that file's *Time zone discrepancies* table.

Three things to carry into every task below:

- **Three zones, kept apart.** The organization's (its home clock), the event's (its identity), and the reader's (what things render in). The reader's resolves: **local override → device zone → the organization's zone → UTC**.
- **The reader's override is local-only** — `shared_preferences`, never the server. A detected zone is a property of the device, not the account.
- **On the wire:** an instant carries an offset, a wall clock carries its zone, a day is a day, and the server never guesses — a naive timestamp is a **400**.

**The React app's event screens break at 7.21** and are restored by 7.22. That is an accepted cost, and the ground rule above is amended for it.

### The tasks

- [x] **7.13** **Pin the server's clock and its time zone.**

  The JVM's zone and the Postgres session zone are two independent defaults that agree by accident, and there is no `Clock` seam, so no temporal logic is testable.

  - `../docker-compose.yml`: `TZ: UTC` on `db` and `backend`, plus `PGTZ: UTC` on `db`. `Dockerfile` (final stage): `ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC"`. `gradle.properties`: `-Duser.timezone=UTC`.
  - Add `single<Clock> { Clock.systemUTC() }` to `app/di/KoinModule.kt`; inject it into `InvitationService`, `InvitationDao` and `InventoryDao`, replacing the five static `now()` calls (`InvitationService.kt:57,67,82`, `InvitationDao.kt:83`, `InventoryDao.kt:166`).
  - **Collapse the duplicated expiry check.** SQL (`InvitationDao.kt:83`) and Kotlin (`InvitationService.kt:67,82`) judge the same expiry against two clocks. The DAO filter should be an index-friendly pre-filter; Kotlin decides.
  - Leave `AuthServiceImpl.kt:46` alone — epoch millis are zone-independent.

  Verify: `./teven verify-backend`; `docker exec teven_backend date` and `psql -c "SHOW timezone"` both UTC; a fixed-`Clock` test drives an invitation past its expiry.

- [x] **7.14** **Type the date columns that are not events, and make an invitation's expiry a real instant.**

  | Column | Today | Becomes |
  |---|---|---|
  | `invitations.expires_at` | `TIMESTAMP` | `TIMESTAMP WITH TIME ZONE` |
  | `invitations.created_at` | `TIMESTAMP` + `CURRENT_TIMESTAMP` | `TIMESTAMP WITH TIME ZONE` + `CurrentTimestampWithTimeZone` |
  | `staffhours.date` | `varchar(255)` | `date` |
  | `inventoryusage.usage_date` | `varchar(255)` | `date` |
  | `staff_details.date_of_birth` | `varchar(20)` | `date` (declaration only — 10.13 creates the table) |

  - **`timestamp()` is not a `timestamptz`** — `timestampType()` delegates to `dateTimeType()`, which Postgres returns as `"TIMESTAMP"`. Use **`timestampWithTimeZone()`**, which gives a `Column<OffsetDateTime>`. `exposed-java-time` is already a dependency.
  - **A day is a day.** `staffhours.date` and `date_of_birth` must not gain a zone.
  - `core/user/Invitation.kt` — `expiresAt` and `createdAt` become `Instant`. The DAO's comparison becomes `greaterEq OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)`; the two Kotlin checks become `isAfter` / `isBefore` against `clock.instant()`.
  - `InvitationResponse.expiresAt` / `.createdAt` serialize as offset-bearing ISO 8601, not `LocalDateTime.toString()`'s naive form.
  - `CreateInvitationRequest.expiresAt` accepts an offset-bearing ISO string, parsed with `OffsetDateTime.parse`. **A malformed value must be a 400, not a 500** — catch the `DateTimeParseException` and answer with `failure(...)`.
  - **Schema regeneration:** the dev database is dropped and recreated. `createMissingTablesAndColumns` will not change a column's type, and this project has no migration path.

  Verify: `./teven verify-backend`; an invitation's expiry round-trips with an offset.

- [x] **7.15** **Give an organization a home time zone.**

  - `data/organization/Organizations.kt` — `val timezone = varchar("timezone", 64)`.
  - `OrganizationResponse.timezone: String` — **required**, so every consumer sees it. `UserResponse.organization` and `EventResponse.organization` are `OrganizationResponse`s, so the zone rides along everywhere, and the reader's own organization's zone comes from the auth context with **no extra fetch**.
  - `CreateOrganizationRequest.timezone: String` — **required**, so an organization is never created or edited without a zone. `UpdateOrganizationRequest.timezone: String` — **required**; there is no "unchanged" value any more, an update always carries the new zone.
  - **Validate server-side:** an unknown id is a **400**, not a 500 (`ZoneId.of` throws `ZoneIdRulesException`). The check is `ZoneId.getAvailableZoneIds().contains(id)`.
  - **The client owns the picker list, the server owns the validation.** The Dart list is a subset of Java's, which is what makes the pairing safe — the client can only ever send a zone the server accepts. Verify that rather than assuming it.
  - **Seed distinct zones** so the interesting cases are visible: the two seeded test organizations get `America/New_York` and `Pacific/Auckland` (Auckland because it is UTC+13 in summer and UTC+12 in winter, and because it is on the other side of the date line). The bootstrap "Teven" organization gets `UTC`.
  - Schema regeneration, as 7.14.

  Verify: `./teven verify-backend`; `GET /api/organizations` shows the zone; a bogus zone answers 400.

- [x] **7.16** **Add the `MANAGE_ORGANIZATION` permission.**

  The org-scoped counterpart to `MANAGE_ORGANIZATIONS_GLOBAL` — it is what lets an **Organizer** set their organization's zone.

  - `core/security/Permission.kt` — add `MANAGE_ORGANIZATION`. `app/InitialSetup.kt` — grant it to the seeded **Organizer** role. `../flutter_app/lib/models/permissions.dart` — add the client constant; this is one of the 18 that 10.16 covers, added early for the same reason `MANAGE_CUSTOMERS_GLOBAL` was.
  - **Enforce it in the service, not only on the route.** 10.22 is still open: the permission plugin does not short-circuit, so a route-level `withPermission` is not a guard today. `OrganizationService.updateOrganization` takes the caller's id and allows the update when the caller holds `MANAGE_ORGANIZATIONS_GLOBAL`, **or** holds `MANAGE_ORGANIZATION` and the target is their own organization. Otherwise `AuthorizationException`.
  - **`OrganizationRoutes` passes the caller's id down**, and the route's `withPermission` widens to accept either permission — the *scoping* lives in the service.
  - **The read path needs the same treatment, or the edit screen cannot load.** `GET /api/organizations/{id}` is gated on `VIEW_ORGANIZATIONS_GLOBAL`, which an Organizer does not hold. Widen it the same way, with the same service-level scoping.

  Verify by signing in as the seeded Organizer: their own organization reads and writes; **another** organization's answers 403.

- [x] **7.17** **Flutter: the time zone foundation.**

  Adds `timezone: ^0.11.2` (the IANA database — Dart's `DateTime` converts between local and UTC and nothing else) and `flutter_timezone: ^5.1.1` (the device's IANA id — `timeZoneName` gives an ambiguous abbreviation). Justify both in the commit message.

  - **Initialize the embedded database** (`timezone/data/latest.dart`), not the browser variant, which fetches a `.tzf` at runtime. Record the bundle-size cost against task 0.11's baseline in the progress log.
  - **A `TimeZoneService`** wrapping the package: `locations` for the picker; `offsetAt(zoneId, instant)` (DST-aware); `wallClockAt(instant, zoneId)`; and `instantAt(localDate, localTime, zoneId)` — which must **reject a wall clock that does not exist** (`02:30` on a spring-forward morning) and **flag one that happens twice** (`02:30` on a fall-back morning), rather than silently picking an occurrence.
  - **A `TimeZoneController`** resolving the reader's zone in the order settled above, exposing the effective zone, the detected zone, the override, and `setOverride(String?)` — `null` clears the override and falls back to detection. The override lives in `shared_preferences` under its own key and is never sent to the server.
  - **A shared `TimeZoneField` widget** (used by 7.19 and 7.23): shows the zone with its current offset; opens a searchable sheet (mobile) or dialog (desktop) listing every zone, grouped by offset, current value pre-selected; **marks the organization's zone** as the default; and **de-emphasizes itself when it agrees with that default**.
  - **A "Time zone" row on the profile screen** showing the detected zone and any override, with the same picker. This is where "see and override the detected timezone" lives.
  - **Tests override the detector** — `flutter_timezone` is a platform plugin and cannot answer in a headless VM test. Follow the `tokenStoreProvider` pattern (`test/support/fakes.dart`). **Verify the web implementation returns an IANA id**, not an abbreviation or an offset: the plugin's web path differs from its native one, and the browser is the platform this app ships on.

- [x] **7.18** **An event becomes an instant plus a zone.**

  - `data/event/Events.kt` — drop `date` and `time`; add `val startsAt = timestampWithTimeZone("starts_at")` (**not** `timestamp()` — see 7.14) and `val timezone = varchar("timezone", 64)`.
  - `EventResponse` **gains** `startsAt: String` (offset-bearing ISO 8601) and `timezone: String`, and **keeps** `date` and `time` — now computed by the server from `startsAt` in the event's own zone. Keeping them is what keeps the React app alive until 7.21.
  - `CreateEventRequest` / `UpdateEventRequest` **accept both shapes** for one commit: the new `startsAt` + `timezone`, and the legacy `date` + `time`, resolved as a wall clock in `timezone` (defaulting to the caller's organization's zone). A naive `startsAt` is a **400**.
  - **`GET /api/events` gains a `timezone` query parameter.** `startDate` and `endDate` stay local dates; the server converts the pair into an instant range. **`timezone` absent** → the caller's organization's zone → UTC when there is no organization scope. The upper bound is **exclusive** (`endDate.plusDays(1).atStartOfDay(zone)`), because a fall-back day is 25 hours long and a naive `23:59:59` would drop its last hour.
  - **`ORDER BY startsAt` replaces `ORDER BY date`** — `date` and `time` were never combined, so same-day ties sorted arbitrarily. Ordering by the instant makes it deterministic and correct.
  - **Seed data** writes `startsAt` and `timezone`, deliberately spread across zones and across a DST boundary.
  - Schema regeneration, as 7.14.

  The Flutter client is unaffected by this commit — it keeps reading `date` and `time`, which now mean "the event's own local date and time".

- [x] **7.19** **The event forms pick a zone, and send an instant.** **Done.** `TimeZoneField` lands between the date and the time on both forms. The create form defaults to the reader's effective zone and to today 10:00 in that zone (wall clock unchanged when the zone changes); the edit form loads the event's own zone and its wall clock. Request models drop `date`/`time` and send `startsAt` (offset-bearing, at the event's date in the chosen zone) + `timezone` — the update always sends both. The dead `?startTime`/`?endTime`/`?time` path and its fragile parse are gone; `?date=` stays (**closes 7.8**). `EventResponse` now carries `startsAt`/`timezone` on the client (keeping `date`/`time` for 7.20's readers). Verified: 09:00 `Europe/Berlin` on 2026-03-04 resolves via `TimeZoneService` to `2026-03-04T08:00:00Z` with `+01:00` (CET); recomputing the same wall clock in the same zone yields the same instant (`./teven verify` green, 442 tests).

- [x] **7.20** **Every event surface renders in the reader's zone.** **Done.** `EventResponse` now exposes `instant` plus explicit zone conversions (`wallClockIn`/`dateIn`/`timeIn`) via `lib/core/util/local_date.dart`; it never picks a zone. Calendar, list, details, day/panel, and RSVP surfaces render in the reader's effective zone (calendar buckets by `dateIn(readerZone)`; details show the event's own zone when different). `ListQuery` gained `timezone`; date-windowed event queries (calendar month, list start-date filter, other-events panel day window) send reader-zone local dates plus `timezone` (forms pass `queryTimezone` for event-zone double-booking checks). Invitation expiry uses `formatInstantDate`; `user_list_screen.dart`'s local `formatDate(String)` was removed. The naive-local `EventResponse` time group was deleted and 7.20-affected tests were rewritten for explicit/UTC reader-zone semantics. Verified: `./teven verify` green (analyze clean, format clean, 436 tests passed).

  - **`EventResponse` gains the conversions, and they take the zone as an argument** — the model never picks a zone itself. `instant` (UTC), `wallClockIn(zoneId)`, `dateIn(zoneId)`, `timeIn(zoneId)`.
  - **The calendar** — the day an event lands on is its date **in the reader's zone**. This is the change that matters most: an event at 02:00 Berlin is on the **previous** day in New York, and one at 23:00 Berlin is on the **next** day in Auckland. The grid keys on `yyyy-MM-dd` today (`event_calendar_screen.dart:427`); the key becomes the reader's-zone date of the instant. The "today" highlight and the focused month follow too.
  - **The event list** — the Date and Time columns render in the reader's zone (`:196`, `:204`).
  - **The event details screen** — the meta items render in the reader's zone, and the **event's own zone is shown alongside when it differs** ("9:00 AM · Europe/Berlin"). Both are worth seeing: they are two different questions, and the event was scheduled against the second one.
  - **The other-events panel** — the heading date and the row times render in the reader's zone, and it **queries** the reader's-zone date, or it lists the wrong day.
  - **The RSVP widget** — the "date at time" line renders in the reader's zone.
  - **The user list's invitation expiry** — now an instant (7.14), so it must be converted explicitly. **This also retires the second date formatter**: fold `user_list_screen.dart:646`'s `formatDate(String)` into `lib/core/util/local_date.dart`. There should be **one** place that turns a `DateTime` into a wire date.
  - **The date-windowed queries send the zone.** The calendar's month window, the event list's "Start Date" filter and the panel's single-day window all send local dates **in the reader's zone** plus the zone itself. `ListQuery` gains a `timezone` field.
  - **A date of birth is not a time.** `StaffDetails.dateOfBirth` is a day; it is never converted and never picks up a zone.
  - **The tests that assert the old semantics are rewritten, not adjusted** — `models_test.dart`'s `naive-local event times` group is deleted, and the `DateTime.now()`-relative assertions in the calendar and list tests become explicit-zone assertions. 7.25 writes the replacements.

- [x] **7.21** **Retire the legacy event date and time.** **Done (closes 7.9).** Backend drops `date`/`time` from `CreateEventRequest`/`UpdateEventRequest`/`EventResponse` and removes legacy wall-clock resolution (`EventService`); `startsAt`+`timezone` are the only event time input (required together on create, both-or-neither on update). A naive `startsAt` (no offset, `OffsetDateTime.parse` fails) and an unknown `timezone` return **400** (`BadRequestException` → `failure(...)` via `StatusPages`). Flutter `EventResponse` drops `date`/`time`; `edit_event_screen.dart` loads the event’s wall clock via `event.wallClockIn(event.timezone)`. React event screens would break, but **7.22 is will-not-do** (React retired). Verified: `./teven verify-backend` green; `./teven verify` green (436 tests).

- [x] **7.22** **will not do: Patch the React client for the new event shape.**. React app is considered retired as of now.

- [x] **7.23** **The organization's time zone in the UI.** **Done.** `OrganizationResponse`/`CreateOrganizationRequest`/`UpdateOrganizationRequest` now carry required `timezone` (mirroring 7.15 DTOs; `UpdateOrganizationRequest` always carries the new zone). `create/edit` org screens merged into `OrganizationScreen` (nullable `organizationId`): create defaults to the reader's effective zone (full weight, no default marker), edit loads the org and uses `TimeZoneField` with the edited org as its own `defaultZone`. The edit route accepts `MANAGE_ORGANIZATIONS_GLOBAL | MANAGE_ORGANIZATION` (backend enforces own-org scope). Org list adds a "Time Zone" column and its name link points at the edit route (dead `organizationDetails` route repointed). Sidebar: non-super-admin with `MANAGE_ORGANIZATION` gets a tappable org name linking to their org's edit screen; others unchanged. Org JSON fixtures across tests updated for required `timezone`. Verified: `./teven verify` clean (436 tests passed).

  - **A super-admin** selects an organization in the organization list and lands on the **Edit Organization** screen. The list's name column links to `/organizations/{id}` today — a **dead route** (the same defect 10.20 records for the customer, inventory and user name links). **Point it at the edit route**, which resolves the organization half of that row.
  - **Anyone holding `MANAGE_ORGANIZATION`** clicks their own organization's name in the sidebar and lands on the same screen. The sidebar's static label (`organization_selector.dart`'s non-super-admin branch) becomes a link for those who hold the permission and stays plain text otherwise. A super-admin's sidebar control is a **dropdown**, not a name, so the two paths do not overlap.
  - **One screen for create and edit**, following 9.13's pattern: *"edit loads an item first, create starts empty → the initial values."* The port currently has two near-identical files (`create_organization_screen.dart`, `edit_organization_screen.dart`). Merge them into one `OrganizationScreen` with a nullable `organizationId`.
  - **The time zone field** is the shared `TimeZoneField`, with **the organization being edited as its own "organization default"**. On the create screen there is no organization yet, so the field is at full weight and defaults to the reader's effective zone.
  - **The list shows the zone** — a "Time Zone" column, so a super-admin can see which organizations are on which clock.
  - **The Flutter model gains the field**: `OrganizationResponse.timezone` (required), `CreateOrganizationRequest.timezone` (required), `UpdateOrganizationRequest.timezone` (required) — mirroring the server's DTOs.

- [x] **7.24** **Zone-aware report windows, and the inventory usage date.** **Done.** `StaffHoursReportRequest` gains required `timezone` (IANA zone naming the window; `startDate`/`endDate` remain local dates compared against `staffhours.date`, a zone-free `date` column — correct because a day is a day). `ReportService` validates unknown `timezone` / malformed dates as **400**. `InventoryDao.trackInventoryUsage` now sets `usage_date` to the **event's date in the event's own zone** (PK lookup of the event's `startsAt`/`timezone`; no join) instead of the server wall clock. Flutter `StaffHoursReportRequest`/`ReportService.getStaffHoursReport` updated to send `timezone` in the POST body (matching the backend route). Staff-hours aggregate and `usage_date` read-side behavior intentionally unchanged (aggregate → 8.2; `usage_date` remains write-only/all-time report).

- [x] **7.25** **Tests: the zone conversions.** **Done.** Resolution ladder covered (`time_zone_controller_test.dart`: override > detection > org zone > UTC, clearing override falls back). DST cases covered (`time_zone_service_test.dart`): Berlin/NY/Auckland DST offsets, nonexistent wall clock rejected, ambiguous flagged, and 23/25-hour DST days round-trip as query windows. Calendar day bucketing covered (`time_zone_conversion_test.dart`): 02:00 Berlin → previous day in New York and 23:00 Berlin → next day in Auckland (opposite directions). Event form request bodies asserted via stub adapter; edit form does **not** re-zone an event (load Europe/Berlin as America/New_York reader, save untouched → original instant + `Europe/Berlin` timezone). Zone picker pre-selects current value (`time_zone_field_test.dart`); field marks/de-emphasizes when equal to org default. Replaced naive-local tests remain deleted (not edited). Small `TimeZoneField` picker layout fix (scrollable list) to keep the picker usable/testable.

  - **The resolution ladder** — override beats detection, detection beats the organization's zone, the organization's zone beats UTC, and clearing the override falls back to detection.
  - **The DST cases, which are the whole reason the `timezone` package is here:** a Berlin summer event and its winter twin have **different offsets**; a wall clock that **does not exist** is rejected with a message; one that **happens twice** is flagged rather than silently resolved; and a **23-hour** and a **25-hour** day both round-trip through the query window.
  - **The calendar's day bucketing** — 02:00 Berlin is on the **previous** day in New York, and 23:00 Berlin is on the **next** day in Auckland. The two pull in opposite directions, which is what makes them worth two assertions: one example only ever proves half the mechanism.
  - **The event form's request body**, asserted on what goes **out** via `test/support/stub_adapter.dart`, the way 9.18 does.
  - **The edit form does not re-zone an event** — load a `Europe/Berlin` event as a reader in `America/New_York`, save without touching anything, and assert the request carries the original instant. **This guards the most damaging bug in the phase**, the one that is invisible because the form looks right and the save succeeds.
  - **The zone picker** — current value pre-selected, the organization's default marked, the field de-emphasized when the two agree.
  - **The tests this task replaces are deleted, not edited.** `models_test.dart`'s `naive-local event times` group asserts the old model. A test that still says "the local `DateTime`" is asserting the thing this phase removed.

- [x] **7.26** **Tests: the server's zone handling.** **Done.** `EventServiceTest` covers: `Pacific/Auckland` month window bounds (`2026-03-01`–`2026-03-31` → `2026-02-28T11:00Z`..`2026-03-31T11:00Z`, so `2026-02-28T23:00Z` is included and `2026-03-31T23:00Z` excluded); 25-hour fall-back day in `America/New_York` (`2026-11-01` window `[2026-11-01T04:00Z, 2026-11-02T05:00Z)`, containing both 01:30 occurrences with exclusive end); `timezone` absent uses the caller’s organization zone, and falls back to UTC when no organization zone resolves. Bad input throws `BadRequestException` (mapped to 400 by the app): naive `startsAt`, malformed `startsAt` (create/update), and unknown `timezone`. `MANAGE_ORGANIZATION` scoping is asserted at the service in `OrganizationServiceTest` (own org allowed, other org rejected). Fixed `Clock` drives invitation expiry in `InvitationServiceTest`. Malformed invitation `expiresAt` is validated at the route (`InvitationRoutes`) returning 400 with the envelope message; no route test harness exists in `../backend/app`.

- [x] **7.27** **Regenerate `API.md`.**

  Regenerate from `API_TEMPLATE.md` and the Dokka output via `generateApiDocs` (`build.gradle.kts:23-87`) — **do not hand-edit**. The models change substantially: the event response and requests lose `date` / `time` and gain `startsAt` / `timezone`; the organization DTOs gain `timezone`; the invitation timestamps change shape.

  **The template's prose needs the new formats described**, not just the models regenerated: what `startsAt` looks like (ISO 8601 **with an offset**), what `timezone` is (an IANA zone id), what the `timezone` query parameter means, and that a naive value is a 400. A regenerated model list with prose still saying *"ISO 8601 date string (e.g., YYYY-MM-DD)"* is worse than the old file, because it looks current.

- [x] **7.28** **Reconcile the design doc, and write the progress log.**

  **The design doc's groundwork is already in place** — the decisions went in when the phase was planned. What this task does is correct them against what was actually built: a plan written before the work is a hypothesis, and a design doc written after it is a record.

  - Re-read each decision against the code. If the implementation diverged, the design doc gets the **implementation's** answer and the progress log records the divergence and its reason.
  - Update the *Time zone discrepancies* table's Fix column to point at the task that actually landed.
  - Add whatever the phase found that the survey missed — the survey was a reading of the source; the work is a reading of the running system.
  - Append a dated entry to `FLUTTER-CONVERT-NOTES.md` covering the phase: what each task did, the React app's state after 7.21 and 7.22, the `timezone` package's bundle-size cost against task 0.11's baseline, and anything that turned out differently from what these tasks say.

  **Do this as the last task of the phase, not as each task's commit.** The plan's convention is one progress entry per phase, and a phase this size earns one.

---

## Phase 8 — Reports

- [x] **8.1** Port `ReportList` (133 lines). `ReportListScreen` at `../flutter_app/lib/screens/reports/report_list_screen.dart`, wired at `/reports`.
- [x] **8.2** Port `POST /api/reports/staff_hours` (date-range form → `List<StaffHoursReportResponse>`). **The window is a range of *days*, not a range of instants**, so it is interpreted in the reader's zone — 7.24 makes the endpoint zone-aware and the screen must send the zone with it. **The response is also wrong, in a way 7.24 found but deliberately did not fix:** `ReportDao.getStaffHoursReport` has **no `SUM()` and no `GROUP BY`**, so it returns one row per `staffhours` row rather than a total per user, despite the field being named `totalHoursWorked` — and nothing ever writes a `staffhours` row, so the report is always empty (10.13 records the same finding from the storage side). Fix the aggregate **here**, with the screen in front of it, rather than in the timezone phase.
- [x] **8.3** Port `GET /api/reports/inventory_usage` (→ `List<InventoryUsageReportResponse>`). Loads on screen open, same as the original.
- [x] **8.4** **Client-side org filtering is required.** `ReportService` receives no `AuthContext`, so `_GLOBAL`/org scoping is not applied server-side. Decide whether to filter in the UI or fix the backend — flagged, not silently replicated. **Decision:** cannot filter in the UI because neither report response carries an organization identifier, so the screen states the limitation explicitly and does not pretend to filter. Real scoping requires threading `AuthContext` through `ReportRoutes`/`ReportService`/`ReportDao` and joining report data to organizations — backend work tracked in 8.7–8.10.
- [x] **8.5** Both report endpoints return **unpaginated** lists over the whole org. Virtualize the tables. Rendered with `ListView.builder` in a bounded viewport.
- [x] **8.7** **Add `VIEW_REPORTS_GLOBAL` and wire report auth.** Add `VIEW_REPORTS_GLOBAL` to `backend/core/.../Permission.kt`, seed it for the roles that should hold it (`InitialSetup.kt`; SuperAdmin gets it via `Permission.entries`), mirror it in `../flutter_app/lib/models/permissions.dart`, and gate `ReportRoutes` on `VIEW_REPORTS_ORGANIZATION || VIEW_REPORTS_GLOBAL` (same OR-gate pattern as other resources). This is backend work inside Phase 8, authorized as the follow-up to 8.4's scoping decision.
- [x] **8.8** **Thread `AuthContext` through reports and scope server-side.** In `ReportRoutes`, obtain `AuthContext` (`requireAuthContext()`/principal) and pass it to `ReportService`/`ReportDao`. **API requires `organizationId`:** staff hours takes it in `StaffHoursReportRequest`; inventory usage takes required `?organizationId=`. The service authorizes the requested org: if `organizationId != authContext.organizationId`, the caller must have `VIEW_REPORTS_GLOBAL`; otherwise any caller with report access may request their own org. The DAO always filters to that `organizationId`. **Staff hours:** scope rows to users in the requested organization via `UserOrganizations`. **Inventory usage:** scope via `InventoryItems.organizationId`. Keeps the existing date-window/timezone validation and the 8.2 aggregate (`SUM`/`GROUP BY`) intact.
- [x] **8.9** **Decide the report response shape for org visibility.** Current responses (`StaffHoursReportResponse`, `InventoryUsageReportResponse`) carry no organization identifier, which prevents client-side filtering and makes cross-org/global views ambiguous. **Decision:** option (a) — keep responses org-less and rely on 8.8's server scoping/authorization; do not add `organizationId`/`organizationName` to report DTOs. Reports are unambiguous because the API requires a specific `organizationId` and the Flutter UI must require a selected/effective organization before a report can be accessed/generated (see 8.10).
- [x] **8.10** **Flutter follow-up after server scoping.** `ReportListScreen` matches 8.9: removes the old server-limitation notice, requires an effective organization before accessing/generating reports, and passes `organizationId` to both report APIs. Global report viewers (`VIEW_REPORTS_GLOBAL`) are blocked until `selectedOrganizationProvider` is set (with an org picker) and the active organization is shown; org-scoped callers fall back to their own organization. Stale report data clears when the effective organization changes. Covered by tests in 8.11.
- [x] **8.11** **Report scoping tests.** Backend (`backend/service/.../report/ReportServiceTest.kt`, MockK): org-scoped callers cannot request another organization's staff hours or inventory usage; requesting another org requires `VIEW_REPORTS_GLOBAL`; global callers can request another org and the requested `organizationId` is passed to the DAO; invalid timezone/date are rejected. (GET `organizationId` required/400 is enforced in `ReportRoutes`; no `backend:app` route-test harness yet — 10.23. DAO filtering by requested org is exercised by the service/DAO contract; DB-level row isolation is not covered by a service mock test.) Flutter (`../flutter_app/test/report_list_screen_test.dart`): selected-organization gating for global viewers, effective org shown, no limitation notice, and `organizationId` passed to inventory usage requests; staff-hours request shape is covered by `test/services_test.dart`.
- [x] **8.12** **Client-side report filtering tests (N/A under 8.9).** 8.9 chose org-less responses with server-side scoping only, and 8.10 requires a selected/effective organization in the UI rather than filtering mixed-org rows. No client-side org filtering logic is introduced; N/A.

---

## Phase 9 — Responsive, accessibility, polish

- [x] **9.0** missing routes/pages for user details and user edit.  May be able to reuse some of /profile for details 
- [x] **9.01** inventory should not always show the organization field.  Apply the same logic we use in Add/edit customer (for that matter see if it's duplicated elsewhere too)
- [x] **9.1** Audit all 25 former Bootstrap `row`/`col` sites; confirm each degrades to single-column on mobile.
- [x] **9.2** Replace fixed pixel sizing that was tuned for wide viewports: calendar `height: 800` (`EventCalendar.tsx:297`), search input `width: '250px'` (line 248), list column `maxWidth: '150px'` (`UserList.tsx:179`), modal `maxHeight: '300px'` (`QuickOrganizationPickerModal.tsx:72`).
- [x] **9.3** Add `Semantics` labels to icon-only buttons, now Material icons rather than `<i>` tags.
- [x] **9.4** Verify touch target sizes (≥44pt) on all mobile list actions.
- [x] **9.5** Add `FocusTraversalGroup` / focus order for keyboard and screen-reader navigation on web.
- [x] **9.6** Handle concurrent-request cancellation. Three React `setTimeout` calls exist (`AcceptInvitationPage.tsx:73`, `UserList.tsx:160`, calendar hover); the React code never cancels them — use `CancellationToken` and cancel in `dispose`.
- [x] **9.7** Add pull-to-refresh on mobile list screens.
- [x] **9.13** **Collapse the two event forms into one implementation.** Merge `create_event_screen.dart` and `edit_event_screen.dart` into a single screen both routes use. **The differences that survive are parameters, not second implementations:**

  | Difference | Becomes |
  |---|---|
  | create vs. update request, and where the app goes afterwards | a submit callback |
  | edit loads an event first; create starts from the query params the calendar passes | the initial values |
  | create starts collapsed behind "Add More Details…"; edit shows every field | a `bool` |
  | the "other events" sidebar excludes the event being edited | a nullable id — **a create form has nothing to exclude**, because an event that does not exist yet cannot appear in that list |

  **This commit changes no behaviour.** It is a pure refactor, and it is what makes 9.14–9.17 land in one place instead of twice. The existing `test/event_form_test.dart` cases — validation, customer autofill, edit load, edit submit — must pass **unchanged**; they are the safety net for a refactor this size, and a test edited to fit the refactor is not a safety net.
- [x] **9.14** **The duration default is 120 in both forms.** The create form's field starts at 120 minutes; the edit form's starts at 60, and the edit form also rewrites a **loaded** duration of zero to 60. All three become 120.

  **A deliberate divergence from the original, not parity.** The React original has the same split — the create form seeds 120 and the edit form does `fetchedEvent.durationMinutes || 60` (`EditEventForm.tsx:65`) — so unifying on 120 means the port is choosing one answer for a field the two forms disagreed about, and it is choosing the create form's.

  Only the *fallback* changes. A loaded event's own duration still wins; the fallback is for an event that has no duration, which is the only case the original's `|| 60` is reachable for.
- [x] **9.15** **One location-autofill latch for both forms.** Choosing a customer fills the location field with that customer's address. The create form stops doing it once the user has typed in the location field (`locationManuallyEdited` — `CreateEventForm.tsx:38,155,164`); the edit form has no latch at all and only fills while the location is empty.

  Use the latch in both, with one rule: **the customer address fills the location only while the location is not "taken over", and a location loaded from the server counts as taken over.** So a customer change does not silently rewrite the address an event already has, but an event with no address still gets one from the customer; and in the create form, where nothing is loaded, the field starts untaken and the address fills it until the user types.

  **A deliberate divergence from the original.** The original's edit form (`EditEventForm.tsx:137`, `if (customer && !eventLocation)`) cannot express "the user took the location over" — only "the location is empty". The latch is the stronger rule, and it is the one the create form already used.

  **Watch the mechanism, not just the flag.** A programmatic write to the field's controller does **not** fire the field's `onChanged`, so loading an event's location does not set the latch, and the autofill does not set it either. The latch is set by the user's own typing and by nothing else — which is exactly what makes the loaded-location case above work.
- [x] **9.16** **The organization is a dropdown in both forms.** Today the create form has no organization control at all: the organization comes from the shell's org switcher, and a global manager with no selection gets an "Organization Required" card in front of the form instead (`CreateEventForm.tsx:210`). The edit form has a `<select>` of every organization, which the original disables for anyone who is not a global manager (`EditEventForm.tsx:226-236`).

  Put the dropdown in the form body of both, so the organization is always visible and always says which one the event will belong to. The rules:

  - A **global manager** may pick any organization. That is the server's own rule: `EventService.kt:20-24` honours the submitted id for a global manager and substitutes the caller's own organization for anyone else, and `EventService.kt:83-89` does the same on update.
  - **Anyone else** is confined to their own organization. The dropdown shows it and does not open — there is no second choice to offer, and offering one would be a promise the server does not keep.
  - The **list** comes from `GET /api/organizations`, which the server gates on `VIEW_ORGANIZATIONS_GLOBAL` — **not** on `MANAGE_EVENTS_GLOBAL`. Fetch it only for a caller who may list organizations, and build the items with `organizationsIncluding` so the current selection always has a matching item and the control cannot assert (the reason that helper exists — `organization_list.dart:66`). A `MANAGE_EVENTS_GLOBAL` caller without `VIEW_ORGANIZATIONS_GLOBAL` cannot be shown a list at all; **10.16** is where that gap gets closed.

  The **"Organization Required" card stays in front of the create form** — it is the original's behaviour, and the one place the form cannot be used at all until an organization exists. Once there is one, the dropdown is the control.

  **One organization, one meaning.** The create form's dropdown, the card's picker and the shell's org switcher must not be able to disagree about which organization is current. The create form already *follows* the shell's switcher (`selectedOrganizationProvider`), so the dropdown should **write through** to it rather than keeping a second copy — which also makes the card's picker, which already sets that same global selection, just another way to set the same value. A non-global manager's own organization is never written anywhere: the global selection is an app-wide preference, not a per-user one, so writing an org-scoped user's organization into it would leak into whoever uses that browser next.
- [x] **9.17** **Pin the organization on the wire, and say whose decision it is.** "A global manager chooses the organization; everyone else gets their own" is enforced **server-side**, and the client should not pretend otherwise:

  - `EventService.kt:20-24` (create) — for a global manager the submitted id is used; for anyone else it is **replaced** with the caller's own organization, whatever was submitted.
  - `EventService.kt:83-89` (update) — for a global manager the submitted id is used; for anyone else a **differing** id is rejected with `"Non-MANAGE_EVENTS_GLOBAL users cannot change event organizationId"`, and a **null** id means "leave the organization alone".

  So: the **update** request sends `organizationId: null` unless the caller is a global manager — the original's behaviour (`EditEventForm.tsx:162`) and the port's. The **create** request must always carry an id, because `CreateEventRequest.kt:19` types it as a non-nullable `Int` and the model mirrors that (`models/event.dart:166`), so the create form sends the **resolved** organization — which for an org-scoped caller is their own, the same value the server substitutes.

  **Do not "fix" the create request by sending null.** The field is required on the wire; omitting it fails deserialization rather than meaning "use mine". A nullable create id is a **backend** change — nullable in `CreateEventRequest.kt`, where the service's existing `?:` already handles it — and backend work is Phase 9–10, so file it separately if it is wanted.
- [x] **9.18** **Tests for the unified event form.** The unified screen replaces the two the port had, so its cases replace theirs. Cover:

  - the duration field starts at 120 in **both** modes, and a loaded event with a duration of zero shows 120 (9.14)
  - choosing a customer fills the location, stops filling it once the user has typed in the location field, and does not clobber a location loaded with the event (9.15)
  - the organization dropdown is present in both modes, is not selectable for an org-scoped caller, and lists every organization for a global manager (9.16)
  - the **request body**: an org-scoped manager's update carries no organization id, and a global manager's carries the one they picked (9.17)
  - the create form still starts collapsed behind "Add More Details…" and still prefills its date and time from the calendar's query params; the edit form still loads the event and still excludes it from the "other events" list (9.13)

  **Assert on the request body, not on the response.** The behaviour that matters in 9.17 is what goes *out*, and the port's harness already records outgoing requests and their bodies (`test/support/stub_adapter.dart`) — use it rather than asserting on what the screen shows afterwards.

  Record the whole sequence in the progress log (`FLUTTER-CONVERT-NOTES.md`) when it lands, including what the shared form replaced.

- [x] **9.20** Fix navigation from the "Other events" panel: tapping an event row appears clickable but does not navigate to the event details screen. Reproduce across the panel's contexts (event details sidebar, day view, create/edit sidebars), confirm the expected destination, and make the row navigate reliably.  Happpens no matter the organization selected, SuperAdmin or Organizer.  The url changes but the content does not.  A Reload picks up the correct content.  A browser back at this point does the same thing, keeps showing the last-refreshed page.
- [x] **9.19** Changes to other events panel.  When used in the day view, suppress the header (the day view has a large date already showing).  When used on view event, make the date clickable, leading to the day view.  On create/edit event, stay the same, nothing interactable.
- [x] **9.27** **Show a ghost placement marker for the current event in the day-events panel.** Rename the panel header from "Other events on {date}" to "Events on {date}" (where the header is shown — 9.19 still suppresses it in the day view and makes the date interactive only on the event details screen).

  Add support for a ghost marker rendered at a given start instant among the fetched, sorted events to indicate where an event sits/would sit. The marker has distinct styling and semantics from a real event row and is not a navigation target.

  - **Event details:** keep excluding the viewed event from the fetched list via `excludeEventId` (so it is not duplicated) and show the marker at that event’s saved start time, labeled/identified as the current event.
  - **Edit event:** keep excluding the edited event from the fetched list via `excludeEventId` and show the marker at the event’s effective start time; update the marker live as the date/time (and timezone context) change so it moves to where the event would fit.
  - **Day view / no current persisted event:** no marker unless one is explicitly provided; list every fetched event for the day.

  Keep `excludeEventId` in the panel API (and add the inputs needed for the marker/preview instant and label) so the persisted event stays excluded while its placement is shown. Update callers and tests to match. Event rows’ navigation behavior otherwise remains as-is (see 9.20).

- [x] **9.28** **Show a proposed placement marker on the create event form.** On the create event form, display the same ghost placement marker in the "Events on …" panel at the proposed start time so the user can see where the new event would fit among that day’s events. Update it live as the date, time, or timezone context changes. There is no persisted event to exclude. Omit the marker when the proposed start time is incomplete or invalid.
- [x] **9.31** when editing or creating an event disable navigation in the day-events panel.
- [x] **9.23** The day view doesn't work for "All Organizations" selected as a super admin -- it seems to only load the current (superadmin) organization's events.  This may be related to when viewing an event, day-events panel (correctly) doesn't show other organizations.  But the day view should allow all.
- [x] **9.30** For superadmins, add organization to day-events panel when viewing All Organizations. On View Event, this could show up in the header.  On day view, probably should be a subtitle or a prefix to the title.  
- [x] **9.21** Event calendar: clicking the day number (or its whole horizontal row) in the event view should lead to the day view.  Currently on mobile we tap anywhere in the day to lead to this view; on desktop/web hovering over the day number's row  should show a "View day" hint and clicking either leads to the day view.
- [x] **9.22** Day View > Selecting an event > has a "Back to Events" button which leads to the event calendar, not day view.  Not sure if this is desktop/web only but we should maintain the hierarchy of screen types properly. (can't use browser back for this button as the user may have tapped through a number of days)
- [x] **9.24** **Unify the customer create and edit forms.** `create_customer_screen.dart` and `edit_customer_screen.dart` share the same fields and form flow but duplicate controllers, validation, submit wiring, and parts of organization handling. Merge them into one screen implementation (as with the event form in 9.13), with differences expressed as parameters: create vs update request and post-submit navigation, edit loads an existing customer while create starts empty, and the resource-specific organization rules (including the create/edit differences called out in the existing screen docs and the server rules). Keep behaviour unchanged apart from any fixes made intentionally and covered by tests; coordinate with 10.24/10.25 so org-resolution and edit-load/error work is not duplicated or contradicted.
- [x] **9.25** **Unify the inventory create and edit forms.** `create_inventory_screen.dart` and `edit_inventory_screen.dart` are a small parallel pair (name/description/quantity and organization handling). Merge them into one implementation with mode-specific parameters for initial/load state, submit request, and post-submit navigation. Preserve the current global-vs-org-scoped organization rules on the wire and in the UI, and update/add tests for the unified form.
- [x] **9.26** **Unify the user create and edit forms.** `create_user_screen.dart` and `edit_user_screen.dart` share role selection and organization handling but differ in fields and lifecycle (create includes username/password and role loading; edit loads an existing user, preselects roles/organization, and omits immutable/create-only fields). Assess and merge into one implementation only where differences can be expressed clearly as parameters/mode branches without obscuring resource-specific rules; otherwise extract shared pieces (role/org selectors, submit/error handling) and document the split. Cover the unified or shared behavior with tests.
- [x] **9.32** if DEV_MODE is on, we drop and reinsert debug data; this can cause a UI to get stale, pointing at an invalid row for the super admin's organization picker.  It manifests as no data showing up, and an extra row in the org picker.  Should either go back to default (all) or find a same-name match.
- [x] **9.33** **Centralize effective organization scope.** Today “selected organization” intent is spread across `selectedOrganizationProvider`, `userContextProvider`, and per-screen logic (query scoping, create/edit fallbacks, “all organizations” UI, and special cases like day view/view-event). Introduce a derived, central scope in `providers/` that encodes the intended behavior: when a superadmin picks an organization, pages act as that organization (except the left menu/chrome behavior as appropriate); when a superadmin selects **All Organizations**, pages act in all-org context; non-superadmins act in their own organization.

  Provide clear sugar/helpers (e.g. `effectiveOrganization`, `effectiveOrganizationId`/`queryOrganizationId`, `isAllOrganizations`, and/or an `OrganizationScope` value) so call sites express intent instead of re-decoding raw null checks. Refactor usages where safe/mechanical, but preserve resource-specific rules (e.g. create-flow fallbacks, reports “must pick org” UX) and be careful not to conflate “no picker selection stored” with “all organizations” for non-superadmins. Update/cover affected behavior with tests as call sites change.

---

## Phase 10 — Cutover and cleanup

Once the Flutter web app is verified working locally against the real backend. The trigger for deleting `frontend/` is internal confidence, not a deployment.

- [x] **10.0** Strip out comments referencing conversion tasks or filename/linenumber combos.  If dart has javadoc-like capabilities for linking use those, otherwise use File.member type references.
- [x] **10.2** Verify the Flutter build end-to-end against the real backend via `docker compose up --build`: login, org switch, and one full create/read/update/delete pass per resource.
- [x] **10.3** **Delete `frontend/`.** The last commit touching it is the deletion commit.
- [x] **10.1** Remove/inline `WEB_SOURCE` in `Dockerfile` and elsewhere -- replacing it with `flutter` the only remaining frontend.  No longer needs indirection.
- [x] **10.4** Remove React deps, ESLint config, and node tooling references from the repo.
- [x] **10.5** Update `../AGENTS.md`, `README.md`, and `BACKEND-DESIGN.md` for Flutter conventions.
- [x] **10.6** Update `API.md` for the drift found during the port (the table in `FLUTTER-CONVERT-DESIGN.md`) — regenerate rather than hand-edit, per `build.gradle.kts:23-87`.
- [x] **10.7** Remove dead `backend/service/geo/` code if the Flutter app does client-side geocoding, or wire up `GeoRoutes` if it does. Deleted the unused backend geo service/provider/mock, DI wiring, and `GeoLocation` model; Flutter has no client-side geocoding and launches maps from address text via `url_launcher`.
- [x] **10.8** **Strip dangling `frontend/` references from `../flutter_app/lib`.** 10.3 deletes the directory these comments point at, leaving paths like ``frontend/src/api/apiClient.ts`` that resolve to nothing — a comment that looks like a citation a reader could follow but cannot. 10.4 covers React *dependencies* and node tooling; it does not reach prose in doc comments.

  Most of the current occurrences explain *why* something is shaped the way it is, and that reasoning is the durable value. Reword to keep the explanation and drop the path, file, or source type, e.g. rather than "Replaces `apiClient` in `frontend/src/api/apiClient.ts`", say "Replaces a hand-rolled `apiClient`, which wrapped `fetch`".

  **The scope is much larger than the table below, which counts only the `frontend/src` occurrences.** A grep for `.ts`/`.tsx` finds **388** citations across **71 files** — 53 in `../flutter_app/lib` and 18 in `flutter_app/test/` — most of them the `Component.tsx:123` form, and `user_list_screen.dart` alone has 33. The table lists the ten `frontend/src` ones because those are the ones a reader cannot possibly reconstruct; the rest are equally dangling. **The calendar screen was swept separately**, as a demonstration of the shape, and the panel and the two event forms with it (task 7.7).

  **`../AGENTS.md` now carries the rule this task implements:** no TypeScript file may be named in a code comment. **Keep the reasoning, drop the path** — and the shape to aim for is the calendar screen's: "the calendar this replaced branched on the gesture", not "the React calendar at `EventCalendar.tsx:230`". The React sources stay citable in `FLUTTER-CONVERT-NOTES.md`, which is the historical record.

  Known occurrences at time of writing (verify with `grep -rn 'frontend/src' flutter_app/lib/`):

  | File | What it explains |
    |---|---|
  | `core/api/api_client.dart` | Replaces the React `apiClient` and its ~20 duplicated `try/catch` sites |
  | `core/api/api_exception.dart` | Why an exception hierarchy exists at all |
  | `core/api/token_store.dart` | Replaces `localStorage` |
  | `core/theme/teven_theme.dart` (×2) | Bootstrap `#f8f9fa` / `#3174ad` carry-over values |
  | `models/permissions.dart` | OR-semantics of the permission guard |
  | `models/role.dart` | Role names as strings, not ids |
  | `models/common.dart` | Why `StatusResponse` is near-vestigial |
  | `models/customer.dart` | Geo fields absent from the old types |
  | `models/report.dart` | Missing `displayName` column |

  Also check `frontend/public` references (favicon provenance in `web/`) and run the same grep across `../flutter_app/test`, `Dockerfile`, `docker-compose.yml`, and `./teven`.

- [x] **10.9** **Make the server's error responses conform to the envelope, then remove the client's compensating branches.** The client currently carries permanent defensive code for a server inconsistency that is a two-line fix. `AuthorizationPlugin.kt:24,31` responds with a bare string while every other route uses `failure(...)`; the Flutter client therefore special-cases bare strings in `ApiClient._tryDecode` / `_NonJsonBody`.

  **Ordering is load-bearing.** This must come *after* 10.3. Until `frontend/` is deleted both pipelines are live, and the React `apiClient.ts` unwraps `data` unconditionally — changing these responses now breaks the React app. That is the real reason the Phase 0–8 "do not modify the backend" rule exists, and it is why this is not a Phase 1 task.

  Two commits:
    1. `AuthorizationPlugin.kt` — replace both bare-string `call.respond` calls with `failure(...)`, matching every other error path.
    2. Delete the now-dead branches in `ApiClient`: `_NonJsonBody`, the bare-string path in `_unwrap`, and the bare-string branch in `_errorFor`. Kept separate so it is clear the defensive code was **temporary**, not left behind by oversight.

  **Keep the content-type sniff even after this.** Task 1.12's `index.html`-at-HTTP-200 case is not a server bug — it is a structural consequence of serving the SPA from the same origin as the API (`Routing.kt:56`), and will outlive any change to error formatting. Only the *bare-string* handling is contingent.

  Verify after: a 403 from a permission failure arrives as a normal envelope, and the client still throws `ApiRequestException` carrying the server's message.

- [x] **10.10** **Give the remaining non-conforming *success* responses a real DTO.** Distinct from 10.9, which covers **error** responses only. These are successes whose envelope is intact but whose `data` is a bare string, so callers get `String` where they expect an object. Counted from the source, there are **11 call sites**:

  | Pattern | Sites |
    |---|---|
  | `success("... with ID N updated")` | customer, inventory, organization, event, role (5) |
  | `success("OK")` | role ×2, inventory, event (4) |
  | `success("Created invitation")` | invitation ×1 |
  | 204 `NoContent` with no envelope at all | customer, inventory, organization, event, role (5) |

  The second and third rows are the ones that actually cost the client something: `PUT /api/events/{id}` returning `"Event with ID N updated"` is why task 6.9 exists, and `StatusResponse` in `common.dart` is near-vestigial because deletes return 204 rather than the `{status, message}` shape the React types claimed.

  **This is a bigger change than 10.9 and should be scoped deliberately.** Options, in increasing order of effort: introduce a `MessageDto { message: String }` and wrap; return the updated entity instead of a string; or leave as-is and document. `success("OK")` in particular carries no information — `data: {}` or `204` would be equivalent. Whichever is chosen, the client-side fallout is deleting `ResponseBody.bareString`, `ApiClient.deleteWithBody`, and possibly `StatusResponse`, so that task must land too.

  Verify after: every `success()` response carries a typed payload, and `grep -rn 'success("' backend/app` returns nothing.

- [x] **10.11** **Implement `sortBy` on `GET /api/events`, or delete the parameter.** Confirmed dead: `EventRoutes.kt` never reads `sortBy` (zero occurrences) and neither does `EventDao`. Every other list DAO honours it — `CustomerDao` switches on `"name"` and falls back to id — so events are the outlier. `API.md` documents it as working.

  `sortOrder` **does** work and defaults to `asc`, which is the more surprising half: callers expecting "newest first" get the earliest event unless they pass `sortOrder=desc`. Worth fixing alongside, or at minimum correcting in `API.md`.

  Task 4.11 tells the UI to verify sort controls; this is the task that makes that verification pass. Implemented `sortBy` for events (`title`, `date`/`startsAt`, defaulting to start time) through route/service/DAO, updated `EventServiceTest`, and clarified events query params in `API_TEMPLATE.md` and Flutter client comments.

- [x] **10.12** **Soft-delete (deactivate) users, with super-admin visibility and restore.** **Decision revised: soft delete, not hard delete.** The button exists in the React UI (`UserList.tsx:81`) and has never worked. The goal is to let super-admins see deactivated users and restore them, without losing the history attached to a user account.

  **The load-bearing invariant (the reason 10.12 originally leaned hard-delete): a deactivated user must not be able to authenticate or act.** Soft delete is acceptable only if "deleted" is enforced everywhere an identity is treated as active:
    - `loginUser` / `UserDao.getUserByUsername` (and any email lookup used for auth) must reject deactivated users (same outcome as invalid credentials / not found).
    - Existing sessions must not keep working: `GET /api/users/context`, `getUserById`/auth resolution, and any path that loads the principal must treat a deactivated user as unauthorized/disabled. Centralize an "active user" predicate so login, context, and default reads agree.
    - Keep the 10.12 guard rails: reject **self-deactivation** server-side, prevent deactivating (and consider restoring into) the **last** super-admin, and enforce org scoping (mirror the permission model on `PUT /api/users/{id}`). See the permission-model note below on `MANAGE_USERS_GLOBAL` vs `MANAGE_USERS_ORGANIZATION`.

  **Schema.** Add `deletedAt` (nullable `timestamp with time zone`) to `Users` (`backend/data/.../user/Users.kt`), and thread it through `core.user.User` / `api.model.user.UserResponse` / `UserDao.toUser` / `UserServiceImpl.toUserResponse` as needed so the client can distinguish active vs deactivated users. `SchemaUtils.create` is create-if-missing and never alters existing tables, so this requires dropping and recreating the dev database (no migration tooling); confirm nothing of value lives there.

  **Do not cascade-delete user dependents.** The point of soft delete is to keep the user row and its history: `rsvps`, `staffhours`, `userroles`, `userorganizations`, and `invitations.used_by_user_id` can remain pointing at the user. (Verified against the running dev DB, the five FKs onto `users(id)` are `ON DELETE RESTRICT`; under soft delete no `DELETE FROM users` is issued, so leave them `RESTRICT` rather than adding `CASCADE`. `Invitations.usedByUserId` stays intact — unlike the hard-delete plan, there is no need to null it, because the account row survives for audit/history.) Treat the FK `onDelete` cascades from the earlier hard-delete draft as unnecessary here; `StaffDetails`’ declared `CASCADE` is on a table not currently in `SchemaUtils.create`/the DB (see 10.13) and is a separate issue.

  **Reads and visibility.** Default user-management reads must exclude deactivated users, while preserving historical references elsewhere:
    - `UserDao.getUsers`, `getAllUsers`, `getUsersByOrganization`, and management/detail lookups should exclude deactivated rows by default and keep `total` consistent with the filter (same pattern 10.19 requires for customers). Put the filter in one helper so a new read path cannot forget it.
    - Super-admins need to list and inspect deactivated users: add an explicit query/filter (e.g. `status=active|deactivated|all` or `includeDeleted`) on the list endpoint, gated appropriately.
    - **Do not globally erase historical joins.** Event rosters/RSVPs, staff-hours reports, invitation attribution, etc. may still need to resolve a deactivated user’s display/name for history; decide per path whether "exclude from management lists" vs "unresolvable" is correct, rather than filtering deactivated users out of every join.
    - Decide what `GET /api/users/{id}` returns for a deactivated user and whether edits/reactivation are allowed (a deactivated account should be immutable except restore/reactivation).

  **Uniqueness (`username`, `email`).** Both are unique indexes today. A soft-deleted row would block reuse and can complicate re-invites/restores. Decide explicitly: reserve the values, clear/munge them on deactivation, or enforce uniqueness only for active users (e.g. a partial unique index where `deleted_at IS NULL`, if supported cleanly in the Exposed/DDL story). Whichever is chosen, restore must not violate it.

  **Routes / API.** `UserRoutes` currently has no delete. Add `DELETE /api/users/{id}` to **deactivate** (idempotent) and a **restore** action (e.g. `POST /api/users/{id}/restore`), both server-side guarded and scoped; add the list filter for super-admins. Document in `API.md` (regenerated per 10.6) and cover the route-layer validation/permission behavior (10.23 notes the app lacks a route-test harness). Keep the permission-model hole in mind: `isSuperAdmin` derives from `VIEW_USERS_GLOBAL` while the existing delete affordance is gated on `MANAGE_USERS_GLOBAL || MANAGE_USERS_ORGANIZATION` — resolve this consistently (gate the route on `VIEW_USERS_GLOBAL`, or keep an explicit last-super-admin backstop) so an org-scoped manager cannot deactivate the last super-admin.

  **Flutter.** `UserResponse`/service/provider gain the deactivated marker and restore call. In the user list (`../flutter_app/lib/screens/users/user_list_screen.dart`, `providers/user_list.dart`), super-admins can view active/deactivated (and/or all), see status, and **restore** a deactivated user; the destructive flow becomes "deactivate" (not permanent removal). The current client asserts the delete 404s (`user_list_screen_test.dart`), so update it to the new contract. Non-super-admins continue to see only active users.

  **Similar treatment for other CRUD entities (review, don’t assume).** Apply the same "is this a historical reference or an identity/ephemeral record?" test elsewhere, and prefer preserving history over destructive deletes where references matter:
    - **Customers:** already planned as soft delete in **10.19** (events reference them); keep 10.12/10.19 consistent (customer = reference, user = identity that must stop authenticating but whose history can be retained).
    - **Inventory items:** hard-deleted today, but referenced by event-inventory associations / usage history (`InventoryItems`, `EventInventory`, `InventoryUsage`); likely warrant soft delete so past events/usage remain intact. Review before implementing/changing.
    - **Events:** core records with RSVPs, event-inventory, and reporting impact; hard delete destroys history. Consider soft delete/cancel semantics (product decision) rather than irreversible removal.
    - **Organizations:** tenant roots; deletion is highly destructive. Consider disable/soft delete rather than hard delete.
    - **Invitations:** largely ephemeral/revocable tokens (with `usedByUserId` audit); hard delete/revocation may be acceptable — confirm intent.
    - **Roles:** referenced by user roles/invitations and include seeded/system roles; treat as special (restrict/forbid deletion of in-use or system roles) rather than a plain soft-delete case.

  Verify after: a deactivated user cannot log in or use an existing session, disappears from default user-management lists but remains resolvable where history requires, and a super-admin can list and restore them; `./teven verify-backend` and `./teven verify` pass.

- [x] **10.13** **Restore the staff-details feature: create `staff_details`, store `skills` as a proper list, and fix the silent-discard path.** **Decision made: fix it, do not delete it.** Staff profiles are a real feature the app presents, so the table and its read/write path get built properly rather than removed.

  **The bug today.** `StaffDetails.kt` defines the table but `DatabaseFactory.kt` omits it from `SchemaUtils.create`, and there is no DAO — nothing in `data/`, `core/`, `service/`, or `app/` references it. With no `.sql` files and no migration tool, the table is simply never made (confirmed: `\dt` returns 13 tables, no `staffdetails`). So `UserResponse.staffDetails` is **always null**, and:

    - `Profile.tsx:61` guards on `userDetails.staffDetails &&` — the block never renders, so the fields silently vanish from the profile screen.
    - `EditProfileForm.tsx:28` sends `staffDetails` on **every** save and `UpdateUserRequest` accepts it on the wire, but nothing reads it. **The user's edits are discarded with no error.** This silent-discard path is the actual defect and must be closed regardless of the rest.

  **Work items, in order:**

    1. Add `StaffDetails` to `SchemaUtils.create` in `DatabaseFactory.kt`. The `CASCADE` on its `userId` FK is already declared and correct — it is currently the only well-formed part of this feature.
    2. Write a `StaffDetailsDao`: fetch by `userId`, insert, and update-merge. Follow `UserDao`'s shape.
    3. Wire `staffDetails` into `toUserResponse` (`UserDao.kt:27`) so it populates, and into the update path so `UpdateStaffDetails` is applied rather than dropped.
    4. **Populate `hoursWorked` from `StaffHours`**, do not trust the column on `staff_details` — see below.
    5. Create the row lazily: a user has no staff details until something writes them, so reads must treat "no row" as `null` rather than erroring. This is why the DTO field is nullable.

  **`skills` becomes a real list — and the wire format already is one.** `StaffDetails` (the DTO) declares `skills: List<String>`; only the *storage* is wrong — a comma-separated `text` column, annotated "for simplicity". So this is a backend-only change: the JSON contract does not move. Choose one:

    - **Separate join table** (`staff_skills(user_id, skill)`) — normalized, no escaping concerns, queryable. Most work.
    - **JSON/array column** (`text` holding a serialized `List<String>`) — least work, still no comma corruption.

  Precedent to weigh: `Roles.permissions` stores a list the same comma-separated way (`RoleDao.kt:22,30,65`), so the codebase already has this pattern twice over. **Fix both or neither** — leaving `Roles.permissions` comma-joined while making `skills` a real array just relocates the same corruption. Add `Roles.permissions` to this task if that scope is acceptable, or file it separately; do not leave them half-converted.

  **Do not use a comma join at all.** Any skill containing a comma — "Forklift, electric" — silently corrupts into two entries. There is no data to migrate (no users yet, and no test data creates staff details), so there is no reason to preserve the format.

  **`hoursWorked` has no source today.** `StaffDetails.hoursWorked` is a stored column, but **nothing ever writes `StaffHours` rows** — `EventService` never inserts them. So the staff-hours *report* (`ReportDao.kt:19`) reads a table that is always empty, and the `hoursWorked` on `staff_details` would be a dead value. Decide whether hours are accumulated from event attendance (RSVP `available` plus event duration) or the column is dropped from the DTO. Do not ship a column that reads 0 forever.

  **`dateOfBirth` is `varchar(20)`** with an "ISO 8601" comment but no validation anywhere (`StaffDetails.kt:12`). Leave as a string for parity, or convert to a real date type — a decision, not an accident.

  **Add `staff_details` to the schema check** so a missing table fails at boot rather than surfacing later as vanished profile fields. That class of bug — a table defined but never created — is exactly what let this ship, and it cost a whole phase to notice.

- [x] **10.14** **Delete the dead `POST /api/events/{id}/join` route and `EventService.joinEvent` from the React app.** **Confirmed leftover from before the RSVP system** — this is settled, not an open question.

  The git history is unambiguous, and all four commits land on **2025-09-14**:

  | Commit | Message |
    |---|---|
  | `f2ca476` | wip users can join events |
  | `13d3ef6` | view joined users on an event |
  | `a6b28e7` | use existing rsvps class |
  | `fdaf271` | **remove the join route, use only the rsvp route** |

  So `join` was built first, then RSVP was introduced alongside it, then `join` was deleted the same afternoon. In `a6b28e7` both routes coexist — `post("{event_id}/rsvp")` at line 142 and `post("{event_id}/join")` at line 161 — and `fdaf271` removes `join`, changing 4 files and −69 lines.

  **Status:** `POST /api/events/{id}/join` is not present in the backend routes, and no `joinEvent` service method remains in backend or Flutter sources. `frontend/` was removed in 10.3, so deleting `joinEvent` from `frontend/src/api/EventService.ts` is satisfied; a repo search confirms no remaining `joinEvent` or `/join` references in active code. A stale Flutter `EventService` note about the omitted join method was removed.

  **The permission is vestigial as a server gate, but retained for now.** `ASSIGN_TO_EVENTS_SELF` is still defined in `Permission.kt`, seeded for Organizer/Staff, and used by the Flutter event details screen and its tests to gate self-RSVP controls (the RSVP route has no server-side permission check). It was **not** removed in this task; 10.16 must decide whether to keep it for client-side RSVP gating, enforce it on the server, or replace it.

- [x] **10.15** **Give list endpoints a real default `limit` instead of returning every row.** Every DAO does `limit?.let { query.limit(it) }` — `CustomerDao.kt:73`, `EventDao.kt:180`, plus `UserDao`, `InventoryDao`, `OrganizationDao`. Omitting `limit` therefore applies **no cap**, and the `limit: 0` echoed in the response is cosmetic. An unfiltered `GET /api/customers` returns the entire customer table.

  **Decision (apply this):** never make “unbounded” the accidental default.
    - **Default:** apply a server-side default `limit` of **25** when omitted for paginated list endpoints (customers, events, users, inventory, organizations, and any similar list routes/DAOs).
    - **Max caps:** enforce a server-side maximum of **100** for general list requests. For events queries that are explicitly bounded by a date/range filter (e.g. calendar views), allow a higher explicit `limit` up to **500** so a dense range can still load in one request; do **not** add an “unlimited” mode.
    - **Response shape:** when `limit` is omitted, the response must echo the **applied** limit (e.g. `25`), not `0`. `total` remains the unpaginated total count so pagination UI continues to work.
    - **Client behavior:** callers that legitimately need “all items in view” (such as a calendar range query) must pass an explicit high `limit` together with a bounding filter, not rely on omission. Review/remove client-side defaults that become redundant once the server enforces defaults (note: events currently default to `limit: 10` on the client in some paths).

  **Verify after:** omitting `limit` never returns an entire unbounded table; responses report the applied limit; range-bounded calendar/event views still load fully within the allowed cap when requested explicitly.

- [x] **10.16** **Close the permission gap between server and Flutter client.** `../backend/core/src/main/kotlin/alphainterplanetary/teven/core/security/Permission.kt` defines 35 permissions; `flutter_app/lib/models/permissions.dart` currently defines 21. The 14 not yet named in Flutter are `CAN_ASSIGN_SUPERADMIN`, `CAN_ASSIGN_ORGANIZER`, `CAN_ASSIGN_STAFF`, `MANAGE_USERS_SELF`, `VIEW_ROLES_ORGANIZATION`, `MANAGE_ROLES_ORGANIZATION`, `ASSIGN_ROLES_ORGANIZATION`, `VIEW_ROLES_GLOBAL`, `MANAGE_ROLES_GLOBAL`, `ASSIGN_ROLES_GLOBAL`, `VIEW_CUSTOMERS_GLOBAL`, `VIEW_EVENTS_GLOBAL`, `ASSIGN_STAFF_TO_EVENTS_ORGANIZATION`, and `VIEW_INVENTORY_GLOBAL`.

  **Decision/principle:** keep server permissions that are wired up. If the completed app would end up using a wired permission, add it to the Flutter client (enum/constants and any relevant guards/UI) so the client can represent and gate that capability. If a wired permission will not be used by the completed app, it is acceptable to leave it out of Flutter for now but record why; if a permission is not actually wired/enforced/needed, prefer removing or repurposing it server-side rather than carrying dead policy surface.

  **Implemented (per direction: move clearly wired server permissions into Flutter; remove role view/manage stuff everywhere, no anticipated role management in webapp).**
    - **Added to Flutter:** `CAN_ASSIGN_SUPERADMIN`, `CAN_ASSIGN_ORGANIZER`, `CAN_ASSIGN_STAFF`, `VIEW_EVENTS_GLOBAL`, `VIEW_INVENTORY_GLOBAL` (in addition to existing `VIEW_CUSTOMERS_GLOBAL`). `MANAGE_USERS_SELF` and `ASSIGN_STAFF_TO_EVENTS_ORGANIZATION` remain server-side only for now (seeded/defined but not clearly wired/enforced in current routes/services/UI).
    - **Removed role view/manage permissions from server:** `VIEW_ROLES_ORGANIZATION`, `MANAGE_ROLES_ORGANIZATION`, `ASSIGN_ROLES_ORGANIZATION`, `VIEW_ROLES_GLOBAL`, `MANAGE_ROLES_GLOBAL`, `ASSIGN_ROLES_GLOBAL`.
    - **Removed role-management webapp/API surfaces:** role-definition CRUD endpoints and user-role assign/remove endpoints (`POST/PUT/DELETE /api/roles`, `/api/users/{id}/roles` assign/remove). Kept read-only `GET /api/roles` and `GET /api/roles/{id}` (ungated listing/lookup for selection flows). Role definitions remain seed-managed; internal role read/assign/remove service/DAO methods used by user/invitation flows remain.
    - **Cleanup:** removed `UpdateRoleRequest`, removed role-definition update/delete from core role service/DAO, updated API docs/tests/comments to match. `ASSIGN_TO_EVENTS_SELF` remains as previously noted (client-gated RSVP; server RSVP route does not enforce it).

  **10.14 note (`ASSIGN_TO_EVENTS_SELF`):** retained in client/server for now and used by the Flutter event-details screen to gate self-RSVP, but the RSVP route performs no server-side permission check. Decide whether to keep it as a client-only gate, enforce it on `POST /api/events/{id}/rsvp`, or replace it.

- [x] **10.17** **Replace free-form RSVP `availability` with a validated enum.** **Decision:** use an enum (not a free-form `String`). The current wire/app values are `"available"`, `"unavailable"`, and server-initiated `"requested"`; `Rsvps.availability` is `varchar(50)` with no validation, so typos are stored silently.

  **Canonical wire values (iCalendar `PARTSTAT`-aligned):** `accepted`, `declined`, `tentative`, `needs_action`.
    - `available` → `accepted` (yes/attending)
    - `unavailable` → `declined` (no/not attending)
    - `requested` → `needs_action` (invited, awaiting response / no response yet)
    - `tentative` → maybe (**in scope**: add to server enum/handling and to the Flutter RSVP UI as a selectable response)

  **Important:** `requested`/`needs_action` is currently a real stored, server-initiated state used in code paths (staff invitations insert it, event updates clear/reset requested RSVPs, and requested-RSVP queries/filtering depend on it), not merely the absence of a row. A null/absent column is likely **not** sufficient without changing behavior; verify this before choosing the representation.

  **Work items:** check `SELECT DISTINCT availability FROM rsvps` and audit derived behavior/usages (DAO/service/routes/UI/constants) before migrating; decide migration/compatibility strategy for existing stored values and any client compatibility needed during rollout; enforce the enum server-side (request/response/storage as appropriate), update Flutter `RsvpAvailability`/models and the RSVP UI to include **tentative**, and handle display/mapping for existing/current states as needed. Keep API docs/client types in sync.

  **Implemented (green field).** Server RSVP availability now uses canonical PARTSTAT-aligned values and validates writes in `EventService.rsvpToEvent` (`accepted|declined|tentative|needs_action`); invalid values are rejected as bad requests. Staff-invite insert/update/reset paths and requested-RSVP queries now use `needs_action` as the stored invited/awaiting-response state. Flutter `RsvpAvailability`/models and RSVP flows were updated to the canonical values, added **Tentative/Maybe** responses (pending RSVP widget, event list, event details), and treat clearing a response as posting `needs_action`. Calendar pending markers and event-details roster/grouping now reflect `needs_action`/`accepted`/`tentative`/`declined`. Related Flutter tests were updated for the new contract/UI and both `./teven verify-backend` and `./teven verify` passed. Dev data is green-field (no migration/backfill).

- [x] **10.19** **Soft-delete customers, so deleting one does not destroy the events that reference it.** Found by deleting a real customer during task 4.4's browser check. **Decision made: soft delete**, on the grounds that prior events are business records and a customer row is not.

  **Follow the user-deactivation pattern (10.12) where applicable.**
    - **Flag:** add nullable `deletedAt` (timestamp with time zone) to `Customers`. `SchemaUtils.create` is create-if-missing and never alters existing tables, so this requires dropping/recreating the dev database.
    - **Delete becomes deactivate:** `deleteCustomer` sets `deletedAt` (idempotent), does not remove the row.
    - **Reads/default visibility:** default customer-management reads exclude deactivated customers and keep `total` consistent; require an explicit parameter/filter (e.g. `status=active|deactivated|all` or `includeDeleted`) to retrieve deactivated/all customers so they do **not** appear in normal pickers/lists such as event creation/edit flows. Centralize the filter so new read paths cannot forget it.
    - **History must remain intact:** resolve deactivated customers when loading customers embedded in historical/current event responses (do not erase the customer name/reference from events). `GET /api/customers/{id}` for a deactivated customer should follow the 10.12-style rule (not surfaced as a normal active record; typically 404 for ordinary access unless an explicit include-deleted/admin view is requested) and must not allow accidental resurrection via edit.
    - **Edit/reactivate:** treat deactivated customers as immutable except restore/reactivation, consistent with deactivated users. Add a restore/reactivation action.
    - **Permissions:** follow the general soft-delete rule — if a caller has permission to delete/deactivate, they generally have permission to restore/reactivate (no exceptions unless explicitly decided later). Apply the same org/global scoping model as other customer management actions.

  **Implemented.** Customers now use `deletedAt` soft deletion (deactivate-on-delete, idempotent) with `status=active|deactivated|all` filtering for authorized callers (global viewers/managers and org-scoped customer managers, scoped appropriately), default/normal reads and pickers excluding deactivated customers, and restore via `POST /api/customers/{id}/restore`. Deactivated customers remain resolvable in embedded event responses for historical associations, cannot be edited/accidentally reactivated via update, and the Flutter customer list follows the user list status-filter/restore pattern. `VIEW_CUSTOMERS_GLOBAL` was mirrored in Flutter permissions for parity. Verified with `./teven verify-backend` and `./teven verify`.

  **Bug context:** `CustomerDao.deleteCustomer` currently hard-deletes; `Events.customerId` has no `onDelete`, so deleting a customer referenced by any event fails with FK constraint `fk_events_customer_id__id` and surfaces as a 500/stack trace. Fix by soft delete + correct filtering, not by cascading or nulling historical event references.

- [x] **10.20** **Finish detail screens and the linked "dead link" cases.** Historically, the React app linked to customer/inventory/organization/user detail routes that did not exist. The Flutter app has since added real detail screens/routes for customers (`/customers/:customerId`), inventory (`/inventory/:inventoryId`), and users (`/users/:userId`), so those links are no longer dead-end fallthroughs in the same way.

  **Decisions applied:**
    - **Customer details events:** show **today and upcoming events only** on the customer details screen, with a clear link to **all** events for that customer. For the "all events for this customer" view, reuse the events list’s existing **start-date semantics** (default/start at today), allowing the user to manually change the start date to see earlier/other events for now (no new time-scope parameter required at this stage).
    - **Event filter contract (design for extension):** add support to filter events by customer (e.g. `customerId` on `GET /api/events`, threaded through route/service/DAO) and support linking to the events list filtered by customer under existing event visibility rules. Use this as the starting point for **general filter support on the events list** rather than one-off parameters: define a consistent, extensible query/filter model for common fields (e.g. `customerId`, `organizationId` where applicable, date/start-end range, search/text, status/state as those concepts are added, etc.), with matching Flutter query/state and URL/deep-link support so the events page can be linked to in a filtered state.
    - **Organization details:** create a dedicated read-only **organization details** screen we can return to, with an **Edit** button shown only when the user has permission to manage/edit that organization. Update routing/links (e.g. `AppRoutes.organizationDetails`) to point to the details screen rather than directly to the edit screen.
    - **Geo fields:** **remove all geo UI fields for now** (`latitude`, `longitude`, `formattedAddress`) from detail/form displays; keep geo fields in Flutter model/DTO objects for now.
    - **Paging follow-up:** smarter paging/window navigation for the filtered/all-events view (e.g. earlier/later ranges, “previous/next 25”, or similar) is deferred to a follow-up task (see 10.37, or handle alongside adjacent paging/list work if appropriate).

  **Implemented (reasonable attempt).** Added `customerId` event filtering through backend route/service/DAO and Flutter `ListQuery`/event fetching, with events-list URL/deep-link support (`/events/list?customerId=...`, `AppRoutes.eventListPath`) and initial filter state. `CustomerDetailsScreen` now shows today/upcoming events for the customer (start-date today in the reader zone) and a "View all events" link reusing the events list start-date semantics. Added read-only `OrganizationDetailsScreen` with permission-gated Edit, added `/organizations/:organizationId` details routing after create/edit, and updated org list/selector/user links to details. Audited Flutter detail/form screens for geo UI and found none displayed; geo fields remain in models/DTOs.

  **Remaining work (verify current state before implementing):**
    1. Design/extend the events list filter API and client state/URL params (starting with `customerId`, reusing existing start-date behavior for the “all events for this customer” link), keeping it consistent/extensible for additional event fields.
    2. Add the today/upcoming events section to `CustomerDetailsScreen` plus a link to the filtered all-events view.
    3. Implement the read-only organization details screen/route and permission-gated edit affordance; align navigation targets.
    4. Audit detail/edit screens for geo UI and remove displayed geo fields while leaving model fields intact.
    5. Confirm user details parity is sufficient for existing read-only/detail link use cases.

- [x] **10.18** **Make the seeded test users loggable in.** Found while trying to discharge task 3.12's real-browser check. The seed wrote a plaintext `"password"` into `users.password`, which `BCrypt.checkpw` throws on — so every seeded account answered **500 with a stack trace** rather than a 401. **Done**: a real hash at seed time, and a malformed stored hash is a failed login rather than an unhandled error. See the 2026-10-13 entry in `FLUTTER-CONVERT-NOTES.md`.

---

- [x] **10.21** **Stop `GET /api/inventory` embedding an unbounded `events` list per row.** Found while porting the inventory list (4.5). `InventoryDao.getInventoryItems` builds every row through `toInventoryItemResponse`, which does a second `selectAll` on `EventInventory` for that item with **no `limit`, no `offset` and no filter** — so a list of 25 items is 26 queries, and a heavily-used item brings back every event that has ever drawn on it.

  Two consequences, and only the second one is visible to a user. The **N+1** is a performance problem that no test and no screenshot will report. The **unbounded payload** is a correctness one: the port has to truncate at the client (`maxEventsShown`, 4.5) because there is no server-side way to ask for fewer, so the count a user sees is a number the client invented.

  **Decision (apply this):** for list endpoints, return a **count** (e.g. `eventCount`) instead of embedding event records; do not pull the associated event rows when building list responses.
    - **List responses** (`GET /api/inventory`, and other inventory list/read-many paths where full associations are not needed): include usage count only, computed without loading full event records per row in an N+1 way (prefer an aggregate/batched count query).
    - **Detail response** (`GET /api/inventory/{id}`): keep returning the full event associations needed by the detail view (or an explicitly paginated/limited shape if later required), so detail behavior remains intact.
    - **Shared mapping/callers:** `toInventoryItemResponse` and callers such as `getInventoryItems`, `getAllInventoryItemsByOrganization`, and `getInventoryItemsForEvent` currently share behavior; refactor so list vs detail (and any event-context-specific) responses return the appropriate shape instead of narrowing everything blindly.
    - **Client impact:** update Flutter models/UI to use the count on list screens and remove the `maxEventsShown` truncation workaround once the server provides the correct count. Update API docs/types in the same change.

  **Verify after:** a request for 25 inventory items issues a constant/bounded number of queries, list payloads do not include unbounded embedded event records, detail still provides the associations it needs, and client-side truncation is no longer load-bearing.

- [x] **10.35** **Fix "Accepting an invite errors" (server serialization failure).** The user is created, but the invite UI shows a server error banner. Debug logs show `kotlinx.serialization.SerializationException: Serializer for class 'ApiResponse' is not found` while responding from the invitation accept path.

  **Approach:** reproduce against the current source/build before changing code. There is, however, an obvious likely cause: `InvitationRoutes.publicInvitationRoutes` accepts via `call.respond(HttpStatusCode.Created, success(response))` where `response` is `AcceptInvitationResponse` from `../backend/core` (`alphainterplanetary.teven.core.user.AcceptInvitationResponse`, annotated `@Serializable`), but `backend/core/build.gradle.kts` does not apply `kotlin("plugin.serialization")` and does not declare kotlinx-serialization dependencies, so no serializer may be generated for that type; Ktor’s lookup can then fail when encoding `ApiResponse<AcceptInvitationResponse>`. If reproduction confirms this, fix it in the appropriate place (e.g. enable serialization in `core`, or move/reshape the DTO so it is serialized by a properly configured module) and verify the accept flow returns a successful envelope without a server error.

  Debug logs:
```
DEBUG Exposed -- SELECT invitations.id, invitations.organization_id, invitations.role_id, invitations.token, invitations.expires_at, invitations.used_by_user_id, invitations.created_at, invitations.note, roles.id, roles.role_name, roles.permissions, organizations.id, organizations."name", organizations.contact_information FROM invitations INNER JOIN roles ON roles.id = invitations.role_id INNER JOIN organizations ON organizations.id = invitations.organization_id WHERE invitations.token = '5bd54d87-7846-4770-90f7-e1167b20f3a8'
DEBUG Exposed -- SELECT invitations.id, invitations.organization_id, invitations.role_id, invitations.token, invitations.expires_at, invitations.used_by_user_id, invitations.created_at, invitations.note, roles.id, roles.role_name, roles.permissions, organizations.id, organizations."name", organizations.contact_information FROM invitations INNER JOIN roles ON roles.id = invitations.role_id INNER JOIN organizations ON organizations.id = invitations.organization_id WHERE invitations.token = '5bd54d87-7846-4770-90f7-e1167b20f3a8'
DEBUG Exposed -- SELECT users.id, users.username, users."password", users.email, users.display_name FROM users WHERE users.username = 'neworgadmin'
DEBUG Exposed -- SELECT users.id, users.username, users."password", users.email, users.display_name FROM users WHERE users.email = 'johnjohn@muddyhorse.com'
DEBUG Exposed -- INSERT INTO users (username, email, display_name, "password") VALUES ('neworgadmin', 'johnjohn@muddyhorse.com', 'johnjohn', '$2a$10$Ib6AT7jTuOsQSamfNgpC3umAqzURfpUQkexGnuZJqvg6SnMxS4rCC')
DEBUG Exposed -- INSERT INTO userorganizations (user_id, organization_id) VALUES (66, 34)
DEBUG Exposed -- INSERT INTO userroles (user_id, role_id) VALUES (66, 2)
DEBUG Exposed -- UPDATE invitations SET used_by_user_id=66 WHERE invitations.token = '5bd54d87-7846-4770-90f7-e1167b20f3a8'
kotlinx.serialization.SerializationException: Serializer for class 'ApiResponse' is not found.
Please ensure that class is marked as '@Serializable' and that the serialization compiler plugin is applied.
	at kotlinx.serialization.internal.Platform_commonKt.serializerNotRegistered(Platform.common.kt:90)
	at kotlinx.serialization.SerializersKt__SerializersKt.serializer(Serializers.kt:299)
	at kotlinx.serialization.SerializersKt.serializer(Unknown Source)
	at io.ktor.serialization.kotlinx.SerializerLookupKt.guessSerializer(SerializerLookup.kt:54)
	at io.ktor.serialization.kotlinx.KotlinxSerializationConverter.serialize(KotlinxSerializationConverter.kt:55)
	at io.ktor.server.plugins.contentnegotiation.ResponseConverterKt$convertResponseBody$1$2.invokeSuspend(ResponseConverter.kt:66)
	at io.ktor.server.plugins.contentnegotiation.ResponseConverterKt$convertResponseBody$1$2.invoke(ResponseConverter.kt)
	at io.ktor.server.plugins.contentnegotiation.ResponseConverterKt$convertResponseBody$1$2.invoke(ResponseConverter.kt)
	at io.ktor.server.application.OnCallRespondContext.transformBody(KtorCallContexts.kt:102)
	at io.ktor.server.plugins.contentnegotiation.ResponseConverterKt$convertResponseBody$1.invokeSuspend(ResponseConverter.kt:39)
	at io.ktor.server.plugins.contentnegotiation.ResponseConverterKt$convertResponseBody$1.invoke(ResponseConverter.kt)
	at io.ktor.server.plugins.contentnegotiation.ResponseConverterKt$convertResponseBody$1.invoke(ResponseConverter.kt)
	at io.ktor.server.application.PluginBuilder$onDefaultPhase$1.invokeSuspend(PluginBuilder.kt:245)
	at io.ktor.server.application.PluginBuilder$onDefaultPhase$1.invoke(PluginBuilder.kt)
	at io.ktor.server.application.PluginBuilder$onDefaultPhase$1.invoke(PluginBuilder.kt)
	at io.ktor.server.application.PluginBuilder$onDefaultPhaseWithMessage$1$1$1.invokeSuspend(PluginBuilder.kt:228)
	at io.ktor.server.application.PluginBuilder$onDefaultPhaseWithMessage$1$1$1.invoke(PluginBuilder.kt)
	at io.ktor.server.application.PluginBuilder$onDefaultPhaseWithMessage$1$1$1.invoke(PluginBuilder.kt)
	at io.ktor.util.debug.ContextUtilsKt.addToContextInDebugMode(ContextUtils.kt:34)
	at io.ktor.server.application.PluginBuilder$onDefaultPhaseWithMessage$1$1.invokeSuspend(PluginBuilder.kt:224)
	at io.ktor.server.application.PluginBuilder$onDefaultPhaseWithMessage$1$1.invoke(PluginBuilder.kt)
	at io.ktor.server.application.PluginBuilder$onDefaultPhaseWithMessage$1$1.invoke(PluginBuilder.kt)
	at io.ktor.util.pipeline.PipelineJvmKt.pipelineStartCoroutineUninterceptedOrReturn(PipelineJvm.kt:15)
	at io.ktor.util.pipeline.SuspendFunctionGun.loop(SuspendFunctionGun.kt:131)
	at io.ktor.util.pipeline.SuspendFunctionGun.proceed(SuspendFunctionGun.kt:89)
	at io.ktor.util.pipeline.SuspendFunctionGun.execute$ktor_utils(SuspendFunctionGun.kt:109)
	at io.ktor.util.pipeline.Pipeline.execute(Pipeline.kt:92)
	at io.ktor.server.application.PipelineCall$DefaultImpls.respond(PipelineCall.kt:132)
	at io.ktor.server.routing.RoutingPipelineCall.respond(RoutingPipelineCall.kt:23)
	at io.ktor.server.routing.RoutingCall.respond(RoutingNode.kt:248)
	at alphainterplanetary.teven.app.invitation.InvitationRoutesKt$publicInvitationRoutes$1$2.invokeSuspend(InvitationRoutes.kt:165)
```

- [x] **10.22** **The server's permission check is not enforced.** Found by hand while porting the event details screen (7.6), against the running dev backend rather than by reading the Kotlin. **This is a security defect, and it is the first one the port has found.**

  **What was measured.** Signing in as `alice` — a seeded **Organizer**, whose role grants neither `VIEW_ORGANIZATIONS_GLOBAL` nor `VIEW_EVENTS_GLOBAL` (`InitialSetup.kt:60-77`) — and asking for an endpoint gated on exactly that:

  ```
  GET /api/organizations   →  200, and the full organization list
  ```

  Four organizations, including the `SuperAdmin`'s own, returned to a user with no global permission of any kind. `GET /api/users`, `/api/customers`, `/api/inventory` and `/api/events` all answered 200 for the same caller. **Authentication is enforced** — the same request without a token is a 401 — **and nothing else is.**

  **Where the check is supposed to happen.** `withPermission(...)` (`PermissionInterceptor.kt:7`) installs `AuthorizationPlugin`, whose `onCall` hook looks the caller's permissions up and answers 403 when the check fails (`AuthorizationPlugin.kt:30-33`). The lookup itself is right: `PermissionServiceImpl` returns the caller's real permissions, and `UserPermissions.hasPermission` is a plain membership test.

  **The defect is in how the plugin is wired, not in what it checks.** `AuthorizationPlugin` is built with `createRouteScopedPlugin`, and inside that block `pluginConfig.forEach { permission -> onCall { ... } }` registers **one hook per permission**. Ktor's `onCall` hooks do not short-circuit: the first hook's `call.respond(403)` does not stop the route handler from running, and the handler's own `call.respond(success(...))` is what the client receives. The 403 is written and then overwritten.

  **The obvious suspect is the `vararg`, and it is worth checking before assuming it.** `withPermission(VIEW_ORGANIZATIONS_GLOBAL)` — a single permission — is also not enforced, so this is not an any-of/all-of question. `UserPermissions.hasPermission` returns `true` for a super-admin regardless (`isSuperAdmin || …`), which explains why the `SuperAdmin` account has never noticed.

  **Fix it in one place:** the plugin should answer 403 and **stop the pipeline**, rather than registering a hook per permission and letting the route handler answer over the top. The `onCall` phase is the wrong hook for a decision like this — a route-scoped plugin that short-circuits has to prevent the handler from running at all, which is what `withPermission` should be doing.

  **Why it is not a Phase 9 or Phase 10 task with the rest of the backend work:** it was found during Phase 7, and the ground rules keep the backend frozen until Phase 9. It is filed here for the same reason 10.19 and 10.20 are: **the port found it, and a defect the port found should not be lost.** It is also the one item in this list that is not a matter of taste.

  **What to verify after:** an `Organizer` asking for `GET /api/organizations` gets a 403; the `SuperAdmin` still gets 200; and a user with **one** of two permissions on a two-permission route is still allowed — because the client's route guard is OR-semantics (`ProtectedRoute.tsx:22-25`) and the server has to agree with it, or the app's gates and the server's will disagree in the *other* direction.

  **Until this is fixed, the client-side permission gates are the only thing standing between a user and the whole database.** That is worth saying plainly: the port's route guards, the nav items and the per-screen buttons all work, and none of them is a security boundary.

- [x] **10.23** **Add a `backend:app` route-test harness and cover route-only validation/authorization gaps (broader coverage).** `backend:service` has JUnit/MockK tests (`./teven verify-backend`), but `../backend/app` has no test sources and no test dependencies (`backend/app/build.gradle.kts`). Some request validation and route-layer behavior happens before the service runs (or at the HTTP boundary) and is not exercised by service tests.

  **General setup needed:**
    - Add `testImplementation` dependencies to `backend:app` (at minimum Ktor test host — `ktor-server-tests-jvm` is in `../gradle/libs.versions.toml` — plus JUnit/MockK consistent with the repo).
    - Create `backend/app/src/test/kotlin/...` and a reusable Ktor `testApplication` harness that can install the pieces routes need (`ContentNegotiation`/JSON, relevant routing, and a way to supply an authenticated `AuthContext` principal where required). Routes wired through Koin (`inject<...>()`) will need test-module/Koin setup or an equivalent seam.

  **Coverage goal (broader than one case):** start with a reusable harness, then add route tests for important app-layer behaviors, including at minimum:
    - malformed/invalid request handling that returns 400 + envelope before service execution (e.g. authenticated `POST /api/invitations` with malformed `expiresAt` rejected in `../backend/app/src/main/kotlin/alphainterplanetary/teven/app/invitation/InvitationRoutes.kt` with `failure("Invalid invitation expiry")`);
    - permission/authorization outcomes at the route boundary (especially relevant to 10.22), ensuring denied requests do not execute handlers and allowed requests still pass;
    - representative success/error envelope and status-code behavior for key routes as the harness makes them easy to cover.

  Prioritize cases that are currently untestable at the service layer or have regressed before (validation, authz wiring, envelope/status mapping), and grow coverage incrementally once the harness exists.

- [x] **10.24** **Extract the shared create-form organization resolution.** The create screens for customers, inventory, and users repeat the same 3-rule policy: the shell's selected organization wins; otherwise a global manager uses the dropdown (defaulting to the first loaded organization, with the control and the submit path agreeing on that value); otherwise the caller's own organization. They also repeat the same visibility rule (`canManageGlobal && selectedOrg == null`) and the null-organization guard. Inventory had the wrong global permission until 9.01, which is the class of bug a shared helper makes harder to reintroduce.

  **Share the policy, not the form.** Extract a small helper for the resolution/default-selection and dropdown-visibility mechanics; keep the resource-specific global permission, service call, request DTO, route, and fields at the call site. Do not build a generic create screen.

  **Implemented.** Added `CreateFormOrganizationPolicy` (`../flutter_app/lib/widgets/create_form_organization.dart`) for shared create-form dropdown visibility and default-first organization resolution, with focused unit coverage in `flutter_app/test/create_form_organization_policy_test.dart`. Customer, inventory, and user create forms now use the shared helpers for dropdown visibility/default selection while keeping resource-specific permissions, submit resolution, service calls, DTOs, routes, and fields at the call sites; no behavior change intended. Verified with `./teven verify`.

  **Enforce via tests as much as possible.** Keep or add focused tests around the shared policy (and existing create-form tests) so the 3-rule resolution, default selection, dropdown visibility, and null-organization guard are covered explicitly for each resource-specific permission/context case. **This commit changes no behaviour.** Existing create-form tests (and `./teven verify`) must pass unchanged; treat them as the safety net for the refactor.

- [x] **10.25** **Standardize edit-form load/error handling and the global-organization submit rule.** The resource edit screens (customer, inventory, user, and any others with the same shape) share a "load record, seed fields, submit, navigate away" flow, but their load/error UX and small policy details are inconsistent. The customer edit renders a recoverable load failure ("Try again") and shows the server message rather than spinning forever; align the others to that behaviour without merging field sets.

  Also make the global-organization rule explicit and consistent where it applies: the dropdown is shown only to a global manager, and `organizationId` is sent on update only for that caller (omitted otherwise), per the server's rule for each resource. **Do not force one implementation across types whose field sets, permissions, or load shapes differ** — 9.13 is the precedent for unifying a form only when the differences can be named as parameters.

  **Implemented (audit/fix).** Aligned edit-load failure states to the recoverable customer pattern in `inventory_form_screen.dart`, `user_form_screen.dart`, `event_form_screen.dart`, and `organization_screen.dart`: failed/missing edit loads now show an error state with `ErrorDisplay` (or fallback message) plus **Cancel** and **Try again** actions instead of stuck/non-recoverable text/spinner states. Audited global-organization edit behavior in these screens and kept existing resource-specific rules intact (global-manager-only organization selection where applicable, and `organizationId` sent on update only for callers allowed by each resource’s existing behavior). No intended behavior changes in working flows.

  **This commit changes no behaviour** except where it fixes a stuck-loading-on-error case to match the recoverable pattern. Existing edit-form tests must still pass; add or adjust coverage only where behaviour is intentionally brought into line. Verified with `./teven verify`.

- [x] **10.26** **Use returned mutation results to avoid redundant refetches on in-place updates.** Several flows now receive the saved entity back from the server but still reload/refetch. Apply the returned object where the screen stays put:
    - **Event RSVP:** `POST /api/events/{id}/rsvp` returns the updated `EventResponse`. In the event list, update the affected item in the paged/list state instead of `reload()`; in the event details screen, replace the loaded event (and derived RSVP state) instead of calling `_load(initial: false)`.
    - **Inventory usage / other in-place mutations:** if a screen records usage or performs a mutation that returns the updated resource without navigating away, prefer updating local/provider state from the response over a follow-up fetch.

  **Implemented.** Added `replaceItemWhere` to `PagedListController` for in-place row replacement without refetch/reload. Event list RSVP now applies the returned `EventResponse` to the affected row in paged state; event details RSVP now applies the returned event (and derived RSVP status) in place instead of refetching. Updated RSVP tests to assert no redundant list/detail refetch after RSVP. No other in-place inventory-usage mutation UI flow exists in the current app.

  **Behaviour-preserving where possible:** the UI should reflect the same server state; avoid optimistic guesses that disagree with the returned entity. Verified with `./teven verify`.

- [x] **10.27** **Reduce redundant fetches after create/update navigations by reusing returned entities.** Create and edit forms (customers, inventory, organizations, events, users/roles where applicable) currently `await` the mutation, discard the returned saved object, and navigate away; the destination then fetches again. Where practical, avoid the immediate extra round trip:
    - Prefer updating/inserting into the relevant list/detail provider cache (or invalidating in a way that can seed from the returned entity) so the destination can render the known result without a redundant fetch.
    - Alternatively, pass the returned entity to the destination when the route/screen contract makes that straightforward.
    - Keep fetch-on-load as the source of truth for deep links and stale state; do not remove necessary refreshes, only redundant ones immediately after a successful mutation.

  **Implemented (incremental).** Event edit now navigates to event details with the returned `EventResponse` (`go_router` `extra`), and `EventDetailsScreen` can render a matching `initialEvent` immediately without an initial fetch; deep links and normal navigations without `extra` still fetch on load. Other create/edit flows still navigate to list screens whose paged/query-keyed state is rebuilt on arrival, so cache seeding there was not practical in this pass; no navigation behavior was changed.

  Scope this incrementally per resource/screen, with existing tests updated only where behavior (e.g. request counts/timing) intentionally changes. Verified with `./teven verify`.

- [x] **10.28** **Soft-delete inventory items, so deleting one does not destroy event and usage history.** Inventory items are hard-deleted today (`InventoryDao.deleteInventoryItem` → `InventoryItems.deleteWhere`), but items are referenced by event-inventory associations and inventory usage (`EventInventory`, `InventoryUsage`). Deleting an in-use item risks FK failures or breaks the historical record of what an event used.

  **Decision direction:** treat inventory items as historical references (like customers in 10.19), following the user-deactivation pattern (10.12) where applicable.
    - **State/API:** nullable `deletedAt`; `delete` deactivates (idempotent); add restore/reactivation. Default list/detail reads exclude deactivated items and keep `total` consistent; require an explicit parameter/filter (e.g. `status=active|deactivated|all` or `includeDeleted`) to retrieve deactivated/all items so they do **not** appear in normal pickers/selection flows (e.g. event inventory assignment) unless explicitly requested.
    - **History:** keep associations/usage resolvable for historical event/usage contexts.
    - **Permissions:** if a caller has permission to delete/deactivate, they generally have permission to restore/reactivate (no exceptions unless explicitly decided later), under the same org/global scoping rules.
    - **Still to decide:** whether deactivated items remain selectable/visible in historical event contexts, and whether edits are allowed while deactivated (default: immutable except restore, consistent with users/customers). `SchemaUtils.create` never alters existing tables, so this requires a dev-database recreate.

  **Implemented.** Added nullable `deletedAt` to `InventoryItems` and `InventoryItemResponse`; `DELETE /api/inventory/{id}` now deactivates (idempotent) and `POST /api/inventory/{id}/restore` restores, under the existing org/global manage permissions. List/detail reads default to active-only with `status=active|deactivated|all` for authorized viewers/managers; deactivated items are immutable except restore and cannot be used for usage tracking. Event-inventory associations remain resolvable because event/inventory-event lookups read by association id without filtering deactivated rows. Flutter inventory model/service/list/details/form now follow the customer/user soft-delete pattern (status filter, restore, deactivated badge, no edit on deactivated). Verified with `./teven verify-backend` and `cd flutter_app && flutter test test/inventory_list_screen_test.dart test/inventory_details_screen_test.dart` (plus `dart format` on touched Flutter files).

- [x] **10.29** **Soft-delete events (trash + restore), following the existing CRUD soft-delete pattern.** Events are core records tied to RSVPs, event-inventory allocations, customer associations, and reporting/staff-hours context. A hard delete (`EventDao.deleteEvent`) destroys that history and has broad dependent impact.

  **Decisions (resolved):**
    - **Model:** soft delete (not cancel/archive as the v1 removal mechanism), similar to other CRUD soft deletes. Add nullable `deletedAt` to the event entity only. `SchemaUtils.create` is create-if-missing and never alters existing tables, so this requires dropping/recreating the dev database.
    - **API shape:** match existing soft-delete endpoints/patterns: `DELETE /api/events/{id}` deactivates (idempotent), `POST /api/events/{id}/restore` restores, and list reads use the same `status=active|deleted|all` style filter used by other soft-deleted entities (default active). Trash UI is backed by the deleted-filtered list.
    - **Visibility / UI:** deleted events are visible only in a **trash list** showing core information. The only action available in trash is **Restore** (no view or edit of deleted events). Deleted events disappear from all other surfaces (calendar, events list, day view, pickers, detail links, reports, pending/RSVP flows) except the trash list.
    - **Trash core information:** title, organization, customer, start/end, location, deleted at, deleted by (deleted by comes from the shared audit table, not the event row).
    - **Direct links:** a direct link to a deleted event redirects to the trash list (no normal detail/edit view).
    - **Permissions:** anyone who can delete events can view the trash and restore events. Follow the general soft-delete rule — permission to delete/remove implies permission to restore (no exceptions unless explicitly decided later) — under existing org/global event-manage scoping.
    - **Dependent effects while deleted:** event inventory allocations and RSVPs are ignored / "returned to the pool" while the event is deleted (they do not count against inventory availability or staffing). Historical associations remain intact in the database.
    - **Restore:** restoring an event restores its RSVPs and inventory allocations as they were before delete (no conflict resolution in v1).
    - **Delete-order independence:** deletion/restore must compose with other soft deletes regardless of order. Example: delete event -> delete inventory item -> restore event must end up equivalent to deleting that inventory item without ever having deleted the event (the restored event still references the inventory allocation, but the inventory item remains deleted/unavailable per its own state). Apply the same principle for customers/users/other soft-deleted references.
    - **Stale UI after delete:** if someone tries to RSVP to an event that was deleted after their page loaded, show a reasonable error, remove/refresh the stale RSVP row, and back out of event detail if there. If someone edits/submits an event just after someone else deletes it, show a reasonable error/snackbar with a link to the trash view, and back out to a safe place (no silent resurrection via update).
    - **Audit:** audit data is stored in a **shared audit table** usable across the app (not entity-specific actor columns). Minimum audit data for this flow: who deleted/restored the event and when. CRUD entities should carry only `deletedAt`; actor/user identity belongs in the audit table. RSVP is expected to move this way as well. (Note: 10.31 invitations already store `deletedByUserId`; align/migrate as part of the shared audit-table work rather than expanding per-entity actor columns.)
    - **Audit display for deleted users:** audit report and deleted-by displays should not break when the actor user was later deleted/deactivated; show them as "Name (deleted)" (or equivalent) rather than losing the audit record.
    - **Ordering:** do **10.73 shared audit infrastructure first**; 10.29 depends on it for delete/restore audit rows and trash "deleted by" display.

  **Follow-up tasks:** 10.72 (highlight RSVP/inventory conflicts in event display and reports) and 10.73 (shared audit table + audit report surfacing).

  **Still to resolve before/while implementing:**
    - **Inventory/RSVP "ignored" mechanics:** define how queries/counts exclude deleted-event allocations/RSVPs (centralized predicate/helper so availability, staffing counts, reports, calendar, and RSVP surfaces agree). A soft-deleted inventory/customer/user referenced by a restored event must remain in its own deleted state.
    - **Restore conflicts (deferred to 10.72):** restoring may reintroduce inventory double-booking or staffing/RSVP inconsistencies; v1 restores as-was, but UI/reports must surface conflicts (10.72).

  Verify after: deleting an event moves it to trash (not normal views), preserves history, frees inventory/RSVP capacity while deleted, restore returns the event and its RSVPs/inventory as-was, delete/restore permissions follow existing event-manage scoping, delete-order combinations with other soft-deleted entities produce consistent results, and stale RSVP/edit actions against a just-deleted event fail safely with clear UI recovery.

- [x] **10.30** **Disable/soft-delete organizations (tenant roots), superadmin-only.** Organizations are tenant roots that own users, customers, inventory, events, invitations, and roles context; hard-deleting an organization (`OrganizationDao.deleteOrganization`) is highly destructive and risks widespread FK/orphaning issues.

  **Decisions (resolved):**
    - **Model:** soft delete/disable (not hard delete), following existing CRUD soft-delete patterns. Add nullable `deletedAt` to the organization entity only; actor identity belongs in the shared audit table (10.73 direction), not a `deletedByUserId` column.
    - **API shape:** match existing soft-delete patterns: `DELETE /api/organizations/{id}` disables (idempotent), `POST /api/organizations/{id}/restore` restores, and list reads use `status=active|deleted|all` (default active).
    - **Permissions/constraints:** only superadmins / users who can create and delete organizations (global org-management scope) may disable or restore. Superadmins cannot be locked out. The seeded SuperAdmin home organization (Teven) cannot be deleted. A user cannot delete their own organization. Permission to disable implies permission to restore/reactivate (no exceptions unless explicitly decided later).
    - **Meaning of disabled (full access block):** disabled means full access block, not mere visibility hiding. Invalidation on next request is sufficient (no immediate token-revocation infrastructure required beyond normal auth/context checks). Staff/organizers in a disabled org are outright locked out; superadmins are not locked out.
    - **Child resources:** a deleted org causes everything under it to act deleted (inaccessible/blocked) without cascading delete writes to child rows. Do not cascade `deletedAt`/state changes to child records; preserve child records/history so restore can undo the org disable cleanly. Prefer simple enforcement (centralized org-access/auth-context gate) over per-table cascade logic.
    - **Visibility/UI:** visibility concerns apply mainly to superadmins (only superadmins can see outside their own org / potentially see deleted stuff). The organization list uses the same `active|deleted|all` selector as other CRUD objects. Superadmins may select a deleted organization (simpler than forcing deselection) and navigate everywhere within it, but the UI must clearly indicate it is deleted/disabled (e.g. message bar/banner). Disabled orgs are excluded from normal selection flows by default for non-superadmin contexts.
    - **Deleted-org edits (superadmin):** prefer disabling edits while a deleted org is selected; direct URL navigation to an edit/create URL should redirect back to the corresponding view/safe URL with the disabled indicator. If that creates too much work across screens, fallback is to allow edits as usual (superadmin-only) with the disabled warning still visible. API should match the UI: when edits are disabled, reject mutations against a deleted org (except restore) with a clear error.
    - **Login/invite messaging:** users trying to log in to/access a disabled org see a deactivated-organization message. Logged-in users kicked out on next request see a similar message. Invitation validation/acceptance for a disabled org shows the same deactivated-organization message.
    - **Disabled-org API contract:** use **403** with a stable, machine-readable error code/message (`organization_disabled`) in the normal envelope, not a bare 401 that looks like bad credentials. The Flutter client should detect this case, clear session/show the deactivated-organization message, and route to a safe state (login or blocking message). Login and invite-accept endpoints return the same code/message shape and must not issue a usable session.
    - **Users/org memberships:** data model allows multiple org memberships, but the app does not support that in practice; implementation should still be safe (deny access when the effective org is disabled).
    - **Restore semantics:** restoring an org only re-enables the org (no cascade changes/writes). Child items individually soft-deleted before org disable remain deleted after org restore.
    - **Audit:** record org disable/restore actor+time in shared audit table (10.73 direction); entities keep only `deletedAt`.

  **Still to resolve before/while implementing:**
    - **Effective-disabled enforcement point:** implement as a centralized auth/context + org-scope gate where possible (request rejected with `organization_disabled` when effective org is disabled for non-superadmin access), with minimal special cases for superadmin viewing deleted orgs in management/list contexts. Confirm direct child ID lookups do not leak data and return a consistent blocked/not-accessible result for non-superadmins.
    - **Deleted-org read-only scope:** confirm superadmins can view child records inside a selected deleted org for management/audit, but mutating endpoints are blocked while org is deleted (except restore).
    - **Audit ordering:** 10.73 shared audit infrastructure should land before or alongside this task if "deleted by" is surfaced.

  Verify after: disabling an organization blocks access/use on next request for that org's users (staff/organizers locked out), shows a clear deactivated-organization message on login/invite/kicked-out flows, preserves child data without cascading writes, lets superadmins view/select deleted orgs with a clear disabled indicator, prevents deleting Teven/self-org, and restore returns the org and its child records to their prior effective state.

- [x] **10.31** **Soft-delete invitation revocation in backend (API unchanged).** Invitations are soft-deleted (revoked) instead of hard-deleted so audit-relevant fields (`usedByUserId`, expiry/creation, note, deleter) are retained, while the existing invitation API/Flutter contract stays the same.

  **Implemented.** Added nullable `deletedAt` and `deletedByUserId` to `Invitations` (DB recreated; no migration) and threaded them through the internal `core.user.Invitation`/DAO model. `DELETE /api/invitations/{id}` keeps the same 204 contract but now revokes (idempotent) and records the deleting user. Revoked invitations are excluded from token lookup/validate/accept and from active unused invitation listing.

  **Append-only revocation:** revoked rows are never mutated or reused; generating a new invitation always creates a new row, even if the same caller revoked an earlier invitation for the same organization and role. This keeps audit records immutable and avoids reuse edge cases. No deleted/revoked fields, status filter, or restore endpoint were added to the public API; any future audit/activity-log UI is deferred.

  **Verified:** `./teven verify-backend` and `./teven verify`.

- [x] **10.32** **Make role definitions code/seed-managed; keep role assignment in the API.** Role *definitions* (names, permission sets, which roles exist) are authorization policy: they are referenced by user-role assignments and invitations, include seeded/system roles (`SuperAdmin`/`Organizer`/`Staff`, name-coupled to `CAN_ASSIGN_*` behavior), and runtime mutation can escalate privileges or drift from the seeded source of truth. Role *assignment* (who has which role) is operational data and should remain API-driven.

  **Decision direction:** remove or disable runtime create/update/delete of role definitions via the API (`POST/PUT/DELETE /api/roles`), and forbid mutating or deleting seeded/system roles. Manage definitions in code/seed (e.g. `InitialSetup` / versioned init) as reviewable, deploy-time changes; this repo has no migration framework (`SchemaUtils.create` is create-if-missing, no Flyway/Liquibase), so "migrations" here means deliberate, versioned seed/init or data changes rather than automatic schema migrations. Keep role listing and user-role assignment/removal endpoints for operational use.

  **Custom roles are out of scope of the current shape.** The existing model is effectively global and name-coupled; if tenant-defined custom roles become a real requirement, treat that as an explicit feature (data model + scoping + UI + safety rules), not an extension of the current definition-CRUD endpoints.

  **No code changes made.** The existing state already satisfies the verification criteria: no runtime role-definition create/update/delete endpoints exist (`/api/roles` is read-only listing/lookup); `RoleDao.createRole`/`CreateRoleRequest` remain seed-internal for `InitialSetup`; seeded/system roles remain code-managed; and role assignment/removal remains operational through existing user create/update flows (`CreateUserRequest.roles`/`UpdateUserRequest.roles`, enforced with `CAN_ASSIGN_*` checks). Dedicated `POST/DELETE /api/users/{userId}/roles/{roleId}` endpoints were not restored because the current Flutter/API flows do not need them and the existing user-update path already covers operational role changes.

  Verify after: role definitions cannot be created/changed/deleted at runtime through the API, seeded/system roles remain intact, and role assignment/removal still works as intended.


- [x] **10.36** **Allow org-scoped managers to restore users within scope.** **Decision (ready to implement):** the general soft-delete rule applies to users too — if a caller has permission to deactivate a user within scope, they must also be able to restore/reactivate that user within scope (org-scoped managers included), not only global managers. No additional product decision is required; implement consistently with 10.12.

  **Implementation notes:** update the restore endpoint/service/DAO permission and scoping checks to match deactivation for org-scoped managers (within the same organization), and ensure the UI/list filtering exposes deactivated users to authorized org-scoped managers when explicitly requested (e.g. status/include-deactivated/all view) so restore is actionable. Preserve all existing guard rails: no self-deactivation, no deactivating/restoring into a last-active-super-admin violation, deactivated users cannot authenticate or act, same-organization scoping for org-scoped managers, global-manager behavior unchanged, and deactivated users never appear in normal flows unless explicitly requested.

  Verify after: an org-scoped manager can deactivate and restore users in their own organization (subject to safety checks), cannot affect users outside scope, and global-manager behavior remains correct.

- [x] **10.37** **Events list: date-range navigation, filter URL state, and customer/inventory filter chips.** Target `flutter_app/lib/screens/events/event_list_screen.dart` and related event-list plumbing/routes.

  **Decisions (clarified):**
    - **Links/labels:** Change links to this page from “All Events” / “View All Events” to “Event list” (customer details, inventory details, calendar view button/comment as applicable).
    - **Date range:** Replace the start-date-only floor with `startDate` + `endDate` filters. Defaults when URL params are not supplied: **today through 14 days from now**, inclusive, interpreted in the reader zone. “Today” resets to that default range. Paging remains within the selected start/end range.
    - **Earlier/Later quick links:** Add “Earlier” / “Later” quick links below the date fields and repeat them below the table. Do not put “4 weeks” in the UI label; the default range is 2 weeks, so the label should stay simple. Window math preserves continuity and may create a 29-day inclusive range:
        - **Earlier:** `start = oldStart - 28 days`, `end = oldStart` (first visible day becomes 28 days earlier; last visible day matches the old first day).
        - **Later:** `start = oldEnd`, `end = oldEnd + 28 days` (first visible day matches the old last day; last visible day becomes 28 days later).
        - Overlap/duplicated edge data is acceptable/preferred over gaps.
    - **URL state:** Canonical event-list URL state uses Option B (simplest): support and represent all event-list filter/state params in the URL for share/deep links: `startDate`, `endDate`, `search`, `sortBy`, `sortOrder`, `customerId`, `inventoryId` (validate/ignore bad values safely). Defaults when params are not supplied are as above; when entering with no params, apply defaults. On-page filter/navigation changes should avoid browser history spam (`replace`); sort changes do not need history entries, but sort params must still work in URLs.
    - **Customer/inventory filter UI:** If `customerId` is present, show the filtered customer name near the date fields with an X to clear it. Apply the same behavior to `inventoryId`; if both are present, show both. Load filter display details via existing customer/inventory APIs (separate fetch/cache). Bad/invalid/inaccessible filter IDs should be removed from the page and URL; note full cross-org enforcement behavior may depend on 10.64 evaluation.
    - **Scope split:** Same-organization enforcement/validation for `customerId`/`inventoryId` (and a broader CRUD same-org confirmation pass) is split to **10.64**; 10.37 should not silently broaden cross-org behavior.

  **Implemented.** Event list now uses a reader-zone `startDate`/`endDate` range (default today..+14, inclusive), with `Today` resetting the default range and `Earlier`/`Later` quick links above and below the table using 28-day continuity anchors (`Earlier: start=oldStart-28d,end=oldStart`; `Later: start=oldEnd,end=oldEnd+28d`). Event-list URL state is canonicalized via `replace` and supports share/deep-link params `startDate,endDate,search,sortBy,sortOrder,customerId,inventoryId`; entering with no params applies defaults. Customer/inventory URL filters show removable name chips near the date fields (names loaded via existing APIs; failed lookups clear the filter from page/URL). Links to the screen were renamed to “Event list”, and the calendar month-grid golden was updated for the label change. Same-org ID enforcement remains split to 10.64. Verified with `./teven verify`.

- [x] **10.38** **Restrict `MANAGE_ORGANIZATION` to its own organization (no global org listing/access).** Found during manual verification of 10.22: an authenticated Organizer with `MANAGE_ORGANIZATION` (e.g. seeded `charlie`) can call `GET /api/organizations` and receive all organizations because the route allows `VIEW_ORGANIZATIONS_GLOBAL OR MANAGE_ORGANIZATION` and `OrganizationService.getOrganizations(...)` returns an unscoped list. `MANAGE_ORGANIZATION` should not grant visibility into other organizations.

  **Direction:** prevent org-scoped organization managers from seeing anything except their own organization.
    - **List endpoint:** likely remove `MANAGE_ORGANIZATION` from `GET /api/organizations` so org-scoped managers have no access to the organizations collection/list (global viewers/managers retain access as appropriate). Do not return or expose other organizations.
    - **Own-org read/update:** preserve the ability to read and edit one’s own organization (e.g. timezone/settings). Keep or adjust `GET /api/organizations/{id}` and `PUT /api/organizations/{id}` so callers with `MANAGE_ORGANIZATION` may access/update only their own organization (service-side scoping already exists for get/update; verify route/service alignment). If the UI needs own-org details for editing, ensure a scoped path remains available without granting list/global visibility.
    - **Create/delete and other org operations:** review `POST`/`DELETE /api/organizations` and any related routes/services for the same over-broad `MANAGE_ORGANIZATION` access; restrict cross-org/global organization management to global permissions where intended.
    - **Client/UI impact:** update Flutter route guards, screens, and organization-selection/edit flows as needed so org-scoped users can still edit their own organization settings where supported, but cannot browse all organizations.

  **Implemented.** Backend org routes now restrict `GET /api/organizations` to global org permissions (`VIEW_ORGANIZATIONS_GLOBAL`, `MANAGE_ORGANIZATIONS_GLOBAL`) so `MANAGE_ORGANIZATION` cannot list all organizations; `POST`/`DELETE` are global-manage only; `PUT /{id}` remains allowed for `MANAGE_ORGANIZATION` scoped to own org; `GET /{id}` allows `MANAGE_ORGANIZATION` (and global permissions) with existing service-side own-org scoping so org-scoped managers can view/edit their own organization settings. Flutter org routes/details/edit flows were updated to allow own-org details/edit access for `MANAGE_ORGANIZATION`, while list/create remain global-only and post-edit/cancel navigation falls back to own-org details/profile when list access is unavailable. Added backend route tests covering list denial for `MANAGE_ORGANIZATION` and own-org read/update vs create/delete behavior.

  Verify after: a user with only `MANAGE_ORGANIZATION` cannot list or access other organizations (403 or scoped empty/not-found as appropriate) but can still view/update their own organization settings when allowed; global organization managers/viewers retain intended behavior. Verified with `./teven verify-backend` and `./teven verify`.

- [x] **10.39:** Surface user invitation note in the accept invite UI

  **Implemented.** Added invitation `note` to the validation response (backend API/service) and surfaced it on the accept-invitation screen when present. Updated Flutter invitation model/codegen and backend validation service test. Verified with `./teven verify-backend` and `./teven verify`.

- [x] **10.40** When the create invitation panel is open on the user list, the button remains there but does nothing.  It's almost identical to the actual create invitation button that does the work.  Distinguish these somehow -- perhaps put a chevron on it, or change the color, or something.

  **Implemented.** The header invitation toggle now switches to a distinct outlined "Hide Invitation Form" button (with chevron) when the panel is open and toggles the panel closed, avoiding the no-op/confusing duplicate-looking control. Verified with `./teven verify`.
- [x] **10.41** Users correctly cannot deactivate themselves via a server error.  We can probably check that in the client first for a better ux

  **Implemented.** The users list now hides the Deactivate action for the currently signed-in user (client-side UX guard), while server-side self-deactivation protection remains unchanged. Verified with `./teven verify`.
- [x] **10.42** _(Merged into 10.29.)_ Soft-delete/events removal semantics, affected UI surfaces (calendar/events list/day view or dedicated removed-events view), audit (who deleted/when), and dependent behavior for RSVPs/inventory/etc. on remove and restore are now captured in **10.29**. Keep 10.42 as a pointer so the user-reported note isn’t lost.
- [x] **10.43** the reports page has its own organization display and change organization prompt, this isn't necessary since the sidebar does that.  Still should maintain the requirement that an organization is selected on visit.

  **Implemented.** Removed the in-page organization label and organization selector button from the Reports screen while keeping the requirement that a specific effective organization be selected before reports load (global users without a selected organization still see the blocking message and no report requests). Updated report screen tests accordingly. Verified with `./teven verify`.
- [x] **10.44** customer edit is not available on customer list for deactivated customers.  it does show up on view customer, and allows entry.  Saving (correctly) doesn't work, server provides a "Customer not found or no changes applied" error.  We can detect and prevent this in client code to make a better UX.  Check all soft delete entities and prevent similar cases.

  **Implemented.** Customer and user details screens hide Edit for deactivated records and show deactivated status; customer and user edit screens block editing of deactivated records with a clear message and navigation back/view details. Audited currently implemented soft-deleted entity UI flows (customers/users). Verified with `./teven verify`.
- [x] **10.45** **Standardized RSVP UI across event surfaces.** Added a shared `RsvpButtons` icon control (Yes/Maybe/No/Clear with tooltips/long-press labels) and used it in the calendar pending-RSVP card, event list, event details availability card, and day-view event rows via `DayEventsPanel(showRsvpActions: true)`. RSVP mutations now show SnackBar confirmations/errors consistently and keep in-place updates (no RSVP refetch flicker).
- [x] **10.46** all entity list screens -- on hover there's a rounded rect over name/title element; there's not enough padding for the text to fit cleanly in the corners.

  **Implemented.** Added horizontal padding to `RecordLinkButton` so hover/highlight states for linked name/title entries have better spacing. Verified with `./teven verify`.
- [x] **10.47** edit timezone -- timezone popup should recommend the browser/system timezone at the top of the list.

  **Implemented.** `TimeZoneField`'s picker now surfaces the detected system/browser timezone in a "Recommended" section at the top when available (used by profile and organization create/edit flows, and other timezone fields sharing the widget). Verified with `./teven verify`.
- [x] **10.48** Profile screen has a timezone field -- changes seem to be applied instantly.  but there's an edit profile button that doesn't show time zone.  Probably move to edit profile screen and require a save action like other fields.  Consider if folks that can edit users can also edit their timezones

  **Implemented (local-only).** Profile timezone is no longer instant-apply; it is edited in the Edit Profile form and staged until Save, with Cancel discarding draft changes. Timezone remains a device-local override (`shared_preferences`) so admins cannot edit other users' timezones. Added a shared timezone fix dialog/content with contextual **Use automatic**, **Use system timezone**, and **Use organization timezone** actions; the profile view shows a Resolve action and the edit form inlines the fix content. Shell/menu shows a session-dismissible "Possible timezone issue" badge/row (clickable row opens dialog, Ignore for now hides badge until reload/restart, hamburger shows badge when collapsed). Time zone resolution now watches org/context so org timezone edits refresh menu/profile state. Added isolated fix-logic tests. Verified with `./teven verify`.
- [x] **10.49** selection and text copying seems to be disabled on all view screens

  **Implemented.** Wrapped detail view screen content in `SelectionArea` for customer, user, organization, inventory, and event details so users can select and copy text. Verified with `./teven verify`.
- [x] **10.50** Profile screen: time zone display is weird, with reading in and override and detected -- at times you can see the same three repeated.

  **Implemented.** Profile read view now shows a clear primary timezone value with secondary label and concise, non-redundant issue notes; detailed explanation/actions are available through the shared timezone fix dialog. Verified with `./teven verify`.
- [x] **10.51** inconsistent coverage of cancel/try again when server unreachable; works from view -> edit, but not on, say, initial list load, or initial view load

  **Implemented.** Added consistent recoverable initial-load error handling for list and detail/view screens: `PagedListSection` supports retry/cancel actions for initial load failures with no retained rows, list screens wire retry, and detail screens provide retry/cancel paths for initial load failures instead of dead-end/spinner-only states. Verified with `./teven verify`.
- [x] **10.52** view inventory should list current/future events it's used in similar to customer's event list
- [x] **10.53** only superadmins can create superadmin users and invites.  Invite form allows selection but prevents creation with a message; create user allows selection and creation but the server prevents it.  So clearly we know the current user's state, we can prevent these cases more directly by not even showing SuperAdmin as an option.  Related: you can also create users with no role at all; this should be a required field, and should act as an exclusive selection.

  **Implemented.** Invitation and user create/edit forms hide SuperAdmin for callers without `CAN_ASSIGN_SUPERADMIN`, require a role selection, and use exclusive single-role selection in the UI. Invitation creation no longer sends `organizationId` for org-scoped managers (and backend allows matching own-org `organizationId` for consistency). Verified with `./teven verify` and `./teven verify-backend`.
- [x] **10.54** in the UI consider a user to have only one role.  we can keep the ability to assign multiple roles on the server in case we want to expand that in the future but we should assume a user has one and only one role (after 10.53 completed).

  **Implemented.** User create/edit UI treats roles as single-select (one role required/submitted); display flows show role values returned by server (singular label where appropriate). Server multi-role capability remains intact. Verified with `./teven verify`.
- [x] **10.55** for super admin, all entity list tables (including Unused invitations) should show organization column if superadmin selects "all organizations".  Do not show  organization column when a specific organization selected. Allow sort by organization.

  **Implemented.** Entity list screens (users, customers, events, inventory) and the Unused Invitations table now show a sortable Organization column only in the superadmin "All Organizations" scope (`isAllOrganizationsProvider`), and hide it when a specific organization is selected. Backend list endpoints/DAOs now accept `sortBy=organization|organizationName` (joining organization names where needed); invitation listing also supports sort params and `InvitationResponse` now includes `organizationName`. Flutter invitation provider/service and user list invitation table were updated for sorting. Verified with `./teven verify-backend` and `./teven verify`.

- [x] **10.56** Honor Open Invitation setting, add Open Visibility setting.  RSVPs are open to all, so staff can invite themselves to any event, and it looks in the UI like they were specifically invited.  Even if you answer then clear the answer, your name remains on the invite.  Organizers need to be able to lock down events in two ways: anyone can join (open invitation, which we have in the ui and data model), and anyone can see (which we don't have).  When on, each of these uses the invite list for access control. Note that open invitation implies / overrides a limited visibility.

  **Implemented.** Added stored/top-level `openVisibility` through DB/API/Flutter models and seed data. Backend enforces visibility filtering and 404-for-invisible on event list/get/requested-RSVPs/RSVP, requires same-org `ASSIGN_TO_EVENTS_SELF` plus open invitation, existing RSVP row, or manager-in-scope access for RSVP, and keeps RSVP rows as `needs_action` when cleared. Flutter event form/details expose visibility/invitation status and controls (details via edit/settings jump), mirror join rules, and label open-invitation `needs_action` as "No response".

  **Decisions (merged Q&A):**
    - **Scope (Q3):** "Anyone" means same organization only. Existing global view/manage permissions keep their current cross-org/global behavior as applicable; no cross-org open access.
    - **Permissions / locked visibility (Q1, Q4):** Do **not** add a new restricted-event permission set for now. Use existing event permissions with clarified semantics:
        - `MANAGE_EVENTS_ORGANIZATION` / `MANAGE_EVENTS_GLOBAL` can view and manage locked-down events in scope.
        - Users with an RSVP/invite row for the event can view that event even when visibility is locked down.
        - `VIEW_EVENTS_ORGANIZATION` / `VIEW_EVENTS_GLOBAL` can view events that are effectively open; they do **not** grant access to locked-down events unless the user is invited/has an RSVP row or has manage permission. This is an intentional semantics tightening for locked events; document/update permission descriptions accordingly.
    - **Open Visibility (Q2, Q9, Q10):** Add stored `openVisibility` boolean to DB (`Events`), API (`EventResponse`, create/update requests), and Flutter models. **Placement:** top-level on create/update event requests (not inside `staffInvites`), **recommended/decided**. No DB migration concerns; update `backend/data/.../TestDataProvider.kt` seeded events to include appropriate `openVisibility` values. Default for new/seeded events should preserve current behavior unless explicitly locked down (`true` recommended for existing seeded data unless a scenario needs lockdown).
    - **Semantics (Q2):** `openVisibility=true` means any authorized same-org viewer can view the event. `openVisibility=false` means invite list / RSVP row controls access (plus managers in scope). `openInvitation=true` means any authorized same-org staff can self-invite/RSVP and **implies/effectively overrides limited visibility** for view/join purposes. Keep stored `openVisibility` value; UI should explain effective behavior and may auto-enable/lock-open visibility when open invitation is enabled (recommended UX).
    - **RSVP/self-invite behavior (Q5, Q6, Q7, Q12):** Clearing an RSVP sets the existing RSVP record to `needs_action`; it does **not** delete the row. Self-joining an open event creates an RSVP row; clearing it keeps the row as `needs_action`, so the name remains on the roster/invite state as currently described. No distinction yet between organizer-invited and self-joined rows (defer; see 10.61). Roster shows only users with RSVP rows, not all org users.
    - **Server enforcement (Q7, Q8):** Enforce in backend service/routes, and mirror checks in Flutter UI for clarity (especially SuperAdmin who should be blocked from self-joining). RSVP requires authenticated same-org user and `ASSIGN_TO_EVENTS_SELF` plus either `openInvitation`, an existing RSVP/invite row, or event-manage permission in scope; `openVisibility` allows viewing but does not by itself grant self-RSVP. Deny when the event is not visible/joinable to that user. Invisible event IDs return the same status as a true non-existent event (**404**). Apply visibility filtering to event list, event-by-id, requested RSVPs as needed, and RSVP endpoint.
    - **UI (Q11, Q12, Q13):** Event form and details should expose Open Visibility and Open Invitation controls (details may jump to edit/dialog per 10.60). Show open/closed visibility/invitation status clearly. For open-invitation events, consider labeling `needs_action` roster section as "No response" / making it clear users may not have been specifically invited; keep implementation simple and avoid adding source tracking in 10.56. Managers with event-manage permission can edit settings; view-only users cannot.
    - **Interactions (Q14):** 10.57 adds past-event RSVP/response-change guard on the same path. 10.58 uses RSVP/status semantics after 10.56. 10.60 provides detail-screen edit/jump for roster/visibility/open invitation.

- [x] **10.57** Should not be able to RSVP (or change response) to an event in the past.

  **Implemented.** Server enforces in `EventService.rsvpToEvent`: RSVP changes are rejected with a 400/`BadRequestException` when the event started more than 24 hours ago, allowing same-day/24h usability changes after start while blocking older past events. Flutter mirrors this by disabling RSVP controls with clear feedback ("This event is too far in the past to RSVP.") in event details, event list, day panel, and pending RSVP widget. Edit event form and event staffing dialog show past-event warnings. Added backend service tests for past/within-24h RSVP attempts and a Flutter event-details test for disabled past-event RSVP.

- [x] **10.58** RSVP status should determine event color and icon on calendar view.  It should be clear what events the user signed up for.  Declines, things the user is not invited to, and past events should be muted colors.  Events that don't meet or exceed "number of staff" that the user can RSVP to should be higlighted with an icon (! maybe?) and special color.

  **Notes:** Implement after 10.56/10.57 semantics settle. Define accessible color+icon mapping for accepted/maybe/declined/needs-action/not invited/past/needs-staffing; "not invited" applies where event is visible but user has no RSVP row.

  **Implemented.** Calendar event pills now derive color/icon from the signed-in user's RSVP status and staffing state (past uses a muted version of the future status color but keeps the RSVP status icon; accepted green/check; tentative primary/help; declined muted/cancel; needs-action/open-joinable orange/mail; not-invited muted when not joinable; needs-staffing + can-RSVP highlighted amber/! for not-yet-committed users). Tooltip text includes status ("Open invitation — you can join" for joinable no-RSVP rows) and "Needs staff" when applicable. Updated calendar tests and regenerated the June 2025 month-grid golden to reflect the new mapping.

- [x] **10.65** **Clarify RSVP/status messaging for users with no RSVP row (including organizers) and simplify past-event messaging.** "You are not invited" is misleading for organizers/managers who can edit the event or add themselves but are not attending. Prefer neutral, action-appropriate wording such as "Not going" / "Did not RSVP" / "Not on roster" (decide final copy), and avoid implying the user cannot participate when they can. For past events, keep logic and messaging simple and consistent for all users (status-focused; no organizer-specific call to action).

  **Implemented.** Calendar tooltip messaging now uses neutral no-RSVP-row copy: past = "No RSVP"; future joinable open-invitation = "Open invitation — you can RSVP"; future joinable manager/rowless case = "No RSVP — you can RSVP"; future not joinable = "No RSVP". Past-event labels are simplified/status-focused for all users ("Accepted/Maybe/Declined/No response/No RSVP"); no organizer-specific past call to action.

- [x] **10.59** Calendar view: always show time, ellipsizing event name as needed.  Consider right-aligning time.
- [x] **10.60** ability to modify (or jump to a dialog to modify) roster, visibility, open invitation from view event screen.

  **Implemented.** Event details now shows a compact "Edit" link beside both the "Visibility & Invitations" and "Staff Roster" section headings for users who can manage the event. Both links open the existing event staffing dialog, which edits visibility, invitation, staff needed, and invited staff in one place.

  **Notes:** Depends on 10.56 data model/API semantics. Permission-gated to event managers (`MANAGE_EVENTS_ORGANIZATION`/`MANAGE_EVENTS_GLOBAL` in scope). Can be inline dialog or navigation to edit screen; keep behavior consistent with event form.

- [x] **10.61** **Distinguish organizer-invited vs self-joined event RSVP rows (follow-up to 10.56 Q5/Q6).** **Closed as adequate (no new provenance field).** Existing `invitingUserId` is the stored server-side provenance: roster/staff invites record the acting inviter (`EventDao` create/update invite paths), self-RSVP inserts record `invitingUserId = userId`, and later RSVP updates preserve it. The only derived convention is cleared self-invite (`needs_action` && `invitingUserId == userId`), which is filtered from event responses/requested-RSVP queries and exposed as `RsvpStatus.isClearedSelfInvite` in Flutter. This already distinguishes self-originated vs invited/added-by-another-user rows and keeps the actual inviter id; a separate source enum / leave-event action was not needed. API docs regenerated so `RsvpStatus.invitingUserId` is documented (`API.md`).
- [x] **10.62** **Week view.** Add a custom week calendar view, restoring a week-view capability dropped in task 7.1. `table_calendar` does not support it, so this is a hand-built grid. Read-only grid: tap event to open details, tap an empty slot to start create. No drag-to-create, no drag-resize, no event overlap-drag.

  **Notes:**
    - **Data/query:** Reuse the existing event-fetch pattern (`calendarEventsProvider` / `ListQuery` shape or a week-specific provider) with a 7-day `startDate`/`endDate` window and the same org/search/timezone filters as the month calendar. Keep reader-zone semantics (`event.wallClockIn/dateIn/timeIn`, "today" in reader zone).
    - **Layout:** Show 7 days, each as a day column taller than the month grid. Events are placed proportional to their time of day (hourly vertical axis, positioned by start time + `durationMinutes`) so events are spaced vertically by actual time. Retain a similar graphic presentation as the main month calendar grid (day headers, gridlines, today highlight, event pill colors/icons). Handle overlapping events with a simple column-packing layout (no drag rearrangement). Include a current-time indicator when the visible range contains "today" in the reader zone.
    - **Responsive width:** A wide presentation shows the next 7 days. As width narrows, aim for ~2.5 day columns visible on mobile portrait so horizontal scrolling is discoverable; the remaining days are reachable by horizontal scroll. Do not fall back to the day/list view — the week view itself scrolls.
    - **Default range:** Anchor is the selected date (default today in the reader zone); the wide view shows the next 7 days starting from the anchor.
    - **Interactions:** Tap event pill/block -> event details. Tap empty slot -> create flow prefilled for that day; decide whether to extend create route/form to accept a time param (current create flow only takes `?date=YYYY-MM-DD`). No drag gestures.
    - **Entry point:** Add a view switch or navigation affordance from the calendar screen; keep `/events` and month view behavior intact. Be explicit about route shape (`/events/week?date=...` or view-state on `/events`) before implementing.
    - **Follow-ups / out of scope:** Work-week and multi-day variants, drag-to-create/resize, and overlap-drag are not in this task; treat them as separate follow-ups if needed.
    - **Tests:** Add widget tests for week window query, event placement by reader-zone wall clock, overlap layout, tap-event navigation, tap-slot create, and narrow-width horizontal scrolling. Reuse existing calendar test harness patterns where practical.

- [x] **10.63** **Event activity log.** Add an activity/audit log for events so authorized users can review meaningful changes over time (for example, event creation/updates, RSVP/roster changes, staffing/invitation setting changes, and relevant soft-delete/revocation audit records where appropriate).

  **Implemented (initial, CRUD audit template).** Event CREATE and UPDATE now record append-only audit entries via the shared audit table (`AuditService`/`AuditEntityType.EVENT`/`AuditAction`), with a small structured `details` JSON diff for updates and title for create; DELETE/RESTORE were already audited. Added `EventServiceTest` coverage for create/update audit recording. Flutter event details now shows a permission-gated "Activity" card (visible to `VIEW_AUDIT_ORGANIZATION`/`VIEW_AUDIT_GLOBAL`) that loads recent audit entries from the existing `GET /api/audit` endpoint. RSVP/roster/staffing-specific audit actions remain follow-ups.

  **Notes:**
    - **Scope/design first:** Define which actions are logged, who can view them (org/global/event-manager scope), retention, and whether logs are event-scoped, organization-scoped, or both. Keep it an audit/history surface, not a notification/feed system.
    - **Data model/API:** Decide storage shape (append-only activity records with actor, timestamp, event/org id, action type, and structured details), query/pagination, and API contract. Reuse existing audit-relevant backend facts where possible (e.g. invitation soft-revoke metadata from 10.31) rather than exposing internal soft-delete fields ad hoc in unrelated APIs.
    - **UI:** Decide where it appears (event details section/tab, dedicated screen, or both) and how to present entries clearly without cluttering primary event workflows. Include empty/loading/error states and permission-aware visibility.
    - **Interactions:** Coordinate with 10.31 (invitation revocation audit), 10.56 (visibility/invitation semantics), 10.57 (past RSVP restrictions), and 10.61 (RSVP provenance) so logged actions match actual behavior.
    - **Tests:** Add backend coverage for recorded actions/permissions and Flutter coverage for the log rendering/filtering/permission states once the contract is decided.

- [x] **10.74** **Audit CRUD changes for customers (template: 10.63/event).** Record `CREATE`, `UPDATE`, `DELETE` (soft-deactivate), and `RESTORE` audit entries in the customer service using `AuditService` and `AuditEntityType.CUSTOMER`. Include structured `details` for key create fields and an update diff, following the event pattern. Add service tests. Consider surfacing a permission-gated Activity section in customer details (shared UI pattern with event details).

  **Implemented.** `CustomerService` now records CREATE/UPDATE/DELETE(soft-deactivate)/RESTORE with versioned JSON details (name on create/delete/restore; field diff on update, no-op updates skipped). Added `CustomerServiceTest`. Extracted shared `AuditActivityCard` widget and used it in customer details and event details (permission-gated).
- [x] **10.75** **Audit CRUD changes for inventory items (template: 10.63/event).** Record `CREATE`, `UPDATE`, `DELETE` (soft-deactivate), and `RESTORE` audit entries for `AuditEntityType.INVENTORY_ITEM`. Include structured `details` for key create fields and an update diff. Add service tests. Consider surfacing a permission-gated Activity section in inventory details.

  **Implemented.** `InventoryService` now records CREATE/UPDATE/DELETE(soft-deactivate)/RESTORE with versioned JSON details (name on create/delete/restore; field diff on update, no-op updates skipped). Added `InventoryServiceTest`. Inventory details shows the shared permission-gated `AuditActivityCard`.
- [x] **10.76** **Audit CRUD changes for organizations (template: 10.63/event).** Record `CREATE`, `UPDATE`, and lifecycle actions (disable/restore/delete as applicable; coordinate with 10.30) for `AuditEntityType.ORGANIZATION`. Include structured `details` for key create fields and an update diff. Add service tests. Consider surfacing a permission-gated Activity section in organization details.
- [x] **10.77** **Audit CRUD changes for users (template: 10.63/event).** Record `CREATE`, `UPDATE`, `DELETE` (deactivate), and `RESTORE` audit entries for `AuditEntityType.USER`. Include structured `details` for non-sensitive fields and an update diff; never log passwords/secrets. Add service tests. Consider surfacing a permission-gated Activity section in user details.

  **Implemented.** `UserServiceImpl` now records CREATE/UPDATE/DELETE(deactivate)/RESTORE with versioned JSON details. CREATE logs safe identity fields (username/email/displayName/roles) and never logs passwords. UPDATE diffs only safe fields (email/displayName/roles/organization) and records staff-details changes as presence-only (`set`/`none`) to avoid logging PII values. Added/updated service tests to cover audit recording and the no-password constraint. User details shows the shared permission-gated `AuditActivityCard`.
- [x] **10.78** **Audit invitation creation (template: 10.63/event).** `REVOKE` is already audited (10.31). Record `CREATE` for `AuditEntityType.INVITATION` with safe details (organization/role/expiry/note presence, no token). Add service tests. Consider surfacing invitation activity in an appropriate admin view.

  **Implemented.** `InvitationService.generateInvitation` now records CREATE audit (actor from auth context) with versioned JSON details: roleId/roleName/expiresAt/hasNote only (no token). Moved invitation service test to the correct package path and added CREATE-audit coverage.
- [x] **10.64** **Confirm and enforce same-organization/scope rules for cross-entity IDs across CRUD endpoints.** Split out from 10.37. Audit API/service/DAO paths that accept related entity IDs (e.g. event list `customerId`/`inventoryId`, event/customer/inventory/user/organization references, assignments, invitations, RSVPs, reports where applicable) and confirm they enforce same-organization and permission-scope rules consistently.

  **Notes:**
    - **Motivating case:** 10.37 adds visible customer/inventory event-list filters; the server should validate that supplied `customerId`/`inventoryId` are within the caller’s accessible organization/scope before or alongside filtering.
    - **Define behavior:** for inaccessible/cross-org/missing related IDs, decide and standardize response semantics (400 vs 404 vs empty/not-applied) per endpoint contract, avoiding cross-org existence leaks.
    - **Coverage:** include read filters and write/update paths, not only list endpoints. Add backend tests for allowed same-org, disallowed cross-org, and global-manager cases as appropriate.
    - **Client:** keep UI behavior clear when a filter/reference becomes inaccessible; do not rely on client-only checks.

  **Implemented.** Audited backend CRUD/filter paths for cross-entity IDs. Enforced in `EventService`: event list `customerId`/`inventoryId` filters are validated against caller-accessible organization scope (missing/cross-org/inaccessible => 400 "Invalid customer/inventory filter", no cross-org existence leak for org-scoped callers); event create/update now validates `customerId`, inventory item IDs, and invited staff user IDs belong to the target event organization (and reject cross-org references on org-changing global updates). Added `EventServiceTest` coverage for disallowed cross-org filter/reference and allowed global-viewer filter case. Existing invitation org access checks, user create/update org/role checks, report org checks, and customer/inventory org scoping were reviewed with no additional cross-org ID gap found in this pass. Event-list client already clears inaccessible customer/inventory filters from UI/URL (10.37). Verified with `./teven verify-backend`.

- [x] **10.66** Improve visibility of responses on events on event detail -- they all look disabled even though they are clickable
- [x] **10.67** Bug: organization field shows on create event for non-superadmins.  It's also hardcoded to the teven organization (presumably the first in the DB).  Unclear why we have this field in create; superadmins have to pick an organization before creating an event; it has a tiny bit of utility in that it can be used to reassign an event when editing but this is a vanishingly small scenario.  Let's preserve that for edit but remove the field on create.  should pull the selected organization from the sidebar.

  **Implemented.** Event create no longer renders an organization field; it resolves the organization from `effectiveOrganizationProvider` (sidebar-selected org for superadmins, own org for non-superadmins). Superadmins with no selected organization still hit the existing organization-required gate. Edit keeps the organization field/behavior. Updated `event_form_test.dart` to match the create-form contract.
- [x] **10.68** Like the pending RSVP section on event calendar, add an Upcoming Open Events section for any open invitation events in the next 2 weeks.  If wide enough, make two columns of the sections; as the screen narrows stack them with upcoming below pending.

  **Implemented.** Added `UpcomingOpenEventsWidget` (reader-zone today through today+13, own-organization open-invitation events not yet ended and not already answered; rows reuse the shared RSVP row and drop on a successful answer). Added `EventTopSections` to place pending RSVPs and upcoming open events side by side at ≥760px content width and stack pending above upcoming below that. Mounted on both the month calendar and week screens; empty sections still render nothing.
- [x] **10.69** Event details: instead of showing other events panel with 1 entry (only of "this event") just say "No other events"

  **Implemented.** `DayEventsPanel` now supports `noOtherEventsMessage`; when set and the only row would be the current-event marker (no other fetched events), it shows that message instead of the marker. Event details and event create/edit forms pass `"No other events"` so a lone current/new-event marker is not shown as another event.
- [x] **10.70** Event details bug: organization shows in other events panel when signed into a non-superadmin user.  This should only show up when a superadmin has "all organizations" selected in the side panel, or if the organization they have selected there does not match the event's organization.

  **Implemented.** Event details "Other events" panel now derives organization-name display from `effectiveOrganizationScopeProvider`: show only for superadmins in all-organizations scope, or when the superadmin's selected organization differs from the event's organization. Non-superadmins never see the organization label.
- [x] **10.71** Event calendar: if a user can't create events don't show the popup deciding what to do when a day tapped -- just jump right to the day view.  On the week view do nothing when tapping empty space (currently jumps back to calendar view).

  **Implemented.** Month calendar day-blank-space tap now checks `MANAGE_EVENTS_ORGANIZATION`: users who can create still get the day-actions popup, users who cannot go directly to the day view. Week timeline grid no longer makes empty hour slots tappable create targets (removes the unauthorized redirect-back symptom).
- [x] **10.73** **Shared audit table and audit report.** **Do this before 10.29.** Add a shared, append-only audit/event-log table usable across the app (not event-only), capturing actor user id, timestamp, organization/scope, entity type/id, action, and structured details. Use it for event delete/restore audit data from 10.29 (who deleted/restored and when) and design it to support future audit/reporting use cases (including 10.63 event activity log where appropriate). CRUD entities keep only `deletedAt`; actor identity lives in the audit table (align 10.31 invitation `deletedByUserId` as follow-up/migration rather than repeating per-entity actor columns). Add an audit report/surface that can filter and display this data for authorized users; deleted/deactivated actors should render as "Name (deleted)" (or equivalent). Define retention, permissions/visibility, and API shape before implementation. **Make audit lookup easy by design:** index for latest-per-entity action lookup (e.g. entity type/id + action + created_at desc) and a DAO/helper to enrich trash lists with latest delete/restore actor + display name (no duplicated `deletedByUserId` on CRUD entity rows; RSVP `userId` remains domain data, not audit metadata).
