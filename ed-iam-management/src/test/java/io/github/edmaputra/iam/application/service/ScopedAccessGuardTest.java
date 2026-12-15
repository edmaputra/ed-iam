package io.github.edmaputra.iam.application.service;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.github.edmaputra.iam.domain.exception.ScopedResourceNotFoundException;
import io.github.edmaputra.iam.domain.scoping.AuthorizationModel;
import io.github.edmaputra.iam.domain.scoping.CheckRequest;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ScopedAccessGuard}.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class ScopedAccessGuardTest {

	private AuthorizationModel authorizationModel;
	private ScopedAccessGuard guard;

	@BeforeEach
	void setUp() {
		authorizationModel = Mockito.mock(AuthorizationModel.class);
		guard = new ScopedAccessGuard(authorizationModel);
	}

	@Test
	@DisplayName("Should allow an unrestricted boundary without consulting the model")
	void shouldAllowUnrestricted() {
		assertThat(guard.isReadable(
				TenantId.generate(),
				resource(),
				subject(),
				ScopeBoundary.unrestricted(TenantId.generate()))).isTrue();

		verify(authorizationModel, never()).check(any());
	}

	@Test
	@DisplayName("Should deny a null boundary")
	void shouldDenyNullBoundary() {
		assertThat(guard.isReadable(TenantId.generate(), resource(), subject(), null)).isFalse();
	}

	@Test
	@DisplayName("Should deny an empty boundary")
	void shouldDenyEmptyBoundary() {
		TenantId tenantId = TenantId.generate();

		assertThat(guard.isReadable(tenantId, resource(), subject(), ScopeBoundary.none(tenantId))).isFalse();
	}

	@Test
	@DisplayName("Should delegate a bounded boundary to the authorization model")
	void shouldDelegateBoundedCheck() {
		TenantId tenantId = TenantId.generate();
		ScopeBoundary boundary = ScopeBoundary.of(tenantId, Set.of(UUID.randomUUID()), Set.of());
		when(authorizationModel.check(any(CheckRequest.class))).thenReturn(true);

		assertThat(guard.isReadable(tenantId, resource(), subject(), boundary)).isTrue();

		verify(authorizationModel).check(any(CheckRequest.class));
	}

	@Test
	@DisplayName("Should throw a not-found exception when the model denies access")
	void shouldThrowWhenDenied() {
		TenantId tenantId = TenantId.generate();
		ScopeBoundary boundary = ScopeBoundary.of(tenantId, Set.of(UUID.randomUUID()), Set.of());
		when(authorizationModel.check(any(CheckRequest.class))).thenReturn(false);

		assertThatThrownBy(() -> guard.assertReadable(tenantId, resource(), subject(), boundary))
				.isInstanceOf(ScopedResourceNotFoundException.class);
	}

	@Test
	@DisplayName("Should throw when the boundary is null")
	void shouldThrowForNullBoundary() {
		assertThatThrownBy(() -> guard.assertReadable(TenantId.generate(), resource(), subject(), null))
				.isInstanceOf(ScopedResourceNotFoundException.class);
	}

	private ResourceRef resource() {
		return ResourceRef.of(ScopedResourceTypes.USER, UUID.randomUUID());
	}

	private SubjectRef subject() {
		return SubjectRef.of(ScopedResourceTypes.USER, UUID.randomUUID());
	}
}
