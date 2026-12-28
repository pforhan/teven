import 'dart:async' show unawaited;

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:timezone/timezone.dart' show TZDateTime;

import '../../core/api/api_exception.dart';
import '../../core/services/list_query.dart';
import '../../core/util/local_date.dart';
import '../../models/event.dart';
import '../../models/permissions.dart';
import '../../providers/auth_controller.dart';
import '../../providers/effective_organization_scope.dart';
import '../../providers/event_list.dart';
import '../../providers/service_providers.dart';
import '../../providers/time_zone_controller.dart';
import '../../routing/app_router.dart';
import '../../widgets/confirm_dialog.dart';
import '../../widgets/create_event_button.dart';
import '../../widgets/error_display.dart';
import '../../widgets/event_calendar_controls.dart';
import '../../widgets/event_view_switcher.dart';
import '../../widgets/list_screen_header.dart';
import '../../widgets/paged_list_view.dart';
import '../../widgets/record_link_button.dart';
import '../../widgets/responsive_list_view.dart';
import '../../widgets/rsvp_buttons.dart';

/// The event list.
///
/// Search, start/end date range with "Today" and Earlier/Later controls, six
/// columns, inline RSVP, edit and delete.
///
/// **The RSVP column is the reason this screen is more than another
/// [ResponsiveListView].** The original rendered three buttons per row that
/// posted an availability and refetched — a per-row *mutation*, in a table cell,
/// on a screen whose other cells are text. `ListColumn.render` takes a
/// `BuildContext`, which is all that is needed for it; see [_RsvpCell] for the
/// same-size controls.
///
/// **What this screen drops from the original, and why.** The original page had
/// its own Previous/Next pair and a "Showing X - Y of Z" line. It is built on
/// [PagedScrollView] instead, which is the same pagination the other list
/// screens use — infinite scroll with a "Load more" button as the floor. Two
/// pages of a bespoke pager would be a second pagination implementation in the
/// app, and the shared delete dialog is one implementation, not one per screen.
class EventListScreen extends ConsumerStatefulWidget {
  const EventListScreen({
    super.key,
    this.initialStartDate,
    this.initialEndDate,
    this.initialSearch,
    this.initialSortBy,
    this.initialSortOrder,
    this.initialCustomerId,
    this.initialInventoryId,
    this.initialStatus,
  });

  final String? initialStartDate;
  final String? initialEndDate;
  final String? initialSearch;
  final String? initialSortBy;
  final String? initialSortOrder;

  /// Optional deep-link/filter: restrict the list to events for this customer.
  final int? initialCustomerId;

  /// Optional deep-link/filter: restrict the list to events using this inventory item.
  final int? initialInventoryId;

  /// Optional deep-link/filter: `active`, `deleted`, or `all`.
  final String? initialStatus;

  @override
  ConsumerState<EventListScreen> createState() => _EventListScreenState();
}

class _EventListScreenState extends ConsumerState<EventListScreen> {
  static const String _defaultSortBy = 'startsAt';
  static const SortOrder _defaultSortOrder = SortOrder.asc;

  late String _startDate = widget.initialStartDate ?? _todayLocal();
  bool _datesSyncedToReaderZone = false;
  bool _didNormalizeUrl = false;

  late String _searchTerm = widget.initialSearch ?? '';
  late String _sortBy = _normalizeSortBy(widget.initialSortBy);
  late SortOrder _sortOrder = _normalizeSortOrder(widget.initialSortOrder);
  late int? _customerId = widget.initialCustomerId;
  late int? _inventoryId = widget.initialInventoryId;
  late String _statusFilter = widget.initialStatus ?? 'active';

  String? _customerName;
  String? _inventoryName;
  bool _loadingCustomerName = false;
  bool _loadingInventoryName = false;
  int? _customerNameRequestId;
  int? _inventoryNameRequestId;

  /// The query built during the last build, kept so "load more" and "reload
  /// after a delete" reach the same provider the screen is watching.
  ListQuery? _query;

  /// A failed delete or RSVP — a mutation the list itself does not re-render.
  ApiException? _actionError;

  @override
  void initState() {
    super.initState();
    _scheduleFilterNameLoads();
  }

  @override
  void dispose() {
    super.dispose();
  }

  static String _todayLocal() => formatLocalDate(DateTime.now());

  static String _endDateForStart(String start) {
    final parsed = DateTime.tryParse(start);
    if (parsed == null) return start;
    final end = DateTime(parsed.year, parsed.month, parsed.day + 13);
    return formatLocalDate(end);
  }

  String get _endDate => _endDateForStart(_startDate);

  static String _normalizeSortBy(String? value) =>
      value == 'title' || value == 'startsAt' ? value! : _defaultSortBy;

  static SortOrder _normalizeSortOrder(String? value) => switch (value) {
    'desc' => SortOrder.desc,
    'asc' => SortOrder.asc,
    _ => _defaultSortOrder,
  };

  String _canonicalLocation() => AppRoutes.eventListPath(
    startDate: _startDate,
    endDate: _endDate,
    search: _searchTerm.isEmpty ? null : _searchTerm,
    sortBy: _sortBy,
    sortOrder: _sortOrder.wireName,
    customerId: _customerId,
    inventoryId: _inventoryId,
    status: _statusFilter == 'active' ? null : _statusFilter,
  );

  void _replaceCanonicalUrl() {
    if (!mounted) return;
    final canonical = _canonicalLocation();
    final current = GoRouterState.of(context).uri.toString();
    if (current == canonical) return;
    context.replace(canonical);
  }

  void _scheduleFilterNameLoads() {
    if (_customerId != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) unawaited(_loadCustomerName(_customerId!));
      });
    }
    if (_inventoryId != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) unawaited(_loadInventoryName(_inventoryId!));
      });
    }
  }

  Future<void> _loadCustomerName(int customerId) async {
    final requestId =
        (customerId * 100000) + DateTime.now().microsecondsSinceEpoch;
    _customerNameRequestId = requestId;
    setState(() => _loadingCustomerName = true);
    try {
      final customer = await ref
          .read(customerServiceProvider)
          .getCustomer(customerId);
      if (!mounted ||
          _customerId != customerId ||
          _customerNameRequestId != requestId) {
        return;
      }
      setState(() {
        _customerName = customer.name;
        _loadingCustomerName = false;
      });
    } on ApiException {
      if (!mounted ||
          _customerId != customerId ||
          _customerNameRequestId != requestId) {
        return;
      }
      setState(() {
        _customerId = null;
        _customerName = null;
        _loadingCustomerName = false;
      });
      _replaceCanonicalUrl();
    } catch (_) {
      if (!mounted ||
          _customerId != customerId ||
          _customerNameRequestId != requestId) {
        return;
      }
      setState(() {
        _customerId = null;
        _customerName = null;
        _loadingCustomerName = false;
      });
      _replaceCanonicalUrl();
    }
  }

  Future<void> _loadInventoryName(int inventoryId) async {
    final requestId =
        (inventoryId * 100000) + DateTime.now().microsecondsSinceEpoch;
    _inventoryNameRequestId = requestId;
    setState(() => _loadingInventoryName = true);
    try {
      final item = await ref
          .read(inventoryServiceProvider)
          .getInventoryItem(inventoryId);
      if (!mounted ||
          _inventoryId != inventoryId ||
          _inventoryNameRequestId != requestId) {
        return;
      }
      setState(() {
        _inventoryName = item.name;
        _loadingInventoryName = false;
      });
    } on ApiException {
      if (!mounted ||
          _inventoryId != inventoryId ||
          _inventoryNameRequestId != requestId) {
        return;
      }
      setState(() {
        _inventoryId = null;
        _inventoryName = null;
        _loadingInventoryName = false;
      });
      _replaceCanonicalUrl();
    } catch (_) {
      if (!mounted ||
          _inventoryId != inventoryId ||
          _inventoryNameRequestId != requestId) {
        return;
      }
      setState(() {
        _inventoryId = null;
        _inventoryName = null;
        _loadingInventoryName = false;
      });
      _replaceCanonicalUrl();
    }
  }

  void _setStateAndReplace(VoidCallback update) {
    setState(update);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _replaceCanonicalUrl();
    });
  }

  /// Matches the original list: re-tapping the active column reverses it, a
  /// different column starts ascending.
  void _onSort(String key) {
    _setStateAndReplace(() {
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

  void _setStartDate(String start) {
    _setStateAndReplace(() {
      _startDate = start;
    });
  }

  ListQuery _buildQuery(int? organizationId, String readerZone) => ListQuery(
    search: _searchTerm.isEmpty ? null : _searchTerm,
    sortBy: _sortBy,
    sortOrder: _sortOrder,
    // Scoped by the effective organization: a superadmin in "All
    // Organizations" sees every organization, a superadmin with a selection
    // sees that one, and everyone else sees their own.
    organizationId: organizationId,
    customerId: _customerId,
    inventoryId: _inventoryId,
    startDate: _startDate,
    endDate: _endDate,
    timezone: readerZone,
    status: _statusFilter,
  );

  /// The delete confirmation.
  ///
  /// The dialog is shared — see [confirmDestructiveAction] — and what stays here
  /// is this screen's own consequence: the service call, and a **reload from the
  /// first page** rather than an invalidation, because deleting a row shifts
  /// every row after it and the accumulated pages past the deletion are wrong.
  Future<void> _confirmDelete(EventResponse event) async {
    final confirmed = await confirmDestructiveAction(
      context,
      title: 'Delete event',
      message:
          'Are you sure you want to delete "${event.title}"? It will be moved '
          'to the trash and can be restored later.',
    );
    if (!confirmed || !mounted) return;

    try {
      await ref.read(eventServiceProvider).deleteEvent(event.eventId);
      await ref.read(eventListProvider(_query!).notifier).reload();
      if (mounted) setState(() => _actionError = null);
    } on ApiException catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  Future<void> _restoreEvent(EventResponse event) async {
    try {
      final restored = await ref
          .read(eventServiceProvider)
          .restoreEvent(event.eventId);
      await ref.read(eventListProvider(_query!).notifier).reload();
      if (!mounted) return;
      setState(() => _actionError = null);
      final messenger = ScaffoldMessenger.of(context)..hideCurrentSnackBar();
      if (restored.conflicts.isEmpty) {
        messenger.showSnackBar(
          SnackBar(content: Text('Event "${event.title}" restored.')),
        );
      } else {
        final details = restored.conflicts.map((c) => c.message).join(' ');
        messenger.showSnackBar(
          SnackBar(
            content: Text(
              'Event "${event.title}" restored with conflicts: $details',
            ),
            backgroundColor: Theme.of(context).colorScheme.error,
            duration: const Duration(seconds: 8),
          ),
        );
      }
    } on ApiException catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  /// Posts the availability and updates the affected row in place.
  ///
  /// The server returns the updated event, so reloading the whole list is not
  /// necessary for this in-place mutation.
  Future<void> _rsvp(EventResponse event, String availability) async {
    try {
      final updated = await ref
          .read(eventServiceProvider)
          .rsvpToEvent(event.eventId, RsvpRequest(availability: availability));
      if (!mounted || _query == null) return;
      ref
          .read(eventListProvider(_query!).notifier)
          .replaceItemWhere((e) => e.eventId == event.eventId, updated);
      setState(() => _actionError = null);
      _showRsvpSnackBar('RSVP updated to ${_rsvpLabel(availability)}.');
      await _warnIfRsvpOverlaps(event.eventId, availability);
    } on ApiException catch (error) {
      if (!mounted) return;
      _showRsvpSnackBar(error.message, isError: true);
      if (error.message.toLowerCase().contains('deleted') && _query != null) {
        await ref.read(eventListProvider(_query!).notifier).reload();
      }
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
      ScaffoldMessenger.of(context)
        ..hideCurrentSnackBar()
        ..showSnackBar(
          SnackBar(
            content: Text('RSVP saved, but overlaps: $details'),
            backgroundColor: Theme.of(context).colorScheme.error,
            duration: const Duration(seconds: 8),
          ),
        );
    } catch (_) {
      // Best-effort warning only; RSVP already succeeded.
    }
  }

  void _showRsvpSnackBar(String message, {bool isError = false}) {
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

  List<ListColumn<EventResponse>> _columns(
    int? currentUserId,
    String readerZone, {
    required bool showOrganization,
    required bool showDeletedColumns,
    required bool Function(EventResponse) canJoin,
    required String? Function(EventResponse) disabledMessage,
  }) => [
    ListColumn<EventResponse>(
      key: 'title',
      label: 'Title',
      sortable: true,
      render: (context, event) => event.deletedAt != null
          ? Text(event.title)
          : RecordLinkButton(
              label: event.title,
              onPressed: () =>
                  context.go(AppRoutes.eventDetailsPath(event.eventId)),
            ),
    ),
    ListColumn<EventResponse>(
      key: 'startsAt',
      label: 'Date / Time',
      sortable: true,
      flex: 2,
      text: (event) =>
          '${event.dateIn(readerZone)} ${event.timeIn(readerZone)}',
    ),
    if (!showDeletedColumns)
      ListColumn<EventResponse>(
        key: 'description',
        label: 'Description',
        flex: 3,
        text: (event) => event.description ?? '',
      ),
    if (showOrganization)
      ListColumn<EventResponse>(
        key: 'organization',
        label: 'Organization',
        sortable: true,
        flex: 2,
        render: (context, event) => RecordLinkButton(
          label: event.organization.name,
          onPressed: () => context.go(
            AppRoutes.organizationDetailsPath(
              event.organization.organizationId,
            ),
          ),
        ),
      ),
    ListColumn<EventResponse>(
      key: 'customer',
      label: 'Customer',
      flex: 2,
      text: (event) => event.customer?.name ?? 'N/A',
    ),
    ListColumn<EventResponse>(
      key: 'location',
      label: 'Location',
      flex: 2,
      text: (event) => event.location ?? '',
    ),
    if (showDeletedColumns)
      ListColumn<EventResponse>(
        key: 'deletedAt',
        label: 'Deleted At',
        flex: 2,
        text: (event) => event.deletedAt ?? '',
      ),
    if (showDeletedColumns)
      ListColumn<EventResponse>(
        key: 'deletedBy',
        label: 'Deleted By',
        flex: 2,
        text: (event) => event.deletedByDisplayName ?? '',
      ),
    if (!showDeletedColumns)
      ListColumn<EventResponse>(
        key: 'rsvp',
        label: 'RSVP',
        flex: 3,
        render: (context, event) => _RsvpCell(
          event: event,
          currentUserId: currentUserId,
          onRsvp: (availability) => unawaited(_rsvp(event, availability)),
          enabled: canJoin(event),
          disabledMessage: disabledMessage(event),
        ),
      ),
  ];

  @override
  Widget build(BuildContext context) {
    final gate = ref.watch(permissionGateProvider);
    final canManage = gate.has(Permission.manageEventsOrganization);
    final canManageGlobal = gate.has(Permission.manageEventsGlobal);
    final canAssignSelf = gate.has(Permission.assignToEventsSelf);
    final userContext = ref.watch(userContextProvider);
    final currentUserId = userContext?.user.userId;
    final myOrgId = userContext?.user.organization.organizationId;
    final isAllOrganizations = ref.watch(isAllOrganizationsProvider);
    final organizationId = ref.watch(queryOrganizationIdProvider);
    final tz = ref.watch(timeZoneControllerProvider);
    final readerZone = tz.value?.effectiveZone ?? 'UTC';

    if (!_datesSyncedToReaderZone && tz.hasValue) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted || _datesSyncedToReaderZone) return;
        final now = TZDateTime.now(zoneLocation(tz.value!.effectiveZone));
        final today = formatLocalDate(now);
        final shouldDefaultRange =
            widget.initialStartDate == null && widget.initialEndDate == null;
        setState(() {
          if (shouldDefaultRange) {
            _startDate = today;
          }
          _datesSyncedToReaderZone = true;
          _didNormalizeUrl = true;
        });
        _replaceCanonicalUrl();
      });
    } else if (!_didNormalizeUrl && tz.hasValue) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted || _didNormalizeUrl) return;
        _didNormalizeUrl = true;
        _replaceCanonicalUrl();
      });
    }

    final query = _buildQuery(organizationId, readerZone);
    _query = query;
    final actionError = _actionError;

    Future<void> onRefresh() async {
      if (_query != null) {
        await ref.read(eventListProvider(_query!).notifier).reload();
      }
    }

    return Scaffold(
      body: PagedScrollView(
        onLoadMore: () =>
            ref.read(eventListProvider(_query!).notifier).loadMore(),
        onRefresh: onRefresh,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const ListScreenHeader(
              title: 'Events',
              action: CreateEventButton(),
            ),
            const SizedBox(height: 16),
            EventCalendarControls(
              view: EventCalendarView.list,
              anchorDay: DateTime.tryParse(_startDate) ?? DateTime.now(),
              today: () {
                final now = TZDateTime.now(zoneLocation(readerZone));
                return DateTime(now.year, now.month, now.day);
              }(),
              onDateChanged: (date) => _setStartDate(formatLocalDate(date)),
              onSearchChanged: (value) =>
                  _setStateAndReplace(() => _searchTerm = value),
            ),
            if (_customerId != null || _inventoryId != null) ...[
              const SizedBox(height: 8),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: [
                  if (_customerId != null)
                    InputChip(
                      label: Text(
                        _loadingCustomerName
                            ? 'Customer: loading...'
                            : 'Customer: ${_customerName ?? '#$_customerId'}',
                      ),
                      deleteIcon: const Icon(Icons.close),
                      onDeleted: () => _setStateAndReplace(() {
                        _customerId = null;
                        _customerName = null;
                      }),
                    ),
                  if (_inventoryId != null)
                    InputChip(
                      label: Text(
                        _loadingInventoryName
                            ? 'Inventory: loading...'
                            : 'Inventory: ${_inventoryName ?? '#$_inventoryId'}',
                      ),
                      deleteIcon: const Icon(Icons.close),
                      onDeleted: () => _setStateAndReplace(() {
                        _inventoryId = null;
                        _inventoryName = null;
                      }),
                    ),
                ],
              ),
            ],
            if (canManage || canManageGlobal) ...[
              const SizedBox(height: 8),
              Align(
                alignment: Alignment.centerLeft,
                child: SegmentedButton<String>(
                  showSelectedIcon: false,
                  segments: const [
                    ButtonSegment(value: 'active', label: Text('Active')),
                    ButtonSegment(value: 'deleted', label: Text('Trash')),
                    ButtonSegment(value: 'all', label: Text('All')),
                  ],
                  selected: {_statusFilter},
                  onSelectionChanged: (selection) {
                    _setStateAndReplace(() {
                      _statusFilter = selection.first;
                    });
                  },
                ),
              ),
            ],
            if (actionError != null) ...[
              const SizedBox(height: 16),
              ErrorDisplay.fromException(actionError),
            ],
            PagedListSection<EventResponse>(
              provider: eventListProvider(query),
              loadMore: () => ref
                  .read(eventListProvider(query).notifier)
                  .loadMore(userInitiated: true),
              onRetry: () => ref.invalidate(eventListProvider(query)),
              columns: _columns(
                currentUserId,
                readerZone,
                showOrganization: isAllOrganizations,
                showDeletedColumns: _statusFilter != 'active',
                canJoin: (event) {
                  if (event.isRsvpClosed) return false;
                  if (!canAssignSelf || currentUserId == null) return false;
                  if (event.organization.organizationId != myOrgId) {
                    return false;
                  }
                  final isManager =
                      canManageGlobal ||
                      (canManage &&
                          event.organization.organizationId == myOrgId);
                  final hasRsvpRow = event.rsvps.any(
                    (r) => r.userId == currentUserId,
                  );
                  return event.openInvitation || hasRsvpRow || isManager;
                },
                disabledMessage: (event) {
                  if (event.isRsvpClosed) {
                    return 'This event is too far in the past to RSVP.';
                  }
                  if (!canAssignSelf) return 'No permission to RSVP';
                  if (currentUserId == null) return 'No permission to RSVP';
                  if (event.organization.organizationId != myOrgId) {
                    return 'Cannot join — not in organization';
                  }
                  final isManager =
                      canManageGlobal ||
                      (canManage &&
                          event.organization.organizationId == myOrgId);
                  final hasRsvpRow = event.rsvps.any(
                    (r) => r.userId == currentUserId,
                  );
                  final canJoin =
                      event.openInvitation || hasRsvpRow || isManager;
                  if (canJoin) return null;
                  return 'Invitation required';
                },
              ),
              idOf: (event) => event.eventId,
              emptyMessage: _statusFilter == 'deleted'
                  ? 'No deleted events found.'
                  : _statusFilter == 'all'
                  ? 'No events found.'
                  : 'No events found.',
              // The event table is compact enough to stay tabular below the global
              // desktop breakpoint.
              tableMinWidth: 800,
              filtered: _searchTerm.isNotEmpty,
              sortBy: _sortBy,
              sortOrder: _sortOrder,
              onSort: _onSort,
              actions: (canManage || canManageGlobal)
                  ? (context, event) => event.deletedAt != null
                        ? [
                            ListRowAction(
                              icon: Icons.restore,
                              label: 'Restore',
                              onPressed: () => unawaited(_restoreEvent(event)),
                            ),
                          ]
                        : [
                            ListRowAction(
                              icon: Icons.edit,
                              label: 'Edit',
                              onPressed: () => context.go(
                                AppRoutes.eventEditPath(event.eventId),
                              ),
                            ),
                            ListRowAction(
                              icon: Icons.delete,
                              label: 'Delete',
                              isDestructive: true,
                              onPressed: () => unawaited(_confirmDelete(event)),
                            ),
                          ]
                  : null,
            ),
          ],
        ),
      ),
    );
  }
}

class _RsvpCell extends StatelessWidget {
  const _RsvpCell({
    required this.event,
    required this.currentUserId,
    required this.onRsvp,
    required this.enabled,
    this.disabledMessage,
  });

  final EventResponse event;
  final int? currentUserId;
  final ValueChanged<String> onRsvp;
  final bool enabled;
  final String? disabledMessage;

  @override
  Widget build(BuildContext context) {
    final mine = currentUserId == null
        ? null
        : event.rsvps
              .where((rsvp) => rsvp.userId == currentUserId)
              .firstOrNull
              ?.availability;
    return RsvpButtons(
      currentAvailability: mine,
      onSelected: onRsvp,
      wrap: false,
      enabled: enabled,
      disabledMessage: disabledMessage,
    );
  }
}

/// Compatibility alias: clearing a response now posts `needs_action`.
const String kRsvpCleared = RsvpAvailability.needsAction;
