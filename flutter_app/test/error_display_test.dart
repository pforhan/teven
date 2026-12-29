import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:teven_app/core/api/api_exception.dart';
import 'package:teven_app/widgets/error_display.dart';

void main() {
  group('ErrorDisplay', () {
    testWidgets('surfaces the exception message', (tester) async {
      await tester.pumpWidget(
        const MaterialApp(
          home: Scaffold(body: ErrorDisplay(message: 'Something went wrong')),
        ),
      );

      expect(find.text('Error: Something went wrong'), findsOneWidget);
    });

    testWidgets('fromException surfaces ApiRequestException message', (
      tester,
    ) async {
      const error = ApiRequestException(
        'Bad input',
        details: 'stack trace here',
        statusCode: 400,
      );

      await tester.pumpWidget(
        MaterialApp(home: Scaffold(body: ErrorDisplay.fromException(error))),
      );

      expect(find.text('Error: Bad input'), findsOneWidget);
    });

    testWidgets('details are hidden when showDetails is false', (tester) async {
      const error = ApiRequestException(
        'Bad input',
        details: 'secret stack trace',
        statusCode: 500,
      );

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: ErrorDisplay.fromException(error, showDetails: false),
          ),
        ),
      );

      expect(find.text('Error: Bad input'), findsOneWidget);
      expect(find.text('Show Details'), findsNothing);
      expect(find.text('secret stack trace'), findsNothing);
    });

    testWidgets('details are shown behind toggle when showDetails is true', (
      tester,
    ) async {
      const error = ApiRequestException(
        'Bad input',
        details: 'secret stack trace',
        statusCode: 500,
      );

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: ErrorDisplay.fromException(error, showDetails: true),
          ),
        ),
      );

      expect(find.text('Show Details'), findsOneWidget);
      expect(find.text('secret stack trace'), findsNothing);

      await tester.tap(find.text('Show Details'));
      await tester.pump();

      expect(find.text('Hide Details'), findsOneWidget);
      expect(find.text('secret stack trace'), findsOneWidget);
    });
  });
}
