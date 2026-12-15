package io.github.edmaputra.iam.domain.scoping;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.edmaputra.iam.domain.tenancy.TenantId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for relation tuple value objects and invariants.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class RelationTupleTest {

	@Test
	@DisplayName("Should normalize resource types to uppercase and relations to lowercase")
	void shouldNormalizeNames() {
		assertThat(new ResourceType(" scope_node ").value()).isEqualTo("SCOPE_NODE");
		assertThat(new Relation(" SCOPE ").value()).isEqualTo("scope");
		assertThat(Relation.SCOPE).isEqualTo(new Relation("scope"));
	}

	@Test
	@DisplayName("Should reject blank type and relation names")
	void shouldRejectBlankNames() {
		assertThatThrownBy(() -> new ResourceType("  ")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new Relation("  ")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("Should model direct and userset subjects")
	void shouldModelSubjects() {
		UUID id = UUID.randomUUID();

		SubjectRef direct = SubjectRef.of(ScopedResourceTypes.USER, id);
		SubjectRef userset = SubjectRef.userset(ScopedResourceTypes.GROUP, id, "member");

		assertThat(direct.optionalRelation()).isEmpty();
		assertThat(direct.isUserset()).isFalse();
		assertThat(userset.optionalRelation()).contains("member");
		assertThat(userset.isUserset()).isTrue();
		assertThatThrownBy(() -> SubjectRef.userset(ScopedResourceTypes.GROUP, id, " "))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("Should create a tenant-owned relation tuple")
	void shouldCreateTuple() {
		TenantId tenantId = TenantId.generate();
		UUID resourceId = UUID.randomUUID();
		UUID scopeNodeId = UUID.randomUUID();

		RelationTuple tuple = RelationTuple.of(
				tenantId,
				ResourceRef.of(ScopedResourceTypes.USER, resourceId),
				Relation.SCOPE,
				SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, scopeNodeId),
				"actor-1");

		assertThat(tuple.getId()).isNotNull();
		assertThat(tuple.tenantId()).isEqualTo(tenantId);
		assertThat(tuple.getTenantId()).isEqualTo(tenantId);
		assertThat(tuple.getResource().id()).isEqualTo(resourceId);
		assertThat(tuple.getRelation()).isEqualTo(Relation.SCOPE);
		assertThat(tuple.getSubject().id()).isEqualTo(scopeNodeId);
		assertThat(tuple.getCreatedBy()).isEqualTo("actor-1");
		assertThat(tuple.getCreatedAt()).isNotNull();
	}

	@Test
	@DisplayName("Should reject null tuple components")
	void shouldRejectNullComponents() {
		TenantId tenantId = TenantId.generate();
		ResourceRef resource = ResourceRef.of(ScopedResourceTypes.USER, UUID.randomUUID());
		SubjectRef subject = SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, UUID.randomUUID());

		assertThatThrownBy(() -> new RelationTuple(null, tenantId, resource, Relation.SCOPE, subject,
				java.time.Instant.now(), null))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> RelationTuple.of(null, resource, Relation.SCOPE, subject, null))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> RelationTuple.of(tenantId, null, Relation.SCOPE, subject, null))
				.isInstanceOf(NullPointerException.class);
	}
}
