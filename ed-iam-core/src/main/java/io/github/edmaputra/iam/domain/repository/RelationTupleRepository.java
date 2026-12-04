package io.github.edmaputra.iam.domain.repository;

import java.util.List;
import java.util.Optional;

import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.scoping.Relation;
import io.github.edmaputra.iam.domain.scoping.RelationTuple;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ResourceType;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Outbound repository port for relation tuples.
 *
 * @author edmaputra
 * @since 0.15.0
 */
public interface RelationTupleRepository {

	/**
	 * Writes a single tuple.
	 *
	 * @param tuple the tuple to write
	 * @return the persisted tuple
	 */
	RelationTuple write(RelationTuple tuple);

	/**
	 * Writes several tuples.
	 *
	 * @param tuples the tuples to write
	 * @return the persisted tuples
	 */
	List<RelationTuple> writeAll(List<RelationTuple> tuples);

	/**
	 * Deletes a single tuple.
	 *
	 * @param tenantId the tenant ID
	 * @param resource the resource reference
	 * @param relation the relation name
	 * @param subject  the subject reference
	 * @return true if a tuple was removed
	 */
	boolean delete(TenantId tenantId, ResourceRef resource, Relation relation, SubjectRef subject);

	/**
	 * Deletes every tuple whose resource side matches.
	 *
	 * @param tenantId the tenant ID
	 * @param resource the resource reference
	 */
	void deleteByResource(TenantId tenantId, ResourceRef resource);

	/**
	 * Deletes every tuple whose resource side matches, regardless of tenant.
	 * Intended for resource deletion, where the resource identifier is globally unique.
	 *
	 * @param resource the resource reference
	 */
	void deleteByResource(ResourceRef resource);

	/**
	 * Deletes every tuple whose subject side matches.
	 *
	 * @param tenantId the tenant ID
	 * @param subject  the subject reference
	 */
	void deleteBySubject(TenantId tenantId, SubjectRef subject);

	/**
	 * Checks whether an exact tuple exists.
	 *
	 * @param tenantId the tenant ID
	 * @param resource the resource reference
	 * @param relation the relation name
	 * @param subject  the subject reference
	 * @return true if the tuple exists
	 */
	boolean exists(TenantId tenantId, ResourceRef resource, Relation relation, SubjectRef subject);

	/**
	 * Forward read: all subjects for a resource and relation.
	 *
	 * @param tenantId the tenant ID
	 * @param resource the resource reference
	 * @param relation the relation name
	 * @return matching tuples
	 */
	List<RelationTuple> findOutbound(TenantId tenantId, ResourceRef resource, Relation relation);

	/**
	 * Reverse read: all resources for a subject and relation.
	 *
	 * @param tenantId the tenant ID
	 * @param subject  the subject reference
	 * @param relation the relation name
	 * @return matching tuples
	 */
	List<RelationTuple> findInbound(TenantId tenantId, SubjectRef subject, Relation relation);

	/**
	 * Finds every tuple of a resource type and relation.
	 *
	 * @param tenantId     the tenant ID
	 * @param resourceType the resource type
	 * @param relation     the relation name
	 * @return matching tuples
	 */
	List<RelationTuple> findAllByResourceType(TenantId tenantId, ResourceType resourceType, Relation relation);

	/**
	 * Deletes tuples whose subject is the given scope node.
	 *
	 * @param tenantId    the tenant ID
	 * @param scopeNodeId the scope node ID
	 */
	void deleteByScopeNode(TenantId tenantId, ScopeNodeId scopeNodeId);
}
