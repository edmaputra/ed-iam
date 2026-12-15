package io.github.edmaputra.iam.application.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.github.edmaputra.iam.application.port.in.ManageResourceScopeUseCase;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.AssignResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.CreateUserCommand;
import io.github.edmaputra.iam.domain.context.OperationContext;
import io.github.edmaputra.iam.domain.exception.AccessDeniedException;
import io.github.edmaputra.iam.domain.model.ScopeNode;
import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.model.User;
import io.github.edmaputra.iam.domain.repository.ScopeNodeRepository;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.security.CurrentActor;
import io.github.edmaputra.iam.domain.security.CurrentActorProvider;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ScopedUserCreationService}.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class ScopedUserCreationServiceTest {

	private UserAccountService userAccountService;
	private ManageResourceScopeUseCase manageResourceScopeUseCase;
	private ScopeNodeRepository scopeNodeRepository;
	private CurrentActorProvider currentActorProvider;
	private UserVisibilityPolicy visibilityPolicy;
	private ScopedUserCreationService service;

	@BeforeEach
	void setUp() {
		userAccountService = mock(UserAccountService.class);
		manageResourceScopeUseCase = mock(ManageResourceScopeUseCase.class);
		scopeNodeRepository = mock(ScopeNodeRepository.class);
		currentActorProvider = mock(CurrentActorProvider.class);
		ScopedAccessGuard guard = mock(ScopedAccessGuard.class);
		visibilityPolicy = new UserVisibilityPolicy(guard, currentActorProvider);
		service = new ScopedUserCreationService(
				userAccountService,
				manageResourceScopeUseCase,
				scopeNodeRepository,
				visibilityPolicy,
				currentActorProvider);
	}

	@Test
	@DisplayName("Should reject bounded creation without a scope when the boundary has multiple nodes")
	void shouldRejectMissingScopeForMultiNodeBoundary() {
		TenantId tenantId = TenantId.generate();
		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor(
				tenantId.value(), UUID.randomUUID(), Set.of(UUID.randomUUID(), UUID.randomUUID()), Set.of())));

		assertThatThrownBy(() -> service.createUser(command())).isInstanceOf(IllegalArgumentException.class);
		verify(userAccountService, never()).createUser(any());
		verify(manageResourceScopeUseCase, never()).assignScopes(any(), any());
	}

	@Test
	@DisplayName("Should default to the only scope node in a single-node boundary")
	void shouldDefaultSingleNodeBoundary() {
		TenantId tenantId = TenantId.generate();
		UUID scopeId = UUID.randomUUID();
		User created = user();
		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor(
				tenantId.value(), UUID.randomUUID(), Set.of(scopeId), Set.of())));
		when(userAccountService.createUser(any())).thenReturn(created);

		User result = service.createUser(command());

		assertThat(result).isSameAs(created);
		ArgumentCaptor<AssignResourceScopesCommand> captor =
				ArgumentCaptor.forClass(AssignResourceScopesCommand.class);
		verify(manageResourceScopeUseCase).assignScopes(captor.capture(), any(OperationContext.class));
		assertThat(captor.getValue().scopeNodeIds()).containsExactly(new ScopeNodeId(scopeId));
		assertThat(captor.getValue().tenantId()).isEqualTo(tenantId);
		assertThat(captor.getValue().resourceType()).isEqualTo(ScopedResourceTypes.USER);
		assertThat(captor.getValue().resourceId()).isEqualTo(created.getId().value());
	}

	@Test
	@DisplayName("Should reject a supplied scope node outside the actor boundary")
	void shouldRejectOutOfBoundaryScope() {
		TenantId tenantId = TenantId.generate();
		UUID boundaryScope = UUID.randomUUID();
		ScopeNodeId foreignScope = ScopeNodeId.generate();
		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor(
				tenantId.value(), UUID.randomUUID(), Set.of(boundaryScope), Set.of())));

		assertThatThrownBy(() -> service.createUser(command(List.of(foreignScope))))
				.isInstanceOf(AccessDeniedException.class);
		verify(userAccountService, never()).createUser(any());
	}

	@Test
	@DisplayName("Should accept a supplied scope node inside the actor boundary")
	void shouldAcceptInBoundaryScope() {
		TenantId tenantId = TenantId.generate();
		UUID scopeId = UUID.randomUUID();
		User created = user();
		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor(
				tenantId.value(), UUID.randomUUID(), Set.of(scopeId), Set.of())));
		when(userAccountService.createUser(any())).thenReturn(created);

		service.createUser(command(List.of(new ScopeNodeId(scopeId))));

		verify(manageResourceScopeUseCase).assignScopes(any(), any());
	}

	@Test
	@DisplayName("Should create without tuples for an unrestricted actor")
	void shouldSkipAssignmentForUnrestrictedActor() {
		TenantId tenantId = TenantId.generate();
		User created = user();
		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor(
				tenantId.value(), UUID.randomUUID(), Set.of(), Set.of(), true)));
		when(userAccountService.createUser(any())).thenReturn(created);

		assertThat(service.createUser(command())).isSameAs(created);
		verify(manageResourceScopeUseCase, never()).assignScopes(any(), any());
	}

	@Test
	@DisplayName("Should resolve the tenant from the scope node for a trusted actorless call")
	void shouldResolveTenantFromScopeNodeWithoutActor() {
		TenantId tenantId = TenantId.generate();
		ScopeNode node = ScopeNode.createRoot(tenantId, "WARD", "Ward");
		User created = user();
		when(currentActorProvider.currentActor()).thenReturn(Optional.empty());
		when(scopeNodeRepository.findById(node.getId())).thenReturn(Optional.of(node));
		when(userAccountService.createUser(any())).thenReturn(created);

		service.createUser(command(List.of(node.getId())));

		ArgumentCaptor<AssignResourceScopesCommand> captor =
				ArgumentCaptor.forClass(AssignResourceScopesCommand.class);
		verify(manageResourceScopeUseCase).assignScopes(captor.capture(), any(OperationContext.class));
		assertThat(captor.getValue().tenantId()).isEqualTo(tenantId);
		assertThat(captor.getValue().scopeNodeIds()).containsExactly(node.getId());
	}

	@Test
	@DisplayName("Should fail before assigning when resource scope management is not configured")
	void shouldFailWhenScopeManagementMissing() {
		TenantId tenantId = TenantId.generate();
		ScopedUserCreationService unconfigured = new ScopedUserCreationService(
				userAccountService, null, null, visibilityPolicy, currentActorProvider);
		when(currentActorProvider.currentActor()).thenReturn(Optional.empty());

		assertThatThrownBy(() -> unconfigured.createUser(command(List.of(ScopeNodeId.generate()))))
				.isInstanceOf(IllegalStateException.class);
		verify(userAccountService, never()).createUser(any());
	}

	@Test
	@DisplayName("Should skip the scope requirement when scope enforcement is disabled")
	void shouldSkipRequirementWhenEnforcementDisabled() {
		TenantId tenantId = TenantId.generate();
		User created = user();
		UserVisibilityPolicy inert = new UserVisibilityPolicy(null, currentActorProvider);
		ScopedUserCreationService unguarded = new ScopedUserCreationService(
				userAccountService, null, null, inert, currentActorProvider);
		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor(
				tenantId.value(), UUID.randomUUID(), Set.of(), Set.of())));
		when(userAccountService.createUser(any())).thenReturn(created);

		assertThat(unguarded.createUser(command())).isSameAs(created);
		verify(manageResourceScopeUseCase, never()).assignScopes(any(), any());
	}

	private CreateUserCommand command() {
		return command(List.of());
	}

	private CreateUserCommand command(List<ScopeNodeId> scopeNodeIds) {
		return new CreateUserCommand(
				"new-" + UUID.randomUUID() + "@test.org",
				"Password123!",
				"New User",
				false,
				scopeNodeIds);
	}

	private User user() {
		return User.create("created@test.org", "hash", "Created", false);
	}

	private static CurrentActor actor(UUID tenantId, UUID userId, Set<UUID> scopeIds, Set<String> paths) {
		return actor(tenantId, userId, scopeIds, paths, false);
	}

	private static CurrentActor actor(
			UUID tenantId, UUID userId, Set<UUID> scopeIds, Set<String> paths, boolean tenantWide) {
		return new CurrentActor() {
			@Override
			public UUID userId() {
				return userId;
			}

			@Override
			public String email() {
				return "actor@test.org";
			}

			@Override
			public UUID tenantId() {
				return tenantId;
			}

			@Override
			public boolean isPlatformSuperAdmin() {
				return false;
			}

			@Override
			public boolean isTenantWide() {
				return tenantWide;
			}

			@Override
			public Set<String> groups() {
				return Set.of();
			}

			@Override
			public Set<String> roles() {
				return Set.of();
			}

			@Override
			public Set<String> permissions() {
				return Set.of();
			}

			@Override
			public Set<UUID> accessibleScopeNodeIds() {
				return scopeIds;
			}

			@Override
			public Set<String> accessibleScopePaths() {
				return paths;
			}
		};
	}
}
