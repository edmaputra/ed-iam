package io.github.edmaputra.iam.application.port.in;

import java.util.List;
import java.util.Objects;

import io.github.edmaputra.iam.domain.model.RoleId;
import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.model.UserId;
import io.github.edmaputra.iam.domain.model.UserStatus;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Commands for administrative user lifecycle, status changes, and role/group assignments.
 *
 * @author edmaputra
 * @since 0.0.1
 */
public final class UserCommands {

	private UserCommands() {}

	/**
	 * Command to provision a new user account.
	 *
	 * @param email              user email address
	 * @param password           raw initial password (optional for SSO users)
	 * @param fullName           user display name
	 * @param platformSuperAdmin whether user has global superadmin privileges
	 * @param scopeNodeIds       optional scope nodes to assign to the new user
	 * @author edmaputra
	 * @since 0.0.1
	 */
	public record CreateUserCommand(
			String email,
			String password,
			String fullName,
			boolean platformSuperAdmin,
			List<ScopeNodeId> scopeNodeIds) {

		public CreateUserCommand {
			Objects.requireNonNull(email, "Email must not be null.");
			Objects.requireNonNull(fullName, "FullName must not be null.");
			if (email.isBlank()) {
				throw new IllegalArgumentException("Email must not be blank.");
			}
			if (fullName.isBlank()) {
				throw new IllegalArgumentException("FullName must not be blank.");
			}
			scopeNodeIds = scopeNodeIds == null ? List.of() : List.copyOf(scopeNodeIds);
			if (scopeNodeIds.stream().anyMatch(Objects::isNull)) {
				throw new IllegalArgumentException("Scope node IDs must not contain null entries.");
			}
		}

		/**
		 * Creates a command without scope assignments.
		 *
		 * @param email              user email address
		 * @param password           raw initial password
		 * @param fullName           user display name
		 * @param platformSuperAdmin whether user has global superadmin privileges
		 */
		public CreateUserCommand(
				String email,
				String password,
				String fullName,
				boolean platformSuperAdmin) {
			this(email, password, fullName, platformSuperAdmin, List.of());
		}
	}

	/**
	 * Command to update user profile information.
	 *
	 * @param userId   the user ID
	 * @param fullName updated display name
	 * @author edmaputra
	 * @since 0.0.1
	 */
	public record UpdateUserCommand(UserId userId, String fullName) {
		public UpdateUserCommand {
			Objects.requireNonNull(userId, "UserId must not be null.");
			Objects.requireNonNull(fullName, "FullName must not be null.");
			if (fullName.isBlank()) {
				throw new IllegalArgumentException("FullName must not be blank.");
			}
		}
	}

	/**
	 * Command to transition user status (active, suspended, deactivated).
	 *
	 * @param userId the user ID
	 * @param status the target user status
	 * @author edmaputra
	 * @since 0.0.1
	 */
	public record ChangeUserStatusCommand(UserId userId, UserStatus status) {
		public ChangeUserStatusCommand {
			Objects.requireNonNull(userId, "UserId must not be null.");
			Objects.requireNonNull(status, "UserStatus must not be null.");
		}
	}

	/**
	 * Command to assign a role to a user.
	 *
	 * @param userId      the target user ID
	 * @param roleId      the role ID to assign
	 * @param tenantId    the tenant context
	 * @param scopeNodeId optional organizational scope boundary
	 * @author edmaputra
	 * @since 0.0.1
	 */
	public record AssignUserRoleCommand(
			UserId userId,
			RoleId roleId,
			TenantId tenantId,
			ScopeNodeId scopeNodeId) {

		public AssignUserRoleCommand {
			Objects.requireNonNull(userId, "UserId must not be null.");
			Objects.requireNonNull(roleId, "RoleId must not be null.");
			Objects.requireNonNull(tenantId, "TenantId must not be null.");
		}
	}

	/**
	 * Command to assign multiple roles to a user in a batch.
	 *
	 * @param userId      the target user ID
	 * @param assignments the list of role assignment items
	 * @author edmaputra
	 * @since 0.14.0
	 */
	public record AssignUserRolesCommand(
			UserId userId,
			List<RoleAssignmentItem> assignments) {

		public record RoleAssignmentItem(
				RoleId roleId,
				TenantId tenantId,
				ScopeNodeId scopeNodeId) {

			public RoleAssignmentItem {
				Objects.requireNonNull(roleId, "RoleId must not be null.");
				Objects.requireNonNull(tenantId, "TenantId must not be null.");
			}
		}

		public AssignUserRolesCommand {
			Objects.requireNonNull(userId, "UserId must not be null.");
			Objects.requireNonNull(assignments, "Assignments must not be null.");
			if (assignments.isEmpty()) {
				throw new IllegalArgumentException("Assignments must not be empty.");
			}
			assignments = List.copyOf(assignments);
		}
	}
}
