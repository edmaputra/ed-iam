package io.github.edmaputra.iam.adapter.persistence.adapter;

import java.util.List;
import java.util.Objects;

import lombok.RequiredArgsConstructor;

import org.springframework.transaction.annotation.Transactional;

import io.github.edmaputra.iam.adapter.persistence.entity.RelationTupleJpaEntity;
import io.github.edmaputra.iam.adapter.persistence.repository.RelationTupleJpaRepository;
import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.repository.RelationTupleRepository;
import io.github.edmaputra.iam.domain.scoping.Relation;
import io.github.edmaputra.iam.domain.scoping.RelationTuple;
import io.github.edmaputra.iam.domain.scoping.RelationTupleId;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ResourceType;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Persistence adapter implementing {@link RelationTupleRepository} backed by Spring Data JPA.
 *
 * <p>A direct subject is stored with an empty {@code subject_relation} string so that the unique
 * constraint behaves consistently across databases.</p>
 *
 * @author edmaputra
 * @since 0.15.0
 */
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RelationTupleRepositoryAdapter implements RelationTupleRepository {

	private static final String ABSENT_RELATION = "";

	private final RelationTupleJpaRepository repository;

	@Override
	@Transactional
	public RelationTuple write(RelationTuple tuple) {
		Objects.requireNonNull(tuple, "RelationTuple must not be null.");
		return toDomain(repository.save(toEntity(tuple)));
	}

	@Override
	@Transactional
	public List<RelationTuple> writeAll(List<RelationTuple> tuples) {
		Objects.requireNonNull(tuples, "RelationTuple list must not be null.");
		return repository.saveAll(tuples.stream().map(this::toEntity).toList()).stream()
				.map(this::toDomain)
				.toList();
	}

	@Override
	@Transactional
	public boolean delete(TenantId tenantId, ResourceRef resource, Relation relation, SubjectRef subject) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(resource, "ResourceRef must not be null.");
		Objects.requireNonNull(relation, "Relation must not be null.");
		Objects.requireNonNull(subject, "SubjectRef must not be null.");
		long removed = repository
				.deleteByTenantIdAndResourceTypeAndResourceIdAndRelationAndSubjectTypeAndSubjectIdAndSubjectRelation(
						tenantId.value(),
						resource.type().value(),
						resource.id(),
						relation.value(),
						subject.type().value(),
						subject.id(),
						subject.optionalRelation().orElse(ABSENT_RELATION));
		return removed > 0;
	}

	@Override
	@Transactional
	public void deleteByResource(TenantId tenantId, ResourceRef resource) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(resource, "ResourceRef must not be null.");
		repository.deleteByTenantIdAndResourceTypeAndResourceId(
				tenantId.value(), resource.type().value(), resource.id());
	}

	@Override
	@Transactional
	public void deleteByResource(ResourceRef resource) {
		Objects.requireNonNull(resource, "ResourceRef must not be null.");
		repository.deleteByResourceTypeAndResourceId(resource.type().value(), resource.id());
	}

	@Override
	@Transactional
	public void deleteBySubject(TenantId tenantId, SubjectRef subject) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(subject, "SubjectRef must not be null.");
		repository.deleteByTenantIdAndSubjectTypeAndSubjectId(
				tenantId.value(), subject.type().value(), subject.id());
	}

	@Override
	public boolean exists(TenantId tenantId, ResourceRef resource, Relation relation, SubjectRef subject) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(resource, "ResourceRef must not be null.");
		Objects.requireNonNull(relation, "Relation must not be null.");
		Objects.requireNonNull(subject, "SubjectRef must not be null.");
		return repository
				.existsByTenantIdAndResourceTypeAndResourceIdAndRelationAndSubjectTypeAndSubjectIdAndSubjectRelation(
						tenantId.value(),
						resource.type().value(),
						resource.id(),
						relation.value(),
						subject.type().value(),
						subject.id(),
						subject.optionalRelation().orElse(ABSENT_RELATION));
	}

	@Override
	public List<RelationTuple> findOutbound(TenantId tenantId, ResourceRef resource, Relation relation) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(resource, "ResourceRef must not be null.");
		Objects.requireNonNull(relation, "Relation must not be null.");
		return repository.findByTenantIdAndResourceTypeAndResourceIdAndRelation(
						tenantId.value(), resource.type().value(), resource.id(), relation.value())
				.stream()
				.map(this::toDomain)
				.toList();
	}

	@Override
	public List<RelationTuple> findInbound(TenantId tenantId, SubjectRef subject, Relation relation) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(subject, "SubjectRef must not be null.");
		Objects.requireNonNull(relation, "Relation must not be null.");
		return repository.findByTenantIdAndSubjectTypeAndSubjectIdAndRelation(
						tenantId.value(), subject.type().value(), subject.id(), relation.value())
				.stream()
				.map(this::toDomain)
				.toList();
	}

	@Override
	public List<RelationTuple> findAllByResourceType(TenantId tenantId, ResourceType resourceType, Relation relation) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(resourceType, "ResourceType must not be null.");
		Objects.requireNonNull(relation, "Relation must not be null.");
		return repository.findByTenantIdAndResourceTypeAndRelation(
						tenantId.value(), resourceType.value(), relation.value())
				.stream()
				.map(this::toDomain)
				.toList();
	}

	@Override
	@Transactional
	public void deleteByScopeNode(TenantId tenantId, ScopeNodeId scopeNodeId) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(scopeNodeId, "ScopeNodeId must not be null.");
		repository.deleteByTenantIdAndSubjectTypeAndSubjectId(
				tenantId.value(), ScopedResourceTypes.SCOPE_NODE.value(), scopeNodeId.value());
	}

	private RelationTuple toDomain(RelationTupleJpaEntity entity) {
		return new RelationTuple(
				new RelationTupleId(entity.getId()),
				new TenantId(entity.getTenantId()),
				new ResourceRef(new ResourceType(entity.getResourceType()), entity.getResourceId()),
				new Relation(entity.getRelation()),
				new SubjectRef(
						new ResourceType(entity.getSubjectType()),
						entity.getSubjectId(),
						entity.getSubjectRelation()),
				entity.getCreatedAt(),
				entity.getCreatedBy());
	}

	private RelationTupleJpaEntity toEntity(RelationTuple tuple) {
		return new RelationTupleJpaEntity(
				tuple.getId().value(),
				tuple.getTenantId().value(),
				tuple.getResource().type().value(),
				tuple.getResource().id(),
				tuple.getRelation().value(),
				tuple.getSubject().type().value(),
				tuple.getSubject().id(),
				tuple.getSubject().optionalRelation().orElse(ABSENT_RELATION),
				tuple.getCreatedAt(),
				tuple.getCreatedBy());
	}
}
