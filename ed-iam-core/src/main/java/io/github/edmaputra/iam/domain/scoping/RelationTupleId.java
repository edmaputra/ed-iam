package io.github.edmaputra.iam.domain.scoping;

import java.util.Objects;
import java.util.UUID;

import io.github.edmaputra.iam.domain.util.UuidV7;

/**
 * Strongly-typed value object representing a unique relation tuple identifier (UUIDv7).
 *
 * @param value the underlying UUID value
 *
 * @author edmaputra
 * @since 0.15.0
 */
public record RelationTupleId(UUID value) {

	public RelationTupleId {
		Objects.requireNonNull(value, "RelationTuple ID must not be null.");
	}

	/**
	 * Generates a new time-ordered UUIDv7 tuple identifier.
	 *
	 * @return new {@link RelationTupleId}
	 */
	public static RelationTupleId generate() {
		return new RelationTupleId(UuidV7.generate());
	}

	/**
	 * Creates a tuple identifier from an existing UUID.
	 *
	 * @param value the UUID
	 * @return new {@link RelationTupleId}
	 */
	public static RelationTupleId of(UUID value) {
		return new RelationTupleId(value);
	}

	@Override
	public String toString() {
		return value.toString();
	}
}
