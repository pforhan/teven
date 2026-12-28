import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/api/api_exception.dart';
import '../../providers/organization_controller.dart';
import '../../providers/organization_list.dart';
import '../../providers/service_providers.dart';
import '../../widgets/confirm_dialog.dart';

/// Superadmin-only utilities that don't belong to a specific domain screen.
class AdminToolsScreen extends ConsumerStatefulWidget {
  const AdminToolsScreen({super.key});

  @override
  ConsumerState<AdminToolsScreen> createState() => _AdminToolsScreenState();
}

class _AdminToolsScreenState extends ConsumerState<AdminToolsScreen> {
  bool _seeding = false;
  String? _seedMessage;
  bool _seedError = false;

  Future<void> _seedTestData() async {
    final confirmed = await confirmDestructiveAction(
      context,
      title: 'Seed test data?',
      message: 'This deletes and recreates all TEST_ORG_* organizations and their associated users, events, inventory, and other sample data. Your selected organization will be reset to All Organizations.',
      confirmLabel: 'Seed test data',
    );
    if (!confirmed || !mounted) return;

    setState(() {
      _seeding = true;
      _seedMessage = null;
      _seedError = false;
    });
    try {
      final message = await ref.read(adminServiceProvider).seedTestData();
      if (!mounted) return;
      // Seeding deletes and recreates TEST_ORG_* orgs with new IDs, so any
      // previously selected org may no longer exist. Reset to "All Organizations"
      // to avoid showing empty/stale data.
      await ref.read(organizationControllerProvider.notifier).select(null);
      ref.invalidate(organizationListProvider);
      if (!mounted) return;
      setState(() {
        _seedMessage = message;
        _seeding = false;
      });
    } on ApiException catch (error) {
      if (!mounted) return;
      setState(() {
        _seedMessage = error.message;
        _seedError = true;
        _seeding = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _seedMessage = '$error';
        _seedError = true;
        _seeding = false;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: const Text('Admin Tools')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('Test data', style: theme.textTheme.titleMedium),
                  const SizedBox(height: 8),
                  const Text(
                    'Delete and recreate the seeded TEST_ORG_* organizations and their associated users, events, inventory, and other sample data.',
                  ),
                  const SizedBox(height: 16),
                  if (_seedMessage != null) ...[
                    Text(
                      _seedMessage!,
                      style: TextStyle(
                        color: _seedError
                            ? theme.colorScheme.error
                            : theme.colorScheme.primary,
                      ),
                    ),
                    const SizedBox(height: 12),
                  ],
                  FilledButton.icon(
                    onPressed: _seeding ? null : _seedTestData,
                    icon: _seeding
                        ? const SizedBox(
                            width: 16,
                            height: 16,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.dataset),
                    label: Text(_seeding ? 'Seeding...' : 'Seed test data'),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
