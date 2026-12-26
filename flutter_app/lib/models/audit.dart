import 'package:freezed_annotation/freezed_annotation.dart';

part 'audit.freezed.dart';
part 'audit.g.dart';

/// One append-only audit log entry.
///
/// Actor identity is resolved at read time; deactivated actors are marked
/// [actorDeleted] so the UI can render "Name (deleted)" without losing history.
@freezed
abstract class AuditLogEntryResponse with _$AuditLogEntryResponse {
  const factory AuditLogEntryResponse({
    required int id,
    int? actorUserId,
    String? actorDisplayName,
    String? actorUsername,
    @Default(false) bool actorDeleted,
    int? organizationId,
    required String entityType,
    required int entityId,
    required String action,

    /// Optional structured action details.
    Map<String, dynamic>? details,
    required String createdAt,
  }) = _AuditLogEntryResponse;

  factory AuditLogEntryResponse.fromJson(Map<String, dynamic> json) =>
      _$AuditLogEntryResponseFromJson(json);
}
