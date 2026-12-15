package io.github.edmaputra.iam.adapter.persistence.adapter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.github.edmaputra.iam.adapter.persistence.entity.RelationTupleJpaEntity;
import io.github.edmaputra.iam.adapter.persistence.repository.RelationTupleJpaRepository;
import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.scoping.Relation;
import io.github.edmaputra.iam.domain.scoping.RelationTuple;
import io.github.edmaputra.iam.domain.scoping.RelationTupleId;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link RelationTupleRepositoryAdapter}.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class RelationTupleRepositoryAdapterTest {

	private RelationTupleJpaRepository repository;
	private RelationTupleRepositoryAdapter adapter;

	@BeforeEach
	void setUp() {
		repository = Mockito.mock(RelationTupleJpaRepository.class);
		adapter = new RelationTupleRepositoryAdapter(repository);
	}

	@Test
	@DisplayName("Should normalize an absent subject relation to an empty string")
	void shouldNormalizeAbsentSubjectRelation() {
		when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
		RelationTuple tuple = tuple(UUID.randomUUID(), null);

		RelationTuple saved = adapter.write(tuple);

		ArgumentCaptor<RelationTupleJpaEntity> captor = ArgumentCaptor.forClass(RelationTupleJpaEntity.class);
		verify(repository).save(captor.capture());
		assertThat(captor.getValue().getSubjectRelation()).isEmpty();
		assertThat(saved.getSubject().optionalRelation()).isEmpty();
		assertThat(saved.getTenantId()).isEqualTo(tuple.getTenantId());
	}

	@Test
	@DisplayName("Should preserve a userset subject relation")
	void shouldPreserveUsersetRelation() {
		when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
		RelationTuple tuple = tuple(UUID.randomUUID(), "member");

		RelationTuple saved = adapter.write(tuple);

		assertThat(saved.getSubject().optionalRelation()).contains("member");
	}

	@Test
	@DisplayName("Should map outbound tuples from persistence")
	void shouldMapOutboundTuples() {
		TenantId tenantId = TenantId.generate();
		UUID resourceId = UUID.randomUUID();
		UUID scopeNodeId = UUID.randomUUID();
		RelationTupleJpaEntity entity = entity(tenantId, resourceId, scopeNodeId);

		when(repository.findByTenantIdAndResourceTypeAndResourceIdAndRelation(
				tenantId.value(), ScopedResourceTypes.USER.value(), resourceId, Relation.SCOPE.value()))
				.thenReturn(List.of(entity));

		List<RelationTuple> tuples = adapter.findOutbound(
				tenantId, ResourceRef.of(ScopedResourceTypes.USER, resourceId), Relation.SCOPE);

		assertThat(tuples).hasSize(1);
		assertThat(tuples.getFirst().getSubject().id()).isEqualTo(scopeNodeId);
		assertThat(tuples.getFirst().getSubject().type()).isEqualTo(ScopedResourceTypes.SCOPE_NODE);
	}

	@Test
	@DisplayName("Should report whether a single tuple was deleted")
	void shouldReportDeletion() {
		TenantId tenantId = TenantId.generate();
		ResourceRef resource = ResourceRef.of(ScopedResourceTypes.USER, UUID.randomUUID());
		SubjectRef subject = SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, UUID.randomUUID());

		when(repository
				.deleteByTenantIdAndResourceTypeAndResourceIdAndRelationAndSubjectTypeAndSubjectIdAndSubjectRelation(
						tenantId.value(), resource.type().value(), resource.id(), Relation.SCOPE.value(),
						subject.type().value(), subject.id(), ""))
				.thenReturn(1L);

		assertThat(adapter.delete(tenantId, resource, Relation.SCOPE, subject)).isTrue();
	}

	@Test
	@DisplayName("Should delete tuples by scope node using the scope node subject type")
	void shouldDeleteByScopeNode() {
		TenantId tenantId = TenantId.generate();
		ScopeNodeId scopeNodeId = ScopeNodeId.generate();

		adapter.deleteByScopeNode(tenantId, scopeNodeId);

		verify(repository).deleteByTenantIdAndSubjectTypeAndSubjectId(
				tenantId.value(), ScopedResourceTypes.SCOPE_NODE.value(), scopeNodeId.value());
	}

	private RelationTuple tuple(UUID scopeNodeId, String subjectRelation) {
		TenantId tenantId = TenantId.generate();
		SubjectRef subject = subjectRelation == null
				? SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, scopeNodeId)
				: SubjectRef.userset(ScopedResourceTypes.SCOPE_NODE, scopeNodeId, subjectRelation);
		return new RelationTuple(
				RelationTupleId.generate(),
				tenantId,
				ResourceRef.of(ScopedResourceTypes.USER, UUID.randomUUID()),
				Relation.SCOPE,
				subject,
				Instant.now(),
				"actor-1");
	}

	private RelationTupleJpaEntity entity(TenantId tenantId, UUID resourceId, UUID scopeNodeId) {
		return new RelationTupleJpaEntity(
				UUID.randomUUID(),
				tenantId.value(),
				ScopedResourceTypes.USER.value(),
				resourceId,
				Relation.SCOPE.value(),
				ScopedResourceTypes.SCOPE_NODE.value(),
				scopeNodeId,
				"",
				Instant.now(),
				"actor-1");
	}
}
