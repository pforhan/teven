import 'dart:convert';

import 'package:flutter/foundation.dart' show kIsWeb;
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:teven_app/routing/app_router.dart';

import '../support/auth_harness.dart';
import '../support/stub_adapter.dart';

/// Golden coverage for event screens (day view, details, create/edit form).
void main() {
  const viewEvents = 'VIEW_EVENTS_ORGANIZATION';
  const manageEvents = 'MANAGE_EVENTS_ORGANIZATION';
  const assignToEventsSelf = 'ASSIGN_TO_EVENTS_SELF';
  const viewCustomers = 'VIEW_CUSTOMERS_ORGANIZATION';
  const viewInventory = 'VIEW_INVENTORY_ORGANIZATION';

  Map<String, dynamic> eventJson({
    int id = 42,
    String title = 'Fall Cleanup',
    String date = '2026-06-10',
    String time = '09:30:00',
    int durationMinutes = 90,
    String? location = '123 Main St',
    String? description = 'Rake leaves and clean up debris',
  }) {
    return {
      'eventId': id,
      'title': title,
      'date': date,
      'time': time,
      'startsAt': '${date}T${time}Z',
      'timezone': 'UTC',
      'durationMinutes': durationMinutes,
      'location': location,
      'latitude': null,
      'longitude': null,
      'formattedAddress': null,
      'description': description,
      'inventoryItems': <Map<String, dynamic>>[],
      'customer': {
        'customerId': 226,
        'name': 'Smith Residence',
        'phone': '555-1234',
        'address': '9 Elm Street',
        'latitude': null,
        'longitude': null,
        'formattedAddress': null,
        'notes': 'Large backyard',
        'organization': {
          'organizationId': 1,
          'name': 'Acme',
          'contactInformation': '',
          'timezone': 'UTC',
        },
      },
      'rsvps': <Map<String, dynamic>>[
        {
          'userId': 1,
          'displayName': 'Alice',
          'email': 'alice@example.com',
          'availability': 'accepted',
          'invitingUserId': 1,
        },
      ],
      'organization': {
        'organizationId': 1,
        'name': 'Acme',
        'contactInformation': '',
        'timezone': 'UTC',
      },
      'openInvitation': false,
      'numberOfStaffNeeded': 1,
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

  StubAdapter makeAdapter({required List<Map<String, dynamic>> events}) {
    return contextAdapter(
      permissions: const [
        viewEvents,
        manageEvents,
        assignToEventsSelf,
        viewCustomers,
        viewInventory,
      ],
      eventsResponder: (_) => eventsPage(events),
      forOtherRoutes: (options) {
        if (options.path == '/api/events/42' && options.method == 'GET') {
          return StubResponse.json(
            jsonEncode({'success': true, 'data': eventJson()}),
          );
        }
        if (options.path == '/api/customers' && options.method == 'GET') {
          return StubResponse.json(
            jsonEncode({
              'success': true,
              'data': {
                'items': [
                  {
                    'customerId': 226,
                    'name': 'Smith Residence',
                    'phone': '555-1234',
                    'address': '9 Elm Street',
                    'latitude': null,
                    'longitude': null,
                    'formattedAddress': null,
                    'notes': 'Large backyard',
                    'organization': {
                      'organizationId': 1,
                      'name': 'Acme',
                      'contactInformation': '',
                      'timezone': 'UTC',
                    },
                  },
                ],
                'total': 1,
                'limit': 200,
                'offset': 0,
              },
            }),
          );
        }
        if (options.path == '/api/inventory' && options.method == 'GET') {
          return StubResponse.json(
            jsonEncode({
              'success': true,
              'data': {
                'items': <Object>[],
                'total': 0,
                'limit': 200,
                'offset': 0,
              },
            }),
          );
        }
        if (options.path == '/api/organizations' && options.method == 'GET') {
          return StubResponse.json(
            jsonEncode({
              'success': true,
              'data': {
                'items': [
                  {
                    'organizationId': 1,
                    'name': 'Acme',
                    'contactInformation': '',
                    'timezone': 'UTC',
                  },
                ],
                'total': 1,
                'limit': 200,
                'offset': 0,
              },
            }),
          );
        }
        return null;
      },
    );
  }

  testWidgets('event day view', (tester) async {
    final a = makeAdapter(
      events: [
        eventJson(
          id: 1,
          title: 'Morning setup',
          date: '2026-06-10',
          time: '09:00:00',
        ),
        eventJson(
          id: 2,
          title: 'Fall Cleanup',
          date: '2026-06-10',
          time: '13:30:00',
        ),
      ],
    );

    final container = await pumpApp(
      tester,
      token: 'token',
      width: 1200,
      height: 900,
      adapter: a,
    );
    await goTo(
      tester,
      container,
      AppRoutes.eventDayUrlForDay(DateTime(2026, 6, 10)),
    );

    await expectLater(
      find.byType(MaterialApp),
      matchesGoldenFile('../goldens/event_day_view.png'),
    );
  }, skip: kIsWeb);

  testWidgets('event details view', (tester) async {
    final a = makeAdapter(events: [eventJson()]);

    final container = await pumpApp(
      tester,
      token: 'token',
      width: 1400,
      height: 900,
      adapter: a,
    );
    await goTo(tester, container, AppRoutes.eventDetailsPath(42));

    await expectLater(
      find.byType(MaterialApp),
      matchesGoldenFile('../goldens/event_details_view.png'),
    );
  }, skip: kIsWeb);

  testWidgets('create event form', (tester) async {
    final a = makeAdapter(events: const []);

    final container = await pumpApp(
      tester,
      token: 'token',
      width: 1200,
      height: 1000,
      adapter: a,
    );
    await goTo(
      tester,
      container,
      '/events/create?date=2026-06-10&time=09:30:00',
    );

    await expectLater(
      find.byType(MaterialApp),
      matchesGoldenFile('../goldens/event_create_form.png'),
    );
  }, skip: kIsWeb);

  testWidgets('edit event form', (tester) async {
    final a = makeAdapter(events: [eventJson()]);

    final container = await pumpApp(
      tester,
      token: 'token',
      width: 1200,
      height: 1000,
      adapter: a,
    );
    await goTo(tester, container, AppRoutes.eventEditPath(42));

    await expectLater(
      find.byType(MaterialApp),
      matchesGoldenFile('../goldens/event_edit_form.png'),
    );
  }, skip: kIsWeb);
}
