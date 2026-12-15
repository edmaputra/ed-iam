package io.github.edmaputra.iam.domain.scoping;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.security.CurrentActor;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Immutable description of the scope boundary an actor may act within.
 *
 * <p>Two boundary shapes exist:</p>
 * <ul>
 *   <li><b>unrestricted</b> — platform superadmin or tenant-wide actor; no scope filtering applies.</li>
 *   <li><b>bounded</b> — an explicit set of accessible scope node IDs plus materialized path prefixes.</li>
 * </ul>
 *
 * <p>A bounded boundary with no scope nodes and no paths is <em>empty</em>. Query layers must treat an
 * empty boundary as "nothing is visible" (fail-closed), never as "everything is visible".</p>
 *
 * @param tenantId     the tenant the boundary applies to, or null for a global platform actor
 * @param unrestricted whether scope filtering is bypassed entirely
 * @param scopeNodeIds accessible scope node UUIDs
 * @param scopePaths   accessible materialized path prefixes
 *
 * @author edmaputra
 * @since 0.15.0
 */
public record ScopeBoundary(
		TenantId tenantId,
		boolean unrestricted,
		Set<UUID> scopeNodeIds,
		Set<String> scopePaths) {

	public ScopeBoundary {
		scopeNodeIds = scopeNodeIds == null ? Set.of() : Set.copyOf(scopeNodeIds);
		scopePaths = scopePaths == null ? Set.of() : Set.copyOf(scopePaths);
	}

	/**
	 * Creates an unrestricted boundary for platform superadmins and tenant-wide actors.
	 *
	 * @param tenantId the tenant ID, or null for a global actor
	 * @return unrestricted {@link ScopeBoundary}
	 */
	public static ScopeBoundary unrestricted(TenantId tenantId) {
		return new ScopeBoundary(tenantId, true, Set.of(), Set.of());
	}

	/**
	 * Creates a bounded boundary from resolved accessible scope nodes and paths.
	 *
	 * @param tenantId     the tenant ID
	 * @param scopeNodeIds accessible scope node UUIDs
	 * @param scopePaths   accessible materialized path prefixes
	 * @return bounded {@link ScopeBoundary}
	 */
	public static ScopeBoundary of(TenantId tenantId, Set<UUID> scopeNodeIds, Set<String> scopePaths) {
		return new ScopeBoundary(tenantId, false, scopeNodeIds, scopePaths);
	}

	/**
	 * Creates an empty boundary that grants access to nothing.
	 *
	 * @param tenantId the tenant ID
	 * @return empty {@link ScopeBoundary}
	 */
	public static ScopeBoundary none(TenantId tenantId) {
		return new ScopeBoundary(tenantId, false, Set.of(), Set.of());
	}

	/**
	 * Builds a boundary from the current authenticated actor.
	 * A null actor yields an empty boundary (fail-closed).
	 *
	 * @param actor the current actor, or null
	 * @return the resolved {@link ScopeBoundary}
	 */
	public static ScopeBoundary from(CurrentActor actor) {
		if (actor == null) {
			return none(null);
		}
		TenantId tenantId = actor.tenantId() != null ? new TenantId(actor.tenantId()) : null;
		if (actor.isPlatformSuperAdmin() || actor.isTenantWide()) {
			return unrestricted(tenantId);
		}
		return of(tenantId, actor.accessibleScopeNodeIds(), actor.accessibleScopePaths());
	}

	/**
	 * Returns true when no scope is accessible and filtering is not bypassed.
	 *
	 * @return true if empty
	 */
	public boolean isEmpty() {
		return !unrestricted && scopeNodeIds.isEmpty() && scopePaths.isEmpty();
	}

	/**
	 * Checks whether the given scope node ID is covered by this boundary.
	 *
	 * @param scopeNodeId the target scope node ID
	 * @return true if covered
	 */
	public boolean coversScopeNode(ScopeNodeId scopeNodeId) {
		Objects.requireNonNull(scopeNodeId, "ScopeNodeId must not be null.");
		return coversScopeNode(scopeNodeId.value());
	}

	/**
	 * Checks whether the given scope node UUID is covered by this boundary.
	 *
	 * @param scopeNodeId the target scope node UUID
	 * @return true if covered
	 */
	public boolean coversScopeNode(UUID scopeNodeId) {
		if (unrestricted) {
			return true;
		}
		if (scopeNodeId == null) {
			return false;
		}
		return scopeNodeIds.contains(scopeNodeId);
	}

	/**
	 * Checks whether the given materialized path falls under any accessible path prefix.
	 *
	 * @param path the target materialized path
	 * @return true if covered
	 */
	public boolean coversPath(String path) {
		if (unrestricted) {
			return true;
		}
		if (path == null || path.isBlank()) {
			return false;
		}
		return scopePaths.stream().anyMatch(path::startsWith);
	}
}
