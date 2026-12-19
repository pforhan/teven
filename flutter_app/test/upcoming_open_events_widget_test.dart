import 'dart:convert';

import 'package:dio/dio.dart' show RequestOptions;
import 'package:flutter_test/flutter_test.dart';
import 'package:teven_app/core/util/local_date.dart';
import 'package:teven_app/models/event.dart';
import 'package:teven_app/routing/app_router.dart';
import 'package:teven_app/screens/events/event_week_screen.dart';
import 'package:teven_app/widgets/rsvp_widget.dart';
import 'package:teven_app/widgets/upcoming_open_events_widget.dart';

import 'support/auth_harness.dart';
import 'support/stub_adapter.dart';

void main() {
  const viewEvents = 'VIEW_EVENTS_ORGANIZATION';
  const assignSelf = 'ASSIGN_TO_EVENTS_SELF';

  DateTime utcToday() {
    final now = DateTime.now().toUtc();
    return DateTime(now.year, now.month, now.day);
  }

  String dayOffset(int days) {
    final today = utcToday();
    return formatLocalDate(DateTime(today.year, today.month, today.day + days));
  }

  Map<String, dynamic> eventJson({
    required int id,
    required String title,
    required String date,
    bool openInvitation = false,
    List<Map<String, dynamic>> rsvps = const [],
    int durationMinutes = 60,
  }) => {
    'eventId': id,
    'title': title,
    'date': date,
    'time': '09:30:00',
    'startsAt': '${date}T09:30:00Z',
    'timezone': 'UTC',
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
    'numberOfStaffNeeded': 0,
  };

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

  StubAdapter upcomingAdapter({
    List<Map<String, dynamic>> events = const [],
    List<Map<String, dynamic>> requested = const [],
    List<String> permissions = const [viewEvents, assignSelf],
  }) => contextAdapter(
    permissions: permissions,
    eventsResponder: (_) => eventsPage(events),
    forOtherRoutes: (options) {
      if (options.method == 'GET' &&
          options.path == '/api/events/rsvps/requested') {
        return StubResponse.json(
          jsonEncode({'success': true, 'data': requested}),
        );
      }
      if (options.method == 'POST' && options.path.endsWith('/rsvp')) {
        return StubResponse.json(
          jsonEncode({
            'success': true,
            'data': eventJson(id: 0, title: '', date: dayOffset(1)),
          }),
        );
      }
      return null;
    },
  );

  Future<void> openCalendar(
    WidgetTester tester,
    StubAdapter adapter, {
    double width = 1500,
  }) async {
    final container = await pumpApp(
      tester,
      token: 'token',
      width: width,
      adapter: adapter,
    );
    await goTo(tester, container, AppRoutes.events);
  }

  List<RequestOptions> getRequests(StubAdapter adapter) => adapter.requests
      .where((o) => o.method == 'GET' && o.path == '/api/events')
      .toList();

  Finder inUpcoming(Finder matching) => find.descendant(
    of: find.byType(UpcomingOpenEventsWidget),
    matching: matching,
  );

  group('UpcomingOpenEventsWidget', () {
    testWidgets('shows only open-invitation events in the next two weeks', (
      tester,
    ) async {
      final today = utcToday();
      final tomorrow = dayOffset(1);
      final adapter = upcomingAdapter(
        events: [
          eventJson(
            id: 1,
            title: 'Open tomorrow',
            date: tomorrow,
            openInvitation: true,
          ),
          eventJson(
            id: 2,
            title: 'Not open',
            date: tomorrow,
            openInvitation: false,
          ),
          eventJson(
            id: 3,
            title: 'Open in the past',
            date: dayOffset(-2),
            openInvitation: true,
          ),
          eventJson(
            id: 4,
            title: 'Open on the last day',
            date: dayOffset(13),
            openInvitation: true,
          ),
          eventJson(
            id: 7,
            title: 'Open too far out',
            date: dayOffset(14),
            openInvitation: true,
          ),
          eventJson(
            id: 5,
            title: 'Already accepted',
            date: tomorrow,
            openInvitation: true,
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
          eventJson(
            id: 6,
            title: 'Organizer-invited pending',
            date: tomorrow,
            openInvitation: true,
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

      expect(find.text('Upcoming open events'), findsOneWidget);
      expect(inUpcoming(find.text('Open tomorrow')), findsOneWidget);
      expect(inUpcoming(find.text('Open on the last day')), findsOneWidget);
      expect(inUpcoming(find.text('Not open')), findsNothing);
      expect(inUpcoming(find.text('Open in the past')), findsNothing);
      expect(inUpcoming(find.text('Open too far out')), findsNothing);
      expect(inUpcoming(find.text('Already accepted')), findsNothing);
      expect(inUpcoming(find.text('Organizer-invited pending')), findsNothing);

      final end = formatLocalDate(
        DateTime(today.year, today.month, today.day + 13),
      );
      final request = getRequests(adapter).firstWhere(
        (r) =>
            r.queryParameters['startDate'] == formatLocalDate(today) &&
            r.queryParameters['endDate'] == end,
      );
      expect(request.queryParameters['organizationId'], 1);
      expect(request.queryParameters['timezone'], 'UTC');
      expect(request.queryParameters['sortBy'], 'startsAt');
      expect(request.queryParameters['sortOrder'], 'asc');
      expect(request.queryParameters['limit'], 500);
    });

    testWidgets('renders nothing when there are no open events', (
      tester,
    ) async {
      final adapter = upcomingAdapter(
        events: [eventJson(id: 1, title: 'Closed', date: dayOffset(1))],
      );
      await openCalendar(tester, adapter);

      expect(find.text('Upcoming open events'), findsNothing);
      expect(find.byType(UpcomingOpenEventsWidget), findsNothing);
    });

    testWidgets('answering posts the RSVP and drops the row', (tester) async {
      final adapter = upcomingAdapter(
        events: [
          eventJson(
            id: 61,
            title: 'Open tomorrow',
            date: dayOffset(1),
            openInvitation: true,
          ),
        ],
      );
      await openCalendar(tester, adapter);

      await tester.tap(inUpcoming(find.byTooltip('RSVP Yes')));
      await tester.pump();
      await settleRequests(tester);

      final post = adapter.requests.firstWhere(
        (o) => o.method == 'POST' && o.path == '/api/events/61/rsvp',
      );
      expect(
        (post.data as RsvpRequest).availability,
        RsvpAvailability.accepted,
      );
      expect(inUpcoming(find.text('Open tomorrow')), findsNothing);
      expect(find.text('Upcoming open events'), findsNothing);
    });

    testWidgets('a failed answer keeps the row and says why', (tester) async {
      final event = eventJson(
        id: 61,
        title: 'Open tomorrow',
        date: dayOffset(1),
        openInvitation: true,
      );
      final adapter = contextAdapter(
        permissions: const [viewEvents, assignSelf],
        eventsResponder: (_) => eventsPage([event]),
        forOtherRoutes: (options) {
          if (options.method == 'GET' &&
              options.path == '/api/events/rsvps/requested') {
            return const StubResponse.json('{"success":true,"data":[]}');
          }
          if (options.method == 'POST' && options.path.endsWith('/rsvp')) {
            return const StubResponse.json(
              '{"success":false,"data":{},"error":{"message":"Event not found"}}',
              status: 404,
            );
          }
          return null;
        },
      );
      await openCalendar(tester, adapter);

      await tester.tap(inUpcoming(find.byTooltip('RSVP Yes')));
      await tester.pump();
      await settleRequests(tester);

      expect(inUpcoming(find.text('Open tomorrow')), findsOneWidget);
      expect(find.textContaining('Event not found'), findsOneWidget);
    });

    testWidgets('sits beside pending RSVPs when wide and stacks when narrow', (
      tester,
    ) async {
      final pending = eventJson(
        id: 70,
        title: 'Pending request',
        date: dayOffset(1),
      );
      final open = eventJson(
        id: 71,
        title: 'Open event',
        date: dayOffset(2),
        openInvitation: true,
      );
      final today = utcToday();
      final start = formatLocalDate(today);
      final end = formatLocalDate(
        DateTime(today.year, today.month, today.day + 13),
      );
      StubAdapter layoutAdapter() => contextAdapter(
        permissions: const [viewEvents, assignSelf],
        eventsResponder: (query) => eventsPage(
          query != null &&
                  query.contains('startDate=$start') &&
                  query.contains('endDate=$end')
              ? [open]
              : const [],
        ),
        forOtherRoutes: (options) {
          if (options.method == 'GET' &&
              options.path == '/api/events/rsvps/requested') {
            return StubResponse.json(
              jsonEncode({
                'success': true,
                'data': [pending],
              }),
            );
          }
          return null;
        },
      );

      await openCalendar(tester, layoutAdapter(), width: 1500);

      expect(find.text('You have pending RSVP requests'), findsOneWidget);
      expect(find.text('Upcoming open events'), findsOneWidget);
      final widePending = tester.getTopLeft(find.byType(RsvpWidget));
      final wideUpcoming = tester.getTopLeft(
        find.byType(UpcomingOpenEventsWidget),
      );
      expect(wideUpcoming.dy, widePending.dy);
      expect(wideUpcoming.dx, greaterThan(widePending.dx));

      await openCalendar(tester, layoutAdapter(), width: 680);

      expect(find.text('You have pending RSVP requests'), findsOneWidget);
      expect(find.text('Upcoming open events'), findsOneWidget);
      final narrowPending = tester.getTopLeft(find.byType(RsvpWidget));
      final narrowUpcoming = tester.getTopLeft(
        find.byType(UpcomingOpenEventsWidget),
      );
      expect(narrowUpcoming.dy, greaterThan(narrowPending.dy));
      expect(narrowUpcoming.dx, narrowPending.dx);
    });

    testWidgets('also appears on the week view', (tester) async {
      final open = eventJson(
        id: 72,
        title: 'Week open event',
        date: dayOffset(1),
        openInvitation: true,
      );
      final container = await pumpApp(
        tester,
        token: 'token',
        width: 1400,
        adapter: upcomingAdapter(events: [open]),
      );
      await goTo(tester, container, AppRoutes.eventWeekUrlForDay(utcToday()));

      expect(find.byType(EventWeekScreen), findsOneWidget);
      expect(find.text('Upcoming open events'), findsOneWidget);
      expect(inUpcoming(find.text('Week open event')), findsOneWidget);
    });
  });
}
