package io.github.edmaputra.iam.application.service;

import java.util.Objects;

import lombok.RequiredArgsConstructor;

import io.github.edmaputra.iam.domain.exception.ScopedResourceNotFoundException;
import io.github.edmaputra.iam.domain.scoping.AuthorizationModel;
import io.github.edmaputra.iam.domain.scoping.CheckRequest;
import io.github.edmaputra.iam.domain.scoping.Relation;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Guard enforcing row-level scope visibility for single-resource operations.
 *
 * <p>Callers should translate {@link ScopedResourceNotFoundException} into a 404 response so that the
 * existence of an out-of-scope resource is not revealed.</p>
 *
 * @author edmaputra
 * @since 0.15.0
 */
@RequiredArgsConstructor
public class ScopedAccessGuard {

	private final AuthorizationModel authorizationModel;

	/**
	 * Asserts that the resource is readable inside the boundary.
	 *
	 * @param tenantId the tenant ID
	 * @param resource the resource reference
	 * @param subject  the acting subject
	 * @param boundary the actor's scope boundary
	 * @throws ScopedResourceNotFoundException when the resource is out of scope
	 */
	public void assertReadable(
			TenantId tenantId,
			ResourceRef resource,
			SubjectRef subject,
			ScopeBoundary boundary) {
		if (!isReadable(tenantId, resource, subject, boundary)) {
			throw new ScopedResourceNotFoundException(resource);
		}
	}

	/**
	 * Checks whether the resource is readable inside the boundary.
	 *
	 * @param tenantId the tenant ID
	 * @param resource the resource reference
	 * @param subject  the acting subject
	 * @param boundary the actor's scope boundary
	 * @return true if readable
	 */
	public boolean isReadable(
			TenantId tenantId,
			ResourceRef resource,
			SubjectRef subject,
			ScopeBoundary boundary) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(resource, "ResourceRef must not be null.");
		Objects.requireNonNull(subject, "SubjectRef must not be null.");

		if (boundary == null || boundary.isEmpty()) {
			return false;
		}
		if (boundary.unrestricted()) {
			return true;
		}
		return authorizationModel.check(new CheckRequest(tenantId, resource, Relation.SCOPE, subject, boundary));
	}
}
