import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';

import '../core/util/local_date.dart';
import '../routing/app_router.dart';

enum EventCalendarView { month, week, day, list }

extension EventCalendarViewRange on EventCalendarView {
  int get dayCount => switch (this) {
    EventCalendarView.month => 0, // month uses calendar month, not fixed days
    EventCalendarView.week => 7,
    EventCalendarView.day => 1,
    EventCalendarView.list => 14,
  };

  String get label => switch (this) {
    EventCalendarView.month => 'Month',
    EventCalendarView.week => 'Week',
    EventCalendarView.day => 'Day',
    EventCalendarView.list => 'List',
  };
}

/// Shared Month/Week/Day/List switcher for event screens.
class EventViewSwitcher extends StatelessWidget {
  const EventViewSwitcher({
    super.key,
    required this.current,
    required this.anchorDay,
  });

  final EventCalendarView current;
  final DateTime anchorDay;

  @override
  Widget build(BuildContext context) {
    return SegmentedButton<EventCalendarView>(
      showSelectedIcon: false,
      segments: [
        for (final view in EventCalendarView.values)
          ButtonSegment(value: view, label: Text(view.label)),
      ],
      selected: {current},
      onSelectionChanged: (selection) {
        final selected = selection.first;
        if (selected == current) return;
        context.go(_pathFor(selected, anchorDay));
      },
    );
  }

  static String _pathFor(EventCalendarView view, DateTime anchorDay) {
    final day = DateTime(anchorDay.year, anchorDay.month, anchorDay.day);
    switch (view) {
      case EventCalendarView.month:
        return AppRoutes.events;
      case EventCalendarView.week:
        return AppRoutes.eventWeekUrlForDay(day);
      case EventCalendarView.day:
        return AppRoutes.eventDayUrlForDay(day);
      case EventCalendarView.list:
        final start = formatLocalDate(day);
        final end = formatLocalDate(
          DateTime(day.year, day.month, day.day + 13),
        );
        return AppRoutes.eventListPath(startDate: start, endDate: end);
    }
  }
}
