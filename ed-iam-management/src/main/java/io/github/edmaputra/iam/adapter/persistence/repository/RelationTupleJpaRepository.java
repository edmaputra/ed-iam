package io.github.edmaputra.iam.adapter.persistence.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import io.github.edmaputra.iam.adapter.persistence.entity.RelationTupleJpaEntity;

/**
 * Spring Data JPA repository for IAM relation tuples ({@link RelationTupleJpaEntity}).
 *
 * @author edmaputra
 * @since 0.15.0
 */
public interface RelationTupleJpaRepository
		extends JpaRepository<RelationTupleJpaEntity, UUID>, JpaSpecificationExecutor<RelationTupleJpaEntity> {

	List<RelationTupleJpaEntity> findByTenantIdAndResourceTypeAndResourceIdAndRelation(
			UUID tenantId, String resourceType, UUID resourceId, String relation);

	List<RelationTupleJpaEntity> findByTenantIdAndSubjectTypeAndSubjectIdAndRelation(
			UUID tenantId, String subjectType, UUID subjectId, String relation);

	List<RelationTupleJpaEntity> findByTenantIdAndResourceTypeAndRelation(
			UUID tenantId, String resourceType, String relation);

	boolean existsByTenantIdAndResourceTypeAndResourceIdAndRelationAndSubjectTypeAndSubjectIdAndSubjectRelation(
			UUID tenantId, String resourceType, UUID resourceId, String relation,
			String subjectType, UUID subjectId, String subjectRelation);

	long deleteByTenantIdAndResourceTypeAndResourceIdAndRelationAndSubjectTypeAndSubjectIdAndSubjectRelation(
			UUID tenantId, String resourceType, UUID resourceId, String relation,
			String subjectType, UUID subjectId, String subjectRelation);

	long deleteByTenantIdAndResourceTypeAndResourceId(UUID tenantId, String resourceType, UUID resourceId);

	long deleteByResourceTypeAndResourceId(String resourceType, UUID resourceId);

	long deleteByTenantIdAndSubjectTypeAndSubjectId(UUID tenantId, String subjectType, UUID subjectId);
}
