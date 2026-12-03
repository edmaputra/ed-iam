package io.github.edmaputra.iam.application.service;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.github.edmaputra.iam.domain.repository.RelationTupleRepository;
import io.github.edmaputra.iam.domain.scoping.CheckRequest;
import io.github.edmaputra.iam.domain.scoping.ListObjectsRequest;
import io.github.edmaputra.iam.domain.scoping.Relation;
import io.github.edmaputra.iam.domain.scoping.RelationTuple;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ScopeAuthorizationModel}.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class ScopeAuthorizationModelTest {

	private RelationTupleRepository repository;
	private ScopeAuthorizationModel model;

	@BeforeEach
	void setUp() {
		repository = Mockito.mock(RelationTupleRepository.class);
		model = new ScopeAuthorizationModel(repository);
	}

	@Test
	@DisplayName("Should allow unrestricted boundaries without reading tuples")
	void shouldAllowUnrestricted() {
		TenantId tenantId = TenantId.generate();

		boolean result = model.check(checkRequest(tenantId, ScopeBoundary.unrestricted(tenantId)));

		assertThat(result).isTrue();
		verify(repository, never()).findOutbound(any(), any(), any());
	}

	@Test
	@DisplayName("Should deny null and empty boundaries")
	void shouldDenyEmptyBoundaries() {
		TenantId tenantId = TenantId.generate();

		assertThat(model.check(checkRequest(tenantId, null))).isFalse();
		assertThat(model.check(checkRequest(tenantId, ScopeBoundary.none(tenantId)))).isFalse();
	}

	@Test
	@DisplayName("Should allow when a scope tuple falls inside the boundary")
	void shouldAllowCoveredScope() {
		TenantId tenantId = TenantId.generate();
		UUID scopeNodeId = UUID.randomUUID();
		ResourceRef resource = ResourceRef.of(ScopedResourceTypes.USER, UUID.randomUUID());

		when(repository.findOutbound(tenantId, resource, Relation.SCOPE))
				.thenReturn(List.of(tuple(tenantId, resource, scopeNodeId)));

		ScopeBoundary boundary = ScopeBoundary.of(tenantId, Set.of(scopeNodeId), Set.of());

		assertThat(model.check(checkRequest(tenantId, boundary, resource))).isTrue();
	}

	@Test
	@DisplayName("Should deny when no scope tuple falls inside the boundary")
	void shouldDenyUncoveredScope() {
		TenantId tenantId = TenantId.generate();
		ResourceRef resource = ResourceRef.of(ScopedResourceTypes.USER, UUID.randomUUID());

		when(repository.findOutbound(tenantId, resource, Relation.SCOPE))
				.thenReturn(List.of(tuple(tenantId, resource, UUID.randomUUID())));

		ScopeBoundary boundary = ScopeBoundary.of(tenantId, Set.of(UUID.randomUUID()), Set.of());

		assertThat(model.check(checkRequest(tenantId, boundary, resource))).isFalse();
	}

	@Test
	@DisplayName("Should list only resources inside the boundary")
	void shouldListVisibleResources() {
		TenantId tenantId = TenantId.generate();
		UUID visibleScope = UUID.randomUUID();
		UUID hiddenScope = UUID.randomUUID();
		UUID visibleResource = UUID.randomUUID();
		UUID hiddenResource = UUID.randomUUID();

		when(repository.findAllByResourceType(tenantId, ScopedResourceTypes.USER, Relation.SCOPE))
				.thenReturn(List.of(
						tuple(tenantId, ResourceRef.of(ScopedResourceTypes.USER, visibleResource), visibleScope),
						tuple(tenantId, ResourceRef.of(ScopedResourceTypes.USER, hiddenResource), hiddenScope)));

		Set<UUID> result = model.listObjects(new ListObjectsRequest(
				tenantId,
				ScopedResourceTypes.USER,
				Relation.SCOPE,
				SubjectRef.of(ScopedResourceTypes.USER, UUID.randomUUID()),
				ScopeBoundary.of(tenantId, Set.of(visibleScope), Set.of())));

		assertThat(result).containsExactly(visibleResource);
	}

	@Test
	@DisplayName("Should return no objects for an empty boundary")
	void shouldReturnNoObjectsForEmptyBoundary() {
		TenantId tenantId = TenantId.generate();

		Set<UUID> result = model.listObjects(new ListObjectsRequest(
				tenantId,
				ScopedResourceTypes.USER,
				Relation.SCOPE,
				SubjectRef.of(ScopedResourceTypes.USER, UUID.randomUUID()),
				ScopeBoundary.none(tenantId)));

		assertThat(result).isEmpty();
	}

	private CheckRequest checkRequest(TenantId tenantId, ScopeBoundary boundary) {
		return checkRequest(
				tenantId,
				boundary,
				ResourceRef.of(ScopedResourceTypes.USER, UUID.randomUUID()));
	}

	private CheckRequest checkRequest(TenantId tenantId, ScopeBoundary boundary, ResourceRef resource) {
		return new CheckRequest(
				tenantId,
				resource,
				Relation.SCOPE,
				SubjectRef.of(ScopedResourceTypes.USER, UUID.randomUUID()),
				boundary);
	}

	private RelationTuple tuple(TenantId tenantId, ResourceRef resource, UUID scopeNodeId) {
		return RelationTuple.of(
				tenantId,
				resource,
				Relation.SCOPE,
				SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, scopeNodeId),
				"actor-1");
	}
}
