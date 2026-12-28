import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/api/api_exception.dart';
import '../../core/services/list_query.dart';
import '../../models/organization.dart';
import '../../models/permissions.dart';
import '../../providers/auth_controller.dart';
import '../../providers/organization_list.dart';
import '../../providers/service_providers.dart';
import '../../routing/app_router.dart';
import '../../widgets/confirm_dialog.dart';
import '../../widgets/debounced_search_field.dart';
import '../../widgets/error_display.dart';
import '../../widgets/list_screen_header.dart';
import '../../widgets/paged_list_view.dart';
import '../../widgets/record_link_button.dart';
import '../../widgets/responsive_list_view.dart';

/// The organization list.
///
/// Search, sort, create and delete, over two columns. It is the smallest of the
/// four original list screens and the only one that is global rather than
/// organization-scoped: the original screen gated viewing on
/// `VIEW_ORGANIZATIONS_GLOBAL`, so this screen is reachable only by a super-admin
/// and every row is an organization the caller may not otherwise be scoped to.
///
/// **No organization scoping is applied to its own query, and that is
/// deliberate.** `selectedOrganization` filters every *other* list in the app,
/// but scoping this one to the caller's selected organization would hide every
/// org but one from the list meant to show all of them — and the super-admin
/// selector draws from the same underlying table. The original screen passed
/// only the page, search, and sort parameters, and the same are all this sends.
class OrganizationListScreen extends ConsumerStatefulWidget {
  const OrganizationListScreen({super.key});

  @override
  ConsumerState<OrganizationListScreen> createState() =>
      _OrganizationListScreenState();
}

class _OrganizationListScreenState
    extends ConsumerState<OrganizationListScreen> {
  String _searchTerm = '';
  String _sortBy = 'name';
  SortOrder _sortOrder = SortOrder.asc;
  String _statusFilter = 'active';

  /// The query built during the last build, kept so mutation handlers can reach
  /// the same provider the screen is watching.
  ListQuery? _query;

  /// An error from a mutation (disable/restore). The fetch's error lives in the
  /// provider.
  ApiException? _actionError;

  /// Matches the original list: re-tapping the active column reverses it, and a
  /// different column starts ascending.
  void _onSort(String key) {
    setState(() {
      if (_sortBy == key) {
        _sortOrder = _sortOrder == SortOrder.asc
            ? SortOrder.desc
            : SortOrder.asc;
      } else {
        _sortBy = key;
        _sortOrder = SortOrder.asc;
      }
    });
  }

  /// Disables (soft-deletes) an organization. Child records remain intact and
  /// the organization can be restored by a global organization manager.
  Future<void> _confirmDelete(OrganizationResponse organization) async {
    final confirmed = await confirmDestructiveAction(
      context,
      title: 'Disable organization',
      confirmLabel: 'Disable',
      message:
          'Are you sure you want to disable ${organization.name}? Users in this '
          'organization will lose access until it is restored. Organization data '
          'will be retained and can be restored later.',
    );

    if (!confirmed || !mounted) return;

    try {
      await ref
          .read(organizationServiceProvider)
          .deleteOrganization(organization.organizationId);
      await ref.read(organizationPageProvider(_query!).notifier).reload();
      setState(() => _actionError = null);
    } on ApiException catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  Future<void> _restoreOrganization(OrganizationResponse organization) async {
    try {
      await ref
          .read(organizationServiceProvider)
          .restoreOrganization(organization.organizationId);
      await ref.read(organizationPageProvider(_query!).notifier).reload();
      setState(() => _actionError = null);
    } on ApiException catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  /// Builds the provider key from this screen's own state.
  ///
  /// **`limit` and `offset` are deliberately absent** — they belong to
  /// `PagedListController`, which applies the page size and advances the offset
  /// itself.
  ///
  /// **No organization scoping is applied to its own query, and that is
  /// deliberate.** This screen manages organizations globally.
  ListQuery _buildQuery({required bool canManage}) => ListQuery(
    search: _searchTerm.isEmpty ? null : _searchTerm,
    sortBy: _sortBy,
    sortOrder: _sortOrder,
    status: canManage ? _statusFilter : null,
  );

  List<ListColumn<OrganizationResponse>> _columns() => [
    ListColumn<OrganizationResponse>(
      key: 'name',
      label: 'Name',
      sortable: true,
      render: (context, organization) => Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(
            child: RecordLinkButton(
              label: organization.name,
              onPressed: () => context.go(
                AppRoutes.organizationDetailsPath(organization.organizationId),
              ),
            ),
          ),
          if (organization.deletedAt != null) ...[
            const SizedBox(width: 8),
            const Chip(
              label: Text('Disabled'),
              visualDensity: VisualDensity.compact,
            ),
          ],
        ],
      ),
    ),
    ListColumn<OrganizationResponse>(
      key: 'timezone',
      label: 'Time Zone',
      text: (organization) => organization.timezone,
    ),
    ListColumn<OrganizationResponse>(
      key: 'contactInformation',
      label: 'Contact Information',
      text: (organization) => organization.contactInformation,
    ),
  ];

  @override
  Widget build(BuildContext context) {
    final gate = ref.watch(permissionGateProvider);
    final canManage = gate.has(Permission.manageOrganizationsGlobal);

    final query = _buildQuery(canManage: canManage);
    _query = query;
    final actionError = _actionError;

    Future<void> onRefresh() async {
      if (_query != null) {
        await ref.read(organizationPageProvider(_query!).notifier).reload();
      }
    }

    return Scaffold(
      body: PagedScrollView(
        onLoadMore: () =>
            ref.read(organizationPageProvider(_query!).notifier).loadMore(),
        onRefresh: onRefresh,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            ListScreenHeader(
              title: 'Organizations',
              action: canManage
                  ? FilledButton.icon(
                      onPressed: () => context.go(AppRoutes.organizationCreate),
                      icon: const Icon(Icons.add),
                      label: const Text('Create Organization'),
                    )
                  : null,
            ),
            const SizedBox(height: 16),
            Wrap(
              spacing: 12,
              runSpacing: 12,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                SizedBox(
                  width: 420,
                  child: DebouncedSearchField(
                    onChanged: (value) => setState(() => _searchTerm = value),
                  ),
                ),
                if (canManage)
                  SegmentedButton<String>(
                    segments: const [
                      ButtonSegment(value: 'active', label: Text('Active')),
                      ButtonSegment(value: 'deleted', label: Text('Disabled')),
                      ButtonSegment(value: 'all', label: Text('All')),
                    ],
                    selected: {_statusFilter},
                    onSelectionChanged: (selection) {
                      setState(() => _statusFilter = selection.first);
                    },
                  ),
              ],
            ),
            const SizedBox(height: 16),
            if (actionError != null) ...[
              ErrorDisplay.fromException(actionError),
              const SizedBox(height: 16),
            ],
            PagedListSection<OrganizationResponse>(
              provider: organizationPageProvider(query),
              loadMore: () => ref
                  .read(organizationPageProvider(query).notifier)
                  .loadMore(userInitiated: true),
              onRetry: () => ref.invalidate(organizationPageProvider(query)),
              columns: _columns(),
              idOf: (organization) => organization.organizationId,
              emptyMessage: 'No organizations found.',
              filtered: _searchTerm.isNotEmpty || _statusFilter != 'active',
              sortBy: _sortBy,
              sortOrder: _sortOrder,
              onSort: _onSort,
              actions: canManage
                  ? (context, organization) {
                      if (organization.deletedAt != null) {
                        return [
                          ListRowAction(
                            icon: Icons.restore,
                            label: 'Restore',
                            onPressed: () => _restoreOrganization(organization),
                          ),
                        ];
                      }
                      return [
                        ListRowAction(
                          icon: Icons.edit,
                          label: 'Edit',
                          onPressed: () => context.go(
                            AppRoutes.organizationEditPath(
                              organization.organizationId,
                            ),
                          ),
                        ),
                        ListRowAction(
                          icon: Icons.delete,
                          label: 'Disable',
                          isDestructive: true,
                          onPressed: () => _confirmDelete(organization),
                        ),
                      ];
                    }
                  : null,
            ),
          ],
        ),
      ),
    );
  }
}
