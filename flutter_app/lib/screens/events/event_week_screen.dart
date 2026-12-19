import 'dart:async' show unawaited;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:timezone/timezone.dart' show TZDateTime;

import '../../core/api/api_exception.dart';
import '../../core/services/list_query.dart';
import '../../core/theme/teven_theme.dart';
import '../../core/util/local_date.dart';
import '../../models/event.dart';
import '../../models/permissions.dart';
import '../../providers/auth_controller.dart';
import '../../providers/effective_organization_scope.dart';
import '../../providers/event_list.dart';
import '../../providers/time_zone_controller.dart';
import '../../routing/app_router.dart';
import '../../widgets/create_event_button.dart';
import '../../widgets/debounced_search_field.dart';
import '../../widgets/error_display.dart';
import '../../widgets/list_screen_header.dart';
import '../../widgets/rsvp_widget.dart';

/// A 7-day week calendar with events placed proportionally to their time of day.
///
/// The wide layout shows the next 7 days starting from the anchor date. Narrow
/// layouts show ~2.5 day columns at a time so the horizontal scroll is
/// discoverable, with the remaining days reachable by scrolling.
///
/// This is a hand-built grid (the month calendar uses `table_calendar`, which
/// has no hourly week view). It keeps the same graphic language as the month
/// grid: day headers, gridlines, today's highlight, and the same event
/// color/icon treatment.
class EventWeekScreen extends ConsumerStatefulWidget {
  const EventWeekScreen({super.key, required this.date});

  /// Anchor day as `yyyy-MM-dd`; the visible range starts here.
  final String date;

  @override
  ConsumerState<EventWeekScreen> createState() => _EventWeekScreenState();
}

enum _WeekRangeMode { business, allDay, auto }

class _EventWeekScreenState extends ConsumerState<EventWeekScreen> {
  late DateTime _anchorDay;
  bool _anchorSyncedToReaderZone = false;
  String _searchTerm = '';
  _WeekRangeMode _rangeMode = _WeekRangeMode.auto;
  double _hourHeight = 56;

  static const int _days = 7;
  static const int _businessStartHour = 8;
  static const int _businessEndHour = 18;
  static const double _minHourHeight = 36;
  static const double _maxHourHeight = 96;
  static const double _timeGutterWidth = 52;
  static const double _headerHeight = 44;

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

  (int, int) _resolveRange(List<EventResponse> events, String readerZone) {
    switch (_rangeMode) {
      case _WeekRangeMode.business:
        return (_businessStartHour, _businessEndHour);
      case _WeekRangeMode.allDay:
        return (0, 24);
      case _WeekRangeMode.auto:
        if (events.isEmpty) {
          return (_businessStartHour, _businessEndHour);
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
        // Keep at least a reasonable window.
        if (endHour - startHour < 8) {
          endHour = (startHour + 8).clamp(endHour, 24);
          if (endHour - startHour < 8) {
            startHour = (endHour - 8).clamp(0, startHour);
          }
        }
        return (startHour, endHour);
    }
  }

  void _goToAnchor(DateTime day) {
    context.go(AppRoutes.eventWeekUrlForDay(_dayOnly(day)));
  }

  Future<void> _pickRangeMode() async {
    final selected = await showDialog<_WeekRangeMode>(
      context: context,
      builder: (dialogContext) => SimpleDialog(
        title: const Text('Time range'),
        children: [
          for (final mode in _WeekRangeMode.values)
            SimpleDialogOption(
              onPressed: () => Navigator.of(dialogContext).pop(mode),
              child: ListTile(
                contentPadding: EdgeInsets.zero,
                leading: Icon(
                  _rangeMode == mode
                      ? Icons.radio_button_checked
                      : Icons.radio_button_unchecked,
                ),
                title: Text(_rangeModeLabel(mode)),
                subtitle: Text(_rangeModeDescription(mode)),
              ),
            ),
        ],
      ),
    );
    if (selected == null || !mounted) return;
    setState(() => _rangeMode = selected);
  }

  String _rangeModeLabel(_WeekRangeMode mode) => switch (mode) {
    _WeekRangeMode.auto => 'Auto',
    _WeekRangeMode.business => 'Business hours',
    _WeekRangeMode.allDay => 'All day',
  };

  String _rangeModeDescription(_WeekRangeMode mode) => switch (mode) {
    _WeekRangeMode.auto => 'Fit the visible events',
    _WeekRangeMode.business => '8:00 AM – 6:00 PM',
    _WeekRangeMode.allDay => '12:00 AM – 11:59 PM',
  };

  @override
  Widget build(BuildContext context) {
    final organizationId = ref.watch(queryOrganizationIdProvider);
    final tz = ref.watch(timeZoneControllerProvider);
    final readerZone = tz.value?.effectiveZone ?? 'UTC';

    if (!_anchorSyncedToReaderZone &&
        tz.hasValue &&
        widget.date == formatLocalDate(_dayOnly(DateTime.now()))) {
      // Only auto-sync when opened on "today" default so explicit links stay stable.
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

    final days = _visibleDays;
    final rangeLabel = _rangeLabel(days);
    final items = events.value ?? const <EventResponse>[];
    final (startHour, endHour) = _resolveRange(items, readerZone);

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
            const RsvpWidget(),
            const SizedBox(height: 16),
            _WeekToolbar(
              rangeLabel: rangeLabel,
              onSearch: (v) => setState(() => _searchTerm = v),
              onPrevious: () => _goToAnchor(
                DateTime(_anchorDay.year, _anchorDay.month, _anchorDay.day - 7),
              ),
              onNext: () => _goToAnchor(
                DateTime(_anchorDay.year, _anchorDay.month, _anchorDay.day + 7),
              ),
              onToday: () {
                final now = TZDateTime.now(zoneLocation(readerZone));
                _goToAnchor(now);
              },
              onMonthView: () => context.go(AppRoutes.events),
            ),
            const SizedBox(height: 12),
            _WeekBody(
              state: events,
              days: days,
              readerZone: readerZone,
              startHour: startHour,
              endHour: endHour,
              hourHeight: _hourHeight,
              timeGutterWidth: _timeGutterWidth,
              headerHeight: _headerHeight,
              backToWeek: formatLocalDate(_anchorDay),
            ),
          ],
        ),
      ),
      floatingActionButton: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          FloatingActionButton.small(
            heroTag: 'week-zoom-in',
            tooltip: 'Zoom in',
            onPressed: _hourHeight >= _maxHourHeight
                ? null
                : () => setState(() {
                    _hourHeight = (_hourHeight + 8).clamp(
                      _minHourHeight,
                      _maxHourHeight,
                    );
                  }),
            child: const Icon(Icons.add),
          ),
          const SizedBox(height: 8),
          FloatingActionButton.small(
            heroTag: 'week-zoom-out',
            tooltip: 'Zoom out',
            onPressed: _hourHeight <= _minHourHeight
                ? null
                : () => setState(() {
                    _hourHeight = (_hourHeight - 8).clamp(
                      _minHourHeight,
                      _maxHourHeight,
                    );
                  }),
            child: const Icon(Icons.remove),
          ),
          const SizedBox(height: 8),
          FloatingActionButton.small(
            heroTag: 'week-range',
            tooltip: 'Time range',
            onPressed: _pickRangeMode,
            child: const Icon(Icons.schedule),
          ),
        ],
      ),
    );
  }

  String _rangeLabel(List<DateTime> days) {
    final first = days.first;
    final last = days.last;
    final sameMonth = first.month == last.month && first.year == last.year;
    final start = DateFormat.MMMd().format(first);
    if (sameMonth) {
      return '$start – ${DateFormat.d().format(last)}, ${DateFormat.y().format(last)}';
    }
    final end = DateFormat.MMMd().format(last);
    final year = first.year == last.year
        ? ''
        : ', ${DateFormat.y().format(first)}';
    return '$start$year – $end, ${DateFormat.y().format(last)}';
  }
}

class _WeekToolbar extends StatelessWidget {
  const _WeekToolbar({
    required this.rangeLabel,
    required this.onSearch,
    required this.onPrevious,
    required this.onNext,
    required this.onToday,
    required this.onMonthView,
  });

  final String rangeLabel;
  final ValueChanged<String> onSearch;
  final VoidCallback onPrevious;
  final VoidCallback onNext;
  final VoidCallback onToday;
  final VoidCallback onMonthView;

  @override
  Widget build(BuildContext context) {
    return Wrap(
      spacing: 12,
      runSpacing: 12,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            IconButton(
              tooltip: 'Previous 7 days',
              onPressed: onPrevious,
              icon: const Icon(Icons.chevron_left),
              visualDensity: VisualDensity.compact,
            ),
            ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 180),
              child: Text(
                rangeLabel,
                style: Theme.of(context).textTheme.titleMedium,
                overflow: TextOverflow.ellipsis,
              ),
            ),
            IconButton(
              tooltip: 'Next 7 days',
              onPressed: onNext,
              icon: const Icon(Icons.chevron_right),
              visualDensity: VisualDensity.compact,
            ),
            TextButton(
              onPressed: onToday,
              style: TextButton.styleFrom(visualDensity: VisualDensity.compact),
              child: const Text('Today'),
            ),
          ],
        ),
        DebouncedSearchField(hintText: 'Search events...', onChanged: onSearch),
        OutlinedButton.icon(
          onPressed: onMonthView,
          icon: const Icon(Icons.calendar_view_month_outlined),
          label: const Text('Month view'),
        ),
        OutlinedButton.icon(
          onPressed: () => context.go(AppRoutes.eventList),
          icon: const Icon(Icons.list),
          label: const Text('Event list'),
        ),
      ],
    );
  }
}

class _WeekBody extends ConsumerStatefulWidget {
  const _WeekBody({
    required this.state,
    required this.days,
    required this.readerZone,
    required this.startHour,
    required this.endHour,
    required this.hourHeight,
    required this.timeGutterWidth,
    required this.headerHeight,
    required this.backToWeek,
  });

  final AsyncValue<List<EventResponse>> state;
  final List<DateTime> days;
  final String readerZone;
  final int startHour;
  final int endHour;
  final double hourHeight;
  final double timeGutterWidth;
  final double headerHeight;
  final String backToWeek;

  @override
  ConsumerState<_WeekBody> createState() => _WeekBodyState();
}

class _WeekBodyState extends ConsumerState<_WeekBody> {
  final ScrollController _headerH = ScrollController();
  final ScrollController _bodyH = ScrollController();
  bool _syncingH = false;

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
            final daysArea = (constraints.maxWidth - widget.timeGutterWidth)
                .clamp(0.0, double.infinity);
            // Show 7 days when there's room (~110px each); otherwise 2.5 days.
            final visibleDays = daysArea >= 7 * 110 ? 7.0 : 2.5;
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
                  height: widget.headerHeight,
                  child: Row(
                    children: [
                      SizedBox(width: widget.timeGutterWidth),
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
                                    child: _WeekDayHeader(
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
                      width: widget.timeGutterWidth,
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
                          child: _WeekGrid(
                            days: widget.days,
                            events: events ?? const [],
                            readerZone: widget.readerZone,
                            startHour: widget.startHour,
                            endHour: widget.endHour,
                            hourHeight: widget.hourHeight,
                            dayWidth: dayWidth,
                            backToWeek: widget.backToWeek,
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

class _WeekDayHeader extends StatelessWidget {
  const _WeekDayHeader({required this.day, required this.readerZone});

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
                _formatHour(hour),
                textAlign: TextAlign.right,
                style: style,
              ),
            ),
        ],
      ),
    );
  }

  String _formatHour(int hour) {
    final dt = DateTime(2000, 1, 1, hour);
    return DateFormat.j().format(dt);
  }
}

class _WeekGrid extends ConsumerWidget {
  const _WeekGrid({
    required this.days,
    required this.events,
    required this.readerZone,
    required this.startHour,
    required this.endHour,
    required this.hourHeight,
    required this.dayWidth,
    required this.backToWeek,
  });

  final List<DateTime> days;
  final List<EventResponse> events;
  final String readerZone;
  final int startHour;
  final int endHour;
  final double hourHeight;
  final double dayWidth;
  final String backToWeek;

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
                backToWeek: backToWeek,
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
    required this.backToWeek,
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
  final String backToWeek;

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
          // Hour grid lines and tap targets for creating an event.
          for (var hour = startHour; hour < endHour; hour++)
            Positioned(
              top: (hour - startHour) * hourHeight,
              left: 0,
              right: 0,
              height: hourHeight,
              child: GestureDetector(
                behavior: HitTestBehavior.translucent,
                onTap: () => unawaited(
                  CreateEventButton.createForDay(context, ref, day),
                ),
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
            _PositionedWeekEvent(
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

class _PositionedWeekEvent extends StatelessWidget {
  const _PositionedWeekEvent({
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
    required this.backToWeek,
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
  final String backToWeek;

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

    final visual = _weekVisualFor(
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
              AppRoutes.eventDetailsPath(event.eventId, backToWeek: backToWeek),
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

class _WeekEventVisual {
  const _WeekEventVisual({required this.color, required this.icon});
  final Color color;
  final IconData? icon;
}

_WeekEventVisual _weekVisualFor({
  required bool isPast,
  required String? availability,
  required bool needsStaffing,
  required bool canRsvpTo,
}) {
  final base = switch (availability) {
    RsvpAvailability.accepted => const _WeekEventVisual(
      color: TevenTheme.calendarSignedUp,
      icon: Icons.check_circle,
    ),
    RsvpAvailability.tentative => const _WeekEventVisual(
      color: TevenTheme.calendarTentative,
      icon: Icons.help,
    ),
    RsvpAvailability.declined => const _WeekEventVisual(
      color: TevenTheme.calendarMuted,
      icon: Icons.cancel,
    ),
    RsvpAvailability.needsAction when needsStaffing && canRsvpTo =>
      const _WeekEventVisual(
        color: TevenTheme.calendarNeedsStaffing,
        icon: Icons.priority_high,
      ),
    RsvpAvailability.needsAction => const _WeekEventVisual(
      color: TevenTheme.calendarNeedsResponse,
      icon: Icons.mail_outline,
    ),
    _ when needsStaffing && canRsvpTo => const _WeekEventVisual(
      color: TevenTheme.calendarNeedsStaffing,
      icon: Icons.priority_high,
    ),
    _ when canRsvpTo => const _WeekEventVisual(
      color: TevenTheme.calendarNeedsResponse,
      icon: Icons.mail_outline,
    ),
    _ => const _WeekEventVisual(color: TevenTheme.calendarMuted, icon: null),
  };
  if (!isPast) return base;
  return _WeekEventVisual(
    color: Color.lerp(base.color, TevenTheme.calendarPastBlend, 0.45)!,
    icon: base.icon,
  );
}
