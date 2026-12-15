package io.github.edmaputra.iam.application.port.in;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.AssignResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeAllResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeResourceScopeCommand;
import io.github.edmaputra.iam.domain.context.OperationContext;
import io.github.edmaputra.iam.domain.scoping.RelationTuple;
import io.github.edmaputra.iam.domain.scoping.ResourceType;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Inbound port for assigning and revoking resource scope tuples.
 *
 * @author edmaputra
 * @since 0.15.0
 */
public interface ManageResourceScopeUseCase {

	/**
	 * Assigns one or more scope nodes to a resource.
	 *
	 * @param command the assignment command
	 * @param context the operation context
	 * @return the currently assigned tuples
	 */
	List<RelationTuple> assignScopes(AssignResourceScopesCommand command, OperationContext context);

	/**
	 * Revokes a single scope node from a resource.
	 *
	 * @param command the revocation command
	 * @param context the operation context
	 */
	void revokeScope(RevokeResourceScopeCommand command, OperationContext context);

	/**
	 * Revokes every scope from a resource.
	 *
	 * @param command the revocation command
	 * @param context the operation context
	 */
	void revokeAllScopes(RevokeAllResourceScopesCommand command, OperationContext context);

	/**
	 * Returns the scope tuples assigned to a resource.
	 *
	 * @param tenantId     the tenant ID
	 * @param resourceType the resource type
	 * @param resourceId   the resource identifier
	 * @return assigned tuples
	 */
	List<RelationTuple> getScopes(TenantId tenantId, ResourceType resourceType, UUID resourceId);

	/**
	 * Returns the resource identifiers of a type that fall inside the boundary.
	 *
	 * @param tenantId     the tenant ID
	 * @param resourceType the resource type
	 * @param boundary     the actor's scope boundary
	 * @return set of resource identifiers
	 */
	Set<UUID> findResourceIdsInScope(TenantId tenantId, ResourceType resourceType, ScopeBoundary boundary);
}
