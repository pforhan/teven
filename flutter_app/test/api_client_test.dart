import 'dart:convert';
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:teven_app/core/api/api_client.dart';
import 'package:teven_app/core/api/api_exception.dart';
import 'package:teven_app/core/api/token_store.dart';

import 'support/fake_api_server.dart';

/// Response-shape handling for [ApiClient]
///
/// The cases here exist because the server does not respond uniformly: error
/// bodies carry `data: {}` rather than `null`, permission failures bypass the
/// envelope entirely, deletes answer `204` with no body, and an unmatched route
/// falls through to the SPA handler with `index.html` at HTTP 200. Each of
/// those broke the client in a different way before it was handled.
void main() {
  // dart:io sockets do not exist on web; skip rather than pass vacuously.
  if (!FakeApiServer.isSupported) {
    test(
      'ApiClient socket tests require a VM',
      () {},
      skip: 'dart:io unavailable',
    );
    return;
  }

  late FakeApiServer server;
  late ApiClient client;

  tearDown(() async {
    if (FakeApiServer.isSupported) {
      await server.stop();
    }
  });

  /// Starts a server that answers every path with [response].
  Future<void> respondWith(FakeResponse response) async {
    server = (await FakeApiServer.tryStart((_, _) => response))!;
    client = clientFor(server);
  }

  /// GET returning the response's `data` field.
  Future<Object?> getRaw(String path) =>
      client.get<Object?>(path, decode: (json) => json!);

  /// GET decoding `data` as an event-shaped object, for the success path.
  Future<String> getTitle(String path) => client.get<String>(
    path,
    decode: (json) => (json! as Map<String, dynamic>)['title'] as String,
  );

  group('envelope', () {
    setUp(
      () => respondWith(
        const FakeResponse.json(
          '{"success":true,"data":{"eventId":7,"title":"Gala",'
          '"date":"2026-03-04","time":"09:30:00","organizationId":1}}',
        ),
      ),
    );

    test('unwraps data on success', () async {
      final title = await getTitle('/api/thing');
      expect(title, 'Gala');
    });
  });

  group('failure envelope carries data:{} and still yields the message', () {
    setUp(
      () => respondWith(
        const FakeResponse.json(
          '{"success":false,"data":{},'
          '"error":{"message":"Event not found","details":"stack"}}',
          status: HttpStatus.badRequest,
        ),
      ),
    );

    test('message and details survive', () async {
      await expectLater(
        getTitle('/api/thing'),
        throwsA(
          isA<ApiRequestException>()
              .having((e) => e.message, 'message', 'Event not found')
              .having((e) => e.details, 'details', 'stack')
              .having((e) => e.statusCode, 'statusCode', 400),
        ),
      );
    });
  });

  group('bare-string error bodies', () {
    setUp(
      () => respondWith(
        const FakeResponse.json(
          '"User does not have the required permission"',
          status: HttpStatus.forbidden,
        ),
      ),
    );

    test(
      'a non-envelope 403 is rejected as an unrecognized error response',
      () async {
        await expectLater(
          getRaw('/api/thing'),
          throwsA(
            isA<ApiRequestException>()
                .having(
                  (e) => e.message,
                  'message',
                  'API request failed with status 403',
                )
                .having((e) => e.statusCode, 'statusCode', 403),
          ),
        );
      },
    );
  });

  group('401', () {
    test('inside an envelope becomes UnauthorizedException', () async {
      await respondWith(
        const FakeResponse.json(
          '{"success":false,"data":{},'
          '"error":{"message":"User ID not found in token"}}',
          status: HttpStatus.unauthorized,
        ),
      );
      await expectLater(
        getRaw('/api/thing'),
        throwsA(
          isA<UnauthorizedException>()
              .having((e) => e.message, 'message', 'User ID not found in token')
              .having((e) => e.statusCode, 'statusCode', 401),
        ),
      );
    });

    test('with no parsable body still becomes UnauthorizedException', () async {
      await respondWith(
        const FakeResponse.json('{}', status: HttpStatus.unauthorized),
      );
      await expectLater(
        getRaw('/api/thing'),
        throwsA(isA<UnauthorizedException>()),
      );
    });
  });

  group('non-JSON 200 is not success', () {
    test('index.html from the SPA fallback is rejected', () async {
      await respondWith(
        const FakeResponse.html(
          '<!DOCTYPE html><html><head><base href="/"></head></html>',
        ),
      );
      await expectLater(
        getRaw('/api/thing'),
        throwsA(
          isA<ApiRequestException>().having(
            (e) => e.message,
            'message',
            contains('did not return an API response'),
          ),
        ),
      );
    });

    test('a JSON content-type with an unparsable body is also rejected', () async {
      // Without the content-type check this would fall through the bare-string
      // path and be reported as a successful string response.
      await respondWith(const FakeResponse.malformedJson('{not json'));
      await expectLater(
        getRaw('/api/thing'),
        throwsA(isA<ApiRequestException>()),
      );
    });
  });

  group('204 empty body', () {
    test('delete completes with no payload', () async {
      await respondWith(const FakeResponse.noContent());
      await expectLater(client.delete('/api/thing'), completes);
    });

    test('a read that expected data fails clearly', () async {
      await respondWith(const FakeResponse.noContent());
      await expectLater(
        getRaw('/api/thing'),
        throwsA(isA<ApiRequestException>()),
      );
    });
  });

  group('transport failures', () {
    test('connection refused becomes NetworkException', () async {
      final port = await FakeApiServer.tryUnusedPort();
      expect(port, isNotNull, reason: 'requires a socket');
      await expectLater(
        clientForPort(port!)
            .get<Object?>('/api/thing', decode: (json) => json!),
        throwsA(isA<NetworkException>()),
      );
    });
  });

  group('request shape', () {
    test('post sends JSON body and method', () async {
      await respondWith(
        const FakeResponse.json('{"success":true,"data":{"id":1}}'),
      );

      await client.post<Object?>(
        '/api/thing',
        request: {'name': 'Acme', 'count': 2},
        decode: (json) => json,
      );

      expect(server.lastMethod, 'POST');
      expect(jsonDecode(server.lastBody!), {'name': 'Acme', 'count': 2});
      expect(
        server.lastHeaders?.value(HttpHeaders.contentTypeHeader),
        contains('application/json'),
      );
    });

    test('put sends JSON body and method', () async {
      await respondWith(
        const FakeResponse.json('{"success":true,"data":{"id":1}}'),
      );

      await client.put<Object?>(
        '/api/thing/1',
        request: {'name': 'Updated'},
        decode: (json) => json,
      );

      expect(server.lastMethod, 'PUT');
      expect(jsonDecode(server.lastBody!), {'name': 'Updated'});
    });

    test('query parameters are sent', () async {
      await respondWith(
        const FakeResponse.json('{"success":true,"data":{"ok":true}}'),
      );

      await client.get<Object?>(
        '/api/thing',
        query: {'a': '1', 'b': 'two words'},
        decode: (json) => json,
      );

      expect(server.lastQuery, contains('a=1'));
      expect(server.lastQuery, contains('b=two+words'));
    });

    test('attaches bearer token when present', () async {
      server = (await FakeApiServer.tryStart(
        (_, _) =>
            const FakeResponse.json('{"success":true,"data":{"ok":true}}'),
      ))!;
      client = ApiClient(
        TokenStore.inMemory(token: 'abc123'),
        dio: Dio(BaseOptions(baseUrl: server.baseUrl)),
      );

      await client.get<Object?>('/api/thing', decode: (json) => json);

      expect(server.lastHeaders?.value('authorization'), 'Bearer abc123');
    });
  });

  group('2xx non-envelope success', () {
    test('a bare JSON string body is returned as a scalar', () async {
      await respondWith(const FakeResponse.json('"ok"'));

      final value = await client.get<String>(
        '/api/thing',
        decode: (json) => json! as String,
      );

      expect(value, 'ok');
    });
  });

  group('error mapping', () {
    test('envelope 500 surfaces message, details, and status', () async {
      await respondWith(
        const FakeResponse.json(
          '{"success":false,"data":{},'
          '"error":{"message":"Boom","details":"stack"}}',
          status: HttpStatus.internalServerError,
        ),
      );

      await expectLater(
        getRaw('/api/thing'),
        throwsA(
          isA<ApiRequestException>()
              .having((e) => e.message, 'message', 'Boom')
              .having((e) => e.details, 'details', 'stack')
              .having((e) => e.statusCode, 'statusCode', 500),
        ),
      );
    });

    test(
      'non-envelope 500 with a bare JSON string falls back to status message',
      () async {
        await respondWith(
          const FakeResponse.json(
            '"boom"',
            status: HttpStatus.internalServerError,
          ),
        );

        await expectLater(
          getRaw('/api/thing'),
          throwsA(
            isA<ApiRequestException>()
                .having(
                  (e) => e.message,
                  'message',
                  'API request failed with status 500',
                )
                .having((e) => e.statusCode, 'statusCode', 500)
                .having((e) => e.details, 'details', '"boom"'),
          ),
        );
      },
    );

    test('non-JSON 500 is reported as not an API response', () async {
      await respondWith(
        const FakeResponse.plain(
          'oops',
          status: HttpStatus.internalServerError,
        ),
      );

      await expectLater(
        getRaw('/api/thing'),
        throwsA(
          isA<ApiRequestException>()
              .having(
                (e) => e.message,
                'message',
                contains('did not return an API response'),
              )
              .having((e) => e.statusCode, 'statusCode', 500),
        ),
      );
    });
  });

  group('callbacks', () {
    test('401 invokes onUnauthorized callback before throwing', () async {
      await respondWith(
        const FakeResponse.json(
          '{"success":false,"data":{},'
          '"error":{"message":"expired"}}',
          status: HttpStatus.unauthorized,
        ),
      );
      UnauthorizedException? seen;
      client.onUnauthorized = (error) => seen = error;

      await expectLater(
        getRaw('/api/thing'),
        throwsA(isA<UnauthorizedException>()),
      );
      expect(seen, isNotNull);
      expect(seen?.message, 'expired');
    });

    test('organization_disabled 403 invokes onOrganizationDisabled', () async {
      await respondWith(
        const FakeResponse.json(
          '{"success":false,"data":{},'
          '"error":{"message":"organization_disabled","details":"nope"}}',
          status: HttpStatus.forbidden,
        ),
      );
      OrganizationDisabledException? seen;
      client.onOrganizationDisabled = (error) => seen = error;

      await expectLater(
        getRaw('/api/thing'),
        throwsA(isA<OrganizationDisabledException>()),
      );
      expect(seen, isNotNull);
      expect(seen?.details, 'nope');
    });

    test('ordinary 403 does not invoke onOrganizationDisabled', () async {
      await respondWith(
        const FakeResponse.json(
          '{"success":false,"data":{},'
          '"error":{"message":"Forbidden"}}',
          status: HttpStatus.forbidden,
        ),
      );
      OrganizationDisabledException? seen;
      client.onOrganizationDisabled = (error) => seen = error;

      await expectLater(
        getRaw('/api/thing'),
        throwsA(isA<ApiRequestException>()),
      );
      expect(seen, isNull);
    });
  });

  group('cancellation', () {
    test('cancelled request becomes NetworkException', () async {
      server = (await FakeApiServer.tryStart((_, _) async {
        await Future<void>.delayed(const Duration(milliseconds: 200));
        return const FakeResponse.json('{"success":true,"data":{"ok":true}}');
      }))!;
      client = clientFor(server);
      final token = CancelToken();

      final future = client.get<Object?>(
        '/api/slow',
        decode: (json) => json,
        cancelToken: token,
      );
      token.cancel('stop');

      await expectLater(future, throwsA(isA<NetworkException>()));
    });
  });
}
