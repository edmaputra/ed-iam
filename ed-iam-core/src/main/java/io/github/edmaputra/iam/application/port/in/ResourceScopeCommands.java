package io.github.edmaputra.iam.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.scoping.ResourceType;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Commands for assigning and revoking resource scope tuples.
 *
 * @author edmaputra
 * @since 0.15.0
 */
public final class ResourceScopeCommands {

	private ResourceScopeCommands() {}

	/**
	 * Assigns one or more scope nodes to a resource.
	 *
	 * @param tenantId     the tenant ID
	 * @param resourceType the resource type
	 * @param resourceId   the resource identifier
	 * @param scopeNodeIds the scope node IDs to assign
	 * @param createdBy    optional actor identifier
	 */
	public record AssignResourceScopesCommand(
			TenantId tenantId,
			ResourceType resourceType,
			UUID resourceId,
			List<ScopeNodeId> scopeNodeIds,
			String createdBy) {

		public AssignResourceScopesCommand {
			Objects.requireNonNull(tenantId, "TenantId must not be null.");
			Objects.requireNonNull(resourceType, "ResourceType must not be null.");
			Objects.requireNonNull(resourceId, "ResourceId must not be null.");
			if (scopeNodeIds == null || scopeNodeIds.isEmpty()) {
				throw new IllegalArgumentException("At least one scope node ID is required.");
			}
			scopeNodeIds = List.copyOf(scopeNodeIds);
		}
	}

	/**
	 * Revokes a single scope node from a resource.
	 *
	 * @param tenantId     the tenant ID
	 * @param resourceType the resource type
	 * @param resourceId   the resource identifier
	 * @param scopeNodeId  the scope node ID to revoke
	 */
	public record RevokeResourceScopeCommand(
			TenantId tenantId,
			ResourceType resourceType,
			UUID resourceId,
			ScopeNodeId scopeNodeId) {

		public RevokeResourceScopeCommand {
			Objects.requireNonNull(tenantId, "TenantId must not be null.");
			Objects.requireNonNull(resourceType, "ResourceType must not be null.");
			Objects.requireNonNull(resourceId, "ResourceId must not be null.");
			Objects.requireNonNull(scopeNodeId, "ScopeNodeId must not be null.");
		}
	}

	/**
	 * Revokes every scope from a resource.
	 *
	 * @param tenantId     the tenant ID
	 * @param resourceType the resource type
	 * @param resourceId   the resource identifier
	 */
	public record RevokeAllResourceScopesCommand(
			TenantId tenantId,
			ResourceType resourceType,
			UUID resourceId) {

		public RevokeAllResourceScopesCommand {
			Objects.requireNonNull(tenantId, "TenantId must not be null.");
			Objects.requireNonNull(resourceType, "ResourceType must not be null.");
			Objects.requireNonNull(resourceId, "ResourceId must not be null.");
		}
	}
}
