import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../models/audit.dart';
import '../providers/service_providers.dart';

/// Recent audit activity for one entity, visible to callers with audit
/// permission. Reads from the shared audit log.
class AuditActivityCard extends ConsumerStatefulWidget {
  const AuditActivityCard({
    super.key,
    required this.entityType,
    required this.entityId,
    required this.organizationId,
  });

  final String entityType;
  final int entityId;
  final int organizationId;

  @override
  ConsumerState<AuditActivityCard> createState() => _AuditActivityCardState();
}

class _AuditActivityCardState extends ConsumerState<AuditActivityCard> {
  late Future<List<AuditLogEntryResponse>> _future;

  @override
  void initState() {
    super.initState();
    _future = _load();
  }

  Future<List<AuditLogEntryResponse>> _load() async {
    final result = await ref
        .read(auditServiceProvider)
        .getAuditLogs(
          organizationId: widget.organizationId,
          entityType: widget.entityType,
          entityId: widget.entityId,
          limit: 20,
          offset: 0,
        );
    return result.items;
  }

  @override
  Widget build(BuildContext context) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    'Activity',
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                ),
                IconButton(
                  tooltip: 'Refresh activity',
                  onPressed: () => setState(() => _future = _load()),
                  icon: const Icon(Icons.refresh, size: 20),
                ),
              ],
            ),
            const SizedBox(height: 8),
            FutureBuilder<List<AuditLogEntryResponse>>(
              future: _future,
              builder: (context, snapshot) {
                if (snapshot.connectionState == ConnectionState.waiting) {
                  return const Padding(
                    padding: EdgeInsets.symmetric(vertical: 8),
                    child: Center(
                      child: CircularProgressIndicator(strokeWidth: 2),
                    ),
                  );
                }
                if (snapshot.hasError) {
                  return Text(
                    'Could not load activity.',
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.error,
                    ),
                  );
                }
                final items = snapshot.data ?? const [];
                if (items.isEmpty) {
                  return const Text('No activity recorded yet.');
                }
                return Column(
                  children: [
                    for (var i = 0; i < items.length; i++) ...[
                      _ActivityRow(entry: items[i]),
                      if (i != items.length - 1) const Divider(height: 12),
                    ],
                  ],
                );
              },
            ),
          ],
        ),
      ),
    );
  }
}

class _ActivityRow extends StatelessWidget {
  const _ActivityRow({required this.entry});

  final AuditLogEntryResponse entry;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final actor = _actorName(entry);
    final when = _formatWhen(entry.createdAt);
    final action = _actionLabel(entry.action);
    final details = _detailSummary(entry);
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text('$action by $actor', style: theme.textTheme.bodyMedium),
          Text(when, style: theme.textTheme.bodySmall),
          if (details != null)
            Padding(
              padding: const EdgeInsets.only(top: 2),
              child: Text(details, style: theme.textTheme.bodySmall),
            ),
        ],
      ),
    );
  }

  static String _actorName(AuditLogEntryResponse e) {
    final base =
        (e.actorDisplayName != null && e.actorDisplayName!.trim().isNotEmpty)
        ? e.actorDisplayName!.trim()
        : (e.actorUsername != null && e.actorUsername!.trim().isNotEmpty)
        ? e.actorUsername!.trim()
        : 'Unknown';
    return e.actorDeleted ? '$base (deleted)' : base;
  }

  static String _actionLabel(String action) {
    return switch (action) {
      'CREATE' => 'Created',
      'UPDATE' => 'Updated',
      'DELETE' => 'Deleted',
      'RESTORE' => 'Restored',
      'REVOKE' => 'Revoked',
      'ACCEPT' => 'Accepted',
      _ => action,
    };
  }

  static String _formatWhen(String iso) {
    final dt = DateTime.tryParse(iso);
    if (dt == null) return iso;
    final local = dt.toLocal();
    String two(int n) => n.toString().padLeft(2, '0');
    return '${local.year}-${two(local.month)}-${two(local.day)} ${two(local.hour)}:${two(local.minute)}';
  }

  static String? _detailSummary(AuditLogEntryResponse entry) {
    final details = entry.details;
    if (details == null) return null;
    if (entry.action == 'UPDATE') {
      final changes = details['changes'];
      if (changes is Map) {
        final names = changes.keys.map((k) => k.toString()).toList();
        if (names.isNotEmpty) return 'Changed: ${names.join(', ')}';
      }
    }
    if (entry.action == 'CREATE') {
      final name = details['name'] ?? details['title'];
      if (name is String && name.isNotEmpty) return 'Name: $name';
    }
    final summary = details['summary'];
    if (summary is String && summary.isNotEmpty) return summary;
    return null;
  }
}
