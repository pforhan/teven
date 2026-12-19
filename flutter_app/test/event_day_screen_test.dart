import 'dart:convert';

import 'package:dio/dio.dart' show RequestOptions;
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:teven_app/routing/app_router.dart';
import 'package:teven_app/widgets/create_event_button.dart';

import 'support/auth_harness.dart';
import 'support/stub_adapter.dart';

/// The day view
///
/// Driven through the real router and the real shell, like the calendar's own
/// tests, so what is under test is the screen a selected day opens on: the panel
/// that lists the day, and the create affordance it carries.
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
    int durationMinutes = 60,
    String? location,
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
      'location': location,
      'latitude': null,
      'longitude': null,
      'formattedAddress': null,
      'description': null,
      'inventoryItems': <Map<String, dynamic>>[],
      'customer': null,
      'rsvps': <Map<String, dynamic>>[],
      'organization': {
        'organizationId': 1,
        'name': 'Acme',
        'contactInformation': '',
        'timezone': 'UTC',
      },
      'openInvitation': false,
      'numberOfStaffNeeded': 0,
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

  /// Boots the app and navigates it to the day view for [date].
  Future<ProviderContainer> openDay(
    WidgetTester tester,
    StubAdapter adapter, {
    String date = '2026-10-24',
  }) async {
    final container = await pumpApp(
      tester,
      token: 'token',
      adapter: adapter,
      prefs: const {
        'selectedOrganization': '{"organizationId":1,"name":"Acme","contactInformation":"","timezone":"UTC"}',
      },
    );
    await goTo(tester, container, '${AppRoutes.eventDay}?date=$date');
    return container;
  }

  List<RequestOptions> getRequests(StubAdapter adapter) => adapter.requests
      .where((o) => o.path == '/api/events' && o.method == 'GET')
      .toList();

  group('the day view', () {
    testWidgets('lists the other events on the day', (tester) async {
      final adapter = calendarAdapter(
        events: [eventJson(id: 42, title: 'Fence Repair', date: '2026-10-24')],
      );
      await openDay(tester, adapter);

      // 9.19: the day view suppresses the panel header because the screen
      // already shows the day.
      expect(find.text('Other events on 2026-10-24'), findsNothing);
      // The event appears in the timeline grid and/or side panel.
      expect(find.text('Fence Repair'), findsWidgets);
      // 7.20: panel rows render in the reader's zone (`DateFormat.jm`).
      expect(
        find.byWidgetPredicate(
          (w) =>
              w is Text &&
              (w.data ?? '').contains('9:30') &&
              (w.data ?? '').contains('AM'),
        ),
        findsWidgets,
      );

      // The panel asked for that day, in the selected organization.
      final requests = getRequests(adapter);
      expect(requests, isNotEmpty);
      expect(requests.last.queryParameters['startDate'], '2026-10-24');
      expect(requests.last.queryParameters['endDate'], '2026-10-24');
    });

    testWidgets('offers create only with MANAGE_EVENTS_ORGANIZATION', (
      tester,
    ) async {
      final adapter = calendarAdapter(permissions: const [viewEvents]);
      await openDay(tester, adapter);

      // Absent rather than disabled — the create affordance's own rule.
      expect(find.text('Create Event'), findsNothing);
      // Zoom/range controls remain available.
      expect(find.byTooltip('Zoom in'), findsOneWidget);
    });

    testWidgets('offers create, and it carries the day', (tester) async {
      final container = await openDay(tester, calendarAdapter());

      expect(find.text('Create Event'), findsOneWidget);
      await tester.tap(find.text('Create Event'));
      await tester.pump();
      expect(
        currentLocation(container),
        '${AppRoutes.eventCreate}?date=2026-10-24',
      );
      await settleRequests(tester);
    });

    testWidgets('the next-day chevron crosses a month edge', (tester) async {
      final adapter = calendarAdapter();
      final container = await openDay(tester, adapter, date: '2026-10-31');

      // The last day of October, and the first of November — both real month
      // edges, and the two a one-calendar-day move has to cross. The day is
      // built from the fields rather than added to: an added day across a
      // daylight-saving transition lands at 23:00 of the *same* day, which is a
      // different day rather than the next one.
      await tester.tap(find.byTooltip('Next day'));
      await tester.pump();
      expect(
        currentLocation(container),
        '${AppRoutes.eventDay}?date=2026-11-01',
      );
      await settleRequests(tester);
    });

    testWidgets('the previous-day chevron crosses a month edge', (
      tester,
    ) async {
      final adapter = calendarAdapter();
      final container = await openDay(tester, adapter, date: '2026-11-01');

      await tester.tap(find.byTooltip('Previous day'));
      await tester.pump();
      expect(
        currentLocation(container),
        '${AppRoutes.eventDay}?date=2026-10-31',
      );
      await settleRequests(tester);
    });
  });
}
