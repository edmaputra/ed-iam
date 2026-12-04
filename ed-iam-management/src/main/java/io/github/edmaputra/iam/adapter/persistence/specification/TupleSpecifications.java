package io.github.edmaputra.iam.adapter.persistence.specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import io.github.edmaputra.iam.adapter.persistence.entity.RelationTupleJpaEntity;
import io.github.edmaputra.iam.adapter.persistence.entity.ScopeNodeJpaEntity;
import io.github.edmaputra.iam.domain.scoping.Relation;
import io.github.edmaputra.iam.domain.scoping.ResourceType;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Reusable JPA specifications applying an actor's scope boundary to resource queries.
 *
 * <p>Semantics are fail-closed: an empty boundary matches nothing, and only an unrestricted boundary
 * skips the relation-tuple join entirely.</p>
 *
 * @author edmaputra
 * @since 0.15.0
 */
public final class TupleSpecifications {

	private TupleSpecifications() {}

	/**
	 * Filters resources of any entity type by the actor's scope boundary.
	 *
	 * @param boundary     the actor's scope boundary
	 * @param resourceType the resource type stored in the tuple table
	 * @param idAttribute  the name of the entity's UUID identifier attribute
	 * @param <T>          the entity type
	 * @return specification matching visible resources
	 */
	public static <T> Specification<T> withinScope(
			ScopeBoundary boundary,
			ResourceType resourceType,
			String idAttribute) {

		Objects.requireNonNull(boundary, "ScopeBoundary must not be null.");
		Objects.requireNonNull(resourceType, "ResourceType must not be null.");
		Objects.requireNonNull(idAttribute, "ID attribute must not be null.");

		if (boundary.unrestricted()) {
			return (root, query, cb) -> cb.conjunction();
		}
		if (boundary.isEmpty() || boundary.tenantId() == null) {
			return (root, query, cb) -> cb.disjunction();
		}

		return (root, query, cb) -> {
			Subquery<UUID> subquery = query.subquery(UUID.class);
			Root<RelationTupleJpaEntity> tuple = subquery.from(RelationTupleJpaEntity.class);
			Root<ScopeNodeJpaEntity> node = subquery.from(ScopeNodeJpaEntity.class);

			subquery.select(tuple.<UUID>get("resourceId"));

			List<Predicate> predicates = new ArrayList<>();
			predicates.add(cb.equal(tuple.get("tenantId"), boundary.tenantId().value()));
			predicates.add(cb.equal(tuple.get("resourceType"), resourceType.value()));
			predicates.add(cb.equal(tuple.get("relation"), Relation.SCOPE.value()));
			predicates.add(cb.equal(tuple.get("subjectType"), ScopedResourceTypes.SCOPE_NODE.value()));
			predicates.add(cb.equal(tuple.get("subjectId"), node.get("id")));
			predicates.add(cb.equal(node.get("tenantId"), boundary.tenantId().value()));
			predicates.add(cb.equal(tuple.get("resourceId"), root.get(idAttribute)));
			predicates.add(scopeCovered(cb, node, boundary));

			subquery.where(cb.and(predicates.toArray(new Predicate[0])));
			return cb.exists(subquery);
		};
	}

	/**
	 * Filters relation tuples to the scope tuples visible inside the boundary.
	 *
	 * @param tenantId     the tenant ID
	 * @param resourceType the resource type
	 * @param resourceId   the resource identifier
	 * @param boundary     the actor's scope boundary
	 * @return specification over the relation tuple table
	 */
	public static Specification<RelationTupleJpaEntity> relationInScope(
			TenantId tenantId,
			ResourceType resourceType,
			UUID resourceId,
			ScopeBoundary boundary) {

		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(resourceType, "ResourceType must not be null.");
		Objects.requireNonNull(resourceId, "ResourceId must not be null.");

		if (boundary == null || boundary.isEmpty()) {
			return (root, query, cb) -> cb.disjunction();
		}
		if (boundary.unrestricted()) {
			return (root, query, cb) -> cb.conjunction();
		}

		return (root, query, cb) -> {
			Subquery<UUID> subquery = query.subquery(UUID.class);
			Root<ScopeNodeJpaEntity> node = subquery.from(ScopeNodeJpaEntity.class);
			subquery.select(node.<UUID>get("id"));
			subquery.where(cb.and(
					cb.equal(node.get("tenantId"), tenantId.value()),
					scopeCovered(cb, node, boundary)));

			return cb.and(
					cb.equal(root.get("tenantId"), tenantId.value()),
					cb.equal(root.get("resourceType"), resourceType.value()),
					cb.equal(root.get("resourceId"), resourceId),
					cb.equal(root.get("relation"), Relation.SCOPE.value()),
					cb.equal(root.get("subjectType"), ScopedResourceTypes.SCOPE_NODE.value()),
					cb.in(root.get("subjectId")).value(subquery));
		};
	}

	private static Predicate scopeCovered(
			CriteriaBuilder cb,
			Root<ScopeNodeJpaEntity> node,
			ScopeBoundary boundary) {

		List<Predicate> alternatives = new ArrayList<>();
		if (!boundary.scopeNodeIds().isEmpty()) {
			alternatives.add(node.get("id").in(boundary.scopeNodeIds()));
		}
		for (String prefix : boundary.scopePaths()) {
			alternatives.add(cb.like(node.<String>get("path"), prefix + "%"));
		}
		if (alternatives.isEmpty()) {
			return cb.disjunction();
		}
		return cb.or(alternatives.toArray(new Predicate[0]));
	}
}
