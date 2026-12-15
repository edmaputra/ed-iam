package io.github.edmaputra.iam.domain.scoping;

import java.util.Objects;

import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Request asking whether a subject holds a relation on a resource.
 *
 * @param tenantId the tenant context
 * @param resource the target resource
 * @param relation the relation being checked
 * @param subject  the acting subject
 * @param boundary the actor's resolved scope boundary
 *
 * @author edmaputra
 * @since 0.15.0
 */
public record CheckRequest(
		TenantId tenantId,
		ResourceRef resource,
		Relation relation,
		SubjectRef subject,
		ScopeBoundary boundary) {

	public CheckRequest {
		Objects.requireNonNull(tenantId, "CheckRequest tenantId must not be null.");
		Objects.requireNonNull(resource, "CheckRequest resource must not be null.");
		Objects.requireNonNull(relation, "CheckRequest relation must not be null.");
		Objects.requireNonNull(subject, "CheckRequest subject must not be null.");
	}
}
