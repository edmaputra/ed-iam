package io.github.edmaputra.iam.application.service;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.transaction.annotation.Transactional;

import io.github.edmaputra.iam.application.port.in.UserCommands.ChangeUserStatusCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.CreateUserCommand;
import io.github.edmaputra.iam.application.port.in.UserCommands.UpdateUserCommand;
import io.github.edmaputra.iam.application.port.out.EventPublisherPort;
import io.github.edmaputra.iam.domain.event.IamEvent;
import io.github.edmaputra.iam.domain.event.IamEventTypes;
import io.github.edmaputra.iam.domain.exception.AccessDeniedException;
import io.github.edmaputra.iam.domain.exception.ScopedResourceNotFoundException;
import io.github.edmaputra.iam.domain.exception.UserNotFoundException;
import io.github.edmaputra.iam.domain.model.PageQuery;
import io.github.edmaputra.iam.domain.model.PagedResult;
import io.github.edmaputra.iam.domain.model.User;
import io.github.edmaputra.iam.domain.model.UserFilter;
import io.github.edmaputra.iam.domain.model.UserId;
import io.github.edmaputra.iam.domain.model.UserSession;
import io.github.edmaputra.iam.domain.repository.UserMfaRepository;
import io.github.edmaputra.iam.domain.repository.UserRepository;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.security.CurrentActor;
import io.github.edmaputra.iam.domain.security.CurrentActorProvider;

/**
 * Focused application service responsible for user account lifecycle, profile management,
 * credentials, and session invalidation.
 *
 * @author edmaputra
 * @since 0.9.0
 */
public class UserAccountService {

	private final UserRepository userRepository;
	private final UserCredentialService credentialService;
	private final UserSessionRevocationService sessionRevocationService;
	private final UserMfaRepository userMfaRepository;
	private final CurrentActorProvider currentActorProvider;
	private final EventPublisherPort eventPublisher;
	private final ScopedAccessGuard scopedAccessGuard;

	/**
	 * Canonical constructor delegating credentials and session revocation to focused collaborator services.
	 */
	public UserAccountService(
			UserRepository userRepository,
			UserCredentialService credentialService,
			UserSessionRevocationService sessionRevocationService,
			UserMfaRepository userMfaRepository,
			CurrentActorProvider currentActorProvider,
			EventPublisherPort eventPublisher) {
		this(userRepository, credentialService, sessionRevocationService, userMfaRepository,
				currentActorProvider, eventPublisher, null);
	}

	/**
	 * Canonical constructor with a scope guard enforcing row-level visibility for bounded actors.
	 *
	 * @param userRepository          the user repository
	 * @param credentialService       the credential service
	 * @param sessionRevocationService the session revocation service
	 * @param userMfaRepository       the MFA repository
	 * @param currentActorProvider    provider for the current actor
	 * @param eventPublisher          the domain event publisher port
	 * @param scopedAccessGuard       the scope guard, or null to disable row-level filtering
	 */
	public UserAccountService(
			UserRepository userRepository,
			UserCredentialService credentialService,
			UserSessionRevocationService sessionRevocationService,
			UserMfaRepository userMfaRepository,
			CurrentActorProvider currentActorProvider,
			EventPublisherPort eventPublisher,
			ScopedAccessGuard scopedAccessGuard) {
		this.userRepository = Objects.requireNonNull(userRepository, "UserRepository must not be null.");
		this.credentialService = Objects.requireNonNull(credentialService, "UserCredentialService must not be null.");
		this.sessionRevocationService = sessionRevocationService != null
				? sessionRevocationService
				: new UserSessionRevocationService(null, null);
		this.userMfaRepository = userMfaRepository;
		this.currentActorProvider = currentActorProvider;
		this.eventPublisher = eventPublisher;
		this.scopedAccessGuard = scopedAccessGuard;
	}

	/**
	 * Convenience constructor without actor tracking or event publishing.
	 */
	public UserAccountService(
			UserRepository userRepository,
			UserCredentialService credentialService,
			UserSessionRevocationService sessionRevocationService,
			UserMfaRepository userMfaRepository) {
		this(userRepository, credentialService, sessionRevocationService, userMfaRepository, null, null);
	}

	/**
	 * Convenience constructor with minimal dependencies for basic account management.
	 */
	public UserAccountService(
			UserRepository userRepository,
			UserCredentialService credentialService) {
		this(userRepository, credentialService, null, null, null, null);
	}

	@Transactional
	public User createUser(CreateUserCommand command) {
		Objects.requireNonNull(command, "CreateUserCommand must not be null.");

		if (command.platformSuperAdmin() && currentActorProvider != null) {
			currentActorProvider.currentActor().ifPresent(actor -> {
				if (!actor.isPlatformSuperAdmin()) {
					throw new AccessDeniedException("Only platform superadmins can create platform superadmin accounts.");
				}
			});
		}

		if (userRepository.findByEmail(command.email()).isPresent()) {
			throw new IllegalArgumentException("User with email already exists: " + command.email());
		}

		String passwordHash = credentialService.preparePasswordHash(command.password(), command.email());

		User user = User.create(
				command.email(),
				passwordHash,
				command.fullName(),
				command.platformSuperAdmin());

		User saved = userRepository.save(user);
		if (eventPublisher != null) {
			String actorStr = resolveActor();
			eventPublisher.publish(IamEvent.of(
					IamEventTypes.USER_CREATED,
					null,
					saved.getId().value(),
					"USER",
					Map.of("email", saved.getEmail(), "fullName", saved.getFullName()),
					actorStr));
		}
		return saved;
	}

	@Transactional(readOnly = true)
	public User getUserById(UserId id) {
		Objects.requireNonNull(id, "UserId must not be null.");
		User user = userRepository.findById(id)
				.orElseThrow(() -> new UserNotFoundException("User not found: " + id.value()));
		assertVisible(user);
		return user;
	}

	@Transactional(readOnly = true)
	public User getUserByEmail(String email) {
		Objects.requireNonNull(email, "Email must not be null.");
		User user = userRepository.findByEmail(email)
				.orElseThrow(() -> new UserNotFoundException("User not found with email: " + email));
		assertVisible(user);
		return user;
	}

	@Transactional
	public User updateUser(UpdateUserCommand command) {
		Objects.requireNonNull(command, "UpdateUserCommand must not be null.");
		User user = getUserById(command.userId());
		user.updateProfile(command.fullName());
		User saved = userRepository.save(user);
		if (eventPublisher != null) {
			String actorStr = resolveActor();
			eventPublisher.publish(IamEvent.of(
					IamEventTypes.USER_UPDATED,
					null,
					saved.getId().value(),
					"USER",
					Map.of("email", saved.getEmail(), "fullName", saved.getFullName()),
					actorStr));
		}
		return saved;
	}

	@Transactional
	public User changeUserStatus(ChangeUserStatusCommand command) {
		Objects.requireNonNull(command, "ChangeUserStatusCommand must not be null.");
		User user = getUserById(command.userId());

		switch (command.status()) {
			case ACTIVE -> user.activate();
			case SUSPENDED -> {
				user.suspend();
				revokeUserSessions(user.getId());
			}
			case DEACTIVATED -> {
				user.deactivate();
				revokeUserSessions(user.getId());
			}
		}

		User saved = userRepository.save(user);
		if (eventPublisher != null) {
			String actorStr = resolveActor();
			eventPublisher.publish(IamEvent.of(
					IamEventTypes.USER_STATUS_CHANGED,
					null,
					saved.getId().value(),
					"USER",
					Map.of("email", saved.getEmail(), "status", saved.getStatus().name()),
					actorStr));
			if (saved.isDeactivated()) {
				eventPublisher.publish(IamEvent.of(
						IamEventTypes.USER_DEACTIVATED,
						null,
						saved.getId().value(),
						"USER",
						Map.of("email", saved.getEmail()),
						actorStr));
			}
		}
		return saved;
	}

	@Transactional
	public void deleteUser(UserId id) {
		Objects.requireNonNull(id, "UserId must not be null.");
		User user = userRepository.findById(id).orElse(null);
		revokeUserSessions(id);
		if (userMfaRepository != null) {
			userMfaRepository.deleteByUserId(id);
		}
		userRepository.delete(id);
		if (eventPublisher != null && user != null) {
			String actorStr = resolveActor();
			eventPublisher.publish(IamEvent.of(
					IamEventTypes.USER_DEACTIVATED,
					null,
					id.value(),
					"USER",
					Map.of("email", user.getEmail()),
					actorStr));
		}
	}

	@Transactional(readOnly = true)
	public PagedResult<User> getUsers(UserFilter filter, PageQuery pageQuery) {
		UserFilter resolvedFilter = filter != null ? filter : UserFilter.empty();
		ScopeBoundary boundary = currentBoundary();
		if (boundary == null || boundary.unrestricted()) {
			return userRepository.findAll(resolvedFilter, pageQuery);
		}
		return userRepository.findAll(resolvedFilter, pageQuery, boundary);
	}

	/**
	 * Resolves the current actor's scope boundary, or null when the caller is trusted and unscoped.
	 *
	 * @return the boundary, or null for trusted internal calls
	 */
	private ScopeBoundary currentBoundary() {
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
	 */
	private void assertVisible(User user) {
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

	private void revokeUserSessions(UserId userId) {
		if (sessionRevocationService != null) {
			sessionRevocationService.revokeAllUserSessions(userId);
		}
	}

	private String resolveActor() {
		return currentActorProvider != null && currentActorProvider.currentActor().isPresent() &&
				currentActorProvider.currentActor().get().userId() != null
				? currentActorProvider.currentActor().get().userId().toString()
				: "system";
	}
}
