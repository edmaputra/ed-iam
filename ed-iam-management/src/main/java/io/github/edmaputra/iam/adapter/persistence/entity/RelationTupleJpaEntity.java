package io.github.edmaputra.iam.adapter.persistence.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA entity representing a relation tuple in the {@code iam_relation_tuple} table.
 *
 * @author edmaputra
 * @since 0.15.0
 */
@Entity
@Table(name = "iam_relation_tuple")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class RelationTupleJpaEntity {

	@Id
	@Column(name = "id", nullable = false)
	private UUID id;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "resource_type", nullable = false, length = 64)
	private String resourceType;

	@Column(name = "resource_id", nullable = false)
	private UUID resourceId;

	@Column(name = "relation", nullable = false, length = 64)
	private String relation;

	@Column(name = "subject_type", nullable = false, length = 64)
	private String subjectType;

	@Column(name = "subject_id", nullable = false)
	private UUID subjectId;

	@Column(name = "subject_relation", length = 64)
	private String subjectRelation;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "created_by", length = 255)
	private String createdBy;
}
