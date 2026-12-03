package io.github.edmaputra.iam.domain.scoping;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.edmaputra.iam.domain.security.CurrentActor;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link ScopeBoundary}.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class ScopeBoundaryTest {

	@Test
	@DisplayName("Should treat a null actor as an empty fail-closed boundary")
	void shouldTreatNullActorAsEmpty() {
		ScopeBoundary boundary = ScopeBoundary.from(null);

		assertThat(boundary.isEmpty()).isTrue();
		assertThat(boundary.unrestricted()).isFalse();
		assertThat(boundary.coversScopeNode(UUID.randomUUID())).isFalse();
		assertThat(boundary.coversPath("/any/path/")).isFalse();
	}

	@Test
	@DisplayName("Should treat platform superadmin and tenant-wide actors as unrestricted")
	void shouldTreatPrivilegedActorsAsUnrestricted() {
		TenantId tenantId = TenantId.generate();

		ScopeBoundary superAdmin = ScopeBoundary.from(actor(tenantId.value(), true, false, Set.of(), Set.of()));
		ScopeBoundary tenantWide = ScopeBoundary.from(actor(tenantId.value(), false, true, Set.of(), Set.of()));

		assertThat(superAdmin.unrestricted()).isTrue();
		assertThat(tenantWide.unrestricted()).isTrue();
		assertThat(superAdmin.coversScopeNode(UUID.randomUUID())).isTrue();
		assertThat(tenantWide.coversPath("/anything/")).isTrue();
	}

	@Test
	@DisplayName("Should build a bounded boundary from actor scope IDs and paths")
	void shouldBuildBoundedBoundary() {
		TenantId tenantId = TenantId.generate();
		UUID scopeId = UUID.randomUUID();

		ScopeBoundary boundary = ScopeBoundary.from(
				actor(tenantId.value(), false, false, Set.of(scopeId), Set.of("/tenant/scope/")));

		assertThat(boundary.tenantId()).isEqualTo(tenantId);
		assertThat(boundary.unrestricted()).isFalse();
		assertThat(boundary.isEmpty()).isFalse();
		assertThat(boundary.coversScopeNode(scopeId)).isTrue();
		assertThat(boundary.coversScopeNode(UUID.randomUUID())).isFalse();
	}

	@Test
	@DisplayName("Should match path prefixes without matching sibling prefixes")
	void shouldMatchPathPrefixesExactly() {
		ScopeBoundary boundary = ScopeBoundary.of(
				TenantId.generate(), Set.of(), Set.of("/org/root/"));

		assertThat(boundary.coversPath("/org/root/")).isTrue();
		assertThat(boundary.coversPath("/org/root/child/")).isTrue();
		assertThat(boundary.coversPath("/org/rooted/")).isFalse();
		assertThat(boundary.coversPath(null)).isFalse();
	}

	@Test
	@DisplayName("Should defensively copy boundary sets")
	void shouldCopySets() {
		Set<UUID> ids = new java.util.HashSet<>();
		ids.add(UUID.randomUUID());

		ScopeBoundary boundary = ScopeBoundary.of(TenantId.generate(), ids, Set.of("/a/"));
		ids.clear();

		assertThat(boundary.scopeNodeIds()).hasSize(1);
	}

	private static CurrentActor actor(
			UUID tenantId,
			boolean platformSuperAdmin,
			boolean tenantWide,
			Set<UUID> scopeNodeIds,
			Set<String> scopePaths) {
		return new CurrentActor() {
			@Override
			public UUID userId() {
				return UUID.randomUUID();
			}

			@Override
			public String email() {
				return "actor@example.org";
			}

			@Override
			public UUID tenantId() {
				return tenantId;
			}

			@Override
			public boolean isPlatformSuperAdmin() {
				return platformSuperAdmin;
			}

			@Override
			public boolean isTenantWide() {
				return tenantWide;
			}

			@Override
			public Set<String> groups() {
				return Set.of();
			}

			@Override
			public Set<String> roles() {
				return Set.of();
			}

			@Override
			public Set<String> permissions() {
				return Set.of();
			}

			@Override
			public Set<UUID> accessibleScopeNodeIds() {
				return scopeNodeIds;
			}

			@Override
			public Set<String> accessibleScopePaths() {
				return scopePaths;
			}
		};
	}
}
