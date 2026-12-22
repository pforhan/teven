package alphainterplanetary.teven.core.security

enum class Permission {
  // Role Assignment Permissions
  /** Allows a user to assign the SuperAdmin role. */
  CAN_ASSIGN_SUPERADMIN,
  /** Allows a user to assign the Organizer role. */
  CAN_ASSIGN_ORGANIZER,
  /** Allows a user to assign the Staff role. */
  CAN_ASSIGN_STAFF,

  // User Management
  /** Allows a user to view and edit their own profile information. */
  MANAGE_USERS_SELF,

  /** Allows a user to view other users within their own organization. */
  VIEW_USERS_ORGANIZATION,

  /** Allows a user to create, edit, and deactivate other users within their own organization. */
  MANAGE_USERS_ORGANIZATION,

  /** Allows a user to view all users across all organizations. Typically for Super Admins. */
  VIEW_USERS_GLOBAL,

  /** Allows a user to create, edit, and deactivate users across all organizations. Typically for Super Admins. */
  MANAGE_USERS_GLOBAL,

  /** Allows a user to send or delete user invitations for their organization. */
  MANAGE_INVITATIONS_ORGANIZATION,
  /** Allows a user to send or delete user invitations for any organization. */
  MANAGE_INVITATIONS_GLOBAL,

  // Organization Management
  /** Allows a user to view all organizations in the system. */
  VIEW_ORGANIZATIONS_GLOBAL,

  /** Allows a user to create, edit, and deactivate organizations. */
  MANAGE_ORGANIZATIONS_GLOBAL,

  /** Allows a user to manage their own organization. */
  MANAGE_ORGANIZATION,

  // Customer Management
  /** Allows a user to view customers within their own organization. */
  VIEW_CUSTOMERS_ORGANIZATION,

  /** Allows a user to create, edit, and delete customers within their own organization. */
  MANAGE_CUSTOMERS_ORGANIZATION,

  /** Allows a user to view all customers across all organizations. Typically for Super Admins. */
  VIEW_CUSTOMERS_GLOBAL,

  /** Allows a user to create, edit, and delete customers across all organizations. Typically for Super Admins. */
  MANAGE_CUSTOMERS_GLOBAL,

  // Event Management
  /**
   * Allows a user to view effectively open events within their own organization.
   * Does not grant access to locked-down events unless the user has an RSVP row
   * or manage permission in scope.
   */
  VIEW_EVENTS_ORGANIZATION,

  /**
   * Allows a user to create, edit, delete, and view events within their own
   * organization, including locked-down events.
   */
  MANAGE_EVENTS_ORGANIZATION,

  /**
   * Allows a user to view effectively open events across all organizations.
   * Does not grant access to locked-down events unless the user has an RSVP row
   * or manage permission in scope.
   */
  VIEW_EVENTS_GLOBAL,

  /**
   * Allows a user to create, edit, delete, and view events across all
   * organizations, including locked-down events.
   */
  MANAGE_EVENTS_GLOBAL,

  /** Allows a user to assign staff members to events within their own organization. */
  ASSIGN_STAFF_TO_EVENTS_ORGANIZATION,

  /**
   * Allows a user to RSVP themselves to visible/joinable events within their
   * own organization, subject to event visibility and invitation rules.
   */
  ASSIGN_TO_EVENTS_SELF,

  // Inventory Management
  /** Allows a user to view inventory items within their own organization. */
  VIEW_INVENTORY_ORGANIZATION,

  /** Allows a user to create, edit, and delete inventory items within their own organization. */
  MANAGE_INVENTORY_ORGANIZATION,

  /** Allows a user to view all inventory items across all organizations. Typically for Super Admins. */
  VIEW_INVENTORY_GLOBAL,

  /** Allows a user to create, edit, and delete inventory items across all organizations. Typically for Super Admins. */
  MANAGE_INVENTORY_GLOBAL,

  // Reporting
  /** Allows a user to view and generate reports for their own organization. */
  VIEW_REPORTS_ORGANIZATION,
  /** Allows a user to view and generate reports across all organizations. */
  VIEW_REPORTS_GLOBAL,

  // Audit
  /** Allows a user to view audit logs for their own organization. */
  VIEW_AUDIT_ORGANIZATION,
  /** Allows a user to view audit logs across all organizations. */
  VIEW_AUDIT_GLOBAL,
}