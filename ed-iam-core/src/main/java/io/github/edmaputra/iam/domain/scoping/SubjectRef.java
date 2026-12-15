package io.github.edmaputra.iam.domain.scoping;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Reference to the subject side of a relation tuple, for example {@code USER:8f3a}.
 * A subject may be a userset, in which case {@code relation} is non-null, for example
 * {@code GROUP:77bb#member}.
 *
 * @param type     the subject type
 * @param id       the subject identifier
 * @param relation the optional userset relation, or null for a direct subject
 *
 * @author edmaputra
 * @since 0.15.0
 */
public record SubjectRef(ResourceType type, UUID id, String relation) {

	public SubjectRef {
		Objects.requireNonNull(type, "SubjectRef type must not be null.");
		Objects.requireNonNull(id, "SubjectRef id must not be null.");
		relation = (relation != null && !relation.isBlank()) ? relation.trim() : null;
	}

	/**
	 * Creates a direct subject reference.
	 *
	 * @param type the subject type
	 * @param id   the subject identifier
	 * @return new {@link SubjectRef}
	 */
	public static SubjectRef of(ResourceType type, UUID id) {
		return new SubjectRef(type, id, null);
	}

	/**
	 * Creates a userset subject reference.
	 *
	 * @param type     the subject type
	 * @param id       the subject identifier
	 * @param relation the userset relation
	 * @return new {@link SubjectRef}
	 */
	public static SubjectRef userset(ResourceType type, UUID id, String relation) {
		if (relation == null || relation.isBlank()) {
			throw new IllegalArgumentException("Userset relation must not be blank.");
		}
		return new SubjectRef(type, id, relation);
	}

	/**
	 * Returns the optional userset relation.
	 *
	 * @return optional relation
	 */
	public Optional<String> optionalRelation() {
		return Optional.ofNullable(relation);
	}

	/**
	 * Returns true when this subject is a userset.
	 *
	 * @return true if the subject carries a relation
	 */
	public boolean isUserset() {
		return relation != null;
	}

	@Override
	public String toString() {
		return type.value() + ":" + id + (relation != null ? "#" + relation : "");
	}
}
