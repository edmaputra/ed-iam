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

import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.AssignResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeAllResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeResourceScopeCommand;
import io.github.edmaputra.iam.application.port.out.EventPublisherPort;
import io.github.edmaputra.iam.domain.context.OperationContext;
import io.github.edmaputra.iam.domain.event.IamEvent;
import io.github.edmaputra.iam.domain.event.IamEventTypes;
import io.github.edmaputra.iam.domain.exception.ScopeNodeNotFoundException;
import io.github.edmaputra.iam.domain.model.ScopeNode;
import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.repository.RelationTupleRepository;
import io.github.edmaputra.iam.domain.repository.ScopeNodeRepository;
import io.github.edmaputra.iam.domain.scoping.Relation;
import io.github.edmaputra.iam.domain.scoping.RelationTuple;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ResourceScopeService}.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class ResourceScopeServiceTest {

	private RelationTupleRepository relationTupleRepository;
	private ScopeNodeRepository scopeNodeRepository;
	private EventPublisherPort eventPublisher;
	private ResourceScopeService service;

	@BeforeEach
	void setUp() {
		relationTupleRepository = Mockito.mock(RelationTupleRepository.class);
		scopeNodeRepository = Mockito.mock(ScopeNodeRepository.class);
		eventPublisher = Mockito.mock(EventPublisherPort.class);
		service = new ResourceScopeService(relationTupleRepository, scopeNodeRepository, eventPublisher);
	}

	@Test
	@DisplayName("Should assign a scope tuple and publish an event")
	void shouldAssignScope() {
		TenantId tenantId = TenantId.generate();
		ScopeNode node = ScopeNode.createRoot(tenantId, "X1", "Scope X1");
		UUID resourceId = UUID.randomUUID();
		ResourceRef resource = ResourceRef.of(ScopedResourceTypes.USER, resourceId);
		SubjectRef subject = SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, node.getId().value());

		when(scopeNodeRepository.findById(node.getId())).thenReturn(Optional.of(node));
		when(relationTupleRepository.exists(tenantId, resource, Relation.SCOPE, subject)).thenReturn(false);
		when(relationTupleRepository.write(any())).thenAnswer(invocation -> invocation.getArgument(0));
		when(relationTupleRepository.findOutbound(tenantId, resource, Relation.SCOPE))
				.thenReturn(List.of(ResourceScopes.tuple(tenantId, resource, node.getId())));

		List<RelationTuple> result = service.assignScopes(
				new AssignResourceScopesCommand(
						tenantId, ScopedResourceTypes.USER, resourceId, List.of(node.getId()), "actor-1"),
				OperationContext.system(tenantId));

		assertThat(result).hasSize(1);
		verify(relationTupleRepository).write(any());
		ArgumentCaptor<IamEvent> eventCaptor = ArgumentCaptor.forClass(IamEvent.class);
		verify(eventPublisher).publish(eventCaptor.capture());
		assertThat(eventCaptor.getValue().eventType()).isEqualTo(IamEventTypes.RESOURCE_SCOPE_ASSIGNED);
		assertThat(eventCaptor.getValue().entityType()).isEqualTo("RESOURCE_SCOPE");
		assertThat(eventCaptor.getValue().entityId()).isEqualTo(resourceId);
	}

	@Test
	@DisplayName("Should not write or publish when the tuple already exists")
	void shouldBeIdempotent() {
		TenantId tenantId = TenantId.generate();
		ScopeNode node = ScopeNode.createRoot(tenantId, "X1", "Scope X1");
		UUID resourceId = UUID.randomUUID();
		ResourceRef resource = ResourceRef.of(ScopedResourceTypes.USER, resourceId);
		SubjectRef subject = SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, node.getId().value());

		when(scopeNodeRepository.findById(node.getId())).thenReturn(Optional.of(node));
		when(relationTupleRepository.exists(tenantId, resource, Relation.SCOPE, subject)).thenReturn(true);

		service.assignScopes(
				new AssignResourceScopesCommand(
						tenantId, ScopedResourceTypes.USER, resourceId, List.of(node.getId()), "actor-1"),
				OperationContext.system(tenantId));

		verify(relationTupleRepository, never()).write(any());
		verify(eventPublisher, never()).publish(any());
	}

	@Test
	@DisplayName("Should reject a scope node from another tenant")
	void shouldRejectForeignScopeNode() {
		TenantId tenantId = TenantId.generate();
		ScopeNode foreignNode = ScopeNode.createRoot(TenantId.generate(), "X9", "Foreign");

		when(scopeNodeRepository.findById(foreignNode.getId())).thenReturn(Optional.of(foreignNode));

		assertThatThrownBy(() -> service.assignScopes(
				new AssignResourceScopesCommand(
						tenantId,
						ScopedResourceTypes.USER,
						UUID.randomUUID(),
						List.of(foreignNode.getId()),
						"actor-1"),
				OperationContext.system(tenantId)))
				.isInstanceOf(ScopeNodeNotFoundException.class);
	}

	@Test
	@DisplayName("Should publish a revocation event only when a tuple was removed")
	void shouldPublishRevocationWhenRemoved() {
		TenantId tenantId = TenantId.generate();
		UUID resourceId = UUID.randomUUID();
		ResourceRef resource = ResourceRef.of(ScopedResourceTypes.USER, resourceId);
		ScopeNodeId scopeNodeId = ScopeNodeId.generate();
		SubjectRef subject = SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, scopeNodeId.value());

		when(relationTupleRepository.delete(tenantId, resource, Relation.SCOPE, subject)).thenReturn(true);

		service.revokeScope(
				new RevokeResourceScopeCommand(tenantId, ScopedResourceTypes.USER, resourceId, scopeNodeId),
				OperationContext.system(tenantId));

		ArgumentCaptor<IamEvent> eventCaptor = ArgumentCaptor.forClass(IamEvent.class);
		verify(eventPublisher).publish(eventCaptor.capture());
		assertThat(eventCaptor.getValue().eventType()).isEqualTo(IamEventTypes.RESOURCE_SCOPE_REVOKED);
	}

	@Test
	@DisplayName("Should not publish when the tuple to revoke is absent")
	void shouldNotPublishWhenNothingRemoved() {
		TenantId tenantId = TenantId.generate();
		UUID resourceId = UUID.randomUUID();
		ResourceRef resource = ResourceRef.of(ScopedResourceTypes.USER, resourceId);
		ScopeNodeId scopeNodeId = ScopeNodeId.generate();
		SubjectRef subject = SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, scopeNodeId.value());

		when(relationTupleRepository.delete(tenantId, resource, Relation.SCOPE, subject)).thenReturn(false);

		service.revokeScope(
				new RevokeResourceScopeCommand(tenantId, ScopedResourceTypes.USER, resourceId, scopeNodeId),
				OperationContext.system(tenantId));

		verify(eventPublisher, never()).publish(any());
	}

	@Test
	@DisplayName("Should delegate revoke-all and publish one aggregate event")
	void shouldRevokeAll() {
		TenantId tenantId = TenantId.generate();
		UUID resourceId = UUID.randomUUID();

		service.revokeAllScopes(
				new RevokeAllResourceScopesCommand(tenantId, ScopedResourceTypes.USER, resourceId),
				OperationContext.system(tenantId));

		verify(relationTupleRepository).deleteByResource(
				tenantId, ResourceRef.of(ScopedResourceTypes.USER, resourceId));
		verify(eventPublisher).publish(any());
	}

	@Test
	@DisplayName("Should return only resource IDs covered by the boundary")
	void shouldFilterResourceIds() {
		TenantId tenantId = TenantId.generate();
		UUID visibleResource = UUID.randomUUID();
		UUID hiddenResource = UUID.randomUUID();
		UUID visibleScope = UUID.randomUUID();
		UUID hiddenScope = UUID.randomUUID();

		when(relationTupleRepository.findAllByResourceType(tenantId, ScopedResourceTypes.USER, Relation.SCOPE))
				.thenReturn(List.of(
						ResourceScopes.tuple(tenantId,
								ResourceRef.of(ScopedResourceTypes.USER, visibleResource),
								new ScopeNodeId(visibleScope)),
						ResourceScopes.tuple(tenantId,
								ResourceRef.of(ScopedResourceTypes.USER, hiddenResource),
								new ScopeNodeId(hiddenScope))));

		Set<UUID> result = service.findResourceIdsInScope(
				tenantId,
				ScopedResourceTypes.USER,
				ScopeBoundary.of(tenantId, Set.of(visibleScope), Set.of()));

		assertThat(result).containsExactly(visibleResource);
	}

	@Test
	@DisplayName("Should return nothing for a null boundary")
	void shouldReturnNothingForNullBoundary() {
		assertThat(service.findResourceIdsInScope(TenantId.generate(), ScopedResourceTypes.USER, null)).isEmpty();
	}

	/**
	 * Small helper for tuple construction in this test.
	 */
	private static final class ResourceScopes {
		private ResourceScopes() {}

		static RelationTuple tuple(TenantId tenantId, ResourceRef resource, ScopeNodeId scopeNodeId) {
			return RelationTuple.of(
					tenantId,
					resource,
					Relation.SCOPE,
					SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, scopeNodeId.value()),
					"actor-1");
		}
	}
}
