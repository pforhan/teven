import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart' show DateFormat;

import 'debounced_search_field.dart';
import 'event_view_switcher.dart';

/// Common date navigation + view switcher (+ optional search) for event screens.
class EventCalendarControls extends StatefulWidget {
  const EventCalendarControls({
    super.key,
    required this.view,
    required this.anchorDay,
    required this.onDateChanged,
    this.today,
    this.onSearchChanged,
    this.searchHint = 'Search events...',
  });

  final EventCalendarView view;
  final DateTime anchorDay;
  final ValueChanged<DateTime> onDateChanged;

  /// "Today" target; defaults to device-local today.
  final DateTime? today;
  final ValueChanged<String>? onSearchChanged;
  final String searchHint;

  @override
  State<EventCalendarControls> createState() => _EventCalendarControlsState();
}

class _EventCalendarControlsState extends State<EventCalendarControls> {
  bool _searchExpanded = false;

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
              tooltip: _previousTooltip,
              onPressed: () =>
                  widget.onDateChanged(_step(widget.anchorDay, -1)),
              icon: const Icon(Icons.chevron_left),
              visualDensity: VisualDensity.compact,
            ),
            ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 170),
              child: InkWell(
                borderRadius: BorderRadius.circular(6),
                onTap: () => _pickDate(context),
                child: Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 4,
                    vertical: 6,
                  ),
                  child: Text(
                    _label(widget.anchorDay),
                    style: Theme.of(context).textTheme.titleMedium,
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
              ),
            ),
            IconButton(
              tooltip: _nextTooltip,
              onPressed: () => widget.onDateChanged(_step(widget.anchorDay, 1)),
              icon: const Icon(Icons.chevron_right),
              visualDensity: VisualDensity.compact,
            ),
            TextButton(
              onPressed: () => widget.onDateChanged(_today()),
              style: TextButton.styleFrom(visualDensity: VisualDensity.compact),
              child: const Text('Today'),
            ),
          ],
        ),
        EventViewSwitcher(
          current: widget.view,
          anchorDay: widget.anchorDay,
          today: widget.today,
        ),
        if (widget.onSearchChanged != null) _buildSearch(context),
      ],
    );
  }

  Widget _buildSearch(BuildContext context) {
    if (!_searchExpanded) {
      return IconButton(
        tooltip: 'Search',
        onPressed: () => setState(() => _searchExpanded = true),
        icon: const Icon(Icons.search),
      );
    }
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        DebouncedSearchField(
          hintText: widget.searchHint,
          onChanged: widget.onSearchChanged!,
        ),
        IconButton(
          tooltip: 'Close search',
          onPressed: () {
            setState(() => _searchExpanded = false);
            widget.onSearchChanged!('');
          },
          icon: const Icon(Icons.close),
        ),
      ],
    );
  }

  String get _previousTooltip => switch (widget.view) {
    EventCalendarView.month => 'Previous month',
    EventCalendarView.week => 'Previous 7 days',
    EventCalendarView.day => 'Previous day',
    EventCalendarView.list => 'Previous 14 days',
  };

  String get _nextTooltip => switch (widget.view) {
    EventCalendarView.month => 'Next month',
    EventCalendarView.week => 'Next 7 days',
    EventCalendarView.day => 'Next day',
    EventCalendarView.list => 'Next 14 days',
  };

  DateTime _today() {
    final t = widget.today ?? DateTime.now();
    return DateTime(t.year, t.month, t.day);
  }

  DateTime _step(DateTime date, int direction) {
    final d = DateTime(date.year, date.month, date.day);
    switch (widget.view) {
      case EventCalendarView.month:
        return DateTime(d.year, d.month + direction, 1);
      case EventCalendarView.week:
        return DateTime(d.year, d.month, d.day + (7 * direction));
      case EventCalendarView.day:
        return DateTime(d.year, d.month, d.day + direction);
      case EventCalendarView.list:
        return DateTime(d.year, d.month, d.day + (14 * direction));
    }
  }

  String _label(DateTime date) {
    final d = DateTime(date.year, date.month, date.day);
    switch (widget.view) {
      case EventCalendarView.month:
        return DateFormat.yMMMM().format(d);
      case EventCalendarView.week:
        return _rangeLabel(d, 6);
      case EventCalendarView.day:
        return DateFormat('EEE, MMM d, y').format(d);
      case EventCalendarView.list:
        return _rangeLabel(d, 13);
    }
  }

  String _rangeLabel(DateTime start, int daysAfter) {
    final end = DateTime(start.year, start.month, start.day + daysAfter);
    final startFmt = DateFormat.MMMd().format(start);
    final sameMonth = start.month == end.month && start.year == end.year;
    if (sameMonth) {
      return '$startFmt – ${DateFormat.d().format(end)}, ${DateFormat.y().format(end)}';
    }
    final endFmt = DateFormat.MMMd().format(end);
    final startYear = start.year == end.year
        ? ''
        : ', ${DateFormat.y().format(start)}';
    return '$startFmt$startYear – $endFmt, ${DateFormat.y().format(end)}';
  }

  Future<void> _pickDate(BuildContext context) async {
    final initial = DateTime(
      widget.anchorDay.year,
      widget.anchorDay.month,
      widget.anchorDay.day,
    );
    if (widget.view == EventCalendarView.month) {
      final picked = await showDialog<DateTime>(
        context: context,
        builder: (dialogContext) => _MonthPickerDialog(initialMonth: initial),
      );
      if (picked != null) widget.onDateChanged(picked);
      return;
    }
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: DateTime(2000, 1, 1),
      lastDate: DateTime(2100, 12, 31),
    );
    if (picked != null) {
      widget.onDateChanged(DateTime(picked.year, picked.month, picked.day));
    }
  }
}

class _MonthPickerDialog extends StatefulWidget {
  const _MonthPickerDialog({required this.initialMonth});
  final DateTime initialMonth;

  @override
  State<_MonthPickerDialog> createState() => _MonthPickerDialogState();
}

class _MonthPickerDialogState extends State<_MonthPickerDialog> {
  late int _year = widget.initialMonth.year;
  late final int _month = widget.initialMonth.month;

  @override
  Widget build(BuildContext context) {
    return SimpleDialog(
      title: Row(
        children: [
          IconButton(
            tooltip: 'Previous year',
            onPressed: () => setState(() => _year -= 1),
            icon: const Icon(Icons.chevron_left),
          ),
          Expanded(
            child: Center(
              child: Text(
                '$_year',
                style: Theme.of(context).textTheme.titleLarge,
              ),
            ),
          ),
          IconButton(
            tooltip: 'Next year',
            onPressed: () => setState(() => _year += 1),
            icon: const Icon(Icons.chevron_right),
          ),
        ],
      ),
      children: [
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16),
          child: SizedBox(
            width: 320,
            child: GridView.count(
              crossAxisCount: 4,
              shrinkWrap: true,
              physics: const NeverScrollableScrollPhysics(),
              mainAxisSpacing: 8,
              crossAxisSpacing: 8,
              childAspectRatio: 1.8,
              children: [
                for (var m = 1; m <= 12; m++)
                  OutlinedButton(
                    style: OutlinedButton.styleFrom(
                      padding: const EdgeInsets.symmetric(horizontal: 4),
                      backgroundColor: m == _month
                          ? Theme.of(context).colorScheme.primaryContainer
                          : null,
                      foregroundColor: m == _month
                          ? Theme.of(context).colorScheme.onPrimaryContainer
                          : null,
                    ),
                    onPressed: () =>
                        Navigator.of(context).pop(DateTime(_year, m, 1)),
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(
                        DateFormat.MMM().format(DateTime(_year, m)),
                        maxLines: 1,
                        softWrap: false,
                      ),
                    ),
                  ),
              ],
            ),
          ),
        ),
        const SizedBox(height: 8),
      ],
    );
  }
}
