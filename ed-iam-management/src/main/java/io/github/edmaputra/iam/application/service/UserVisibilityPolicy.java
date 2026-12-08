package io.github.edmaputra.iam.application.service;

import java.util.Objects;
import java.util.UUID;

import io.github.edmaputra.iam.domain.exception.ScopedResourceNotFoundException;
import io.github.edmaputra.iam.domain.model.User;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.security.CurrentActor;
import io.github.edmaputra.iam.domain.security.CurrentActorProvider;

/**
 * Resolves the current actor's scope boundary and enforces row-level visibility for users.
 *
 * <p>The policy is inert when either the guard or the actor provider is absent. That keeps
 * trusted, actorless internal calls on the legacy unscoped path. A present actor is always
 * enforced: an empty boundary hides every user.</p>
 *
 * @author edmaputra
 * @since 0.15.0
 */
public class UserVisibilityPolicy {

	private final ScopedAccessGuard scopedAccessGuard;
	private final CurrentActorProvider currentActorProvider;

	/**
	 * Creates the policy.
	 *
	 * @param scopedAccessGuard    the scope guard, or null to disable enforcement
	 * @param currentActorProvider provider for the current actor, or null to disable enforcement
	 */
	public UserVisibilityPolicy(
			ScopedAccessGuard scopedAccessGuard,
			CurrentActorProvider currentActorProvider) {
		this.scopedAccessGuard = scopedAccessGuard;
		this.currentActorProvider = currentActorProvider;
	}

	/**
	 * Creates an inert policy that performs no visibility checks.
	 *
	 * @return inert {@link UserVisibilityPolicy}
	 */
	public static UserVisibilityPolicy disabled() {
		return new UserVisibilityPolicy(null, null);
	}

	/**
	 * Returns whether enforcement is active for the current call.
	 *
	 * @return true when a guard and an actor are available
	 */
	public boolean isEnforcing() {
		return scopedAccessGuard != null
				&& currentActorProvider != null
				&& currentActorProvider.currentActor().isPresent();
	}

	/**
	 * Resolves the current actor's scope boundary, or null when the call is trusted and unscoped.
	 *
	 * @return the boundary, or null for trusted internal calls
	 */
	public ScopeBoundary currentBoundary() {
		if (currentActorProvider == null || currentActorProvider.currentActor().isEmpty()) {
			return null;
		}
		return ScopeBoundary.from(currentActorProvider.currentActor().get());
	}

	/**
	 * Asserts that the user is visible inside the current actor's scope boundary.
	 * Out-of-scope users raise a not-found exception so their existence is not revealed.
	 *
	 * @param user the user being read
	 * @throws ScopedResourceNotFoundException when the user is outside the boundary
	 */
	public void assertVisible(User user) {
		Objects.requireNonNull(user, "User must not be null.");

		ScopeBoundary boundary = currentBoundary();
		if (scopedAccessGuard == null || boundary == null || boundary.unrestricted()) {
			return;
		}
		if (boundary.tenantId() == null) {
			throw new ScopedResourceNotFoundException(ScopedResourceTypes.USER, user.getId().value());
		}

		CurrentActor actor = currentActorProvider.currentActor().orElseThrow();
		UUID subjectId = actor.userId() != null ? actor.userId() : user.getId().value();
		scopedAccessGuard.assertReadable(
				boundary.tenantId(),
				ResourceRef.of(ScopedResourceTypes.USER, user.getId().value()),
				SubjectRef.of(ScopedResourceTypes.USER, subjectId),
				boundary);
	}
}
