import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/api/api_exception.dart';
import '../../models/permissions.dart';
import '../../models/user.dart';
import '../../providers/auth_controller.dart';
import '../../providers/service_providers.dart';
import '../../routing/app_router.dart';
import '../../widgets/audit_activity_card.dart';
import '../../widgets/error_display.dart';

/// One user, in full.
///
/// The read-only counterpart to [EditUserScreen], reached from the user list's
/// name links.
///
/// The fields are the **read-only rendering** of the same record the edit form
/// edits — email, display name, roles, organization — plus the staff block the
/// profile screen renders, so a reader and an editor are looking at the same
/// data. It is deliberately not "the edit form in read-only mode": a read path
/// should not inherit a write path's validators, and the staff block is precisely
/// the part that will eventually diverge from the edit form's fields.
class UserDetailsScreen extends ConsumerStatefulWidget {
  const UserDetailsScreen({super.key, required this.userId});

  final int userId;

  @override
  ConsumerState<UserDetailsScreen> createState() => _UserDetailsScreenState();
}

class _UserDetailsScreenState extends ConsumerState<UserDetailsScreen> {
  UserResponse? _user;
  ApiException? _error;
  bool _isLoading = true;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _isLoading = true;
      _error = null;
      _user = null;
    });
    try {
      final user = await ref.read(userServiceProvider).getUser(widget.userId);
      if (!mounted) return;
      setState(() {
        _user = user;
        _error = null;
        _isLoading = false;
      });
    } on ApiException catch (error) {
      if (!mounted) return;
      setState(() {
        _error = error;
        _isLoading = false;
      });
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _error = const ApiRequestException('An unknown error occurred');
        _isLoading = false;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final gate = ref.watch(permissionGateProvider);

    if (_isLoading) {
      return const Scaffold(body: Center(child: CircularProgressIndicator()));
    }

    final user = _user;
    if (user == null) {
      return Scaffold(
        body: Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                'User Details',
                style: Theme.of(context).textTheme.titleLarge,
              ),
              const SizedBox(height: 16),
              if (_error != null)
                ErrorDisplay.fromException(_error!)
              else
                const Text('User not found.'),
              const SizedBox(height: 24),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: [
                  OutlinedButton(
                    onPressed: () => context.go(AppRoutes.users),
                    child: const Text('Cancel'),
                  ),
                  FilledButton(
                    onPressed: _load,
                    child: const Text('Try again'),
                  ),
                ],
              ),
            ],
          ),
        ),
      );
    }

    // The edit route accepts either manage scope recorded the
    // create/edit asymmetry (create ORs the two, edit gated on global alone)
    // and the port reproduced it rather than fixing it; the live report that an
    // organization-scoped Organizer's edit led back to `/events` confirmed the
    // drift had reached the route, and the button could no longer be trusted to
    // ask for the right thing. The server gates both create and update on
    // `MANAGE_USERS_ORGANIZATION` (which the SuperAdmin also holds), so the
    // affordance here matches the route.
    final canEdit =
        gate.hasAny([
          Permission.manageUsersGlobal,
          Permission.manageUsersOrganization,
        ]) &&
        user.deletedAt == null;

    return Scaffold(
      body: SelectionArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Wrap(
                alignment: WrapAlignment.spaceBetween,
                crossAxisAlignment: WrapCrossAlignment.center,
                spacing: 8,
                runSpacing: 8,
                children: [
                  OutlinedButton.icon(
                    onPressed: () => context.go(AppRoutes.users),
                    icon: const Icon(Icons.arrow_back),
                    label: const Text('Back to Users'),
                  ),
                  if (canEdit) ...[
                    OutlinedButton.icon(
                      onPressed: () =>
                          context.go(AppRoutes.userEditPath(widget.userId)),
                      icon: const Icon(Icons.edit),
                      label: const Text('Edit'),
                    ),
                  ],
                ],
              ),
              const SizedBox(height: 16),
              Container(
                padding: const EdgeInsets.all(16),
                decoration: BoxDecoration(
                  color: Theme.of(context).colorScheme.surfaceContainerLowest,
                  border: Border.all(
                    color: Theme.of(context).colorScheme.outlineVariant,
                  ),
                  borderRadius: BorderRadius.circular(8),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Text(
                      'User Details',
                      style: Theme.of(context).textTheme.titleLarge,
                    ),
                    const SizedBox(height: 16),
                    if (user.deletedAt != null) ...[
                      Text(
                        'Status: Deactivated',
                        style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                          color: Theme.of(context).colorScheme.error,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      const SizedBox(height: 8),
                    ],
                    Text('Username: ${user.username}'),
                    Text('Display Name: ${user.displayName}'),
                    Text('Email: ${user.email}'),
                    Text('Role: ${user.roles.join(', ')}'),
                    Text('Organization: ${user.organization.name}'),
                    if (user.staffDetails != null) ...[
                      ...() {
                        final staff = user.staffDetails!;
                        final items = <Widget>[];
                        if (staff.contactInformation.trim().isNotEmpty) {
                          items.add(
                            Text(
                              'Contact Information: ${staff.contactInformation}',
                            ),
                          );
                        }
                        if (staff.phoneNumber.trim().isNotEmpty) {
                          items.add(Text('Phone Number: ${staff.phoneNumber}'));
                        }
                        final dob = staff.dateOfBirth?.trim() ?? '';
                        if (dob.isNotEmpty) {
                          items.add(Text('Date of Birth: $dob'));
                        }
                        if (staff.skills.isNotEmpty) {
                          items.add(
                            Text('Skills:\n${staff.skills.join('\n')}'),
                          );
                        }
                        if (items.isEmpty) return <Widget>[];
                        return <Widget>[const SizedBox(height: 16), ...items];
                      }(),
                    ],
                    const SizedBox(height: 24),
                  ],
                ),
              ),
              if (gate.hasAny(const [
                Permission.viewAuditOrganization,
                Permission.viewAuditGlobal,
              ])) ...[
                const SizedBox(height: 16),
                AuditActivityCard(
                  entityType: 'USER',
                  entityId: user.userId,
                  organizationId: user.organization.organizationId,
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
