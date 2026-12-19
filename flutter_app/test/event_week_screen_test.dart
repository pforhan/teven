import 'dart:convert';

import 'package:dio/dio.dart' show RequestOptions;
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:teven_app/core/util/local_date.dart';
import 'package:teven_app/routing/app_router.dart';

import 'support/auth_harness.dart';
import 'support/stub_adapter.dart';

void main() {
  const viewEvents = 'VIEW_EVENTS_ORGANIZATION';
  const manageEvents = 'MANAGE_EVENTS_ORGANIZATION';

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
    int durationMinutes = 60,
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

  StubAdapter weekAdapter({
    List<Map<String, dynamic>> events = const [],
    List<String> permissions = const [viewEvents, manageEvents],
    StubResponse? Function(RequestOptions options)? forOtherRoutes,
  }) => contextAdapter(
    permissions: permissions,
    eventsResponder: (query) => eventsPage(events),
    forOtherRoutes: forOtherRoutes,
  );

  Future<ProviderContainer> openWeek(
    WidgetTester tester,
    StubAdapter adapter, {
    String? date,
    Map<String, Object> prefs = const {},
    double width = 1400,
  }) async {
    final container = await pumpApp(
      tester,
      token: 'token',
      width: width,
      prefs: prefs,
      adapter: adapter,
    );
    final d = date ?? formatLocalDate(DateTime(2026, 3, 10));
    await goTo(
      tester,
      container,
      AppRoutes.eventWeekUrlForDay(DateTime.parse(d)),
    );
    return container;
  }

  List<RequestOptions> getRequests(StubAdapter adapter) => adapter.requests
      .where((o) => o.path == '/api/events' && o.method == 'GET')
      .toList();

  group('EventWeekScreen', () {
    testWidgets('renders 7 day headers and range for anchor day', (
      tester,
    ) async {
      final adapter = weekAdapter();
      await openWeek(tester, adapter, date: '2026-03-10');

      expect(find.text('Event Calendar'), findsOneWidget);
      expect(find.text('Mar 10 – 16, 2026'), findsOneWidget);
      expect(find.text('Tue'), findsOneWidget);
      expect(find.text('Mon'), findsOneWidget);
      expect(find.text('Mar 10'), findsOneWidget);
      expect(find.text('Mar 16'), findsOneWidget);
    });

    testWidgets('queries 7-day window in reader timezone', (tester) async {
      final adapter = weekAdapter();
      await openWeek(
        tester,
        adapter,
        date: '2026-03-10',
        prefs: {'timeZoneOverride': 'America/New_York'},
      );

      final req = getRequests(adapter).firstWhere(
        (r) =>
            r.queryParameters['startDate'] == '2026-03-10' &&
            r.queryParameters['endDate'] == '2026-03-16',
      );
      expect(req.queryParameters['startDate'], '2026-03-10');
      expect(req.queryParameters['endDate'], '2026-03-16');
      expect(req.queryParameters['timezone'], 'America/New_York');
      expect(req.queryParameters['limit'], 500);
    });

    testWidgets('shows events and opens details on tap', (tester) async {
      final event = eventJson(
        id: 42,
        title: 'Setup',
        date: '2026-03-11',
        time: '09:00:00',
        startsAt: '2026-03-11T09:00:00Z',
        durationMinutes: 60,
      );
      final adapter = weekAdapter(
        events: [event],
        forOtherRoutes: (options) {
          if (options.method == 'GET' && options.path == '/api/events/42') {
            return StubResponse.json(
              jsonEncode({'success': true, 'data': event}),
            );
          }
          return null;
        },
      );
      final container = await openWeek(tester, adapter, date: '2026-03-10');

      expect(find.text('Setup'), findsWidgets);

      await tester.tap(find.text('Setup').first);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));

      final router = container.read(routerProvider);
      expect(
        router.routerDelegate.currentConfiguration.uri.toString(),
        AppRoutes.eventDetailsPath(42, backToWeek: '2026-03-10'),
      );
      // Drain any pending detail-screen loads.
      await tester.pump(const Duration(seconds: 1));
    });

    testWidgets('narrow layout uses horizontally scrollable day columns', (
      tester,
    ) async {
      final adapter = weekAdapter();
      await openWeek(tester, adapter, date: '2026-03-10', width: 390);

      expect(find.text('Mar 10'), findsOneWidget);
      // Last day is in the tree (inside horizontal scroll) even if offscreen.
      expect(find.text('Mar 16'), findsOneWidget);
      expect(find.byType(SingleChildScrollView), findsWidgets);
    });

    testWidgets('month view switcher navigates to month calendar', (
      tester,
    ) async {
      final adapter = weekAdapter();
      final container = await openWeek(tester, adapter, date: '2026-03-10');

      await tester.tap(find.text('Month'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));

      final router = container.read(routerProvider);
      expect(
        router.routerDelegate.currentConfiguration.uri.path,
        AppRoutes.events,
      );
      await tester.pump(const Duration(seconds: 1));
    });

    testWidgets(
      'auto range defaults to business hours when no events and shows controls',
      (tester) async {
        final adapter = weekAdapter();
        await openWeek(tester, adapter, date: '2026-03-10');

        // Auto with no events falls back to business hours.
        final fmt = DateFormat.j();
        expect(find.text(fmt.format(DateTime(2000, 1, 1, 8))), findsOneWidget);
        expect(find.text(fmt.format(DateTime(2000, 1, 1, 17))), findsOneWidget);
        expect(find.text(fmt.format(DateTime(2000, 1, 1, 6))), findsNothing);

        expect(find.byTooltip('Zoom in'), findsOneWidget);
        expect(find.byTooltip('Zoom out'), findsOneWidget);
        expect(find.byTooltip('Time range'), findsOneWidget);

        await tester.tap(find.byTooltip('Zoom in'));
        await tester.pump();
      },
    );

    testWidgets('time range picker can switch to all day', (tester) async {
      final adapter = weekAdapter();
      await openWeek(tester, adapter, date: '2026-03-10');

      await tester.tap(find.byTooltip('Time range'));
      await tester.pumpAndSettle();

      expect(find.text('Auto'), findsOneWidget);
      expect(find.text('Business hours'), findsOneWidget);
      expect(find.text('All day'), findsOneWidget);

      await tester.tap(find.text('All day'));
      await tester.pumpAndSettle();

      final fmt = DateFormat.j();
      expect(find.text(fmt.format(DateTime(2000, 1, 1, 0))), findsOneWidget);
      expect(find.text(fmt.format(DateTime(2000, 1, 1, 23))), findsOneWidget);
    });
  });
}
