import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:timezone/timezone.dart' show TZDateTime;

import '../../core/services/list_query.dart';
import '../../core/util/local_date.dart';
import '../../models/event.dart';
import '../../models/permissions.dart';
import '../../providers/auth_controller.dart';
import '../../providers/effective_organization_scope.dart';
import '../../providers/event_list.dart';
import '../../providers/time_zone_controller.dart';
import '../../routing/app_router.dart';
import '../../widgets/create_event_button.dart';
import '../../widgets/event_calendar_controls.dart';
import '../../widgets/event_timeline_grid.dart';
import '../../widgets/event_top_sections.dart';
import '../../widgets/event_view_switcher.dart';
import '../../widgets/list_screen_header.dart';

/// A 7-day week calendar with events placed proportionally to their time of day.
///
/// The wide layout shows the next 7 days starting from the anchor date. Narrow
/// layouts show ~2.5 day columns at a time so the horizontal scroll is
/// discoverable, with the remaining days reachable by scrolling.
class EventWeekScreen extends ConsumerStatefulWidget {
  const EventWeekScreen({super.key, required this.date});

  /// Anchor day as `yyyy-MM-dd`; the visible range starts here.
  final String date;

  @override
  ConsumerState<EventWeekScreen> createState() => _EventWeekScreenState();
}

class _EventWeekScreenState extends ConsumerState<EventWeekScreen> {
  late DateTime _anchorDay;
  bool _anchorSyncedToReaderZone = false;
  String _searchTerm = '';
  TimeRangeMode _rangeMode = TimeRangeMode.auto;
  double _hourHeight = kDefaultHourHeight;

  static const int _days = 7;

  @override
  void initState() {
    super.initState();
    _anchorDay = _parseDay(widget.date);
  }

  @override
  void didUpdateWidget(covariant EventWeekScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.date != widget.date) {
      _anchorDay = _parseDay(widget.date);
    }
  }

  DateTime _parseDay(String value) {
    final parsed = DateTime.tryParse(value);
    if (parsed == null) return _dayOnly(DateTime.now());
    return _dayOnly(parsed);
  }

  DateTime _dayOnly(DateTime d) => DateTime(d.year, d.month, d.day);

  List<DateTime> get _visibleDays => List.generate(
    _days,
    (i) => DateTime(_anchorDay.year, _anchorDay.month, _anchorDay.day + i),
  );

  ListQuery _buildQuery(int? organizationId, String readerZone) {
    final days = _visibleDays;
    return ListQuery(
      limit: kCalendarEventLimit,
      startDate: formatLocalDate(days.first),
      endDate: formatLocalDate(days.last),
      organizationId: organizationId,
      search: _searchTerm.isEmpty ? null : _searchTerm,
      timezone: readerZone,
    );
  }

  void _goToAnchor(DateTime day) {
    context.go(AppRoutes.eventWeekUrlForDay(_dayOnly(day)));
  }

  @override
  Widget build(BuildContext context) {
    final organizationId = ref.watch(queryOrganizationIdProvider);
    final tz = ref.watch(timeZoneControllerProvider);
    final readerZone = tz.value?.effectiveZone ?? 'UTC';

    if (!_anchorSyncedToReaderZone &&
        tz.hasValue &&
        widget.date == formatLocalDate(_dayOnly(DateTime.now()))) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted || _anchorSyncedToReaderZone) return;
        final now = TZDateTime.now(zoneLocation(tz.value!.effectiveZone));
        final today = _dayOnly(now);
        if (_anchorDay != today) {
          setState(() {
            _anchorDay = today;
            _anchorSyncedToReaderZone = true;
          });
        } else {
          _anchorSyncedToReaderZone = true;
        }
      });
    }

    final query = _buildQuery(organizationId, readerZone);
    final events = ref.watch(calendarEventsProvider(query));
    final gate = ref.watch(permissionGateProvider);
    final canCreate = gate.has(Permission.manageEventsOrganization);

    final days = _visibleDays;
    final readerNow = TZDateTime.now(zoneLocation(readerZone));
    final readerToday = DateTime(
      readerNow.year,
      readerNow.month,
      readerNow.day,
    );
    final items = events.value ?? const <EventResponse>[];
    final (startHour, endHour) = resolveTimeRange(
      mode: _rangeMode,
      events: items,
      readerZone: readerZone,
    );

    return Scaffold(
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const ListScreenHeader(
              title: 'Event Calendar',
              action: CreateEventButton(),
            ),
            const SizedBox(height: 16),
            const EventTopSections(),
            const SizedBox(height: 16),
            EventCalendarControls(
              view: EventCalendarView.week,
              anchorDay: _anchorDay,
              today: readerToday,
              onDateChanged: _goToAnchor,
              onSearchChanged: (v) => setState(() => _searchTerm = v),
            ),
            const SizedBox(height: 12),
            EventTimelineGrid(
              state: events,
              days: days,
              readerZone: readerZone,
              startHour: startHour,
              endHour: endHour,
              hourHeight: _hourHeight,
              backToWeek: formatLocalDate(_anchorDay),
              onEmptySlotTap: canCreate
                  ? (day, time) => context.go(
                      eventCreateUrlForDay(
                        day,
                        time: time,
                        timezone: readerZone,
                      ),
                    )
                  : null,
            ),
          ],
        ),
      ),
      floatingActionButton: TimeRangeZoomFabs(
        hourHeight: _hourHeight,
        onHourHeightChanged: (value) => setState(() => _hourHeight = value),
        rangeMode: _rangeMode,
        onRangeModeChanged: (mode) => setState(() => _rangeMode = mode),
      ),
    );
  }
}
