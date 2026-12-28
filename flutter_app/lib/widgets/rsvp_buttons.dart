import 'package:material_ui/material_ui.dart';

import '../core/theme/teven_theme.dart';
import '../models/event.dart';

/// Compact RSVP icon controls used across event surfaces.
///
/// Four actions: Yes (accepted), Maybe (tentative), No (declined), and Clear
/// (needs_action). The selected answer is filled; others are neutral. Tooltips
/// provide the label on hover and long press.
class RsvpButtons extends StatelessWidget {
  const RsvpButtons({
    super.key,
    required this.currentAvailability,
    required this.onSelected,
    this.enabled = true,
    this.wrap = true,
    this.disabledMessage,
  });

  /// The user's current RSVP availability, or null/needsAction for no response.
  final String? currentAvailability;

  /// Called with the selected [RsvpAvailability] value.
  final ValueChanged<String> onSelected;

  /// Whether buttons accept input.
  final bool enabled;

  /// Whether buttons wrap onto multiple lines when space is tight.
  final bool wrap;

  /// Shown as a tooltip for the whole control when [enabled] is false.
  final String? disabledMessage;

  @override
  Widget build(BuildContext context) {
    final current = currentAvailability == RsvpAvailability.needsAction
        ? null
        : currentAvailability;
    final showBlockTooltip = !enabled && disabledMessage != null;
    String? tooltip(String value) => showBlockTooltip ? null : value;
    final children = [
      _RsvpIconButton(
        icon: Icons.check,
        tooltip: tooltip('RSVP Yes'),
        semanticLabel: 'RSVP Yes',
        selected: current == RsvpAvailability.accepted,
        actionColor: TevenTheme.rsvpAccepted,
        enabled: enabled,
        onPressed: () => onSelected(RsvpAvailability.accepted),
      ),
      _RsvpIconButton(
        icon: Icons.question_mark,
        tooltip: tooltip('RSVP Maybe'),
        semanticLabel: 'RSVP Maybe',
        selected: current == RsvpAvailability.tentative,
        actionColor: TevenTheme.rsvpTentative,
        enabled: enabled,
        onPressed: () => onSelected(RsvpAvailability.tentative),
      ),
      _RsvpIconButton(
        icon: Icons.close,
        tooltip: tooltip('RSVP No'),
        semanticLabel: 'RSVP No',
        selected: current == RsvpAvailability.declined,
        actionColor: TevenTheme.rsvpDeclined,
        enabled: enabled,
        onPressed: () => onSelected(RsvpAvailability.declined),
      ),
      _RsvpIconButton(
        icon: Icons.undo,
        tooltip: tooltip('Clear RSVP'),
        semanticLabel: 'Clear RSVP',
        selected: false,
        actionColor: TevenTheme.rsvpClear,
        enabled: enabled && current != null,
        onPressed: () => onSelected(RsvpAvailability.needsAction),
      ),
    ];
    Widget content;
    if (!wrap) {
      content = Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          for (var i = 0; i < children.length; i++) ...[
            if (i > 0) const SizedBox(width: 4),
            children[i],
          ],
        ],
      );
    } else {
      content = Wrap(spacing: 4, runSpacing: 4, children: children);
    }
    if (showBlockTooltip) {
      return Tooltip(message: disabledMessage!, child: content);
    }
    return content;
  }
}

/// Visual size for RSVP icon buttons.
const double kRsvpButtonSize = 44;

class _RsvpIconButton extends StatelessWidget {
  const _RsvpIconButton({
    required this.icon,
    required this.tooltip,
    required this.semanticLabel,
    required this.selected,
    required this.onPressed,
    required this.enabled,
    required this.actionColor,
  });

  final IconData icon;
  final String? tooltip;
  final String semanticLabel;
  final bool selected;
  final VoidCallback onPressed;
  final bool enabled;
  final Color actionColor;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return IconButton(
      tooltip: tooltip,
      onPressed: enabled ? onPressed : null,
      padding: EdgeInsets.zero,
      constraints: const BoxConstraints(
        minWidth: kRsvpButtonSize,
        minHeight: kRsvpButtonSize,
      ),
      style: IconButton.styleFrom(
        backgroundColor: selected
            ? actionColor
            : actionColor.withValues(alpha: 0.10),
        foregroundColor: selected ? Colors.white : actionColor,
        disabledBackgroundColor: selected
            ? actionColor.withValues(alpha: 0.45)
            : scheme.surfaceContainerHighest.withValues(alpha: 0.5),
        disabledForegroundColor: selected
            ? Colors.white.withValues(alpha: 0.8)
            : scheme.outline.withValues(alpha: 0.45),
        side: BorderSide(
          color: !enabled
              ? scheme.outline.withValues(alpha: 0.25)
              : selected
              ? actionColor
              : actionColor.withValues(alpha: 0.45),
        ),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(6)),
      ),
      icon: Icon(icon, size: 18, semanticLabel: semanticLabel),
    );
  }
}
