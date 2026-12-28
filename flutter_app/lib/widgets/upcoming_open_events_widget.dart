import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:timezone/timezone.dart' show TZDateTime;

import '../core/api/api_exception.dart';
import '../core/services/list_query.dart';
import '../core/util/local_date.dart';
import '../models/event.dart';
import '../models/permissions.dart';
import '../providers/auth_controller.dart';
import '../providers/event_details.dart';
import '../providers/event_list.dart';
import '../providers/service_providers.dart';
import '../providers/time_zone_controller.dart';
import 'error_display.dart';
import 'rsvp_widget.dart';

/// How many calendar days the upcoming-open-events section covers.
///
/// Fourteen days *inclusive* of today, so the window ends on day 13, matching
/// the event list's default two-week range (`today..today+13`).
const int kUpcomingOpenEventsDays = 14;

/// Today's local date in [readerZone].
DateTime readerTodayIn(String readerZone) {
  final now = TZDateTime.now(zoneLocation(readerZone));
  return DateTime(now.year, now.month, now.day);
}

/// The query for open-invitation events in the next two weeks.
///
/// Scoped to the signed-in user's own organization: open invitation means
/// same-organization staff may join, so events in another organization are not
/// actionable here.
ListQuery upcomingOpenEventsQuery({
  required int organizationId,
  required String readerZone,
  required DateTime today,
}) => ListQuery(
  limit: kCalendarEventLimit,
  startDate: formatLocalDate(today),
  endDate: formatLocalDate(
    DateTime(today.year, today.month, today.day + kUpcomingOpenEventsDays - 1),
  ),
  organizationId: organizationId,
  timezone: readerZone,
  sortBy: 'startsAt',
  sortOrder: SortOrder.asc,
);

/// The events that belong in the upcoming-open-events section.
///
/// An event is included when it is open to anyone in the organization, falls
/// within the next two weeks in the reader's zone, has not ended, and the user
/// has not already answered it. The last condition keeps the two event sections
/// complementary: an organizer-invited pending request lives in the pending
/// card, and a responded event is no longer open for this reader.
///
/// A cleared self-invite is treated as no response, matching the event model.
List<EventResponse> upcomingOpenEventsFor(
  List<EventResponse> events, {
  required int organizationId,
  required int? currentUserId,
  required String readerZone,
  required DateTime today,
}) {
  final start = formatLocalDate(today);
  final end = formatLocalDate(
    DateTime(today.year, today.month, today.day + kUpcomingOpenEventsDays - 1),
  );
  final result = <EventResponse>[];
  for (final event in events) {
    if (!event.openInvitation) continue;
    if (event.organization.organizationId != organizationId) continue;
    final date = event.dateIn(readerZone);
    if (date.compareTo(start) < 0 || date.compareTo(end) > 0) continue;
    if (event.hasEnded) continue;
    final myRsvp = currentUserId == null
        ? null
        : event.rsvps.where((rsvp) => rsvp.userId == currentUserId).firstOrNull;
    if (myRsvp != null && !myRsvp.isClearedSelfInvite) continue;
    result.add(event);
  }
  result.sort((a, b) => a.instant.compareTo(b.instant));
  return result;
}

/// Upcoming events with an open invitation in the next two weeks.
///
/// Like the pending-RSVP card, it renders nothing when there is nothing to
/// show, and answering a row drops it locally without waiting for a refetch.
class UpcomingOpenEventsWidget extends ConsumerStatefulWidget {
  const UpcomingOpenEventsWidget({super.key});

  @override
  ConsumerState<UpcomingOpenEventsWidget> createState() =>
      _UpcomingOpenEventsWidgetState();
}

class _UpcomingOpenEventsWidgetState
    extends ConsumerState<UpcomingOpenEventsWidget> {
  final Set<int> _answered = {};

  final Set<int> _pending = {};

  @override
  Widget build(BuildContext context) {
    final userContext = ref.watch(userContextProvider);
    final currentUserId = userContext?.user.userId;
    final organizationId = userContext?.user.organization.organizationId;
    final readerZone =
        ref.watch(timeZoneControllerProvider).value?.effectiveZone ?? 'UTC';
    final canRsvp = ref
        .watch(permissionGateProvider)
        .has(Permission.assignToEventsSelf);
    final today = readerTodayIn(readerZone);

    final AsyncValue<List<EventResponse>>? asyncEvents = organizationId == null
        ? null
        : ref.watch(
            calendarEventsProvider(
              upcomingOpenEventsQuery(
                organizationId: organizationId,
                readerZone: readerZone,
                today: today,
              ),
            ),
          );
    final error = asyncEvents?.whenOrNull(error: (error, stackTrace) => error);
    final rawEvents = asyncEvents?.value ?? const <EventResponse>[];
    final events = organizationId == null
        ? const <EventResponse>[]
        : upcomingOpenEventsFor(
            rawEvents,
            organizationId: organizationId,
            currentUserId: currentUserId,
            readerZone: readerZone,
            today: today,
          ).where((event) => !_answered.contains(event.eventId)).toList();

    if (error == null && events.isEmpty) {
      return const SizedBox.shrink();
    }

    return Card(
      elevation: 0,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (error != null)
              ErrorDisplay.fromException(
                error is ApiException ? error : ApiRequestException('$error'),
              )
            else ...[
              Text(
                'Upcoming open events',
                style: Theme.of(context).textTheme.titleMedium,
              ),
              const SizedBox(height: 8),
              for (var i = 0; i < events.length; i++) ...[
                if (i > 0) const Divider(height: 24),
                RsvpEventRow(
                  event: events[i],
                  readerZone: readerZone,
                  enabled:
                      !_pending.contains(events[i].eventId) &&
                      canRsvp &&
                      !events[i].isRsvpClosed,
                  disabledMessage: events[i].isRsvpClosed
                      ? 'This event is too far in the past to RSVP.'
                      : null,
                  onAnswer: (availability) => _answer(events[i], availability),
                ),
              ],
            ],
          ],
        ),
      ),
    );
  }

  Future<void> _answer(EventResponse event, String availability) async {
    if (_pending.contains(event.eventId)) {
      return;
    }
    setState(() => _pending.add(event.eventId));

    try {
      await ref
          .read(eventServiceProvider)
          .rsvpToEvent(event.eventId, RsvpRequest(availability: availability));
      if (!mounted) return;
      setState(() {
        _answered.add(event.eventId);
        _pending.remove(event.eventId);
      });
      ref.invalidate(calendarEventsProvider);
      _showSnackBar('RSVP updated to ${_rsvpLabel(availability)}.');
      await _warnIfRsvpOverlaps(event.eventId, availability);
    } on ApiException catch (error) {
      if (!mounted) return;
      setState(() => _pending.remove(event.eventId));
      if (error.message.toLowerCase().contains('deleted')) {
        setState(() => _answered.add(event.eventId));
        ref.invalidate(calendarEventsProvider);
        ref.invalidate(requestedRsvpsProvider);
      }
      _showSnackBar(error.message, isError: true);
    }
  }

  Future<void> _warnIfRsvpOverlaps(int eventId, String availability) async {
    if (availability != RsvpAvailability.accepted &&
        availability != RsvpAvailability.tentative) {
      return;
    }
    try {
      final overlaps = await ref
          .read(eventServiceProvider)
          .getRsvpOverlaps(eventId);
      if (!mounted || overlaps.isEmpty) return;
      final details = overlaps.map((c) => c.message).join(' ');
      _showSnackBar('RSVP saved, but overlaps: $details', isError: true);
    } catch (_) {
      // Best-effort warning only; RSVP already succeeded.
    }
  }

  void _showSnackBar(String message, {bool isError = false}) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Text(message),
          backgroundColor: isError ? Theme.of(context).colorScheme.error : null,
        ),
      );
  }

  static String _rsvpLabel(String availability) => switch (availability) {
    RsvpAvailability.accepted => 'Yes',
    RsvpAvailability.declined => 'No',
    RsvpAvailability.tentative => 'Maybe',
    RsvpAvailability.needsAction => 'No response',
    _ => availability,
  };
}
