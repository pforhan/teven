import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../models/event.dart';
import '../providers/auth_controller.dart';
import '../providers/event_details.dart';
import '../providers/event_list.dart';
import '../providers/time_zone_controller.dart';
import 'rsvp_widget.dart';
import 'upcoming_open_events_widget.dart';

/// The pending-RSVP and upcoming-open-events cards above the calendar.
///
/// When the available width can hold both cards side by side they sit in two
/// columns; on narrower screens they stack, with upcoming open events below
/// pending RSVPs. A section with nothing to show collapses, and the other takes
/// the full width rather than leaving an empty half-column.
class EventTopSections extends ConsumerWidget {
  const EventTopSections({super.key});

  /// Available content width at which the two sections sit side by side.
  static const double twoColumnBreakpoint = 760;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final requested = ref.watch(requestedRsvpsProvider);
    final pendingVisible =
        requested.hasError || (requested.value?.isNotEmpty ?? false);

    final userContext = ref.watch(userContextProvider);
    final currentUserId = userContext?.user.userId;
    final organizationId = userContext?.user.organization.organizationId;
    final readerZone =
        ref.watch(timeZoneControllerProvider).value?.effectiveZone ?? 'UTC';
    final today = readerTodayIn(readerZone);

    AsyncValue<List<EventResponse>>? upcoming;
    var upcomingEvents = const <EventResponse>[];
    if (organizationId != null) {
      final upcomingAsync = ref.watch(
        calendarEventsProvider(
          upcomingOpenEventsQuery(
            organizationId: organizationId,
            readerZone: readerZone,
            today: today,
          ),
        ),
      );
      upcoming = upcomingAsync;
      if (!upcomingAsync.hasError) {
        upcomingEvents = upcomingOpenEventsFor(
          upcomingAsync.value ?? const <EventResponse>[],
          organizationId: organizationId,
          currentUserId: currentUserId,
          readerZone: readerZone,
          today: today,
        );
      }
    }
    final upcomingVisible =
        upcoming != null && (upcoming.hasError || upcomingEvents.isNotEmpty);

    if (!pendingVisible && !upcomingVisible) {
      return const SizedBox.shrink();
    }

    return LayoutBuilder(
      builder: (context, constraints) {
        if (pendingVisible && upcomingVisible) {
          if (constraints.maxWidth >= twoColumnBreakpoint) {
            return const Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(child: RsvpWidget()),
                SizedBox(width: 16),
                Expanded(child: UpcomingOpenEventsWidget()),
              ],
            );
          }
          return const Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              RsvpWidget(),
              SizedBox(height: 16),
              UpcomingOpenEventsWidget(),
            ],
          );
        }
        return pendingVisible
            ? const RsvpWidget()
            : const UpcomingOpenEventsWidget();
      },
    );
  }
}
