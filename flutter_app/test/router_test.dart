import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:teven_app/core/api/api_exception.dart';
import 'package:teven_app/main.dart';
import 'package:teven_app/providers/service_providers.dart';
import 'package:teven_app/routing/app_router.dart';
import 'package:teven_app/screens/customers/customer_details_screen.dart';
import 'package:teven_app/screens/inventory/inventory_details_screen.dart';
import 'package:teven_app/screens/users/user_details_screen.dart';

import 'support/auth_harness.dart';
import 'support/stub_adapter.dart';

/// Route branching, the permission guard, and the 401 redirect —
///
///
/// A widget test, because go_router only evaluates redirects once the router is
/// attached to a widget tree. Asserted on `routeInformationProvider` rather
/// than on rendered text, so a route that resolves correctly but paints the
/// wrong screen is not mistaken for a routing failure.
void main() {
  const viewEvents = 'VIEW_EVENTS_ORGANIZATION';
  const viewUsers = 'VIEW_USERS_ORGANIZATION';
  const viewCustomers = 'VIEW_CUSTOMERS_ORGANIZATION';
  const viewInventory = 'VIEW_INVENTORY_ORGANIZATION';

  group('signed out', () {
    // the original app router: only `/login` exists under this branch.
    testWidgets('every other path redirects to /login', (tester) async {
      final container = await pumpApp(tester, adapter: contextAdapter());

      for (final path in [
        AppRoutes.events,
        AppRoutes.customers,
        AppRoutes.profile,
        '/does-not-exist',
      ]) {
        expect(
          await goTo(tester, container, path),
          AppRoutes.login,
          reason: path,
        );
      }
    });

    testWidgets('/login and /register stay put', (tester) async {
      final container = await pumpApp(tester, adapter: contextAdapter());

      expect(await goTo(tester, container, AppRoutes.login), AppRoutes.login);
      // An invitee arrives here from an emailed link with no session, so this
      // one has to survive the signed-out branch — the original app router sits outside it.
      expect(
        await goTo(tester, container, AppRoutes.register),
        AppRoutes.register,
      );
    });

    testWidgets('/login renders the login form', (tester) async {
      await pumpApp(tester, adapter: contextAdapter());

      // "Login" twice: the card heading and the submit button.
      expect(find.text('Login'), findsNWidgets(2));
      expect(find.widgetWithText(TextFormField, 'Username'), findsOneWidget);
      expect(find.widgetWithText(TextFormField, 'Password'), findsOneWidget);
    });
  });

  group('signed in', () {
    testWidgets('an unknown path falls through to /events', (tester) async {
      // the original app router sends the catch-all to `/`, whose index redirects on.
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: [viewEvents]),
      );

      expect(
        await goTo(tester, container, '/does-not-exist'),
        AppRoutes.events,
      );
    });

    testWidgets('/login redirects to /events', (tester) async {
      // `/login` is not in the authenticated branch at all, so it resolves
      // through the same catch-all.
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: [viewEvents]),
      );

      expect(await goTo(tester, container, AppRoutes.login), AppRoutes.events);
    });

    testWidgets('a deep link survives with its parameters', (tester) async {
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: [viewEvents]),
      );

      expect(await goTo(tester, container, '/events/42'), '/events/42');
    });

    testWidgets('the root redirects to /events', (tester) async {
      // the original app router.
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: [viewEvents]),
      );

      expect(await goTo(tester, container, '/'), AppRoutes.events);
    });

    testWidgets('a user details path resolves to the user details screen', (
      tester,
    ) async {
      // the user list's name links build `/users/{id}`, and the
      // route behind that shape did not exist until now — the path fell through
      // the catch-all to `/events`. The route now exists, gated on the same
      // permission the user list itself is gated on.
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: [viewUsers]),
      );

      expect(await goTo(tester, container, '/users/42'), '/users/42');
      expect(find.byType(UserDetailsScreen), findsOneWidget);
    });

    testWidgets(
      'a customer details path resolves to the customer details screen',
      (tester) async {
        // sweep: the customer list's name links had no route behind
        // them, so they fell through the catch-all to `/events`.
        final container = await pumpApp(
          tester,
          token: 'token',
          adapter: contextAdapter(
            permissions: [viewCustomers],
            forOtherRoutes: (options) => options.path == '/api/customers/42'
                ? const StubResponse.json(
                    '{"success":true,"data":{"customerId":42,"name":"Acme",'
                    '"phone":"555-0100","address":"1 Main St","notes":"",'
                    '"organization":{"organizationId":1,"name":"Acme",'
                    '"contactInformation":"","timezone":"UTC"}}}',
                  )
                : null,
          ),
        );

        expect(await goTo(tester, container, '/customers/42'), '/customers/42');
        expect(find.byType(CustomerDetailsScreen), findsOneWidget);
      },
    );

    testWidgets(
      'an inventory details path resolves to the inventory details screen',
      (tester) async {
        final container = await pumpApp(
          tester,
          token: 'token',
          adapter: contextAdapter(
            permissions: [viewInventory],
            forOtherRoutes: (options) => options.path == '/api/inventory/42'
                ? const StubResponse.json(
                    '{"success":true,"data":{"inventoryId":42,"name":"Nails",'
                    '"description":"Box of nails","quantity":3,"events":[],'
                    '"organization":{"organizationId":1,"name":"Acme",'
                    '"contactInformation":"","timezone":"UTC"}}}',
                  )
                : null,
          ),
        );

        expect(await goTo(tester, container, '/inventory/42'), '/inventory/42');
        expect(find.byType(InventoryDetailsScreen), findsOneWidget);
      },
    );

    testWidgets('a customer details path needs VIEW_CUSTOMERS_ORGANIZATION', (
      tester,
    ) async {
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: [viewEvents]),
      );

      expect(await goTo(tester, container, '/customers/42'), AppRoutes.events);
    });

    testWidgets('an inventory details path needs VIEW_INVENTORY_ORGANIZATION', (
      tester,
    ) async {
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: [viewEvents]),
      );

      expect(await goTo(tester, container, '/inventory/42'), AppRoutes.events);
    });
  });

  group('permission guard', () {
    testWidgets('a missing permission sends the user to /events', (
      tester,
    ) async {
      // the original protected route.
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: [viewEvents]),
      );

      expect(
        await goTo(tester, container, AppRoutes.customers),
        AppRoutes.events,
      );
    });

    testWidgets('either scope suffices for /users/create', (tester) async {
      // the original app router passes an array and the original protected route treats it
      // as `.some`. One case per scope: both halves matter, and the failure
      // mode — an org admin locked out of user creation — reads like a missing
      // permission rather than a broken guard.
      for (final permission in const [
        'MANAGE_USERS_ORGANIZATION',
        'MANAGE_USERS_GLOBAL',
      ]) {
        final container = await pumpApp(
          tester,
          token: 'token',
          adapter: contextAdapter(permissions: [permission]),
        );

        expect(
          await goTo(tester, container, AppRoutes.userCreate),
          AppRoutes.userCreate,
          reason: permission,
        );
      }
    });

    testWidgets('either scope suffices for /users/edit', (tester) async {
      // recorded the asymmetry — the create route ORs the two manage
      // scopes, the edit route gated on the global alone — and the port
      // reproduced it rather than fixing it. The report that an organization-
      // scoped Organizer's edit led back to `/events` was the drift made
      // visible: the list's action column shows Edit under the same OR the
      // create button does, so an org manager saw the button and the route
      // then denied them. The edit route now ORs the two scopes with create,
      // matching the server, which gates both on `MANAGE_USERS_ORGANIZATION`.
      for (final permission in const [
        'MANAGE_USERS_ORGANIZATION',
        'MANAGE_USERS_GLOBAL',
      ]) {
        final container = await pumpApp(
          tester,
          token: 'token',
          adapter: contextAdapter(permissions: [permission]),
        );

        expect(
          await goTo(tester, container, '/users/edit/7'),
          AppRoutes.userEditPath(7),
          reason: permission,
        );
      }
    });

    testWidgets('a user details path needs VIEW_USERS_ORGANIZATION', (
      tester,
    ) async {
      // gates the detail page with the same permission the user list
      // is gated on — the backend's `GET /api/users/{userId}` uses the same
      // scope, unlike the create route's manage gate.
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: [viewEvents]),
      );

      expect(await goTo(tester, container, '/users/42'), AppRoutes.events);
    });

    testWidgets('/profile needs no permission at all', (tester) async {
      // the original app router — the one authenticated route with no guard.
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: const []),
      );

      expect(
        await goTo(tester, container, AppRoutes.profile),
        AppRoutes.profile,
      );
    });

    testWidgets('a user who cannot see events lands somewhere reachable', (
      tester,
    ) async {
      // `/events` is the unauthorized fallback, and it is itself guarded. A
      // user without `VIEW_EVENTS_ORGANIZATION` would be redirected there and
      // denied again, which go_router resolves as a redirect loop. The guard
      // falls back to `/profile` instead; see `_requirePermission`.
      final container = await pumpApp(
        tester,
        token: 'token',
        adapter: contextAdapter(permissions: const ['MANAGE_USERS_GLOBAL']),
      );

      expect(
        await goTo(tester, container, AppRoutes.customers),
        AppRoutes.profile,
      );
    });
  });

  group('401 redirect', () {
    testWidgets('is single-flight under concurrent 401s', (tester) async {
      // Every in-flight request carrying the same dead token sees its own 401.
      // Each navigating separately would have the router fighting itself to
      // `/login`; the latch in `UnauthorizedRedirect` is what prevents it.
      final adapter = contextAdapter(permissions: [viewEvents]);
      final container = await pumpApp(tester, token: 'token', adapter: adapter);
      expect(currentPath(container), AppRoutes.events);

      await tester.runAsync(() async {
        final client = container.read(apiClientProvider);
        final attempts = [
          client.get<void>('/api/anything', decode: (_) {}),
          client.get<void>('/api/anything', decode: (_) {}),
          client.get<void>('/api/anything', decode: (_) {}),
        ];
        await Future.wait(
          attempts.map(
            (attempt) =>
                expectLater(attempt, throwsA(isA<UnauthorizedException>())),
          ),
        );
      });
      await tester.pumpAndSettle();

      expect(currentPath(container), AppRoutes.login);
      expect(
        adapter.requests.where((r) => r.path == '/api/users/context').length,
        1,
        reason: 'one context refetch, not three',
      );
      expect(await container.read(tokenStoreProvider).read(), isNull);
    });

    testWidgets('the loading gate holds the screen during the boot fetch', (
      tester,
    ) async {
      // the original app router. The gate matters most for a deep link: the redirect
      // alone would let a public path such as `/register` through with no
      // context behind it, and would bounce a private one to `/login` before
      // the token had even been read.
      final container = authTestContainer(adapter: contextAdapter());

      await tester.pumpWidget(
        UncontrolledProviderScope(
          container: container,
          child: const TevenApp(),
        ),
      );

      expect(find.text('Loading...'), findsOneWidget);
      expect(find.widgetWithText(TextFormField, 'Username'), findsNothing);

      await tester.pumpAndSettle();

      expect(find.text('Loading...'), findsNothing);
      expect(currentPath(container), AppRoutes.login);
    });
  });
}
