package io.github.edmaputra.iam.domain.scoping;

import java.util.Objects;

/**
 * Relation name used on the resource side of a tuple, for example {@code scope} or {@code owner}.
 * Relation names are normalized to lowercase.
 *
 * @param value the normalized relation name
 *
 * @author edmaputra
 * @since 0.15.0
 */
public record Relation(String value) {

	/**
	 * Built-in relation linking a resource to its organizational scope node.
	 * The name is kept short and unqualified because it is the library's own relation.
	 */
	public static final Relation SCOPE = new Relation("scope");

	public Relation {
		Objects.requireNonNull(value, "Relation must not be null.");
		String trimmed = value.trim().toLowerCase();
		if (trimmed.isBlank()) {
			throw new IllegalArgumentException("Relation must not be blank.");
		}
		value = trimmed;
	}

	/**
	 * Creates a relation from a raw name.
	 *
	 * @param value the relation name
	 * @return new {@link Relation}
	 */
	public static Relation of(String value) {
		return new Relation(value);
	}

	@Override
	public String toString() {
		return value;
	}
}
