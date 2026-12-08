package io.github.edmaputra.iam.adapter.rest;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.edmaputra.iam.adapter.rest.dto.GroupManagementDtos.GroupResponse;
import io.github.edmaputra.iam.adapter.rest.dto.SessionManagementDtos.UserLockoutResponse;
import io.github.edmaputra.iam.adapter.rest.dto.SessionManagementDtos.UserSessionDetailResponse;
import io.github.edmaputra.iam.adapter.rest.dto.UserManagementDtos.AssignUserRoleRequest;
import io.github.edmaputra.iam.adapter.rest.dto.UserManagementDtos.AssignUserRolesBatchRequest;
import io.github.edmaputra.iam.adapter.rest.dto.UserManagementDtos.AssignResourceScopesRequest;
import io.github.edmaputra.iam.adapter.rest.dto.UserManagementDtos.ChangeUserStatusRequest;
import io.github.edmaputra.iam.adapter.rest.dto.UserManagementDtos.CreateUserRequest;
import io.github.edmaputra.iam.adapter.rest.dto.UserManagementDtos.ResourceScopeResponse;
import io.github.edmaputra.iam.adapter.rest.dto.UserManagementDtos.UpdateUserRequest;
import io.github.edmaputra.iam.adapter.rest.dto.UserManagementDtos.UserResponse;
import io.github.edmaputra.iam.adapter.rest.dto.UserManagementDtos.UserRoleAssignmentResponse;
import io.github.edmaputra.iam.application.port.in.ManageLockoutUseCase;
import io.github.edmaputra.iam.application.port.in.ManageMfaUseCase;
import io.github.edmaputra.iam.application.port.in.ManageResourceScopeUseCase;
import io.github.edmaputra.iam.application.port.in.ManageSessionUseCase;
import io.github.edmaputra.iam.application.port.in.ManageUserUseCase;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.AssignResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeAllResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeResourceScopeCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.AssignUserRoleCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.AssignUserRolesCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.ChangeUserStatusCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.CreateUserCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.UpdateUserCommand;
import io.github.edmaputra.iam.domain.model.GroupId;
import io.github.edmaputra.iam.domain.model.LockoutStatus;
import io.github.edmaputra.iam.domain.model.PageQuery;
import io.github.edmaputra.iam.domain.model.PagedResult;
import io.github.edmaputra.iam.domain.model.RoleId;
import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.model.SessionId;
import io.github.edmaputra.iam.domain.model.User;
import io.github.edmaputra.iam.domain.model.UserFilter;
import io.github.edmaputra.iam.domain.model.UserId;
import io.github.edmaputra.iam.domain.model.UserRoleAssignment;
import io.github.edmaputra.iam.domain.model.UserSession;
import io.github.edmaputra.iam.domain.model.UserStatus;
import io.github.edmaputra.iam.domain.context.OperationContext;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.security.annotation.RequirePermission;
import io.github.edmaputra.iam.domain.tenancy.TenantId;
import io.github.edmaputra.iam.domain.tenancy.TenantResolutionHelper;

/**
 * REST controller for managing users, lifecycles, role assignments, group memberships,
 * active session oversight, and brute-force lockout remediation.
 *
 * @author edmaputra
 * @since 0.0.1
 */
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

	private final ManageUserUseCase manageUserUseCase;
	private final ObjectProvider<ManageSessionUseCase> manageSessionUseCaseProvider;
	private final ObjectProvider<ManageLockoutUseCase> manageLockoutUseCaseProvider;
	private final ObjectProvider<ManageMfaUseCase> manageMfaUseCaseProvider;
	private final ObjectProvider<ManageResourceScopeUseCase> manageResourceScopeUseCaseProvider;

	@Autowired
	public UserController(
			ManageUserUseCase manageUserUseCase,
			ObjectProvider<ManageSessionUseCase> manageSessionUseCaseProvider,
			ObjectProvider<ManageLockoutUseCase> manageLockoutUseCaseProvider,
			ObjectProvider<ManageMfaUseCase> manageMfaUseCaseProvider) {
		this(manageUserUseCase, manageSessionUseCaseProvider, manageLockoutUseCaseProvider,
				manageMfaUseCaseProvider, null);
	}

	public UserController(
			ManageUserUseCase manageUserUseCase,
			ObjectProvider<ManageSessionUseCase> manageSessionUseCaseProvider,
			ObjectProvider<ManageLockoutUseCase> manageLockoutUseCaseProvider,
			ObjectProvider<ManageMfaUseCase> manageMfaUseCaseProvider,
			ObjectProvider<ManageResourceScopeUseCase> manageResourceScopeUseCaseProvider) {
		this.manageUserUseCase = Objects.requireNonNull(manageUserUseCase, "ManageUserUseCase must not be null.");
		this.manageSessionUseCaseProvider = manageSessionUseCaseProvider;
		this.manageLockoutUseCaseProvider = manageLockoutUseCaseProvider;
		this.manageMfaUseCaseProvider = manageMfaUseCaseProvider;
		this.manageResourceScopeUseCaseProvider = manageResourceScopeUseCaseProvider;
	}

	public UserController(
			ManageUserUseCase manageUserUseCase,
			ObjectProvider<ManageSessionUseCase> manageSessionUseCaseProvider,
			ObjectProvider<ManageLockoutUseCase> manageLockoutUseCaseProvider) {
		this(manageUserUseCase, manageSessionUseCaseProvider, manageLockoutUseCaseProvider, null, null);
	}

	public UserController(ManageUserUseCase manageUserUseCase) {
		this(manageUserUseCase, null, null, null, null);
	}

	@PostMapping
	@RequirePermission("iam:user:create")
	public ResponseEntity<UserResponse> createUser(@Valid @RequestBody CreateUserRequest request) {
		CreateUserCommand command = new CreateUserCommand(
				request.email(),
				request.password(),
				request.fullName(),
				request.isPlatformSuperAdmin(),
				request.scopeNodeIds() != null
						? request.scopeNodeIds().stream().map(ScopeNodeId::new).toList()
						: List.of());

		User created = manageUserUseCase.createUser(command);
		return ResponseEntity.created(URI.create("/api/v1/users/" + created.getId().value()))
				.body(UserResponse.fromDomain(created));
	}

	@GetMapping("/{id}")
	@RequirePermission("iam:user:read")
	public ResponseEntity<UserResponse> getUserById(@PathVariable UUID id) {
		User user = manageUserUseCase.getUserById(new UserId(id));
		return ResponseEntity.ok(UserResponse.fromDomain(user));
	}

	@GetMapping("/lookup")
	@RequirePermission("iam:user:read")
	public ResponseEntity<UserResponse> getUserByEmail(@RequestParam("email") String email) {
		User user = manageUserUseCase.getUserByEmail(email);
		return ResponseEntity.ok(UserResponse.fromDomain(user));
	}

	@GetMapping
	@RequirePermission("iam:user:read")
	public ResponseEntity<PagedResult<UserResponse>> getUsers(
			@RequestParam(value = "search", required = false) String search,
			@RequestParam(value = "username", required = false) Set<String> usernames,
			@RequestParam(value = "name", required = false) Set<String> names,
			@RequestParam(value = "status", required = false) Set<UserStatus> statuses,
			@RequestParam(value = "role", required = false) Set<String> roles,
			@RequestParam(value = "group", required = false) Set<String> groups,
			@RequestParam(value = "page", defaultValue = "0") int page,
			@RequestParam(value = "size", defaultValue = "20") int size) {
		UserFilter filter = new UserFilter(search, usernames, names, statuses, roles, groups);
		PageQuery pageQuery = PageQuery.of(page, size);
		PagedResult<User> users = manageUserUseCase.getUsers(filter, pageQuery);
		return ResponseEntity.ok(users.map(UserResponse::fromDomain));
	}

	@PutMapping("/{id}")
	@RequirePermission("iam:user:update")
	public ResponseEntity<UserResponse> updateUser(
			@PathVariable UUID id,
			@Valid @RequestBody UpdateUserRequest request) {
		UpdateUserCommand command = new UpdateUserCommand(new UserId(id), request.fullName());
		User updated = manageUserUseCase.updateUser(command);
		return ResponseEntity.ok(UserResponse.fromDomain(updated));
	}

	@PutMapping("/{id}/status")
	@RequirePermission("iam:user:update-status")
	public ResponseEntity<UserResponse> changeUserStatus(
			@PathVariable UUID id,
			@Valid @RequestBody ChangeUserStatusRequest request) {
		ChangeUserStatusCommand command = new ChangeUserStatusCommand(new UserId(id), request.status());
		User updated = manageUserUseCase.changeUserStatus(command);
		return ResponseEntity.ok(UserResponse.fromDomain(updated));
	}

	@DeleteMapping("/{id}")
	@RequirePermission("iam:user:delete")
	public ResponseEntity<Void> deleteUser(@PathVariable UUID id) {
		manageUserUseCase.deleteUser(new UserId(id));
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/roles")
	@RequirePermission("iam:user:assign-role")
	public ResponseEntity<UserRoleAssignmentResponse> assignRole(
			@PathVariable UUID id,
			@Valid @RequestBody AssignUserRoleRequest request) {
		AssignUserRoleCommand command = new AssignUserRoleCommand(
				new UserId(id),
				new RoleId(request.roleId()),
				new TenantId(request.tenantId()),
				request.scopeNodeId() != null ? new io.github.edmaputra.iam.domain.model.ScopeNodeId(request.scopeNodeId()) : null);

		UserRoleAssignment assignment = manageUserUseCase.assignRole(command);
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(UserRoleAssignmentResponse.fromDomain(assignment));
	}

	@PostMapping("/{id}/roles/batch")
	@RequirePermission("iam:user:assign-role")
	public ResponseEntity<List<UserRoleAssignmentResponse>> assignRolesBatch(
			@PathVariable UUID id,
			@Valid @RequestBody AssignUserRolesBatchRequest request) {
		List<AssignUserRolesCommand.RoleAssignmentItem> items = request.assignments().stream()
				.map(item -> new AssignUserRolesCommand.RoleAssignmentItem(
						new RoleId(item.roleId()),
						new TenantId(item.tenantId()),
						item.scopeNodeId() != null ? new ScopeNodeId(item.scopeNodeId()) : null))
				.toList();

		AssignUserRolesCommand command = new AssignUserRolesCommand(new UserId(id), items);
		List<UserRoleAssignment> assignments = manageUserUseCase.assignRoles(command);
		List<UserRoleAssignmentResponse> responses = assignments.stream()
				.map(UserRoleAssignmentResponse::fromDomain)
				.toList();

		return ResponseEntity.status(HttpStatus.CREATED).body(responses);
	}

	@DeleteMapping("/{id}/roles/{assignmentId}")
	@RequirePermission("iam:user:assign-role")
	public ResponseEntity<Void> revokeRole(
			@PathVariable UUID id,
			@PathVariable UUID assignmentId) {
		manageUserUseCase.revokeRole(assignmentId);
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/{id}/roles")
	@RequirePermission("iam:user:read")
	public ResponseEntity<List<UserRoleAssignmentResponse>> getRoleAssignments(@PathVariable UUID id) {
		List<UserRoleAssignmentResponse> responses = manageUserUseCase.getRoleAssignments(new UserId(id))
				.stream()
				.map(UserRoleAssignmentResponse::fromDomain)
				.toList();
		return ResponseEntity.ok(responses);
	}

	@PostMapping("/{id}/groups/{groupId}")
	@RequirePermission("iam:user:manage-membership")
	public ResponseEntity<Void> addUserToGroup(
			@PathVariable UUID id,
			@PathVariable UUID groupId) {
		manageUserUseCase.addUserToGroup(new GroupId(groupId), new UserId(id));
		return ResponseEntity.noContent().build();
	}

	@DeleteMapping("/{id}/groups/{groupId}")
	@RequirePermission("iam:user:manage-membership")
	public ResponseEntity<Void> removeUserFromGroup(
			@PathVariable UUID id,
			@PathVariable UUID groupId) {
		manageUserUseCase.removeUserFromGroup(new GroupId(groupId), new UserId(id));
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/{id}/groups")
	@RequirePermission("iam:user:read")
	public ResponseEntity<List<GroupResponse>> getUserGroups(@PathVariable UUID id) {
		List<GroupResponse> responses = manageUserUseCase.getUserGroups(new UserId(id))
				.stream()
				.map(GroupResponse::fromDomain)
				.toList();
		return ResponseEntity.ok(responses);
	}

	@GetMapping("/{id}/sessions")
	@RequirePermission("iam:session:read")
	public ResponseEntity<List<UserSessionDetailResponse>> getUserSessions(
			@PathVariable UUID id,
			@RequestHeader(value = "X-Tenant-ID", required = false) String headerTenantId) {
		ManageSessionUseCase sessionUseCase = manageSessionUseCaseProvider != null ? manageSessionUseCaseProvider.getIfAvailable() : null;
		if (sessionUseCase == null) {
			return ResponseEntity.ok(List.of());
		}
		TenantId tenantId = headerTenantId != null && !headerTenantId.isBlank()
				? new TenantId(UUID.fromString(headerTenantId.trim()))
				: null;
		List<UserSession> sessions = sessionUseCase.listUserSessions(new UserId(id), tenantId);
		List<UserSessionDetailResponse> responses = sessions.stream()
				.map(UserSessionDetailResponse::from)
				.toList();
		return ResponseEntity.ok(responses);
	}

	@DeleteMapping("/{id}/sessions/{sessionId}")
	@RequirePermission("iam:session:delete")
	public ResponseEntity<Void> terminateSession(
			@PathVariable UUID id,
			@PathVariable UUID sessionId) {
		ManageSessionUseCase sessionUseCase = manageSessionUseCaseProvider != null ? manageSessionUseCaseProvider.getIfAvailable() : null;
		if (sessionUseCase != null) {
			sessionUseCase.terminateSession(new UserId(id), new SessionId(sessionId));
		}
		return ResponseEntity.noContent().build();
	}

	@DeleteMapping("/{id}/sessions")
	@RequirePermission("iam:session:delete")
	public ResponseEntity<Void> terminateAllSessions(
			@PathVariable UUID id,
			@RequestHeader(value = "X-Tenant-ID", required = false) String headerTenantId) {
		ManageSessionUseCase sessionUseCase = manageSessionUseCaseProvider != null ? manageSessionUseCaseProvider.getIfAvailable() : null;
		if (sessionUseCase != null) {
			TenantId tenantId = headerTenantId != null && !headerTenantId.isBlank()
					? new TenantId(UUID.fromString(headerTenantId.trim()))
					: null;
			sessionUseCase.terminateAllUserSessions(new UserId(id), tenantId);
		}
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/{id}/lockout")
	@RequirePermission("iam:user:read")
	public ResponseEntity<UserLockoutResponse> getLockoutStatus(@PathVariable UUID id) {
		ManageLockoutUseCase lockoutUseCase = manageLockoutUseCaseProvider != null ? manageLockoutUseCaseProvider.getIfAvailable() : null;
		if (lockoutUseCase == null) {
			return ResponseEntity.ok(UserLockoutResponse.from(LockoutStatus.unlocked(0)));
		}
		LockoutStatus status = lockoutUseCase.getLockoutStatus(new UserId(id));
		return ResponseEntity.ok(UserLockoutResponse.from(status));
	}

	@PostMapping("/{id}/unlock")
	@RequirePermission("iam:user:update")
	public ResponseEntity<Void> unlockUser(@PathVariable UUID id) {
		ManageLockoutUseCase lockoutUseCase = manageLockoutUseCaseProvider != null ? manageLockoutUseCaseProvider.getIfAvailable() : null;
		if (lockoutUseCase != null) {
			lockoutUseCase.unlockUser(new UserId(id));
		}
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/mfa/reset")
	@RequirePermission("iam:user:update")
	public ResponseEntity<Void> resetMfa(@PathVariable UUID id) {
		ManageMfaUseCase mfaUseCase = manageMfaUseCaseProvider != null ? manageMfaUseCaseProvider.getIfAvailable() : null;
		if (mfaUseCase != null) {
			mfaUseCase.resetMfa(new UserId(id));
		}
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/{id}/scopes")
	@RequirePermission("iam:user:read")
	public ResponseEntity<List<ResourceScopeResponse>> getUserScopes(
			@PathVariable UUID id,
			@RequestHeader(value = "X-Tenant-ID", required = false) String headerTenantId) {
		ManageResourceScopeUseCase scopeUseCase = resourceScopeUseCase();
		if (scopeUseCase == null) {
			return ResponseEntity.ok(List.of());
		}
		TenantId tenantId = new TenantId(TenantResolutionHelper.resolveTenantId(headerTenantId, null));
		List<ResourceScopeResponse> responses = scopeUseCase
				.getScopes(tenantId, ScopedResourceTypes.USER, id)
				.stream()
				.map(ResourceScopeResponse::fromDomain)
				.toList();
		return ResponseEntity.ok(responses);
	}

	@PostMapping("/{id}/scopes")
	@RequirePermission("iam:user:assign-scope")
	public ResponseEntity<List<ResourceScopeResponse>> assignUserScopes(
			@PathVariable UUID id,
			@RequestHeader(value = "X-Tenant-ID", required = false) String headerTenantId,
			@Valid @RequestBody AssignResourceScopesRequest request) {
		ManageResourceScopeUseCase scopeUseCase = resourceScopeUseCase();
		if (scopeUseCase == null) {
			throw new IllegalStateException("Resource scope management is not configured.");
		}
		TenantId tenantId = new TenantId(TenantResolutionHelper.resolveTenantId(headerTenantId, null));
		List<ScopeNodeId> scopeNodeIds = request.scopeNodeIds().stream()
				.map(ScopeNodeId::new)
				.toList();

		List<ResourceScopeResponse> responses = scopeUseCase.assignScopes(
						new AssignResourceScopesCommand(tenantId, ScopedResourceTypes.USER, id, scopeNodeIds, null),
						OperationContext.system(tenantId))
				.stream()
				.map(ResourceScopeResponse::fromDomain)
				.toList();
		return ResponseEntity.ok(responses);
	}

	@DeleteMapping("/{id}/scopes/{scopeNodeId}")
	@RequirePermission("iam:user:assign-scope")
	public ResponseEntity<Void> revokeUserScope(
			@PathVariable UUID id,
			@PathVariable UUID scopeNodeId,
			@RequestHeader(value = "X-Tenant-ID", required = false) String headerTenantId) {
		ManageResourceScopeUseCase scopeUseCase = resourceScopeUseCase();
		if (scopeUseCase == null) {
			throw new IllegalStateException("Resource scope management is not configured.");
		}
		TenantId tenantId = new TenantId(TenantResolutionHelper.resolveTenantId(headerTenantId, null));
		scopeUseCase.revokeScope(
				new RevokeResourceScopeCommand(
						tenantId, ScopedResourceTypes.USER, id, new ScopeNodeId(scopeNodeId)),
				OperationContext.system(tenantId));
		return ResponseEntity.noContent().build();
	}

	@DeleteMapping("/{id}/scopes")
	@RequirePermission("iam:user:assign-scope")
	public ResponseEntity<Void> revokeAllUserScopes(
			@PathVariable UUID id,
			@RequestHeader(value = "X-Tenant-ID", required = false) String headerTenantId) {
		ManageResourceScopeUseCase scopeUseCase = resourceScopeUseCase();
		if (scopeUseCase == null) {
			throw new IllegalStateException("Resource scope management is not configured.");
		}
		TenantId tenantId = new TenantId(TenantResolutionHelper.resolveTenantId(headerTenantId, null));
		scopeUseCase.revokeAllScopes(
				new RevokeAllResourceScopesCommand(tenantId, ScopedResourceTypes.USER, id),
				OperationContext.system(tenantId));
		return ResponseEntity.noContent().build();
	}

	private ManageResourceScopeUseCase resourceScopeUseCase() {
		return manageResourceScopeUseCaseProvider != null
				? manageResourceScopeUseCaseProvider.getIfAvailable()
				: null;
	}
}
