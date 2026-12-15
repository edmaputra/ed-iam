package io.github.edmaputra.iam.domain.scoping;

import java.util.Objects;

/**
 * Open value object identifying the kind of resource or subject that participates in a relation tuple.
 * Kept as a value object rather than an enum so consumers can register their own types.
 *
 * @param value the normalized uppercase type code
 *
 * @author edmaputra
 * @since 0.15.0
 */
public record ResourceType(String value) {

	public ResourceType {
		Objects.requireNonNull(value, "ResourceType must not be null.");
		String trimmed = value.trim().toUpperCase();
		if (trimmed.isBlank()) {
			throw new IllegalArgumentException("ResourceType must not be blank.");
		}
		value = trimmed;
	}

	/**
	 * Creates a resource type from a raw code.
	 *
	 * @param value the type code
	 * @return new {@link ResourceType}
	 */
	public static ResourceType of(String value) {
		return new ResourceType(value);
	}

	@Override
	public String toString() {
		return value;
	}
}
