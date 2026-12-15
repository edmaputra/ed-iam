package io.github.edmaputra.iam.domain.scoping;

import java.time.Instant;
import java.util.Objects;

import lombok.Getter;

import io.github.edmaputra.iam.domain.tenancy.TenantId;
import io.github.edmaputra.iam.domain.tenancy.TenantOwned;

/**
 * Domain entity representing a single relation tuple of the form
 * {@code <resource>#<relation>@<subject>}.
 *
 * <p>Tuple rows are append-only from the domain perspective. Revocation removes the row rather than
 * mutating it. This keeps the model compatible with a future relationship store.</p>
 *
 * @author edmaputra
 * @since 0.15.0
 */
@Getter
public class RelationTuple implements TenantOwned {

	private final RelationTupleId id;
	private final TenantId tenantId;
	private final ResourceRef resource;
	private final Relation relation;
	private final SubjectRef subject;
	private final Instant createdAt;
	private final String createdBy;

	/**
	 * Canonical constructor for reconstructing tuples from persistence.
	 *
	 * @param id        the tuple ID
	 * @param tenantId  the owning tenant ID
	 * @param resource  the resource reference
	 * @param relation  the relation name
	 * @param subject   the subject reference
	 * @param createdAt creation timestamp
	 * @param createdBy optional actor identifier
	 */
	public RelationTuple(
			RelationTupleId id,
			TenantId tenantId,
			ResourceRef resource,
			Relation relation,
			SubjectRef subject,
			Instant createdAt,
			String createdBy) {
		this.id = Objects.requireNonNull(id, "RelationTuple ID must not be null.");
		this.tenantId = Objects.requireNonNull(tenantId, "Tenant ID must not be null.");
		this.resource = Objects.requireNonNull(resource, "ResourceRef must not be null.");
		this.relation = Objects.requireNonNull(relation, "Relation must not be null.");
		this.subject = Objects.requireNonNull(subject, "SubjectRef must not be null.");
		this.createdAt = Objects.requireNonNull(createdAt, "CreatedAt must not be null.");
		this.createdBy = createdBy;
	}

	/**
	 * Factory method creating a new relation tuple.
	 *
	 * @param tenantId  the owning tenant ID
	 * @param resource  the resource reference
	 * @param relation  the relation name
	 * @param subject   the subject reference
	 * @param createdBy optional actor identifier
	 * @return new {@link RelationTuple}
	 */
	public static RelationTuple of(
			TenantId tenantId,
			ResourceRef resource,
			Relation relation,
			SubjectRef subject,
			String createdBy) {
		return new RelationTuple(
				RelationTupleId.generate(),
				tenantId,
				resource,
				relation,
				subject,
				Instant.now(),
				createdBy);
	}

	@Override
	public TenantId tenantId() {
		return this.tenantId;
	}
}
