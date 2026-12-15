package io.github.edmaputra.iam.domain.scoping;

import java.util.Objects;
import java.util.UUID;

/**
 * Reference to the resource side of a relation tuple, for example {@code USER:8f3a}.
 *
 * @param type the resource type
 * @param id   the resource identifier
 *
 * @author edmaputra
 * @since 0.15.0
 */
public record ResourceRef(ResourceType type, UUID id) {

	public ResourceRef {
		Objects.requireNonNull(type, "ResourceRef type must not be null.");
		Objects.requireNonNull(id, "ResourceRef id must not be null.");
	}

	/**
	 * Creates a resource reference.
	 *
	 * @param type the resource type
	 * @param id   the resource identifier
	 * @return new {@link ResourceRef}
	 */
	public static ResourceRef of(ResourceType type, UUID id) {
		return new ResourceRef(type, id);
	}

	@Override
	public String toString() {
		return type.value() + ":" + id;
	}
}
