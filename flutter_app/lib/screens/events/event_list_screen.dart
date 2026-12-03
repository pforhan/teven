import 'dart:async' show unawaited;

import 'package:flutter/material.dart';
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
import '../../widgets/debounced_search_field.dart';
import '../../widgets/error_display.dart';
import '../../widgets/list_screen_header.dart';
import '../../widgets/paged_list_view.dart';
import '../../widgets/picker_fields.dart';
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

  @override
  ConsumerState<EventListScreen> createState() => _EventListScreenState();
}

class _EventListScreenState extends ConsumerState<EventListScreen> {
  static const String _defaultSortBy = 'startsAt';
  static const SortOrder _defaultSortOrder = SortOrder.asc;

  late String _startDate = widget.initialStartDate ?? _todayLocal();
  late String _endDate = widget.initialEndDate ?? _twoWeeksFrom(_todayLocal());
  bool _datesSyncedToReaderZone = false;
  bool _didNormalizeUrl = false;

  late final TextEditingController _startDateController = TextEditingController(
    text: _startDate,
  );
  late final TextEditingController _endDateController = TextEditingController(
    text: _endDate,
  );

  late String _searchTerm = widget.initialSearch ?? '';
  late String _sortBy = _normalizeSortBy(widget.initialSortBy);
  late SortOrder _sortOrder = _normalizeSortOrder(widget.initialSortOrder);
  late int? _customerId = widget.initialCustomerId;
  late int? _inventoryId = widget.initialInventoryId;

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
    _startDateController.dispose();
    _endDateController.dispose();
    super.dispose();
  }

  static String _todayLocal() => formatLocalDate(DateTime.now());

  static String _twoWeeksFrom(String start) {
    final parsed = DateTime.tryParse(start);
    if (parsed == null) return start;
    final end = DateTime(parsed.year, parsed.month, parsed.day + 14);
    return formatLocalDate(end);
  }

  static String _normalizeSortBy(String? value) =>
      value == 'title' || value == 'startsAt' ? value! : _defaultSortBy;

  static SortOrder _normalizeSortOrder(String? value) => switch (value) {
    'desc' => SortOrder.desc,
    'asc' => SortOrder.asc,
    _ => _defaultSortOrder,
  };

  String _readerZoneToday() {
    final tz = ref.read(timeZoneControllerProvider).value;
    if (tz == null) return formatLocalDate(DateTime.now());
    return formatLocalDate(TZDateTime.now(zoneLocation(tz.effectiveZone)));
  }

  String _canonicalLocation() => AppRoutes.eventListPath(
    startDate: _startDate,
    endDate: _endDate,
    search: _searchTerm.isEmpty ? null : _searchTerm,
    sortBy: _sortBy,
    sortOrder: _sortOrder.wireName,
    customerId: _customerId,
    inventoryId: _inventoryId,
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

  void _setRange(String start, String end) {
    _setStateAndReplace(() {
      _startDate = start;
      _endDate = end;
      _startDateController.text = start;
      _endDateController.text = end;
    });
  }

  void _shiftEarlier() {
    final start = DateTime.tryParse(_startDate);
    if (start == null) return;
    final newStart = DateTime(start.year, start.month, start.day - 28);
    _setRange(formatLocalDate(newStart), _startDate);
  }

  void _shiftLater() {
    final end = DateTime.tryParse(_endDate);
    if (end == null) return;
    final newEnd = DateTime(end.year, end.month, end.day + 28);
    _setRange(_endDate, formatLocalDate(newEnd));
  }

  void _resetToday() {
    final today = _readerZoneToday();
    _setRange(today, _twoWeeksFrom(today));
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
          'Are you sure you want to delete "${event.title}"? This cannot be '
          'undone.',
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
    } on ApiException catch (error) {
      if (!mounted) return;
      _showRsvpSnackBar(error.message, isError: true);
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
    required bool Function(EventResponse) canJoin,
    required String? Function(EventResponse) disabledMessage,
  }) => [
    ListColumn<EventResponse>(
      key: 'title',
      label: 'Title',
      sortable: true,
      // The original gated the hover actions on the hovered row, which
      // `ResponsiveListView` already does for `actions` — the actions live in
      // their own column here rather than absolutely positioned over the title,
      // for the same reason as the customer screen.
      render: (context, event) => RecordLinkButton(
        label: event.title,
        onPressed: () => context.go(AppRoutes.eventDetailsPath(event.eventId)),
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
            _endDate = _twoWeeksFrom(today);
            _startDateController.text = _startDate;
            _endDateController.text = _endDate;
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
            _Filters(
              initialSearch: _searchTerm,
              onSearch: (value) =>
                  _setStateAndReplace(() => _searchTerm = value),
              startDateController: _startDateController,
              endDateController: _endDateController,
              onStartDateChanged: (value) =>
                  _setStateAndReplace(() => _startDate = value),
              onEndDateChanged: (value) =>
                  _setStateAndReplace(() => _endDate = value),
              onToday: _resetToday,
              onEarlier: _shiftEarlier,
              onLater: _shiftLater,
              customerId: _customerId,
              customerName: _customerName,
              loadingCustomerName: _loadingCustomerName,
              onClearCustomer: _customerId == null
                  ? null
                  : () => _setStateAndReplace(() {
                      _customerId = null;
                      _customerName = null;
                    }),
              inventoryId: _inventoryId,
              inventoryName: _inventoryName,
              loadingInventoryName: _loadingInventoryName,
              onClearInventory: _inventoryId == null
                  ? null
                  : () => _setStateAndReplace(() {
                      _inventoryId = null;
                      _inventoryName = null;
                    }),
            ),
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
              emptyMessage: 'No events found.',
              // The event table is compact enough to stay tabular below the global
              // desktop breakpoint.
              tableMinWidth: 800,
              filtered: _searchTerm.isNotEmpty,
              sortBy: _sortBy,
              sortOrder: _sortOrder,
              onSort: _onSort,
              actions: canManage
                  ? (context, event) => [
                      ListRowAction(
                        icon: Icons.edit,
                        label: 'Edit',
                        onPressed: () =>
                            context.go(AppRoutes.eventEditPath(event.eventId)),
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
            const SizedBox(height: 16),
            _RangeQuickLinks(onEarlier: _shiftEarlier, onLater: _shiftLater),
          ],
        ),
      ),
    );
  }
}

/// Search, date range, quick links, and active entity filter chips.
class _Filters extends StatelessWidget {
  const _Filters({
    required this.initialSearch,
    required this.onSearch,
    required this.startDateController,
    required this.endDateController,
    required this.onStartDateChanged,
    required this.onEndDateChanged,
    required this.onToday,
    required this.onEarlier,
    required this.onLater,
    required this.customerId,
    required this.customerName,
    required this.loadingCustomerName,
    required this.onClearCustomer,
    required this.inventoryId,
    required this.inventoryName,
    required this.loadingInventoryName,
    required this.onClearInventory,
  });

  final String initialSearch;
  final ValueChanged<String> onSearch;
  final TextEditingController startDateController;
  final TextEditingController endDateController;
  final ValueChanged<String> onStartDateChanged;
  final ValueChanged<String> onEndDateChanged;
  final VoidCallback onToday;
  final VoidCallback onEarlier;
  final VoidCallback onLater;
  final int? customerId;
  final String? customerName;
  final bool loadingCustomerName;
  final VoidCallback? onClearCustomer;
  final int? inventoryId;
  final String? inventoryName;
  final bool loadingInventoryName;
  final VoidCallback? onClearInventory;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 16),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: 12,
          runSpacing: 12,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            DebouncedSearchField(
              hintText: 'Search events...',
              onChanged: onSearch,
              initialValue: initialSearch,
            ),
            OutlinedButton.icon(
              onPressed: () => context.go(AppRoutes.events),
              icon: const Icon(Icons.calendar_month),
              label: const Text('Calendar view'),
            ),
          ],
        ),
        const SizedBox(height: 12),
        Wrap(
          spacing: 12,
          runSpacing: 12,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 260),
              child: DateField(
                controller: startDateController,
                label: 'Start Date',
                onChanged: (picked) {
                  if (picked != null) {
                    onStartDateChanged(formatLocalDate(picked));
                  }
                },
              ),
            ),
            ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 260),
              child: DateField(
                controller: endDateController,
                label: 'End Date',
                onChanged: (picked) {
                  if (picked != null) {
                    onEndDateChanged(formatLocalDate(picked));
                  }
                },
              ),
            ),
            OutlinedButton(onPressed: onToday, child: const Text('Today')),
          ],
        ),
        const SizedBox(height: 8),
        _RangeQuickLinks(onEarlier: onEarlier, onLater: onLater),
        if (customerId != null || inventoryId != null) ...[
          const SizedBox(height: 12),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              if (customerId != null)
                _FilterChip(
                  label: loadingCustomerName
                      ? 'Customer #$customerId'
                      : 'Customer: ${customerName ?? '#$customerId'}',
                  onClear: onClearCustomer,
                ),
              if (inventoryId != null)
                _FilterChip(
                  label: loadingInventoryName
                      ? 'Inventory #$inventoryId'
                      : 'Inventory: ${inventoryName ?? '#$inventoryId'}',
                  onClear: onClearInventory,
                ),
            ],
          ),
        ],
      ],
    ),
  );
}

class _RangeQuickLinks extends StatelessWidget {
  const _RangeQuickLinks({required this.onEarlier, required this.onLater});

  final VoidCallback onEarlier;
  final VoidCallback onLater;

  @override
  Widget build(BuildContext context) => Wrap(
    spacing: 8,
    runSpacing: 8,
    children: [
      TextButton.icon(
        onPressed: onEarlier,
        icon: const Icon(Icons.chevron_left),
        label: const Text('Earlier'),
      ),
      TextButton.icon(
        onPressed: onLater,
        icon: const Icon(Icons.chevron_right),
        label: const Text('Later'),
        iconAlignment: IconAlignment.end,
      ),
    ],
  );
}

class _FilterChip extends StatelessWidget {
  const _FilterChip({required this.label, required this.onClear});

  final String label;
  final VoidCallback? onClear;

  @override
  Widget build(BuildContext context) => InputChip(
    label: Text(label),
    onDeleted: onClear,
    deleteIcon: const Icon(Icons.close, size: 18),
  );
}

/// This user's RSVP controls for one event row.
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
