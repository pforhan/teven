import 'package:material_ui/material_ui.dart';

/// The app's theme.
///
/// Replaces the Phase 0 placeholder, which built a scheme with
/// `ColorScheme.fromSeed` and therefore *derived* every colour from one seed
/// rather than carrying the React app's values across. From-seed is the right
/// default for a new app; for a port whose job is to land visually close to
/// what already ships, it moves the palette somewhere arbitrary and leaves
/// every later screen tuned against a colour nobody chose.
///
/// Every value below is the one the React app actually painted, with its
/// provenance. The Bootstrap 5 defaults are quoted because they are what an
/// unstyled `btn-primary`, `alert-danger` or `navbar-dark bg-dark` resolves to.
abstract final class TevenTheme {
  const TevenTheme._();

  /// Bootstrap `$primary` as this app uses it: `#3174ad`.
  ///
  /// Worth being precise about, because the original app had no Bootstrap theme
  /// override — its stylesheet set only the body background. So `btn-primary`
  /// really did render Bootstrap's stock `#0d6efd`, and `#3174ad` is the colour
  /// the app used explicitly, for event pills in the original calendar. The plan
  /// names it "the primary", the Phase 0 theme file had already adopted it, and
  /// a single coherent accent beats a palette of two nearly identical blues.
  /// Recorded rather than quietly resolved, since it is a judgement call and not
  /// a fact.
  static const Color primary = Color(0xFF3174AD);

  /// Page background, from `body { background-color: #f8f9fa }` in the original
  /// stylesheet. Bootstrap's `$light`.
  static const Color surface = Color(0xFFF8F9FA);

  /// Nav and rail background. Bootstrap's `$dark`, from the original layout's
  /// dark navbar (`navbar navbar-expand-lg navbar-dark bg-dark`) — which is also
  /// where Material's notion of an "on-surface" ink comes from.
  static const Color darkSurface = Color(0xFF212529);

  /// Secondary text, links and disabled controls. Bootstrap's `$secondary`.
  static const Color secondary = Color(0xFF6C757D);

  /// Muted body copy, the `.text-muted` class. Bootstrap's `$gray-500`.
  static const Color muted = Color(0xFFADB5BD);

  /// Errors. Bootstrap's `$danger`, used by error text in the original
  /// organization selector and by alert styling on the invitation screen.
  static const Color danger = Color(0xFFDC3545);

  /// Successes. Bootstrap's `$success`, used by the success RSVP buttons on the
  /// original event list and event details screens.
  static const Color success = Color(0xFF198754);

  /// The `alert-success` background — Bootstrap's `$success` tinted to
  /// `#d1e7dd`.
  static const Color successSurface = Color(0xFFD1E7DD);

  /// The text on [successSurface] — Bootstrap's `$success` darkened to
  /// `#0f5132`.
  static const Color onSuccessSurface = Color(0xFF0F5132);

  /// Today's date highlight in the original calendar.
  static const Color calendarTodayHighlight = Color(0xFFE7F0F7);

  // RSVP action/response colors.
  static const Color rsvpAccepted = success;
  static const Color rsvpTentative = primary;
  static const Color rsvpDeclined = danger;

  /// Neutral "clear / undo" RSVP action.
  static const Color rsvpClear = secondary;

  // Calendar event-pill colors (aliases keep calendar styling in one place).
  static const Color calendarSignedUp = rsvpAccepted;
  static const Color calendarTentative = rsvpTentative;

  /// The unresolved "needs action" RSVP pill in the calendar.
  static const Color calendarNeedsResponse = Color(0xFFFFA500);

  /// Muted calendar event pill (declined / not-joinable no-RSVP states).
  static const Color calendarMuted = Color(0xFF868E96);

  /// Highlight for events needing staff that the user can still RSVP to.
  static const Color calendarNeedsStaffing = Color(0xFFB45309);

  /// Blend target used to mute past-event pill colors.
  static const Color calendarPastBlend = Color(0xFFD3D8DD);

  /// The month grid's rules.
  ///
  /// A 1px light grey — subtle enough to read as a grid rather than as
  /// borders, and the value the calendar's grid has always been drawn in. The
  /// nearest colour in the app's own palette is Bootstrap's `$gray-200` —
  /// [ColorScheme.outlineVariant] — which is lighter.
  static const Color calendarGridline = Color(0xFFDDDDDD);

  /// The full scheme.
  ///
  /// Explicit rather than derived, so the role each colour plays is visible at
  /// the point of use.
  static const ColorScheme colorScheme = ColorScheme(
    brightness: Brightness.light,

    primary: primary,
    onPrimary: Colors.white,

    secondary: secondary,
    onSecondary: Colors.white,

    error: danger,
    onError: Colors.white,

    surface: surface,
    onSurface: darkSurface,

    // Bootstrap's own alias for the light body colour. Flutter has no direct
    // equivalent, and this is the "background behind surfaces" role.
    surfaceContainerLowest: surface,
    surfaceContainerLow: surface,

    outline: muted,
    outlineVariant: Color(
      0xFFE9ECEF,
    ), // Bootstrap `$gray-200`, `.list-group` border
  );

  static ThemeData light() {
    final textTheme = Typography.material2021().black.apply(
      bodyColor: darkSurface,
      displayColor: darkSurface,
    );

    return ThemeData(
      useMaterial3: true,
      colorScheme: colorScheme,
      scaffoldBackgroundColor: surface,
      textTheme: textTheme,
      // The original shell was one dark navbar over a light page. The Material
      // default would put a light app bar there instead, which is a different
      // app rather than the same one rendered differently.
      appBarTheme: const AppBarTheme(
        backgroundColor: darkSurface,
        foregroundColor: Colors.white,
        elevation: 0,
      ),
      navigationRailTheme: const NavigationRailThemeData(
        backgroundColor: darkSurface,
        indicatorColor: primary,
        selectedIconTheme: IconThemeData(color: Colors.white),
        unselectedIconTheme: IconThemeData(color: muted),
        selectedLabelTextStyle: TextStyle(color: Colors.white),
        unselectedLabelTextStyle: TextStyle(color: muted),
      ),
      drawerTheme: const DrawerThemeData(
        backgroundColor: surface,
        scrimColor: Color(0x80000000),
      ),
      listTileTheme: const ListTileThemeData(iconColor: secondary),
    );
  }
}
