package io.github.edmaputra.iam.application.service;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.transaction.annotation.Transactional;

import io.github.edmaputra.iam.application.port.in.ManageUserUseCase;
import io.github.edmaputra.iam.application.port.in.UserCommands.AssignUserRoleCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.AssignUserRolesCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.ChangeUserStatusCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.CreateUserCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.UpdateUserCommand;
import io.github.edmaputra.iam.domain.model.Group;
import io.github.edmaputra.iam.domain.model.GroupId;
import io.github.edmaputra.iam.domain.model.PageQuery;
import io.github.edmaputra.iam.domain.model.PagedResult;
import io.github.edmaputra.iam.domain.model.User;
import io.github.edmaputra.iam.domain.model.UserFilter;
import io.github.edmaputra.iam.domain.model.UserId;
import io.github.edmaputra.iam.domain.model.UserRoleAssignment;
import io.github.edmaputra.iam.domain.repository.RelationTupleRepository;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;

/**
 * Composite application service facade implementing {@link ManageUserUseCase}.
 * Coordinates user account lifecycle, role assignments, and group memberships
 * by delegating to specialized collaborator services.
 *
 * @author edmaputra
 * @since 0.0.1
 */
public class UserManagementService implements ManageUserUseCase {

	private final UserAccountService userAccountService;
	private final UserRoleAssignmentService userRoleAssignmentService;
	private final UserGroupMembershipService userGroupMembershipService;
	private final ScopedUserCreationService scopedUserCreationService;
	private final RelationTupleRepository relationTupleRepository;

	/**
	 * Canonical constructor with specialized collaborator services.
	 *
	 * @param userAccountService         the user account lifecycle service
	 * @param userRoleAssignmentService  the user role assignment service
	 * @param userGroupMembershipService the user group membership service
	 */
	public UserManagementService(
			UserAccountService userAccountService,
			UserRoleAssignmentService userRoleAssignmentService,
			UserGroupMembershipService userGroupMembershipService) {
		this(userAccountService, userRoleAssignmentService, userGroupMembershipService, null);
	}

	/**
	 * Canonical constructor with transactional scope assignment on user creation.
	 *
	 * @param userAccountService         the user account lifecycle service
	 * @param userRoleAssignmentService  the user role assignment service
	 * @param userGroupMembershipService the user group membership service
	 * @param scopedUserCreationService  the scoped creation service, or null for the legacy path
	 */
	public UserManagementService(
			UserAccountService userAccountService,
			UserRoleAssignmentService userRoleAssignmentService,
			UserGroupMembershipService userGroupMembershipService,
			ScopedUserCreationService scopedUserCreationService) {
		this(userAccountService, userRoleAssignmentService, userGroupMembershipService,
				scopedUserCreationService, null);
	}

	/**
	 * Canonical constructor with tuple cleanup on user deletion.
	 *
	 * @param userAccountService         the user account lifecycle service
	 * @param userRoleAssignmentService  the user role assignment service
	 * @param userGroupMembershipService the user group membership service
	 * @param scopedUserCreationService  the scoped creation service, or null for the legacy path
	 * @param relationTupleRepository    the relation tuple repository, or null to skip cleanup
	 */
	public UserManagementService(
			UserAccountService userAccountService,
			UserRoleAssignmentService userRoleAssignmentService,
			UserGroupMembershipService userGroupMembershipService,
			ScopedUserCreationService scopedUserCreationService,
			RelationTupleRepository relationTupleRepository) {
		this.userAccountService = Objects.requireNonNull(userAccountService, "UserAccountService must not be null.");
		this.userRoleAssignmentService = Objects.requireNonNull(userRoleAssignmentService, "UserRoleAssignmentService must not be null.");
		this.userGroupMembershipService = Objects.requireNonNull(userGroupMembershipService, "UserGroupMembershipService must not be null.");
		this.scopedUserCreationService = scopedUserCreationService;
		this.relationTupleRepository = relationTupleRepository;
	}

	@Override
	@Transactional
	public User createUser(CreateUserCommand command) {
		return scopedUserCreationService != null
				? scopedUserCreationService.createUser(command)
				: userAccountService.createUser(command);
	}

	@Override
	@Transactional(readOnly = true)
	public User getUserById(UserId id) {
		return userAccountService.getUserById(id);
	}

	@Override
	@Transactional(readOnly = true)
	public User getUserByEmail(String email) {
		return userAccountService.getUserByEmail(email);
	}

	@Override
	@Transactional
	public User updateUser(UpdateUserCommand command) {
		return userAccountService.updateUser(command);
	}

	@Override
	@Transactional
	public User changeUserStatus(ChangeUserStatusCommand command) {
		return userAccountService.changeUserStatus(command);
	}

	@Override
	@Transactional
	public void deleteUser(UserId id) {
		userAccountService.deleteUser(id);
		if (relationTupleRepository != null) {
			relationTupleRepository.deleteByResource(ResourceRef.of(ScopedResourceTypes.USER, id.value()));
		}
	}

	@Override
	@Transactional
	public UserRoleAssignment assignRole(AssignUserRoleCommand command) {
		return userRoleAssignmentService.assignRole(command);
	}

	@Override
	@Transactional
	public List<UserRoleAssignment> assignRoles(AssignUserRolesCommand command) {
		return userRoleAssignmentService.assignRoles(command);
	}

	@Override
	@Transactional
	public void revokeRole(UUID assignmentId) {
		userRoleAssignmentService.revokeRole(assignmentId);
	}

	@Override
	@Transactional(readOnly = true)
	public List<UserRoleAssignment> getRoleAssignments(UserId userId) {
		return userRoleAssignmentService.getRoleAssignments(userId);
	}

	@Override
	@Transactional
	public void addUserToGroup(GroupId groupId, UserId userId) {
		userGroupMembershipService.addUserToGroup(groupId, userId);
	}

	@Override
	@Transactional
	public void removeUserFromGroup(GroupId groupId, UserId userId) {
		userGroupMembershipService.removeUserFromGroup(groupId, userId);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Group> getUserGroups(UserId userId) {
		return userGroupMembershipService.getUserGroups(userId);
	}

	@Override
	@Transactional(readOnly = true)
	public PagedResult<User> getUsers(UserFilter filter, PageQuery pageQuery) {
		return userAccountService.getUsers(filter, pageQuery);
	}
}
