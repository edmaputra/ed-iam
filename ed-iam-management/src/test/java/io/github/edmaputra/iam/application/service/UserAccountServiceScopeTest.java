package io.github.edmaputra.iam.application.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.github.edmaputra.iam.application.port.out.PasswordEncoderPort;
import io.github.edmaputra.iam.domain.exception.ScopedResourceNotFoundException;
import io.github.edmaputra.iam.domain.model.PageQuery;
import io.github.edmaputra.iam.domain.model.PagedResult;
import io.github.edmaputra.iam.domain.model.User;
import io.github.edmaputra.iam.domain.model.UserFilter;
import io.github.edmaputra.iam.domain.model.UserId;
import io.github.edmaputra.iam.domain.repository.UserRepository;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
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
 * Unit tests for scope-aware user reads in {@link UserAccountService}.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class UserAccountServiceScopeTest {

	private UserRepository userRepository;
	private CurrentActorProvider currentActorProvider;
	private ScopedAccessGuard scopedAccessGuard;
	private UserAccountService service;

	@BeforeEach
	void setUp() {
		userRepository = mock(UserRepository.class);
		currentActorProvider = mock(CurrentActorProvider.class);
		scopedAccessGuard = mock(ScopedAccessGuard.class);
		service = new UserAccountService(
				userRepository,
				new UserCredentialService(mock(PasswordEncoderPort.class)),
				null,
				null,
				currentActorProvider,
				null,
				scopedAccessGuard);
	}

	@Test
	@DisplayName("Should query users through the scoped repository overload for a bounded actor")
	void shouldQueryScopedUsers() {
		TenantId tenantId = TenantId.generate();
		UUID actorId = UUID.randomUUID();
		UUID scopeId = UUID.randomUUID();
		CurrentActor actor = actor(tenantId.value(), actorId, false, false, Set.of(scopeId));
		ScopeBoundary boundary = ScopeBoundary.of(tenantId, Set.of(scopeId), Set.of());
		PagedResult<User> expected = new PagedResult<>(List.of(), 0, 20, 0, 0);

		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor));
		when(userRepository.findAll(any(), any(), any())).thenReturn(expected);

		PagedResult<User> result = service.getUsers(UserFilter.empty(), PageQuery.of(0, 20));

		assertThat(result).isSameAs(expected);
		verify(userRepository).findAll(eq(UserFilter.empty()), any(), eq(boundary));
		verify(userRepository, never()).findAll(any(UserFilter.class), any(PageQuery.class));
	}

	@Test
	@DisplayName("Should use the legacy repository query for an unrestricted actor")
	void shouldUseLegacyQueryForUnrestrictedActor() {
		TenantId tenantId = TenantId.generate();
		CurrentActor actor = actor(tenantId.value(), UUID.randomUUID(), false, true, Set.of());
		PagedResult<User> expected = new PagedResult<>(List.of(), 0, 20, 0, 0);

		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor));
		when(userRepository.findAll(any(UserFilter.class), any(PageQuery.class))).thenReturn(expected);

		assertThat(service.getUsers(UserFilter.empty(), PageQuery.of(0, 20))).isSameAs(expected);
		verify(userRepository, never()).findAll(any(), any(), any());
	}

	@Test
	@DisplayName("Should use the legacy repository query when no actor is present")
	void shouldUseLegacyQueryWithoutActor() {
		PagedResult<User> expected = new PagedResult<>(List.of(), 0, 20, 0, 0);

		when(currentActorProvider.currentActor()).thenReturn(Optional.empty());
		when(userRepository.findAll(any(UserFilter.class), any(PageQuery.class))).thenReturn(expected);

		assertThat(service.getUsers(UserFilter.empty(), PageQuery.of(0, 20))).isSameAs(expected);
	}

	@Test
	@DisplayName("Should hide a user outside the actor boundary")
	void shouldHideOutOfScopeUser() {
		TenantId tenantId = TenantId.generate();
		UUID actorId = UUID.randomUUID();
		User user = User.create("target@test.org", "hash", "Target", false);
		CurrentActor actor = actor(tenantId.value(), actorId, false, false, Set.of(UUID.randomUUID()));

		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor));
		when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
		Mockito.doThrow(new ScopedResourceNotFoundException(ScopedResourceTypes.USER, user.getId().value()))
				.when(scopedAccessGuard).assertReadable(any(), any(ResourceRef.class), any(SubjectRef.class), any());

		assertThatThrownBy(() -> service.getUserById(user.getId()))
				.isInstanceOf(ScopedResourceNotFoundException.class);
	}

	@Test
	@DisplayName("Should return a user inside the actor boundary")
	void shouldReturnInScopeUser() {
		TenantId tenantId = TenantId.generate();
		UUID actorId = UUID.randomUUID();
		UUID scopeId = UUID.randomUUID();
		User user = User.create("target@test.org", "hash", "Target", false);
		CurrentActor actor = actor(tenantId.value(), actorId, false, false, Set.of(scopeId));

		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor));
		when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

		assertThat(service.getUserById(user.getId())).isEqualTo(user);
		verify(scopedAccessGuard).assertReadable(
				eq(tenantId),
				eq(ResourceRef.of(ScopedResourceTypes.USER, user.getId().value())),
				eq(SubjectRef.of(ScopedResourceTypes.USER, actorId)),
				any(ScopeBoundary.class));
	}

	@Test
	@DisplayName("Should skip the guard when the actor is unrestricted")
	void shouldSkipGuardForUnrestrictedActor() {
		TenantId tenantId = TenantId.generate();
		User user = User.create("target@test.org", "hash", "Target", false);
		CurrentActor actor = actor(tenantId.value(), UUID.randomUUID(), true, false, Set.of());

		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor));
		when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

		assertThat(service.getUserById(user.getId())).isEqualTo(user);
		verify(scopedAccessGuard, never()).assertReadable(any(), any(), any(), any());
	}

	@Test
	@DisplayName("Should apply the same visibility rule to email lookups")
	void shouldScopeEmailLookup() {
		TenantId tenantId = TenantId.generate();
		User user = User.create("target@test.org", "hash", "Target", false);
		CurrentActor actor = actor(tenantId.value(), UUID.randomUUID(), false, false, Set.of(UUID.randomUUID()));

		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor));
		when(userRepository.findByEmail("target@test.org")).thenReturn(Optional.of(user));
		Mockito.doThrow(new ScopedResourceNotFoundException(ScopedResourceTypes.USER, user.getId().value()))
				.when(scopedAccessGuard).assertReadable(any(), any(ResourceRef.class), any(SubjectRef.class), any());

		assertThatThrownBy(() -> service.getUserByEmail("target@test.org"))
				.isInstanceOf(ScopedResourceNotFoundException.class);
	}

	@Test
	@DisplayName("Should hide deletion of a user outside the actor boundary")
	void shouldHideOutOfScopeDeletion() {
		TenantId tenantId = TenantId.generate();
		User user = User.create("target@test.org", "hash", "Target", false);
		CurrentActor actor = actor(tenantId.value(), UUID.randomUUID(), false, false, Set.of(UUID.randomUUID()));

		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor));
		when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
		Mockito.doThrow(new ScopedResourceNotFoundException(ScopedResourceTypes.USER, user.getId().value()))
				.when(scopedAccessGuard).assertReadable(any(), any(ResourceRef.class), any(SubjectRef.class), any());

		assertThatThrownBy(() -> service.deleteUser(user.getId()))
				.isInstanceOf(ScopedResourceNotFoundException.class);
		verify(userRepository, never()).delete(any());
	}

	@Test
	@DisplayName("Should delete a user inside the actor boundary")
	void shouldDeleteInScopeUser() {
		TenantId tenantId = TenantId.generate();
		User user = User.create("target@test.org", "hash", "Target", false);
		CurrentActor actor = actor(tenantId.value(), UUID.randomUUID(), false, false, Set.of(UUID.randomUUID()));

		when(currentActorProvider.currentActor()).thenReturn(Optional.of(actor));
		when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

		service.deleteUser(user.getId());

		verify(userRepository).delete(user.getId());
	}

	private static CurrentActor actor(
			UUID tenantId,
			UUID userId,
			boolean platformSuperAdmin,
			boolean tenantWide,
			Set<UUID> scopeNodeIds) {
		return new CurrentActor() {
			@Override
			public UUID userId() {
				return userId;
			}

			@Override
			public String email() {
				return "actor@example.org";
			}

			@Override
			public UUID tenantId() {
				return tenantId;
			}

			@Override
			public boolean isPlatformSuperAdmin() {
				return platformSuperAdmin;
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
				return scopeNodeIds;
			}

			@Override
			public Set<String> accessibleScopePaths() {
				return Set.of();
			}
		};
	}
}
