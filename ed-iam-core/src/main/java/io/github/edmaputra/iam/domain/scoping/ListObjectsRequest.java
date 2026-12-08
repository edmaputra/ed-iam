package io.github.edmaputra.iam.domain.scoping;

import java.util.Objects;

import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Request listing the resources of a type that a subject can access through a relation.
 *
 * @param tenantId     the tenant context
 * @param resourceType the resource type to list
 * @param relation     the relation being queried
 * @param subject      the acting subject
 * @param boundary     the actor's resolved scope boundary
 *
 * @author edmaputra
 * @since 0.15.0
 */
public record ListObjectsRequest(
		TenantId tenantId,
		ResourceType resourceType,
		Relation relation,
		SubjectRef subject,
		ScopeBoundary boundary) {

	public ListObjectsRequest {
		Objects.requireNonNull(tenantId, "ListObjectsRequest tenantId must not be null.");
		Objects.requireNonNull(resourceType, "ListObjectsRequest resourceType must not be null.");
		Objects.requireNonNull(relation, "ListObjectsRequest relation must not be null.");
		Objects.requireNonNull(subject, "ListObjectsRequest subject must not be null.");
	}
}
