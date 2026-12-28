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
import '../../widgets/day_events_panel.dart';
import '../../widgets/event_calendar_controls.dart';
import '../../widgets/event_timeline_grid.dart';
import '../../widgets/event_view_switcher.dart';
import '../../widgets/list_screen_header.dart';

/// A single-day timeline view with the day's event list on the side.
class EventDayScreen extends ConsumerStatefulWidget {
  const EventDayScreen({super.key, required this.date});

  /// The day under view, as `yyyy-MM-dd`.
  final String date;

  @override
  ConsumerState<EventDayScreen> createState() => _EventDayScreenState();
}

class _EventDayScreenState extends ConsumerState<EventDayScreen> {
  TimeRangeMode _rangeMode = TimeRangeMode.auto;
  double _hourHeight = kDefaultHourHeight;

  DateTime get _day {
    final parsed = DateTime.tryParse(widget.date);
    if (parsed == null) return DateTime.now();
    return DateTime(parsed.year, parsed.month, parsed.day);
  }

  ListQuery _buildQuery(int? organizationId, String readerZone) => ListQuery(
    limit: kCalendarEventLimit,
    startDate: widget.date,
    endDate: widget.date,
    organizationId: organizationId,
    timezone: readerZone,
  );

  @override
  Widget build(BuildContext context) {
    final organizationId = ref.watch(queryOrganizationIdProvider);
    final tz = ref.watch(timeZoneControllerProvider);
    final readerZone = tz.value?.effectiveZone ?? 'UTC';
    final events = ref.watch(
      calendarEventsProvider(_buildQuery(organizationId, readerZone)),
    );
    final items = events.value ?? const <EventResponse>[];
    final (startHour, endHour) = resolveTimeRange(
      mode: _rangeMode,
      events: items,
      readerZone: readerZone,
    );

    final day = _day;
    final readerNow = TZDateTime.now(zoneLocation(readerZone));
    final readerToday = DateTime(
      readerNow.year,
      readerNow.month,
      readerNow.day,
    );
    final gate = ref.watch(permissionGateProvider);
    final canCreate = gate.has(Permission.manageEventsOrganization);

    return Scaffold(
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            ListScreenHeader(
              title: 'Event Calendar',
              action: CreateEventButton(resumeUrl: eventCreateUrlForDay(day)),
            ),
            const SizedBox(height: 16),
            EventCalendarControls(
              view: EventCalendarView.day,
              anchorDay: day,
              today: readerToday,
              onDateChanged: (date) =>
                  context.go(AppRoutes.eventDayUrlForDay(date)),
            ),
            const SizedBox(height: 12),
            LayoutBuilder(
              builder: (context, constraints) {
                final wide = constraints.maxWidth >= 1000;
                final grid = EventTimelineGrid(
                  state: events,
                  days: [day],
                  readerZone: readerZone,
                  startHour: startHour,
                  endHour: endHour,
                  hourHeight: _hourHeight,
                  backToDay: widget.date,
                  onEmptySlotTap: canCreate
                      ? (tapDay, time) => context.go(
                          eventCreateUrlForDay(
                            tapDay,
                            time: time,
                            timezone: readerZone,
                          ),
                        )
                      : null,
                );
                final panel = DayEventsPanel(
                  date: widget.date,
                  organizationId: organizationId?.toString(),
                  headerMode: DayEventsPanelHeaderMode.hidden,
                  showRsvpActions: true,
                  eventDetailsBackToDay: widget.date,
                );
                if (!wide) {
                  return Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [grid, const SizedBox(height: 16), panel],
                  );
                }
                return Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Expanded(flex: 2, child: grid),
                    const SizedBox(width: 16),
                    Expanded(child: panel),
                  ],
                );
              },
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
