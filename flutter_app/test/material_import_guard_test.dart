import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart' show kIsWeb;
import 'package:flutter_test/flutter_test.dart';

/// Guards the material_ui migration (Flutter 3.50 deprecates
/// `package:flutter/material.dart` in favor of `package:material_ui/material_ui.dart`).
///
/// The migration is only safe while the dependency graph does not mix the SDK's
/// Material library with the `material_ui` package. This test fails when a new
/// package or source file starts importing `package:flutter/material.dart`, so
/// the allowlist must be updated deliberately (and the compatibility bridge /
/// legacy-Material wrappers revisited) rather than growing by accident.
void main() {
  if (kIsWeb) {
    test(
      'material import guard requires VM filesystem',
      () {},
      skip: 'dart:io filesystem not available on web',
    );
    return;
  }

  const materialImport = "package:flutter/material.dart";

  // Resolved pub-cache packages that currently import flutter/material.dart.
  // Keep this list small; every entry is a mixed-library risk.
  const allowedPackages = <String>{
    // table_calendar (and its own dep) are the known unmigrated calendar
    // cluster. The calendar screen wraps TableCalendar in a legacy Material so
    // its InkWell ancestors resolve; remove these once table_calendar migrates.
    'simple_gesture_detector',
    'table_calendar',
    // Dev/test transitive (pulled in by flutter_test's leak tracking).
    'leak_tracker_flutter_testing',
    // Web implementation pulled in by url_launcher.
    'url_launcher_web',
  };

  // Packages that reference flutter/material.dart by design (the migration
  // target / compatibility shims), not as unmigrated consumers.
  const skipPackages = <String>{'material_ui'};

  // Source files that may import flutter/material.dart, mapped to the reason.
  // The calendar screen keeps a legacy import so it can wrap TableCalendar.
  const allowedSourceImports = <String, String>{
    'lib/screens/events/event_calendar_screen.dart':
        'legacy Material wrapper for table_calendar (InkWell ancestor)',
  };

  test('no new dependencies import flutter/material.dart', () {
    final configFile = File('.dart_tool/package_config.json');
    expect(
      configFile.existsSync(),
      isTrue,
      reason: 'package_config.json not found; run `flutter pub get` in flutter_app/',
    );

    final config =
        jsonDecode(configFile.readAsStringSync()) as Map<String, dynamic>;
    final packages = config['packages'] as List<dynamic>;

    final offenders = <String>[];
    for (final entry in packages) {
      final pkg = entry as Map<String, dynamic>;
      final name = pkg['name'] as String;
      if (allowedPackages.contains(name) || skipPackages.contains(name)) {
        continue;
      }

      final rootUri = pkg['rootUri'] as String;
      if (!rootUri.startsWith('file://')) {
        continue;
      }
      final root = Directory(Uri.parse(rootUri).toFilePath());
      // Only scan pub-cache packages; SDK/local packages are not the risk this
      // guards against.
      if (!root.path.contains('/.pub-cache/')) {
        continue;
      }

      final libDir = Directory('${root.path}/lib');
      if (!libDir.existsSync()) {
        continue;
      }

      for (final entity in libDir.listSync(recursive: true)) {
        if (entity is! File || !entity.path.endsWith('.dart')) {
          continue;
        }
        final contents = entity.readAsStringSync();
        if (contents.contains(materialImport)) {
          final relative = entity.path.substring(root.path.length + 1);
          offenders.add('$name ($relative)');
          break;
        }
      }
    }

    expect(
      offenders,
      isEmpty,
      reason:
          'New package(s) import $materialImport. Either migrate them to '
          'material_ui, or add them to allowedPackages with a reason. '
          'Offenders: ${offenders.join(', ')}',
    );
  });

  test('no new source files import flutter/material.dart', () {
    final offenders = <String>[];
    for (final dirName in const ['lib', 'test']) {
      final dir = Directory(dirName);
      if (!dir.existsSync()) {
        continue;
      }
      for (final entity in dir.listSync(recursive: true)) {
        if (entity is! File || !entity.path.endsWith('.dart')) {
          continue;
        }
        // Normalize to a repo-relative-ish path starting at lib/ or test/.
        final path = entity.path.replaceFirst(RegExp(r'^\./'), '');
        final contents = entity.readAsStringSync();
        final importsMaterial = contents
            .split('\n')
            .any(
              (line) => line.contains(materialImport) && _isImportLine(line),
            );
        if (!importsMaterial) {
          continue;
        }
        if (allowedSourceImports.containsKey(path)) {
          continue;
        }
        offenders.add(path);
      }
    }

    expect(
      offenders,
      isEmpty,
      reason:
          'New source file(s) import $materialImport. Migrate them to '
          '`package:material_ui/material_ui.dart` (or, if a legacy import is '
          'truly required, add the file to allowedSourceImports with a reason). '
          'Offenders: ${offenders.join(', ')}',
    );
  });
}

bool _isImportLine(String line) {
  final trimmed = line.trimLeft();
  return trimmed.startsWith('import ') || trimmed.startsWith("import'");
}
