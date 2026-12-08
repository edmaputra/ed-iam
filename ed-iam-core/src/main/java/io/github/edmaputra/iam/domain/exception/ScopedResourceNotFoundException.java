package io.github.edmaputra.iam.domain.exception;

import java.util.Objects;
import java.util.UUID;

import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ResourceType;

/**
 * Thrown when a resource is not visible inside the actor's scope boundary.
 * REST adapters should translate this into a 404 response so that existence is not revealed.
 *
 * @author edmaputra
 * @since 0.15.0
 */
public class ScopedResourceNotFoundException extends RuntimeException {

	private final transient ResourceType resourceType;
	private final transient UUID resourceId;

	/**
	 * Constructs the exception for a resource reference.
	 *
	 * @param resource the out-of-scope resource
	 */
	public ScopedResourceNotFoundException(ResourceRef resource) {
		this(resource.type(), resource.id());
	}

	/**
	 * Constructs the exception for a resource type and identifier.
	 *
	 * @param resourceType the resource type
	 * @param resourceId   the resource identifier
	 */
	public ScopedResourceNotFoundException(ResourceType resourceType, UUID resourceId) {
		super("Resource not found: " + Objects.requireNonNull(resourceType) + ":" + Objects.requireNonNull(resourceId));
		this.resourceType = resourceType;
		this.resourceId = resourceId;
	}

	/**
	 * Returns the resource type that was not visible.
	 *
	 * @return the resource type
	 */
	public ResourceType getResourceType() {
		return resourceType;
	}

	/**
	 * Returns the resource identifier that was not visible.
	 *
	 * @return the resource identifier
	 */
	public UUID getResourceId() {
		return resourceId;
	}
}
