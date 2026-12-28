import 'package:material_ui/material_ui.dart';

import '../models/user.dart';
import 'picker_fields.dart';

class EventStaffingResult {
  const EventStaffingResult({
    required this.openVisibility,
    required this.openInvitation,
    required this.numberOfStaffNeeded,
    required this.selectedUserIds,
  });

  final bool openVisibility;
  final bool openInvitation;
  final int numberOfStaffNeeded;
  final List<int> selectedUserIds;
}

Future<EventStaffingResult?> showEventStaffingDialog({
  required BuildContext context,
  required bool openVisibility,
  required bool openInvitation,
  required int numberOfStaffNeeded,
  required List<int> selectedUserIds,
  required List<UserResponse> availableUsers,
  VoidCallback? onEditAllDetails,
  bool isPastEvent = false,
}) async {
  final neededController = TextEditingController(text: '$numberOfStaffNeeded');
  bool open = openInvitation;
  bool visible = openVisibility || openInvitation;
  final selected = List<int>.of(selectedUserIds);

  final result = await showDialog<EventStaffingResult>(
    context: context,
    builder: (ctx) => StatefulBuilder(
      builder: (ctx, setModalState) => AlertDialog(
        title: const Text('Event Staffing'),
        content: SizedBox(
          width: 480,
          child: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                if (isPastEvent) ...[
                  Card(
                    color: Theme.of(ctx).colorScheme.tertiaryContainer,
                    child: Padding(
                      padding: const EdgeInsets.all(12),
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Icon(
                            Icons.warning_amber_rounded,
                            color: Theme.of(ctx)
                                .colorScheme
                                .onTertiaryContainer,
                          ),
                          const SizedBox(width: 12),
                          Expanded(
                            child: Text(
                              'This event is in the past. Review staffing changes carefully.',
                              style: Theme.of(ctx).textTheme.bodyMedium
                                  ?.copyWith(
                                    color: Theme.of(ctx)
                                        .colorScheme
                                        .onTertiaryContainer,
                                  ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 12),
                ],
                NumberField(
                  controller: neededController,
                  label: 'Number of Staff Needed',
                  onChanged: (_) {},
                ),
                const SizedBox(height: 8),
                CheckboxListTile(
                  value: visible,
                  title: const Text('Open visibility to all staff'),
                  subtitle: Text(
                    open
                        ? 'Open invitation makes this event visible to same-org staff.'
                        : 'When off, only invited staff and event managers can see this event.',
                  ),
                  onChanged: open
                      ? null
                      : (v) => setModalState(() => visible = v ?? true),
                ),
                CheckboxListTile(
                  value: open,
                  title: const Text('Open invitation to all staff'),
                  subtitle: const Text(
                    'When on, same-org staff can RSVP themselves.',
                  ),
                  onChanged: (v) => setModalState(() {
                    open = v ?? false;
                    if (open) visible = true;
                  }),
                ),
                const Divider(),
                Text(
                  'Invite Specific Staff',
                  style: Theme.of(ctx).textTheme.titleSmall,
                ),
                const SizedBox(height: 8),
                SizedBox(
                  height: 200,
                  child: ListView(
                    children: [
                      for (final user in availableUsers)
                        CheckboxListTile(
                          value: selected.contains(user.userId),
                          title: Text(user.displayName),
                          onChanged: (v) {
                            setModalState(() {
                              if (v == true) {
                                selected.add(user.userId);
                              } else {
                                selected.remove(user.userId);
                              }
                            });
                          },
                        ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
        actions: [
          if (onEditAllDetails != null)
            TextButton(
              onPressed: () {
                Navigator.of(ctx).pop();
                onEditAllDetails();
              },
              child: const Text('Edit all details'),
            ),
          FilledButton(
            onPressed: () {
              final needed = int.tryParse(neededController.text) ?? 0;
              Navigator.of(ctx).pop(
                EventStaffingResult(
                  openVisibility: visible,
                  openInvitation: open,
                  numberOfStaffNeeded: needed,
                  selectedUserIds: List<int>.of(selected),
                ),
              );
            },
            child: const Text('Done'),
          ),
        ],
      ),
    ),
  );
  neededController.dispose();
  return result;
}
