import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:timezone/timezone.dart' show TZDateTime;

import '../core/api/api_exception.dart';
import '../core/theme/teven_theme.dart';
import '../core/util/local_date.dart';
import '../models/event.dart';
import '../models/permissions.dart';
import '../providers/auth_controller.dart';
import '../routing/app_router.dart';
import 'error_display.dart';

/// Time window options for the timeline grid.
enum TimeRangeMode { auto, business, allDay }

const int kBusinessStartHour = 8;
const int kBusinessEndHour = 18;
const double kMinHourHeight = 36;
const double kMaxHourHeight = 96;
const double kDefaultHourHeight = 56;

/// Resolves the visible hour range for [mode].
///
/// Auto fits loaded events (with padding) and falls back to business hours.
(int, int) resolveTimeRange({
  required TimeRangeMode mode,
  required List<EventResponse> events,
  required String readerZone,
}) {
  switch (mode) {
    case TimeRangeMode.business:
      return (kBusinessStartHour, kBusinessEndHour);
    case TimeRangeMode.allDay:
      return (0, 24);
    case TimeRangeMode.auto:
      if (events.isEmpty) {
        return (kBusinessStartHour, kBusinessEndHour);
      }
      var minMinute = 24 * 60;
      var maxMinute = 0;
      for (final event in events) {
        final start = event.wallClockIn(readerZone);
        final startMinute = start.hour * 60 + start.minute;
        final duration = event.durationMinutes <= 0
            ? 30
            : event.durationMinutes;
        final endMinute = startMinute + duration;
        if (startMinute < minMinute) minMinute = startMinute;
        if (endMinute > maxMinute) maxMinute = endMinute;
      }
      var startHour = (minMinute ~/ 60) - 1;
      var endHour = ((maxMinute + 59) ~/ 60) + 1;
      startHour = startHour.clamp(0, 23);
      endHour = endHour.clamp(startHour + 1, 24);
      if (endHour - startHour < 8) {
        endHour = (startHour + 8).clamp(endHour, 24);
        if (endHour - startHour < 8) {
          startHour = (endHour - 8).clamp(0, startHour);
        }
      }
      return (startHour, endHour);
  }
}

String timeRangeModeLabel(TimeRangeMode mode) => switch (mode) {
  TimeRangeMode.auto => 'Auto',
  TimeRangeMode.business => 'Business hours',
  TimeRangeMode.allDay => 'All day',
};

String timeRangeModeDescription(TimeRangeMode mode) => switch (mode) {
  TimeRangeMode.auto => 'Fit the visible events',
  TimeRangeMode.business => '8:00 AM – 6:00 PM',
  TimeRangeMode.allDay => '12:00 AM – 11:59 PM',
};

/// Floating zoom/range controls for an event timeline.
class TimeRangeZoomFabs extends StatelessWidget {
  const TimeRangeZoomFabs({
    super.key,
    required this.hourHeight,
    required this.onHourHeightChanged,
    required this.rangeMode,
    required this.onRangeModeChanged,
  });

  final double hourHeight;
  final ValueChanged<double> onHourHeightChanged;
  final TimeRangeMode rangeMode;
  final ValueChanged<TimeRangeMode> onRangeModeChanged;

  @override
  Widget build(BuildContext context) {
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        FloatingActionButton.small(
          heroTag: 'timeline-zoom-in',
          tooltip: 'Zoom in',
          onPressed: hourHeight >= kMaxHourHeight
              ? null
              : () => onHourHeightChanged(
                  (hourHeight + 8).clamp(kMinHourHeight, kMaxHourHeight),
                ),
          child: const Icon(Icons.zoom_in),
        ),
        const SizedBox(height: 8),
        FloatingActionButton.small(
          heroTag: 'timeline-zoom-out',
          tooltip: 'Zoom out',
          onPressed: hourHeight <= kMinHourHeight
              ? null
              : () => onHourHeightChanged(
                  (hourHeight - 8).clamp(kMinHourHeight, kMaxHourHeight),
                ),
          child: const Icon(Icons.zoom_out),
        ),
        const SizedBox(height: 8),
        FloatingActionButton.small(
          heroTag: 'timeline-range',
          tooltip: 'Time range',
          onPressed: () => _pickRangeMode(context),
          child: const Icon(Icons.schedule),
        ),
      ],
    );
  }

  Future<void> _pickRangeMode(BuildContext context) async {
    final selected = await showDialog<TimeRangeMode>(
      context: context,
      builder: (dialogContext) => SimpleDialog(
        title: const Text('Time range'),
        children: [
          for (final mode in TimeRangeMode.values)
            SimpleDialogOption(
              onPressed: () => Navigator.of(dialogContext).pop(mode),
              child: ListTile(
                contentPadding: EdgeInsets.zero,
                leading: Icon(
                  rangeMode == mode
                      ? Icons.radio_button_checked
                      : Icons.radio_button_unchecked,
                ),
                title: Text(timeRangeModeLabel(mode)),
                subtitle: Text(timeRangeModeDescription(mode)),
              ),
            ),
        ],
      ),
    );
    if (selected == null) return;
    onRangeModeChanged(selected);
  }
}

/// A proportional time grid for one or more days.
///
/// Used by the week view (7 days) and day view (1 day).
class EventTimelineGrid extends ConsumerStatefulWidget {
  const EventTimelineGrid({
    super.key,
    required this.state,
    required this.days,
    required this.readerZone,
    required this.startHour,
    required this.endHour,
    required this.hourHeight,
    this.backToDay,
    this.backToWeek,
    this.onEmptySlotTap,
    this.minVisibleDays = 2.5,
  });

  final AsyncValue<List<EventResponse>> state;
  final List<DateTime> days;
  final String readerZone;
  final int startHour;
  final int endHour;
  final double hourHeight;
  final String? backToDay;
  final String? backToWeek;

  /// Called when an empty timeline slot is tapped. The [time] is the tapped
  /// wall-clock time in [readerZone], snapped to a half-hour increment.
  final void Function(DateTime day, TimeOfDay time)? onEmptySlotTap;

  /// When days don't fit at a readable width, show this many and scroll.
  final double minVisibleDays;

  @override
  ConsumerState<EventTimelineGrid> createState() => _EventTimelineGridState();
}

class _EventTimelineGridState extends ConsumerState<EventTimelineGrid> {
  final ScrollController _headerH = ScrollController();
  final ScrollController _bodyH = ScrollController();
  bool _syncingH = false;

  static const double _timeGutterWidth = 52;
  static const double _headerHeight = 44;

  @override
  void initState() {
    super.initState();
    _headerH.addListener(() => _syncFrom(_headerH, _bodyH));
    _bodyH.addListener(() => _syncFrom(_bodyH, _headerH));
  }

  void _syncFrom(ScrollController source, ScrollController target) {
    if (_syncingH || !target.hasClients || !source.hasClients) return;
    _syncingH = true;
    final offset = source.offset.clamp(
      target.position.minScrollExtent,
      target.position.maxScrollExtent,
    );
    target.jumpTo(offset);
    _syncingH = false;
  }

  @override
  void dispose() {
    _headerH.dispose();
    _bodyH.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final error = widget.state.whenOrNull(error: (e, st) => e);
    final events = widget.state.value;

    if (error != null && events == null) {
      return Card(
        elevation: 0,
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 32),
          child: ErrorDisplay.fromException(
            error is ApiException ? error : ApiRequestException('$error'),
          ),
        ),
      );
    }

    return Card(
      elevation: 0,
      child: Padding(
        padding: const EdgeInsets.all(8),
        child: LayoutBuilder(
          builder: (context, constraints) {
            final daysArea = (constraints.maxWidth - _timeGutterWidth).clamp(
              0.0,
              double.infinity,
            );
            final visibleDays = daysArea >= widget.days.length * 110
                ? widget.days.length.toDouble()
                : widget.minVisibleDays.clamp(
                    1.0,
                    widget.days.length.toDouble(),
                  );
            final dayWidth = daysArea / visibleDays;
            final totalDaysWidth = dayWidth * widget.days.length;

            return Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                if (widget.state.isLoading)
                  const LinearProgressIndicator(minHeight: 2)
                else
                  const SizedBox(height: 2),
                SizedBox(
                  height: _headerHeight,
                  child: Row(
                    children: [
                      const SizedBox(width: _timeGutterWidth),
                      Expanded(
                        child: SingleChildScrollView(
                          controller: _headerH,
                          scrollDirection: Axis.horizontal,
                          physics: const ClampingScrollPhysics(),
                          child: SizedBox(
                            width: totalDaysWidth,
                            child: Row(
                              children: [
                                for (final day in widget.days)
                                  SizedBox(
                                    width: dayWidth,
                                    child: _DayHeader(
                                      day: day,
                                      readerZone: widget.readerZone,
                                    ),
                                  ),
                              ],
                            ),
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
                const Divider(height: 1),
                Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    SizedBox(
                      width: _timeGutterWidth,
                      child: _TimeGutter(
                        startHour: widget.startHour,
                        endHour: widget.endHour,
                        hourHeight: widget.hourHeight,
                      ),
                    ),
                    Expanded(
                      child: SingleChildScrollView(
                        controller: _bodyH,
                        scrollDirection: Axis.horizontal,
                        physics: const ClampingScrollPhysics(),
                        child: SizedBox(
                          width: totalDaysWidth,
                          child: _TimelineGrid(
                            days: widget.days,
                            events: events ?? const [],
                            readerZone: widget.readerZone,
                            startHour: widget.startHour,
                            endHour: widget.endHour,
                            hourHeight: widget.hourHeight,
                            dayWidth: dayWidth,
                            backToDay: widget.backToDay,
                            backToWeek: widget.backToWeek,
                            onEmptySlotTap: widget.onEmptySlotTap,
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}

class _DayHeader extends StatelessWidget {
  const _DayHeader({required this.day, required this.readerZone});

  final DateTime day;
  final String readerZone;

  @override
  Widget build(BuildContext context) {
    final now = TZDateTime.now(zoneLocation(readerZone));
    final isToday =
        now.year == day.year && now.month == day.month && now.day == day.day;
    final theme = Theme.of(context);
    return InkWell(
      onTap: () => context.go(AppRoutes.eventDayUrlForDay(day)),
      child: Container(
        decoration: BoxDecoration(
          color: isToday ? TevenTheme.calendarTodayHighlight : null,
          border: const Border(
            left: BorderSide(color: TevenTheme.calendarGridline),
            bottom: BorderSide(color: TevenTheme.calendarGridline),
          ),
        ),
        padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Text(
              DateFormat.E().format(day),
              style: theme.textTheme.labelSmall?.copyWith(
                color: theme.colorScheme.outline,
                fontWeight: FontWeight.w600,
              ),
            ),
            Text(
              DateFormat.MMMd().format(day),
              style: theme.textTheme.bodySmall?.copyWith(
                fontWeight: isToday ? FontWeight.bold : FontWeight.w500,
                color: isToday
                    ? theme.colorScheme.primary
                    : theme.colorScheme.onSurface,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _TimeGutter extends StatelessWidget {
  const _TimeGutter({
    required this.startHour,
    required this.endHour,
    required this.hourHeight,
  });

  final int startHour;
  final int endHour;
  final double hourHeight;

  @override
  Widget build(BuildContext context) {
    final style = Theme.of(context).textTheme.labelSmall
        ?.copyWith(color: Theme.of(context).colorScheme.outline);
    final totalHeight = (endHour - startHour) * hourHeight;
    return SizedBox(
      height: totalHeight,
      child: Stack(
        children: [
          for (var hour = startHour; hour < endHour; hour++)
            Positioned(
              top: (hour - startHour) * hourHeight - 6,
              left: 0,
              right: 4,
              child: Text(
                DateFormat.j().format(DateTime(2000, 1, 1, hour)),
                textAlign: TextAlign.right,
                style: style,
              ),
            ),
        ],
      ),
    );
  }
}

class _TimelineGrid extends ConsumerWidget {
  const _TimelineGrid({
    required this.days,
    required this.events,
    required this.readerZone,
    required this.startHour,
    required this.endHour,
    required this.hourHeight,
    required this.dayWidth,
    this.backToDay,
    this.backToWeek,
    this.onEmptySlotTap,
  });

  final List<DateTime> days;
  final List<EventResponse> events;
  final String readerZone;
  final int startHour;
  final int endHour;
  final double hourHeight;
  final double dayWidth;
  final String? backToDay;
  final String? backToWeek;
  final void Function(DateTime day, TimeOfDay time)? onEmptySlotTap;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final userContext = ref.watch(userContextProvider);
    final currentUserId = userContext?.user.userId;
    final gate = ref.watch(permissionGateProvider);
    final canManageGlobal = gate.has(Permission.manageEventsGlobal);
    final canManageOrg = gate.has(Permission.manageEventsOrganization);
    final canAssignToEventsSelf = gate.has(Permission.assignToEventsSelf);
    final userOrgId = userContext?.user.organization.organizationId;

    final totalHeight = (endHour - startHour) * hourHeight;
    final byDay = <String, List<EventResponse>>{};
    for (final event in events) {
      final key = event.dateIn(readerZone);
      byDay.putIfAbsent(key, () => []).add(event);
    }

    final now = TZDateTime.now(zoneLocation(readerZone));
    final todayKey = formatLocalDate(DateTime(now.year, now.month, now.day));

    return SizedBox(
      height: totalHeight,
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          for (final day in days)
            SizedBox(
              width: dayWidth,
              height: totalHeight,
              child: _DayColumn(
                day: day,
                isToday: formatLocalDate(day) == todayKey,
                events: byDay[formatLocalDate(day)] ?? const [],
                readerZone: readerZone,
                startHour: startHour,
                endHour: endHour,
                hourHeight: hourHeight,
                totalHeight: totalHeight,
                dayWidth: dayWidth,
                currentUserId: currentUserId,
                canAssignToEventsSelf: canAssignToEventsSelf,
                canManageGlobal: canManageGlobal,
                canManageOrg: canManageOrg,
                userOrganizationId: userOrgId,
                now: now,
                backToDay: backToDay,
                backToWeek: backToWeek,
                onEmptySlotTap: onEmptySlotTap,
              ),
            ),
        ],
      ),
    );
  }
}

class _DayColumn extends ConsumerWidget {
  const _DayColumn({
    required this.day,
    required this.isToday,
    required this.events,
    required this.readerZone,
    required this.startHour,
    required this.endHour,
    required this.hourHeight,
    required this.totalHeight,
    required this.dayWidth,
    required this.currentUserId,
    required this.canAssignToEventsSelf,
    required this.canManageGlobal,
    required this.canManageOrg,
    required this.userOrganizationId,
    required this.now,
    this.backToDay,
    this.backToWeek,
    this.onEmptySlotTap,
  });

  final DateTime day;
  final bool isToday;
  final List<EventResponse> events;
  final String readerZone;
  final int startHour;
  final int endHour;
  final double hourHeight;
  final double totalHeight;
  final double dayWidth;
  final int? currentUserId;
  final bool canAssignToEventsSelf;
  final bool canManageGlobal;
  final bool canManageOrg;
  final int? userOrganizationId;
  final TZDateTime now;
  final String? backToDay;
  final String? backToWeek;
  final void Function(DateTime day, TimeOfDay time)? onEmptySlotTap;

  void _handleEmptyTap(TapUpDetails details) {
    final cb = onEmptySlotTap;
    if (cb == null) return;
    final localY = details.localPosition.dy.clamp(0.0, totalHeight - 0.001);
    final totalMinutes = startHour * 60 + ((localY / hourHeight) * 60).floor();
    // Snap to half-hour increments based on vertical position.
    final snapped = (totalMinutes ~/ 30) * 30;
    final maxStart = (endHour - 1) * 60 + 30;
    final clamped = snapped.clamp(startHour * 60, maxStart);
    final hour = (clamped ~/ 60).clamp(0, 23);
    final minute = clamped % 60;
    cb(
      DateTime(day.year, day.month, day.day),
      TimeOfDay(hour: hour, minute: minute),
    );
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final laidOut = _layoutEvents(events);
    final showNow = isToday && now.hour >= startHour && now.hour < endHour + 1;
    final nowTop = ((now.hour - startHour) * 60 + now.minute) / 60 * hourHeight;

    return Container(
      decoration: BoxDecoration(
        color: isToday
            ? TevenTheme.calendarTodayHighlight.withValues(alpha: 0.35)
            : null,
        border: const Border(
          left: BorderSide(color: TevenTheme.calendarGridline),
          bottom: BorderSide(color: TevenTheme.calendarGridline),
        ),
      ),
      child: Stack(
        children: [
          Positioned.fill(
            child: GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTapUp: onEmptySlotTap == null ? null : _handleEmptyTap,
              child: const SizedBox.expand(),
            ),
          ),
          // Hour grid lines.
          for (var hour = startHour; hour < endHour; hour++)
            Positioned(
              top: (hour - startHour) * hourHeight,
              left: 0,
              right: 0,
              height: hourHeight,
              child: IgnorePointer(
                child: Container(
                  decoration: const BoxDecoration(
                    border: Border(
                      top: BorderSide(color: TevenTheme.calendarGridline),
                    ),
                  ),
                ),
              ),
            ),
          for (final entry in laidOut)
            _PositionedEvent(
              entry: entry,
              hourHeight: hourHeight,
              startHour: startHour,
              totalHeight: totalHeight,
              dayWidth: dayWidth,
              readerZone: readerZone,
              currentUserId: currentUserId,
              canAssignToEventsSelf: canAssignToEventsSelf,
              canManageGlobal: canManageGlobal,
              canManageOrg: canManageOrg,
              userOrganizationId: userOrganizationId,
              backToDay: backToDay,
              backToWeek: backToWeek,
            ),
          if (showNow)
            Positioned(
              top: nowTop.clamp(0.0, totalHeight),
              left: 0,
              right: 0,
              child: const IgnorePointer(
                child: Row(
                  children: [
                    SizedBox(
                      width: 6,
                      height: 6,
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          color: Colors.red,
                          shape: BoxShape.circle,
                        ),
                      ),
                    ),
                    Expanded(
                      child: Divider(
                        height: 1,
                        thickness: 1,
                        color: Colors.red,
                      ),
                    ),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }

  List<_LaidOutEvent> _layoutEvents(List<EventResponse> source) {
    final items = [...source];
    items.sort((a, b) {
      final sa = a.wallClockIn(readerZone);
      final sb = b.wallClockIn(readerZone);
      final cmp = sa.compareTo(sb);
      if (cmp != 0) return cmp;
      return b.durationMinutes.compareTo(a.durationMinutes);
    });

    final placed = <_LaidOutEvent>[];
    final columnEnds =
        <double>[]; // end minute offset from day start in minutes

    for (final event in items) {
      final start = event.wallClockIn(readerZone);
      final startMinutes = start.hour * 60 + start.minute;
      final duration = event.durationMinutes <= 0 ? 30 : event.durationMinutes;
      final endMinutes = startMinutes + duration;

      var col = 0;
      while (col < columnEnds.length &&
          columnEnds[col] > startMinutes.toDouble()) {
        col++;
      }
      if (col == columnEnds.length) {
        columnEnds.add(endMinutes.toDouble());
      } else {
        columnEnds[col] = endMinutes.toDouble();
      }
      placed.add(
        _LaidOutEvent(
          event: event,
          column: col,
          startMinutes: startMinutes,
          endMinutes: endMinutes,
        ),
      );
    }

    return _assignTotalColumns(placed);
  }

  List<_LaidOutEvent> _assignTotalColumns(List<_LaidOutEvent> items) {
    if (items.isEmpty) return items;
    // For each event, find how many columns overlap with it.
    final result = <_LaidOutEvent>[];
    for (final item in items) {
      var maxCol = item.column;
      for (final other in items) {
        if (_overlaps(
          item.startMinutes,
          item.endMinutes,
          other.startMinutes,
          other.endMinutes,
        )) {
          if (other.column > maxCol) maxCol = other.column;
        }
      }
      result.add(item.copyWith(totalColumns: maxCol + 1));
    }
    // Second pass: expand totalColumns within connected overlap groups.
    return _normalizeGroups(result);
  }

  bool _overlaps(int aStart, int aEnd, int bStart, int bEnd) {
    return aStart < bEnd && bStart < aEnd;
  }

  List<_LaidOutEvent> _normalizeGroups(List<_LaidOutEvent> items) {
    final n = items.length;
    final total = List<int>.generate(n, (i) => items[i].totalColumns);
    bool changed = true;
    while (changed) {
      changed = false;
      for (var i = 0; i < n; i++) {
        for (var j = i + 1; j < n; j++) {
          if (_overlaps(
            items[i].startMinutes,
            items[i].endMinutes,
            items[j].startMinutes,
            items[j].endMinutes,
          )) {
            final m = total[i] > total[j] ? total[i] : total[j];
            if (total[i] != m || total[j] != m) {
              total[i] = m;
              total[j] = m;
              changed = true;
            }
          }
        }
      }
    }
    return [
      for (var i = 0; i < n; i++) items[i].copyWith(totalColumns: total[i]),
    ];
  }
}

class _LaidOutEvent {
  const _LaidOutEvent({
    required this.event,
    required this.column,
    required this.startMinutes,
    required this.endMinutes,
    this.totalColumns = 1,
  });

  final EventResponse event;
  final int column;
  final int startMinutes;
  final int endMinutes;
  final int totalColumns;

  _LaidOutEvent copyWith({int? totalColumns}) => _LaidOutEvent(
    event: event,
    column: column,
    startMinutes: startMinutes,
    endMinutes: endMinutes,
    totalColumns: totalColumns ?? this.totalColumns,
  );
}

class _PositionedEvent extends StatelessWidget {
  const _PositionedEvent({
    required this.entry,
    required this.hourHeight,
    required this.startHour,
    required this.totalHeight,
    required this.dayWidth,
    required this.readerZone,
    required this.currentUserId,
    required this.canAssignToEventsSelf,
    required this.canManageGlobal,
    required this.canManageOrg,
    required this.userOrganizationId,
    this.backToDay,
    this.backToWeek,
  });

  final _LaidOutEvent entry;
  final double hourHeight;
  final int startHour;
  final double totalHeight;
  final double dayWidth;
  final String readerZone;
  final int? currentUserId;
  final bool canAssignToEventsSelf;
  final bool canManageGlobal;
  final bool canManageOrg;
  final int? userOrganizationId;
  final String? backToDay;
  final String? backToWeek;

  @override
  Widget build(BuildContext context) {
    final startMinuteOfDay = startHour * 60;
    final endMinuteOfDay =
        startMinuteOfDay + ((totalHeight / hourHeight) * 60).round();
    final displayStart = entry.startMinutes.clamp(
      startMinuteOfDay,
      endMinuteOfDay,
    );
    final displayEnd = entry.endMinutes.clamp(startMinuteOfDay, endMinuteOfDay);
    if (displayEnd <= displayStart) return const SizedBox.shrink();

    final top = ((displayStart - startMinuteOfDay) / 60) * hourHeight;
    final height = (((displayEnd - displayStart) / 60) * hourHeight).clamp(
      22.0,
      totalHeight - top,
    );
    final totalCols = entry.totalColumns.clamp(1, 4);
    final colWidth = (dayWidth - 4) / totalCols;
    final left = 2 + (entry.column * colWidth);

    final event = entry.event;
    final myRsvp = currentUserId == null
        ? null
        : event.rsvps.where((r) => r.userId == currentUserId).firstOrNull;
    final myAvailability = myRsvp?.availability;
    final isPast = event.hasEnded;
    final acceptedCount = event.rsvps
        .where((r) => r.availability == RsvpAvailability.accepted)
        .length;
    final needsStaffing =
        event.numberOfStaffNeeded > 0 &&
        acceptedCount < event.numberOfStaffNeeded;
    final sameOrg =
        userOrganizationId != null &&
        event.organization.organizationId == userOrganizationId;
    final canManage = canManageGlobal || (canManageOrg && sameOrg);
    final hasRsvpRow = myRsvp != null;
    final canRsvpTo =
        !event.isRsvpClosed &&
        canAssignToEventsSelf &&
        sameOrg &&
        (event.openInvitation || hasRsvpRow || canManage);

    final visual = _visualFor(
      isPast: isPast,
      availability: myAvailability,
      needsStaffing: needsStaffing,
      canRsvpTo: canRsvpTo,
    );

    final time = event.timeIn(readerZone);
    final label = '${event.title} $time';

    return Positioned(
      top: top + 1,
      height: (height - 2).clamp(20.0, totalHeight),
      left: left,
      width: colWidth - 2,
      child: Tooltip(
        message: label,
        child: Material(
          color: visual.color,
          borderRadius: BorderRadius.circular(4),
          child: InkWell(
            borderRadius: BorderRadius.circular(4),
            onTap: () => context.go(
              AppRoutes.eventDetailsPath(
                event.eventId,
                backToDay: backToDay,
                backToWeek: backToWeek,
              ),
            ),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 2),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      if (visual.icon != null) ...[
                        Icon(visual.icon, size: 11, color: Colors.white),
                        const SizedBox(width: 2),
                      ],
                      Expanded(
                        child: Text(
                          event.title,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            color: Colors.white,
                            fontSize: 11,
                            fontWeight: FontWeight.w600,
                            height: 1.2,
                          ),
                        ),
                      ),
                    ],
                  ),
                  if (height > 34)
                    Text(
                      time,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: Colors.white,
                        fontSize: 10,
                        height: 1.2,
                      ),
                    ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _EventVisual {
  const _EventVisual({required this.color, required this.icon});
  final Color color;
  final IconData? icon;
}

_EventVisual _visualFor({
  required bool isPast,
  required String? availability,
  required bool needsStaffing,
  required bool canRsvpTo,
}) {
  final base = switch (availability) {
    RsvpAvailability.accepted => const _EventVisual(
      color: TevenTheme.calendarSignedUp,
      icon: Icons.check_circle,
    ),
    RsvpAvailability.tentative => const _EventVisual(
      color: TevenTheme.calendarTentative,
      icon: Icons.help,
    ),
    RsvpAvailability.declined => const _EventVisual(
      color: TevenTheme.calendarMuted,
      icon: Icons.cancel,
    ),
    RsvpAvailability.needsAction when needsStaffing && canRsvpTo =>
      const _EventVisual(
        color: TevenTheme.calendarNeedsStaffing,
        icon: Icons.priority_high,
      ),
    RsvpAvailability.needsAction => const _EventVisual(
      color: TevenTheme.calendarNeedsResponse,
      icon: Icons.mail_outline,
    ),
    _ when needsStaffing && canRsvpTo => const _EventVisual(
      color: TevenTheme.calendarNeedsStaffing,
      icon: Icons.priority_high,
    ),
    _ when canRsvpTo => const _EventVisual(
      color: TevenTheme.calendarNeedsResponse,
      icon: Icons.mail_outline,
    ),
    _ => const _EventVisual(color: TevenTheme.calendarMuted, icon: null),
  };
  if (!isPast) return base;
  return _EventVisual(
    color: Color.lerp(base.color, TevenTheme.calendarPastBlend, 0.45)!,
    icon: base.icon,
  );
}
