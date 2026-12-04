package io.github.edmaputra.iam.application.service;

import java.util.List;
import java.util.Objects;

import org.springframework.transaction.annotation.Transactional;

import io.github.edmaputra.iam.application.port.in.ManageResourceScopeUseCase;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.AssignResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.CreateUserCommand;
import io.github.edmaputra.iam.domain.context.OperationContext;
import io.github.edmaputra.iam.domain.exception.AccessDeniedException;
import io.github.edmaputra.iam.domain.exception.ScopeNodeNotFoundException;
import io.github.edmaputra.iam.domain.model.ScopeNode;
import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.model.User;
import io.github.edmaputra.iam.domain.repository.ScopeNodeRepository;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.security.CurrentActor;
import io.github.edmaputra.iam.domain.security.CurrentActorProvider;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Creates a user and assigns its scope tuples in a single transaction.
 *
 * <p>A bounded actor must state which scope the new user belongs to, otherwise every subsequent
 * read of that user would return 404. When the actor's boundary contains exactly one scope node,
 * that node is used as the default. A trusted actorless call keeps the legacy behavior and only
 * writes tuples when scope nodes are supplied.</p>
 *
 * @author edmaputra
 * @since 0.15.0
 */
public class ScopedUserCreationService {

	private final UserAccountService userAccountService;
	private final ManageResourceScopeUseCase manageResourceScopeUseCase;
	private final ScopeNodeRepository scopeNodeRepository;
	private final UserVisibilityPolicy visibilityPolicy;
	private final CurrentActorProvider currentActorProvider;

	/**
	 * Creates the service.
	 *
	 * @param userAccountService          the user account lifecycle service
	 * @param manageResourceScopeUseCase  the resource scope use case
	 * @param scopeNodeRepository         the scope node repository
	 * @param visibilityPolicy            the user visibility policy
	 * @param currentActorProvider        provider for the current actor, or null
	 */
	public ScopedUserCreationService(
			UserAccountService userAccountService,
			ManageResourceScopeUseCase manageResourceScopeUseCase,
			ScopeNodeRepository scopeNodeRepository,
			UserVisibilityPolicy visibilityPolicy,
			CurrentActorProvider currentActorProvider) {
		this.userAccountService = Objects.requireNonNull(userAccountService, "UserAccountService must not be null.");
		this.manageResourceScopeUseCase = manageResourceScopeUseCase;
		this.scopeNodeRepository = scopeNodeRepository;
		this.visibilityPolicy = visibilityPolicy != null ? visibilityPolicy : UserVisibilityPolicy.disabled();
		this.currentActorProvider = currentActorProvider;
	}

	/**
	 * Creates a user and, when required, writes its scope tuples.
	 *
	 * @param command the create command, optionally carrying scope node IDs
	 * @return the created user
	 * @throws IllegalArgumentException when a bounded actor omits the scope node
	 * @throws AccessDeniedException    when a supplied scope node is outside the actor boundary
	 */
	@Transactional
	public User createUser(CreateUserCommand command) {
		Objects.requireNonNull(command, "CreateUserCommand must not be null.");

		ScopeBoundary boundary = visibilityPolicy.currentBoundary();
		boolean bounded = boundary != null && !boundary.unrestricted();

		List<ScopeNodeId> scopeNodeIds = resolveScopeNodeIds(command.scopeNodeIds(), boundary, bounded);
		if (!scopeNodeIds.isEmpty() && (manageResourceScopeUseCase == null || scopeNodeRepository == null)) {
			throw new IllegalStateException(
					"Resource scope management is not configured; cannot assign scopes on user creation.");
		}
		boolean enforceBoundary = bounded && visibilityPolicy.isEnforcing();
		if (enforceBoundary) {
			for (ScopeNodeId scopeNodeId : scopeNodeIds) {
				if (!boundary.coversScopeNode(scopeNodeId)) {
					throw new AccessDeniedException(
							"Access denied: scope node " + scopeNodeId.value() + " is outside the actor boundary.");
				}
			}
		}

		User created = userAccountService.createUser(command);

		if (!scopeNodeIds.isEmpty()) {
			TenantId tenantId = resolveTenant(boundary, scopeNodeIds);
			manageResourceScopeUseCase.assignScopes(
					new AssignResourceScopesCommand(
							tenantId,
							ScopedResourceTypes.USER,
							created.getId().value(),
							scopeNodeIds,
							resolveActorId()),
					OperationContext.system(tenantId));
		}

		return created;
	}

	private List<ScopeNodeId> resolveScopeNodeIds(
			List<ScopeNodeId> requested, ScopeBoundary boundary, boolean bounded) {
		if (requested != null && !requested.isEmpty()) {
			return requested;
		}
		if (!bounded) {
			return List.of();
		}
		if (boundary.scopeNodeIds().size() == 1) {
			return List.of(new ScopeNodeId(boundary.scopeNodeIds().iterator().next()));
		}
		throw new IllegalArgumentException(
				"scopeNodeIds is required when creating a user as a bounded actor with multiple scope nodes.");
	}

	private TenantId resolveTenant(ScopeBoundary boundary, List<ScopeNodeId> scopeNodeIds) {
		if (boundary != null && boundary.tenantId() != null) {
			return boundary.tenantId();
		}
		if (currentActorProvider != null) {
			CurrentActor actor = currentActorProvider.currentActor().orElse(null);
			if (actor != null && actor.tenantId() != null) {
				return new TenantId(actor.tenantId());
			}
		}
		ScopeNodeId first = scopeNodeIds.getFirst();
		ScopeNode node = scopeNodeRepository.findById(first)
				.orElseThrow(() -> new ScopeNodeNotFoundException(first));
		return node.getTenantId();
	}

	private String resolveActorId() {
		if (currentActorProvider == null) {
			return null;
		}
		return currentActorProvider.currentActor()
				.map(CurrentActor::userId)
				.map(Object::toString)
				.orElse(null);
	}
}
