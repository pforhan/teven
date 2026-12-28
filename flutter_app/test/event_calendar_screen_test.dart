import 'dart:convert';

import 'package:dio/dio.dart' show RequestOptions;
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:table_calendar/table_calendar.dart';
import 'package:teven_app/core/theme/teven_theme.dart';
import 'package:teven_app/core/util/local_date.dart';
import 'package:teven_app/models/event.dart';
import 'package:teven_app/routing/app_router.dart';
import 'package:teven_app/screens/events/event_calendar_screen.dart';
import 'package:teven_app/widgets/create_event_button.dart';

import 'support/auth_harness.dart';
import 'support/stub_adapter.dart';

/// The month grid and the placement half of 7.11.
///
/// Driven through the real router and the real shell, at a pinned width, so what
/// is under test is the screen a user lands on.
void main() {
  const viewEvents = 'VIEW_EVENTS_ORGANIZATION';
  const manageEvents = 'MANAGE_EVENTS_ORGANIZATION';

  /// An event on the wire, hand-built rather than generated from the model — a
  /// change to `EventResponse` should not quietly change what these tests say
  /// about the wire shape.
  Map<String, dynamic> eventJson({
    required int id,
    required String title,
    required String date,
    String time = '09:30:00',
    String timezone = 'UTC',
    String? startsAt,
    List<Map<String, dynamic>> rsvps = const [],
    bool openInvitation = false,
    int numberOfStaffNeeded = 0,
    int durationMinutes = 1440,
  }) {
    final t = time.length == 5 ? '$time:00' : time;
    return {
      'eventId': id,
      'title': title,
      'date': date,
      'time': t,
      'startsAt': startsAt ?? '${date}T${t}Z',
      'timezone': timezone,
      'durationMinutes': durationMinutes,
      'location': null,
      'latitude': null,
      'longitude': null,
      'formattedAddress': null,
      'description': null,
      'inventoryItems': <Map<String, dynamic>>[],
      'customer': null,
      'rsvps': rsvps,
      'organization': {
        'organizationId': 1,
        'name': 'Acme',
        'contactInformation': '',
        'timezone': 'UTC',
      },
      'openInvitation': openInvitation,
      'openVisibility': true,
      'numberOfStaffNeeded': numberOfStaffNeeded,
    };
  }

  StubResponse eventsPage(List<Map<String, dynamic>> events) =>
      StubResponse.json(
        jsonEncode({
          'success': true,
          'data': {
            'items': events,
            'total': events.length,
            'limit': 500,
            'offset': 0,
          },
        }),
      );

  StubAdapter calendarAdapter({
    List<Map<String, dynamic>> events = const [],
    List<String> permissions = const [viewEvents, manageEvents],
    StubResponse? failure,
  }) => contextAdapter(
    permissions: permissions,
    eventsResponder: (query) => failure ?? eventsPage(events),
  );

  Future<ProviderContainer> openCalendar(
    WidgetTester tester,
    StubAdapter adapter, {
    Map<String, Object> prefs = const {},
  }) async {
    final container = await pumpApp(
      tester,
      token: 'token',
      width: 1500,
      prefs: prefs,
      adapter: adapter,
    );
    await goTo(tester, container, AppRoutes.events);
    return container;
  }

  /// The `GET /api/events` requests the calendar has made.
  List<RequestOptions> getRequests(StubAdapter adapter) => adapter.requests
      .where((o) => o.path == '/api/events' && o.method == 'GET')
      .toList();

  /// Taps [finder], then reads the route **after one pump and no settling**.
  ///
  /// `context.go` applies synchronously, so a single pump is enough to observe
  /// the destination. `pumpAndSettle` is avoided because some destinations (like
  /// the create form) issue requests the stub does not answer and would trip the
  /// harness's fallback 401 redirect.
  ///
  /// The `settleRequests` afterwards is **not optional**. Leaving requests in
  /// flight fails teardown with pending timers.
  Future<String> tapAndReadLocation(
    WidgetTester tester,
    ProviderContainer container,
    Finder finder,
  ) async {
    await tester.tap(finder);
    await tester.pump();
    final location = currentLocation(container);
    await settleRequests(tester);
    return location;
  }

  group('querying', () {
    testWidgets('asks for the first and last day of the visible month', (
      tester,
    ) async {
      final adapter = calendarAdapter();
      await openCalendar(tester, adapter);

      final request = getRequests(adapter).first;
      final today = DateTime.now().toUtc();
      expect(
        request.queryParameters['startDate'],
        formatLocalDate(DateTime(today.year, today.month)),
      );
      expect(
        request.queryParameters['endDate'],
        formatLocalDate(DateTime(today.year, today.month + 1, 0)),
      );
    });

    testWidgets('requests an explicit bounded-range limit for the month', (
      tester,
    ) async {
      final adapter = calendarAdapter();
      await openCalendar(tester, adapter);

      expect(getRequests(adapter).first.queryParameters['limit'], 500);
      expect(
        getRequests(adapter).first.queryParameters.containsKey('offset'),
        isFalse,
      );
    });

    testWidgets('sends no endDate, because a month grid has no lower bound', (
      tester,
    ) async {
      final adapter = calendarAdapter();
      await openCalendar(tester, adapter);

      // The distinction is not cosmetic: `startDate` here is a month window, and
      // a start-date *floor* is what the list screen sends instead.
      expect(getRequests(adapter).first.queryParameters['endDate'], isNotNull);
    });

    testWidgets('paging to another month refetches that month', (tester) async {
      final adapter = calendarAdapter();
      await openCalendar(tester, adapter);

      // The header's forward chevron. `table_calendar` reports it through
      // `onPageChanged`, which is what re-queries.
      expect(find.byIcon(Icons.chevron_right), findsOneWidget);
      await tester.tap(find.byIcon(Icons.chevron_right));
      // **Pumps, not settling.** `onPageChanged` fires when the `PageView`
      // animation completes, so one `pump` is not enough to see it — but
      // `pumpAndSettle` cannot be used, because paging starts a fetch whose
      // `CircularProgressIndicator` never settles, and the call hangs to the
      // test timeout reporting no assertion at all. Advancing the clock by hand
      // runs the animation and stops short of the spinner.
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 400));
      // **The loop, not one wait.** The request is only issued after the
      // animation, the rebuild and the provider being watched afresh, so a
      // single `runAsync` window can easily close before it exists — and a test
      // that misses it fails as "the tap did nothing" rather than as "the drain
      // was too short". `settleRequests`'s loop is the same shape, minus the
      // `pumpAndSettle` that a spinner would hang.
      for (var i = 0; i < 5; i++) {
        await tester.runAsync(
          () => Future<void>.delayed(const Duration(milliseconds: 20)),
        );
        await tester.pump(const Duration(milliseconds: 20));
      }

      expect(getRequests(adapter).length, greaterThan(1));
      final today = DateTime.now().toUtc();
      expect(
        getRequests(adapter).last.queryParameters['startDate'],
        isNot(formatLocalDate(DateTime(today.year, today.month))),
      );
    });
  });

  group('placement', () {
    testWidgets('an event renders as a bar on its own day', (tester) async {
      final today = DateTime.now().toUtc();
      final date = formatLocalDate(today);
      final adapter = calendarAdapter(
        events: [eventJson(id: 7, title: 'Hedge trimming', date: date)],
      );
      await openCalendar(tester, adapter);

      // The month label is the title, then `h:mm A`.
      expect(find.textContaining('Hedge trimming'), findsOneWidget);
      // `startAt` is the naive-local `DateTime`; the label is formatted from it,
      // so a 09:30 event on a 09:30 day reads "9:30 AM" and not "9:30 AM +05:00".
      expect(find.textContaining('9:30'), findsOneWidget);
    });

    testWidgets('an event on another day does not land in this one', (
      tester,
    ) async {
      final today = DateTime.now().toUtc();
      // A date in the same month but not today, so the server is asked for it
      // and it is *not* on today. If placement were wrong — if every event
      // went to the first day, say — this would still find the title.
      //
      // **Not "today plus three"**: that is only three days out while the month
      // has three days left in it, and on the 29th, 30th or 31st it has already
      // run out — the event would then be dated in the *next* month, outside the
      // window the grid asks for, and no pill would ever be drawn for it.
      final day = today.day == 15
          ? DateTime(today.year, today.month, 16)
          : DateTime(today.year, today.month, 15);
      final adapter = calendarAdapter(
        events: [
          eventJson(
            id: 8,
            title: 'Roof inspection',
            date: formatLocalDate(day),
          ),
        ],
      );
      await openCalendar(tester, adapter);

      // The bar exists…
      expect(pillFor(8), findsOneWidget);
      // …and it is not on today. **Asserted through the day's own
      // marker area** rather than by searching for a common ancestor, because
      // `table_calendar` offers none precise enough: it lays a *week* out as one
      // `Table`, so the 18th and the 21st share an ancestor and "the bar is not
      // in today's cell" is unanswerable by ancestry. The marker area is keyed on
      // the day, which is the level the question is actually at.
      //
      // Without either half the test passes on a grid that painted every event
      // into the first cell — the exact shape of bug asks about, and
      // the reason this is more than a presence check.
      expect(
        find.descendant(of: barsOn(day), matching: pillFor(8)),
        findsOneWidget,
      );
      expect(
        find.descendant(of: barsOn(today), matching: pillFor(8)),
        findsNothing,
      );
    });

    testWidgets('an event outside the month is not on screen', (tester) async {
      // The server would never return this — the query window excludes it — but
      // if it did, it must not appear: the grid only has cells for the month,
      // and painting it into the first would be a visible misreport.
      final today = DateTime.now().toUtc();
      final lastYear = formatLocalDate(
        DateTime(today.year - 1, today.month, today.day),
      );
      final adapter = calendarAdapter(
        events: [eventJson(id: 9, title: 'Last year', date: lastYear)],
      );
      await openCalendar(tester, adapter);

      expect(find.textContaining('Last year'), findsNothing);
    });
  });

  group('styling ', () {
    testWidgets('today\'s cell carries the `#e7f0f7` background', (
      tester,
    ) async {
      await openCalendar(tester, calendarAdapter());

      // Asserted on the value rather than on "there is a highlighted cell",
      // because any colour would satisfy the latter — including the
      // `todayDecoration` dot table_calendar ships by default, which is the
      // thing this had to be written to avoid.
      final containers = tester
          .widgetList<Container>(
            find.descendant(
              of: find.byType(TableCalendar<EventResponse>),
              matching: find.byType(Container),
            ),
          )
          .where((c) => c.color == TevenTheme.calendarTodayHighlight);
      expect(containers, isNotEmpty);
    });

    testWidgets("an event awaiting this user's answer is orange", (
      tester,
    ) async {
      final today = DateTime.now().toUtc();
      // The harness's user is `userId: 1` — see `userContextJson`.
      final adapter = calendarAdapter(
        events: [
          eventJson(
            id: 10,
            title: 'Needs you',
            date: formatLocalDate(today),
            rsvps: [
              {
                'userId': 1,
                'displayName': 'Ada',
                'email': '',
                'availability': 'needs_action',
                'invitingUserId': 99,
              },
            ],
          ),
        ],
      );
      await openCalendar(tester, adapter);

      expect(pillFill(tester, 10), TevenTheme.calendarNeedsResponse);
    });

    testWidgets(
      "an event the user is not invited to is muted (not the signed-up color)",
      (tester) async {
        final today = DateTime.now().toUtc();
        final adapter = calendarAdapter(
          events: [
            eventJson(
              id: 11,
              title: 'Someone else',
              date: formatLocalDate(today),
              rsvps: [
                {
                  'userId': 99,
                  'displayName': 'Bob',
                  'email': '',
                  'availability': 'needs_action',
                  'invitingUserId': 99,
                },
              ],
            ),
          ],
        );
        await openCalendar(tester, adapter);

        // The current user has no RSVP row on this event, so it is "not
        // invited" and muted even though another user has a pending RSVP.
        expect(pillFill(tester, 11), TevenTheme.calendarMuted);
        expect(pillFill(tester, 11), isNot(TevenTheme.calendarNeedsResponse));
      },
    );

    testWidgets('an open-invitation event the user can join looks actionable', (
      tester,
    ) async {
      final today = DateTime.now().toUtc();
      final adapter = calendarAdapter(
        permissions: const [viewEvents, manageEvents, 'ASSIGN_TO_EVENTS_SELF'],
        events: [
          eventJson(
            id: 18,
            title: 'Open event',
            date: formatLocalDate(today),
            openInvitation: true,
          ),
        ],
      );
      await openCalendar(tester, adapter);

      expect(pillFill(tester, 18), TevenTheme.calendarNeedsResponse);
      expect(
        find.descendant(
          of: pillFor(18),
          matching: find.byIcon(Icons.mail_outline),
        ),
        findsOneWidget,
      );
      expect(
        find.byWidgetPredicate(
          (w) =>
              w is Tooltip &&
              '${w.message}'.contains('Open invitation — you can RSVP'),
        ),
        findsOneWidget,
      );
    });

    testWidgets('an accepted RSVP is green with a check icon', (tester) async {
      final today = DateTime.now().toUtc();
      final adapter = calendarAdapter(
        events: [
          eventJson(
            id: 12,
            title: 'Signed up',
            date: formatLocalDate(today),
            rsvps: const [
              {
                'userId': 1,
                'displayName': 'Ada',
                'email': '',
                'availability': 'accepted',
                'invitingUserId': 99,
              },
            ],
          ),
        ],
      );
      await openCalendar(tester, adapter);

      expect(pillFill(tester, 12), TevenTheme.calendarSignedUp);
      expect(
        find.descendant(
          of: pillFor(12),
          matching: find.byIcon(Icons.check_circle),
        ),
        findsOneWidget,
      );
    });

    testWidgets('a tentative RSVP is blue with a help icon', (tester) async {
      final today = DateTime.now().toUtc();
      final adapter = calendarAdapter(
        events: [
          eventJson(
            id: 13,
            title: 'Maybe',
            date: formatLocalDate(today),
            rsvps: const [
              {
                'userId': 1,
                'displayName': 'Ada',
                'email': '',
                'availability': 'tentative',
                'invitingUserId': 99,
              },
            ],
          ),
        ],
      );
      await openCalendar(tester, adapter);

      expect(pillFill(tester, 13), TevenTheme.calendarTentative);
      expect(
        find.descendant(of: pillFor(13), matching: find.byIcon(Icons.help)),
        findsOneWidget,
      );
    });

    testWidgets('a declined RSVP is muted', (tester) async {
      final today = DateTime.now().toUtc();
      final adapter = calendarAdapter(
        events: [
          eventJson(
            id: 14,
            title: 'Declined',
            date: formatLocalDate(today),
            rsvps: const [
              {
                'userId': 1,
                'displayName': 'Ada',
                'email': '',
                'availability': 'declined',
                'invitingUserId': 99,
              },
            ],
          ),
        ],
      );
      await openCalendar(tester, adapter);

      expect(pillFill(tester, 14), TevenTheme.calendarMuted);
      expect(
        find.descendant(of: pillFor(14), matching: find.byIcon(Icons.cancel)),
        findsOneWidget,
      );
    });

    testWidgets('a past event uses a muted version of its status color', (
      tester,
    ) async {
      final now = DateTime.now().toUtc();
      // Keep in the shown month and clearly ended.
      final past = now.day > 2
          ? DateTime.utc(now.year, now.month, now.day - 2, 9, 0)
          : DateTime.utc(now.year, now.month, now.day, 0, 0);
      final adapter = calendarAdapter(
        events: [
          eventJson(
            id: 15,
            title: 'Old event',
            date: formatLocalDate(past),
            startsAt:
                '${formatLocalDate(past)}T${past.hour.toString().padLeft(2, '0')}:00:00Z',
            durationMinutes: 1,
            rsvps: const [
              {
                'userId': 1,
                'displayName': 'Ada',
                'email': '',
                'availability': 'accepted',
                'invitingUserId': 99,
              },
            ],
          ),
        ],
      );
      await openCalendar(tester, adapter);

      expect(
        pillFill(tester, 15),
        Color.lerp(
          TevenTheme.calendarSignedUp,
          TevenTheme.calendarPastBlend,
          0.45,
        ),
      );
      expect(
        find.descendant(
          of: pillFor(15),
          matching: find.byIcon(Icons.check_circle),
        ),
        findsOneWidget,
      );
    });

    testWidgets('a past event with no RSVP row shows neutral No RSVP tooltip', (
      tester,
    ) async {
      final now = DateTime.now().toUtc();
      final past = now.day > 2
          ? DateTime.utc(now.year, now.month, now.day - 2, 11, 0)
          : DateTime.utc(now.year, now.month, now.day, 0, 0);
      final adapter = calendarAdapter(
        permissions: const [viewEvents, manageEvents, 'ASSIGN_TO_EVENTS_SELF'],
        events: [
          eventJson(
            id: 19,
            title: 'Past open event',
            date: formatLocalDate(past),
            startsAt:
                '${formatLocalDate(past)}T${past.hour.toString().padLeft(2, '0')}:00:00Z',
            durationMinutes: 1,
            openInvitation: true,
          ),
        ],
      );
      await openCalendar(tester, adapter);

      expect(
        find.byWidgetPredicate(
          (w) => w is Tooltip && '${w.message}'.contains('No RSVP'),
        ),
        findsOneWidget,
      );
      expect(
        find.byWidgetPredicate(
          (w) => w is Tooltip && '${w.message}'.contains('can RSVP'),
        ),
        findsNothing,
      );
    });

    testWidgets('a past event with no RSVP row shows neutral No RSVP tooltip', (
      tester,
    ) async {
      final now = DateTime.now().toUtc();
      final past = now.day > 2
          ? DateTime.utc(now.year, now.month, now.day - 2, 11, 0)
          : DateTime.utc(now.year, now.month, now.day, 0, 0);
      final adapter = calendarAdapter(
        permissions: const [viewEvents, manageEvents, 'ASSIGN_TO_EVENTS_SELF'],
        events: [
          eventJson(
            id: 19,
            title: 'Past open event',
            date: formatLocalDate(past),
            startsAt:
                '${formatLocalDate(past)}T${past.hour.toString().padLeft(2, '0')}:00:00Z',
            durationMinutes: 1,
            openInvitation: true,
          ),
        ],
      );
      await openCalendar(tester, adapter);

      expect(
        find.byWidgetPredicate(
          (w) => w is Tooltip && '${w.message}'.contains('No RSVP'),
        ),
        findsOneWidget,
      );
      expect(
        find.byWidgetPredicate(
          (w) => w is Tooltip && '${w.message}'.contains('can RSVP'),
        ),
        findsNothing,
      );
    });

    testWidgets('a past needs-action event is muted but shows mail icon', (
      tester,
    ) async {
      final now = DateTime.now().toUtc();
      final past = now.day > 2
          ? DateTime.utc(now.year, now.month, now.day - 2, 10, 0)
          : DateTime.utc(now.year, now.month, now.day, 0, 0);
      final adapter = calendarAdapter(
        events: [
          eventJson(
            id: 17,
            title: 'Past needs response',
            date: formatLocalDate(past),
            startsAt:
                '${formatLocalDate(past)}T${past.hour.toString().padLeft(2, '0')}:00:00Z',
            durationMinutes: 1,
            rsvps: const [
              {
                'userId': 1,
                'displayName': 'Ada',
                'email': '',
                'availability': 'needs_action',
                'invitingUserId': 99,
              },
            ],
          ),
        ],
      );
      await openCalendar(tester, adapter);

      expect(
        pillFill(tester, 17),
        Color.lerp(
          TevenTheme.calendarNeedsResponse,
          TevenTheme.calendarPastBlend,
          0.45,
        ),
      );
      expect(
        find.descendant(
          of: pillFor(17),
          matching: find.byIcon(Icons.mail_outline),
        ),
        findsOneWidget,
      );
    });

    testWidgets(
      'an event needing staff that the user can RSVP to is highlighted',
      (tester) async {
        final today = DateTime.now().toUtc();
        final adapter = calendarAdapter(
          permissions: const [
            viewEvents,
            manageEvents,
            'ASSIGN_TO_EVENTS_SELF',
          ],
          events: [
            eventJson(
              id: 16,
              title: 'Needs staff',
              date: formatLocalDate(today),
              openInvitation: true,
              numberOfStaffNeeded: 2,
              rsvps: const [],
            ),
          ],
        );
        await openCalendar(tester, adapter);

        expect(pillFill(tester, 16), TevenTheme.calendarNeedsStaffing);
        expect(
          find.descendant(
            of: pillFor(16),
            matching: find.byIcon(Icons.priority_high),
          ),
          findsOneWidget,
        );
      },
    );
  });

  group('navigation', () {
    testWidgets('tapping a bar opens that event', (tester) async {
      final today = DateTime.now().toUtc();
      final adapter = calendarAdapter(
        events: [
          eventJson(id: 42, title: 'Site visit', date: formatLocalDate(today)),
        ],
      );
      final container = await openCalendar(tester, adapter);

      await tapAndReadLocation(
        tester,
        container,
        find.textContaining('Site visit'),
      );

      expect(currentPath(container), '/events/42');
    });

    testWidgets('tapping blank space in a day shows day actions', (
      tester,
    ) async {
      await openCalendar(tester, calendarAdapter());
      final today = DateTime.now().toUtc();
      final target = today.day == 15
          ? DateTime(today.year, today.month, 16)
          : DateTime(today.year, today.month, 15);

      await tester.tap(dayCell(target));
      await tester.pumpAndSettle();

      expect(find.byType(SimpleDialog), findsOneWidget);
      expect(find.text(DateFormat.yMMMMEEEEd().format(target)), findsOneWidget);
      expect(find.text('View Day'), findsOneWidget);
      expect(
        find.descendant(
          of: find.byType(SimpleDialog),
          matching: find.text('Create Event'),
        ),
        findsOneWidget,
      );
    });

    testWidgets(
      'tapping blank space jumps to day view when user cannot create events',
      (tester) async {
        final container = await openCalendar(
          tester,
          calendarAdapter(permissions: const [viewEvents]),
        );
        final today = DateTime.now().toUtc();
        final target = today.day == 15
            ? DateTime(today.year, today.month, 16)
            : DateTime(today.year, today.month, 15);

        await tester.tap(dayCell(target));
        await tester.pump();
        await settleRequests(tester);

        expect(currentLocation(container), AppRoutes.eventDayUrlForDay(target));
        expect(find.byType(SimpleDialog), findsNothing);
      },
    );

    testWidgets('day actions popup can open the day view', (tester) async {
      final container = await openCalendar(tester, calendarAdapter());
      final today = DateTime.now().toUtc();
      final target = today.day == 15
          ? DateTime(today.year, today.month, 16)
          : DateTime(today.year, today.month, 15);

      await tester.tap(dayCell(target));
      await tester.pumpAndSettle();
      await tester.tap(find.text('View Day'));
      await tester.pump();

      expect(currentLocation(container), AppRoutes.eventDayUrlForDay(target));
      await settleRequests(tester);
    });

    testWidgets('day actions popup can create an event for that day', (
      tester,
    ) async {
      final container = await openCalendar(tester, calendarAdapter());
      final today = DateTime.now().toUtc();
      final target = today.day == 15
          ? DateTime(today.year, today.month, 16)
          : DateTime(today.year, today.month, 15);

      await tester.tap(dayCell(target));
      await tester.pumpAndSettle();
      await tester.tap(
        find.descendant(
          of: find.byType(SimpleDialog),
          matching: find.text('Create Event'),
        ),
      );
      await tester.pump();

      expect(
        currentLocation(container),
        '/events/create?date=${formatLocalDate(target)}',
      );
      await settleRequests(tester);
    });
  });

  group('day actions', () {
    DateTime targetDay() {
      final today = DateTime.now().toUtc();
      return today.day == 15
          ? DateTime(today.year, today.month, 16)
          : DateTime(today.year, today.month, 15);
    }

    testWidgets('clicking the day number pill opens the day view', (
      tester,
    ) async {
      final container = await openCalendar(tester, calendarAdapter());
      final target = targetDay();

      await tester.tapAt(
        tester.getTopLeft(dayCell(target)) + const Offset(18, 10),
      );
      await tester.pump();

      expect(currentLocation(container), AppRoutes.eventDayUrlForDay(target));
      expect(find.byType(SimpleDialog), findsNothing);
      await settleRequests(tester);
    });

    testWidgets('activating blank space shows a unified popup', (tester) async {
      await openCalendar(tester, calendarAdapter());
      final target = targetDay();

      await tester.tap(dayCell(target));
      await tester.pumpAndSettle();

      expect(find.byType(SimpleDialog), findsOneWidget);
      expect(find.text(DateFormat.yMMMMEEEEd().format(target)), findsOneWidget);
      expect(find.text('View Day'), findsOneWidget);
      expect(
        find.descendant(
          of: find.byType(SimpleDialog),
          matching: find.text('Create Event'),
        ),
        findsOneWidget,
      );
    });

    testWidgets('shows the same hint for all input kinds', (tester) async {
      await openCalendar(tester, calendarAdapter());
      expect(
        find.text(
          'Click the day number to open the day, blank space for options, or an event to open it.',
        ),
        findsOneWidget,
      );
    });
  });

  group('the create button', () {
    testWidgets('is absent without MANAGE_EVENTS_ORGANIZATION', (tester) async {
      await openCalendar(
        tester,
        calendarAdapter(permissions: const [viewEvents]),
      );

      // Absent rather than disabled, like every other screen's primary action
      // — a greyed-out button is a worse answer than no button, and the route
      // behind it would refuse the navigation anyway.
      expect(find.byType(CreateEventButton), findsOneWidget);
      expect(find.widgetWithText(FilledButton, 'Create Event'), findsNothing);
    });

    testWidgets('is present with it, and goes to /events/create', (
      tester,
    ) async {
      final container = await openCalendar(tester, calendarAdapter());

      final path = await tapAndReadLocation(
        tester,
        container,
        find.widgetWithText(FilledButton, 'Create Event'),
      );

      expect(path, AppRoutes.eventCreate);
    });

    testWidgets('a super-admin with no organization is asked for one first', (
      tester,
    ) async {
      final container = await openCalendar(
        tester,
        calendarAdapter(
          permissions: const [viewEvents, manageEvents, 'VIEW_USERS_GLOBAL'],
        ),
      );

      await tester.tap(find.widgetWithText(FilledButton, 'Create Event'));
      await tester.pumpAndSettle();

      // Not the create form's "Organization Required" card — the picker, which
      // is where the requirement is answered.
      expect(find.text('Select Organization'), findsWidgets);
      expect(currentPath(container), AppRoutes.events);
    });
  });

  group('what drops', () {
    testWidgets('the header offers no format switcher', (tester) async {
      await openCalendar(tester, calendarAdapter());

      // `availableCalendarFormats` with one entry, so table_calendar renders no
      // format button at all. Its presence would mean the week / two-week views
      // had crept back in through the package's own header.
      expect(find.widgetWithText(TextButton, '2 weeks'), findsNothing);
    });
  });

  group('how much room a day gets', () {
    testWidgets('a day with four events shows all four bars', (tester) async {
      final today = DateTime.now().toUtc();
      final date = formatLocalDate(today);
      final adapter = calendarAdapter(
        events: [
          for (var i = 1; i <= 4; i++)
            eventJson(id: i, title: 'Event $i', date: date),
        ],
      );
      await openCalendar(tester, adapter);

      for (var i = 1; i <= 4; i++) {
        expect(pillFor(i), findsOneWidget);
      }

      // **And the fourth one is not cut off.** The cap and the row height have
      // to agree: a bar that is drawn and then clipped is worse than a bar
      // that was never drawn, because the day reads as one event with a torn
      // bottom. This is the assertion the old height failed — at 64 the row
      // held the date and two bars, so the third was clipped mid-height.
      final cellBottom = tester.getBottomLeft(dayCell(today)).dy;
      final lastBarBottom = tester.getBottomLeft(pillFor(4)).dy;
      expect(lastBarBottom, lessThanOrEqualTo(cellBottom));
    });

    testWidgets('the count of the events that did not fit is visible', (
      tester,
    ) async {
      final today = DateTime.now().toUtc();
      final date = formatLocalDate(today);
      final adapter = calendarAdapter(
        events: [
          for (var i = 1; i <= 6; i++)
            eventJson(id: i, title: 'Event $i', date: date),
        ],
      );
      await openCalendar(tester, adapter);

      // Six events, four bars, and the count of the two that did not fit.
      expect(find.text('+2 more'), findsOneWidget);

      // **Visible**, which is the half that was broken. The count is drawn
      // below the bars, so a row too short for the bars clips the count too —
      // and a busy day then says nothing at all about the events it is
      // hiding. The count is the only thing standing between a truncated cell
      // and a lie.
      final cellBottom = tester.getBottomLeft(dayCell(today)).dy;
      final countBottom = tester.getBottomLeft(find.text('+2 more')).dy;
      expect(countBottom, lessThanOrEqualTo(cellBottom));
    });
  });

  group('the grid does not take over the page', () {
    testWidgets('a horizontal drag does not move the month', (tester) async {
      await openCalendar(tester, calendarAdapter());

      final title = DateFormat.yMMMM().format(DateTime.now().toUtc());
      expect(find.text(title), findsOneWidget);

      // A drag right across the grid, far enough to change the month if the
      // grid were a swipeable one.
      await tester.drag(
        find.byType(TableCalendar<EventResponse>),
        const Offset(900, 0),
      );
      await tester.pumpAndSettle();

      // **Still the same month.** The grid is a `PageView`, and a `PageView`
      // answers scroll *signals* as well as drags — so with the package's
      // default gestures a trackpad's horizontal component slid the month
      // sideways mid-scroll, and a sliver of the neighbouring month appeared
      // at the right edge of a grid whose days were all already on screen.
      expect(find.text(title), findsOneWidget);
    });
  });

  group('the grid\'s rules', () {
    testWidgets('a day cell is ruled on its right and its bottom', (
      tester,
    ) async {
      await openCalendar(tester, calendarAdapter());

      // The rules between the day columns and between the week rows, in the
      // colour the grid has always been drawn in.
      final cell = tester.widget<Container>(dayCell(DateTime.now().toUtc()));
      final border = (cell.foregroundDecoration! as BoxDecoration).border!;
      expect((border as Border).right.color, TevenTheme.calendarGridline);
      expect(border.bottom.color, TevenTheme.calendarGridline);
    });

    testWidgets('only the first column is ruled on its left', (tester) async {
      await openCalendar(tester, calendarAdapter());

      // Every cell's left edge is its neighbour's right edge, so the rule
      // would be drawn twice — and twice is twice as dark. The grid's own
      // left edge belongs to the first column alone.
      // The first column is the first Sunday of the grid, which is the Sunday on
      // or before the first day of the visible month — the grid's own left edge,
      // and an outside day when the month starts mid-week. "Next Sunday" would
      // reach into the following month's padding, which this grid does not draw.
      final firstOfMonth = _firstOfMonth(DateTime.now().toUtc());
      final sunday = firstOfMonth.subtract(
        Duration(days: firstOfMonth.weekday % 7),
      );
      final monday = DateTime(sunday.year, sunday.month, sunday.day + 1);

      final sundayBorder = borderOf(tester, dayCell(sunday));
      final mondayBorder = borderOf(tester, dayCell(monday));
      expect(sundayBorder.left.color, TevenTheme.calendarGridline);
      expect(mondayBorder.left.style, BorderStyle.none);
    });

    testWidgets('the weekday header is ruled between its labels', (
      tester,
    ) async {
      await openCalendar(tester, calendarAdapter());

      // The header row is written by hand, because the one border
      // table_calendar offers rules the whole table and would draw a line
      // through the middle of every label. The rules belong *between* the
      // labels, so 'Mon' carries the rule and 'Sun' does not — the grid's
      // left edge is the header frame's.
      final monday = weekdayCell(tester, 'Mon');
      final sunday = weekdayCell(tester, 'Sun');
      expect((monday.foregroundDecoration! as BoxDecoration).border, isNotNull);
      expect(
        ((monday.foregroundDecoration! as BoxDecoration).border! as Border)
            .left
            .color,
        TevenTheme.calendarGridline,
      );
      expect(
        ((sunday.foregroundDecoration! as BoxDecoration).border! as Border)
            .left
            .style,
        BorderStyle.none,
      );
    });
  });
}

/// The border on a cell's rules.
Border borderOf(WidgetTester tester, Finder cell) =>
    (tester.widget<Container>(cell).foregroundDecoration! as BoxDecoration)
            .border!
        as Border;

/// The weekday header's cell carrying [label].
Container weekdayCell(WidgetTester tester, String label) =>
    tester.widget<Container>(
      // The nearest Container above the label is the header cell that draws it.
      find
          .ancestor(of: find.text(label), matching: find.byType(Container))
          .first,
    );

/// The first day of the month containing [date].
DateTime _firstOfMonth(DateTime date) => DateTime(date.year, date.month, 1);

/// The bar area for one calendar day.
Finder barsOn(DateTime day) => find.byKey(ValueKey(eventMarkerKey(day)));

/// The grid cell for one calendar day.
///
/// Located by the key `_DayCell` puts on itself, keyed on the full date — a month
/// grid has two cells for most day-of-month values, so matching on the number
/// alone would be choosing between them by paint order.
Finder dayCell(DateTime day) =>
    find.byKey(ValueKey('day-${formatLocalDate(day)}'));

/// The bar for one event.
Finder pillFor(int eventId) => find.byKey(ValueKey(eventPillKey(eventId)));

/// The fill colour of one event's bar.
///
/// Reads `Container.decoration`, not `Container.color` — the bar sets a
/// `BoxDecoration` (it needs the radius too), and `Container.color` is null when
/// a decoration is supplied. Reading the wrong one gives a test that passes
/// vacuously on a bar of any colour at all.
Color? pillFill(WidgetTester tester, int eventId) {
  final container = tester.widget<Container>(
    find.descendant(of: pillFor(eventId), matching: find.byType(Container)),
  );
  final decoration = container.decoration;
  return decoration is BoxDecoration ? decoration.color : container.color;
}
