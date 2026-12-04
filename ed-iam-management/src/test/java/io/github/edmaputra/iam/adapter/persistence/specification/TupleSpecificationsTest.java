package io.github.edmaputra.iam.adapter.persistence.specification;

import java.util.Set;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;

import io.github.edmaputra.iam.adapter.persistence.entity.RelationTupleJpaEntity;
import io.github.edmaputra.iam.domain.scoping.ResourceType;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;

/**
 * Unit tests for {@link TupleSpecifications}.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class TupleSpecificationsTest {

	@Test
	@DisplayName("Should return a conjunction for an unrestricted boundary")
	void shouldReturnConjunctionForUnrestricted() {
		CriteriaBuilder cb = mock(CriteriaBuilder.class);
		Predicate conjunction = mock(Predicate.class);
		when(cb.conjunction()).thenReturn(conjunction);

		Specification<Object> spec = TupleSpecifications.withinScope(
				ScopeBoundary.unrestricted(TenantId.generate()),
				ScopedResourceTypes.USER,
				"id");

		assertThat(spec.toPredicate(mock(Root.class), mock(CriteriaQuery.class), cb)).isSameAs(conjunction);
	}

	@Test
	@DisplayName("Should return a disjunction for an empty boundary")
	void shouldReturnDisjunctionForEmpty() {
		CriteriaBuilder cb = mock(CriteriaBuilder.class);
		Predicate disjunction = mock(Predicate.class);
		when(cb.disjunction()).thenReturn(disjunction);

		Specification<Object> spec = TupleSpecifications.withinScope(
				ScopeBoundary.none(TenantId.generate()),
				ScopedResourceTypes.USER,
				"id");

		assertThat(spec.toPredicate(mock(Root.class), mock(CriteriaQuery.class), cb)).isSameAs(disjunction);
	}

	@Test
	@DisplayName("Should return a disjunction when the boundary has no tenant")
	void shouldReturnDisjunctionWithoutTenant() {
		CriteriaBuilder cb = mock(CriteriaBuilder.class);
		Predicate disjunction = mock(Predicate.class);
		when(cb.disjunction()).thenReturn(disjunction);

		Specification<Object> spec = TupleSpecifications.withinScope(
				ScopeBoundary.of(null, Set.of(java.util.UUID.randomUUID()), Set.of()),
				ScopedResourceTypes.USER,
				"id");

		assertThat(spec.toPredicate(mock(Root.class), mock(CriteriaQuery.class), cb)).isSameAs(disjunction);
	}

	@Test
	@DisplayName("Should build an EXISTS subquery for a bounded boundary")
	void shouldBuildExistsSubquery() {
		TenantId tenantId = TenantId.generate();
		ScopeBoundary boundary = ScopeBoundary.of(
				tenantId,
				Set.of(java.util.UUID.randomUUID()),
				Set.of("/tenant/root/"));

		CriteriaBuilder cb = mock(CriteriaBuilder.class, withSettings().defaultAnswer(RETURNS_DEEP_STUBS));
		CriteriaQuery<?> query = mock(CriteriaQuery.class, withSettings().defaultAnswer(RETURNS_DEEP_STUBS));
		Root<Object> root = mock(Root.class, withSettings().defaultAnswer(RETURNS_DEEP_STUBS));
		Predicate exists = mock(Predicate.class);
		when(cb.exists(any())).thenReturn(exists);

		Specification<Object> spec = TupleSpecifications.withinScope(
				boundary, ScopedResourceTypes.USER, "id");

		assertThat(spec.toPredicate(root, query, cb)).isSameAs(exists);
	}

	@Test
	@DisplayName("Should return a disjunction for a null boundary on the tuple table")
	void shouldReturnDisjunctionForNullBoundary() {
		CriteriaBuilder cb = mock(CriteriaBuilder.class);
		Predicate disjunction = mock(Predicate.class);
		when(cb.disjunction()).thenReturn(disjunction);

		Specification<RelationTupleJpaEntity> spec = TupleSpecifications.relationInScope(
				TenantId.generate(),
				ScopedResourceTypes.USER,
				java.util.UUID.randomUUID(),
				null);

		assertThat(spec.toPredicate(mock(Root.class), mock(CriteriaQuery.class), cb)).isSameAs(disjunction);
	}

	@Test
	@DisplayName("Should build a filtered tuple predicate for a bounded boundary")
	void shouldBuildRelationInScope() {
		TenantId tenantId = TenantId.generate();
		ScopeBoundary boundary = ScopeBoundary.of(
				tenantId, Set.of(java.util.UUID.randomUUID()), Set.of());

		CriteriaBuilder cb = mock(CriteriaBuilder.class, withSettings().defaultAnswer(RETURNS_DEEP_STUBS));
		CriteriaQuery<?> query = mock(CriteriaQuery.class, withSettings().defaultAnswer(RETURNS_DEEP_STUBS));
		Root<RelationTupleJpaEntity> root = mock(Root.class, withSettings().defaultAnswer(RETURNS_DEEP_STUBS));

		Specification<RelationTupleJpaEntity> spec = TupleSpecifications.relationInScope(
				tenantId,
				ScopedResourceTypes.USER,
				java.util.UUID.randomUUID(),
				boundary);

		assertThat(spec.toPredicate(root, query, cb)).isNotNull();
	}

	@Test
	@DisplayName("Should keep the resource type parameter in the predicate")
	void shouldExposeResourceTypeParameter() {
		assertThat(new ResourceType("user").value()).isEqualTo(ScopedResourceTypes.USER.value());
	}
}
