package io.github.edmaputra.iam;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import io.github.edmaputra.iam.adapter.persistence.crypto.AesGcmEncryptor;
import io.github.edmaputra.iam.adapter.security.jwt.JwtProperties;
import io.github.edmaputra.iam.adapter.rest.GroupController;
import io.github.edmaputra.iam.adapter.rest.PasswordPolicyController;
import io.github.edmaputra.iam.adapter.rest.PermissionController;
import io.github.edmaputra.iam.adapter.rest.RedirectUriController;
import io.github.edmaputra.iam.adapter.rest.RoleController;
import io.github.edmaputra.iam.adapter.rest.ScopeController;
import io.github.edmaputra.iam.adapter.rest.UserController;
import io.github.edmaputra.iam.application.port.in.ManageGroupUseCase;
import io.github.edmaputra.iam.application.port.in.ManagePasswordPolicyUseCase;
import io.github.edmaputra.iam.application.port.in.ManagePermissionUseCase;
import io.github.edmaputra.iam.application.port.in.ManageRedirectUriUseCase;
import io.github.edmaputra.iam.application.port.in.ManageResourceScopeUseCase;
import io.github.edmaputra.iam.application.port.in.ManageRoleUseCase;
import io.github.edmaputra.iam.application.port.in.ManageUserUseCase;
import io.github.edmaputra.iam.application.port.out.AllowedRedirectHostResolverPort;
import io.github.edmaputra.iam.application.port.out.EventPublisherPort;
import io.github.edmaputra.iam.application.port.out.LoginAttemptTrackerPort;
import io.github.edmaputra.iam.application.port.out.PasswordEncoderPort;
import io.github.edmaputra.iam.application.port.out.SessionRegistryPort;
import io.github.edmaputra.iam.application.port.out.TokenRevocationPort;
import io.github.edmaputra.iam.domain.repository.PasswordPolicyRepository;
import io.github.edmaputra.iam.domain.repository.RedirectUriRepository;
import io.github.edmaputra.iam.domain.security.DefaultPasswordValidator;
import io.github.edmaputra.iam.domain.security.PasswordPolicy;
import io.github.edmaputra.iam.domain.security.PasswordValidator;
import io.github.edmaputra.iam.domain.security.RedirectUriPolicy;
import io.github.edmaputra.iam.domain.tenancy.TenantId;
import io.github.edmaputra.iam.application.service.PasswordPolicyManagementService;
import io.github.edmaputra.iam.application.service.RedirectUriManagementService;
import io.github.edmaputra.iam.application.service.GroupLifecycleService;
import io.github.edmaputra.iam.application.service.GroupManagementService;
import io.github.edmaputra.iam.application.service.GroupRoleAssignmentService;
import io.github.edmaputra.iam.application.service.PermissionManagementService;
import io.github.edmaputra.iam.application.service.RoleManagementService;
import io.github.edmaputra.iam.application.service.ScopedAccessGuard;
import io.github.edmaputra.iam.application.service.ScopedUserCreationService;
import io.github.edmaputra.iam.application.service.UserVisibilityPolicy;
import io.github.edmaputra.iam.application.service.SessionManagementService;
import io.github.edmaputra.iam.application.service.UserAccountService;
import io.github.edmaputra.iam.application.service.UserCredentialService;
import io.github.edmaputra.iam.application.service.UserGroupMembershipService;
import io.github.edmaputra.iam.application.service.UserManagementService;
import io.github.edmaputra.iam.application.service.UserRoleAssignmentService;
import io.github.edmaputra.iam.application.service.UserSessionRevocationService;

import io.github.edmaputra.iam.domain.repository.GroupRepository;
import io.github.edmaputra.iam.domain.repository.GroupRoleAssignmentRepository;
import io.github.edmaputra.iam.domain.repository.PermissionRepository;
import io.github.edmaputra.iam.domain.repository.RelationTupleRepository;
import io.github.edmaputra.iam.domain.repository.RoleRepository;
import io.github.edmaputra.iam.domain.repository.ScopeNodeRepository;
import io.github.edmaputra.iam.domain.repository.UserGroupMembershipRepository;
import io.github.edmaputra.iam.domain.repository.UserMfaRepository;
import io.github.edmaputra.iam.domain.repository.UserRepository;
import io.github.edmaputra.iam.domain.repository.UserRoleAssignmentRepository;
import io.github.edmaputra.iam.domain.security.CurrentActorProvider;

/**
 * Spring Boot auto-configuration for administrative IAM entity management services
 * (Users, Roles, Groups, Scopes) and their toggleable REST endpoints.
 *
 * @author edmaputra
 * @since 0.0.1
 */
@AutoConfiguration(after = {IamSecurityAutoConfiguration.class, IamScopeAutoConfiguration.class})
@ConditionalOnProperty(name = "ed-iam.management.enabled", havingValue = "true", matchIfMissing = true)
public class IamManagementAutoConfiguration {

	@Bean
	@ConditionalOnMissingBean(AesGcmEncryptor.class)
	public AesGcmEncryptor aesGcmEncryptor(
			@org.springframework.beans.factory.annotation.Value("${ed-iam.mfa.encryption-key:${iam.mfa.encryption-key:}}") String mfaEncryptionKey,
			ObjectProvider<JwtProperties> jwtPropertiesProvider) {
		String secret;
		if (mfaEncryptionKey != null && !mfaEncryptionKey.isBlank()) {
			secret = mfaEncryptionKey;
		}
		else {
			JwtProperties jwtProperties = jwtPropertiesProvider.getIfAvailable();
			secret = (jwtProperties != null && jwtProperties.secret() != null && !jwtProperties.secret().isBlank())
					? jwtProperties.secret()
					: "iam-default-fallback-mfa-encryption-key-for-credentials-at-rest!";
		}
		return new AesGcmEncryptor(secret);
	}

	@Bean
	@ConditionalOnMissingBean
	public PasswordEncoderPort passwordEncoderPort() {
		BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
		return new PasswordEncoderPort() {
			@Override
			public String encode(CharSequence rawPassword) {
				return encoder.encode(rawPassword);
			}

			@Override
			public boolean matches(CharSequence rawPassword, String encodedPassword) {
				return encoder.matches(rawPassword, encodedPassword);
			}
		};
	}

	@Bean
	@ConditionalOnMissingBean(ManagePasswordPolicyUseCase.class)
	public PasswordPolicyManagementService passwordPolicyManagementService(
			ObjectProvider<PasswordPolicyRepository> passwordPolicyRepositoryProvider,
			ObjectProvider<CurrentActorProvider> currentActorProvider,
			ObjectProvider<EventPublisherPort> eventPublisherProvider) {
		PasswordPolicyRepository repository = passwordPolicyRepositoryProvider.getIfAvailable(
				() -> new PasswordPolicyRepository() {
					@Override
					public Optional<PasswordPolicy> findByTenantId(TenantId tenantId) {
						return Optional.empty();
					}

					@Override
					public PasswordPolicy save(TenantId tenantId, PasswordPolicy policy) {
						return policy;
					}
				});
		return new PasswordPolicyManagementService(
				repository,
				currentActorProvider.getIfAvailable(),
				eventPublisherProvider.getIfAvailable());
	}

	@Bean
	@ConditionalOnMissingBean(PasswordValidator.class)
	public PasswordValidator passwordValidator(PasswordPolicyManagementService passwordPolicyManagementService) {
		return passwordPolicyManagementService;
	}

	@Bean
	@ConditionalOnMissingBean(ManageRedirectUriUseCase.class)
	public RedirectUriManagementService redirectUriManagementService(
			ObjectProvider<RedirectUriRepository> redirectUriRepositoryProvider,
			@org.springframework.beans.factory.annotation.Qualifier("allowedRedirectHostResolver")
			ObjectProvider<AllowedRedirectHostResolverPort> fallbackResolverProvider,
			ObjectProvider<CurrentActorProvider> currentActorProvider,
			ObjectProvider<EventPublisherPort> eventPublisherProvider) {
		RedirectUriRepository repository = redirectUriRepositoryProvider.getIfAvailable(
				() -> new RedirectUriRepository() {
					@Override
					public RedirectUriPolicy findByTenantId(TenantId tenantId) {
						return RedirectUriPolicy.empty();
					}

					@Override
					public RedirectUriPolicy save(TenantId tenantId, RedirectUriPolicy policy) {
						return policy;
					}

					@Override
					public void addUri(TenantId tenantId, String uri) {}

					@Override
					public void removeUri(TenantId tenantId, String uri) {}
				});
		return new RedirectUriManagementService(
				repository,
				fallbackResolverProvider.getIfAvailable(),
				currentActorProvider.getIfAvailable(),
				eventPublisherProvider.getIfAvailable());
	}

	@Bean
	@org.springframework.context.annotation.Primary
	public AllowedRedirectHostResolverPort allowedRedirectHostResolverPort(
			RedirectUriManagementService redirectUriManagementService) {
		return redirectUriManagementService;
	}

	/**
	 * Registers the {@link ManageUserUseCase} bean.
	 *
	 * @param userRepository               the user repository
	 * @param passwordEncoder              the password encoder
	 * @param sessionRegistryProvider      session registry provider
	 * @param tokenRevocationPortProvider  token revocation provider
	 * @param userMfaRepositoryProvider    user MFA provider
	 * @param currentActorProvider         current actor provider
	 * @param eventPublisherProvider       event publisher provider
	 * @param passwordValidatorProvider    password validator provider
	 * @return user account service
	 */
	@Bean
	@ConditionalOnMissingBean
	public UserCredentialService userCredentialService(
			PasswordEncoderPort passwordEncoder,
			ObjectProvider<PasswordValidator> passwordValidatorProvider) {
		return new UserCredentialService(passwordEncoder, passwordValidatorProvider.getIfAvailable());
	}

	@Bean
	@ConditionalOnMissingBean
	public UserSessionRevocationService userSessionRevocationService(
			ObjectProvider<SessionRegistryPort> sessionRegistryProvider,
			ObjectProvider<TokenRevocationPort> tokenRevocationPortProvider) {
		return new UserSessionRevocationService(
				sessionRegistryProvider.getIfAvailable(),
				tokenRevocationPortProvider.getIfAvailable());
	}

	/**
	 * Registers the {@link UserVisibilityPolicy} bean used by user-facing services.
	 *
	 * @param scopedAccessGuardProvider provider for the scope guard
	 * @param currentActorProvider      provider for the current actor
	 * @return user visibility policy
	 */
	@Bean
	@ConditionalOnMissingBean
	public UserVisibilityPolicy userVisibilityPolicy(
			ObjectProvider<ScopedAccessGuard> scopedAccessGuardProvider,
			ObjectProvider<CurrentActorProvider> currentActorProvider) {
		return new UserVisibilityPolicy(
				scopedAccessGuardProvider.getIfAvailable(),
				currentActorProvider.getIfAvailable());
	}

	/**
	 * Registers the {@link ScopedUserCreationService} bean.
	 *
	 * @param userAccountService         the user account service
	 * @param manageResourceScopeUseCase the resource scope use case
	 * @param scopeNodeRepository        the scope node repository
	 * @param userVisibilityPolicy       the user visibility policy
	 * @param currentActorProvider       provider for the current actor
	 * @return scoped user creation service
	 */
	@Bean
	@ConditionalOnMissingBean
	public ScopedUserCreationService scopedUserCreationService(
			UserAccountService userAccountService,
			ObjectProvider<ManageResourceScopeUseCase> manageResourceScopeUseCaseProvider,
			ObjectProvider<ScopeNodeRepository> scopeNodeRepositoryProvider,
			UserVisibilityPolicy userVisibilityPolicy,
			ObjectProvider<CurrentActorProvider> currentActorProvider) {
		return new ScopedUserCreationService(
				userAccountService,
				manageResourceScopeUseCaseProvider.getIfAvailable(),
				scopeNodeRepositoryProvider.getIfAvailable(),
				userVisibilityPolicy,
				currentActorProvider.getIfAvailable());
	}

	@Bean
	@ConditionalOnMissingBean
	public UserAccountService userAccountService(
			UserRepository userRepository,
			UserCredentialService credentialService,
			UserSessionRevocationService sessionRevocationService,
			ObjectProvider<UserMfaRepository> userMfaRepositoryProvider,
			ObjectProvider<CurrentActorProvider> currentActorProvider,
			ObjectProvider<EventPublisherPort> eventPublisherProvider,
			ObjectProvider<ScopedAccessGuard> scopedAccessGuardProvider) {
		return new UserAccountService(
				userRepository,
				credentialService,
				sessionRevocationService,
				userMfaRepositoryProvider.getIfAvailable(),
				currentActorProvider.getIfAvailable(),
				eventPublisherProvider.getIfAvailable(),
				scopedAccessGuardProvider.getIfAvailable());
	}

	@Bean
	@ConditionalOnMissingBean
	public UserRoleAssignmentService userRoleAssignmentService(
			UserRepository userRepository,
			RoleRepository roleRepository,
			UserRoleAssignmentRepository userRoleAssignmentRepository,
			ObjectProvider<CurrentActorProvider> currentActorProvider,
			ObjectProvider<EventPublisherPort> eventPublisherProvider,
			UserVisibilityPolicy userVisibilityPolicy) {
		return new UserRoleAssignmentService(
				userRepository,
				roleRepository,
				userRoleAssignmentRepository,
				currentActorProvider.getIfAvailable(),
				eventPublisherProvider.getIfAvailable(),
				userVisibilityPolicy);
	}

	@Bean
	@ConditionalOnMissingBean
	public UserGroupMembershipService userGroupMembershipService(
			UserRepository userRepository,
			GroupRepository groupRepository,
			UserGroupMembershipRepository userGroupMembershipRepository,
			ObjectProvider<CurrentActorProvider> currentActorProvider) {
		return new UserGroupMembershipService(
				userRepository,
				groupRepository,
				userGroupMembershipRepository,
				currentActorProvider.getIfAvailable());
	}

	@Bean
	@ConditionalOnMissingBean
	public ManageUserUseCase manageUserUseCase(
			UserAccountService userAccountService,
			UserRoleAssignmentService userRoleAssignmentService,
			UserGroupMembershipService userGroupMembershipService,
			ObjectProvider<ScopedUserCreationService> scopedUserCreationServiceProvider,
			ObjectProvider<RelationTupleRepository> relationTupleRepositoryProvider) {
		return new UserManagementService(
				userAccountService,
				userRoleAssignmentService,
				userGroupMembershipService,
				scopedUserCreationServiceProvider.getIfAvailable(),
				relationTupleRepositoryProvider.getIfAvailable());
	}

	/**
	 * Registers the {@link SessionManagementService} implementing session and lockout management use cases.
	 */
	@Bean
	@ConditionalOnMissingBean
	public SessionManagementService sessionManagementService(
			UserRepository userRepository,
			ObjectProvider<SessionRegistryPort> sessionRegistryProvider,
			ObjectProvider<TokenRevocationPort> tokenRevocationPortProvider,
			ObjectProvider<LoginAttemptTrackerPort> loginAttemptTrackerProvider,
			ObjectProvider<EventPublisherPort> eventPublisherProvider) {
		return new SessionManagementService(
				userRepository,
				sessionRegistryProvider.getIfAvailable(),
				tokenRevocationPortProvider.getIfAvailable(),
				loginAttemptTrackerProvider.getIfAvailable(),
				eventPublisherProvider.getIfAvailable());
	}


	/**
	 * Registers the {@link ManageRoleUseCase} bean.
	 *
	 * @param roleRepository the role repository
	 * @return role management service
	 */
	@Bean
	@ConditionalOnMissingBean
	public ManageRoleUseCase manageRoleUseCase(
			RoleRepository roleRepository,
			ObjectProvider<CurrentActorProvider> currentActorProvider,
			ObjectProvider<EventPublisherPort> eventPublisherProvider) {
		return new RoleManagementService(roleRepository, currentActorProvider.getIfAvailable(), eventPublisherProvider.getIfAvailable());
	}

	/**
	 * Registers the {@link ManagePermissionUseCase} bean.
	 *
	 * @param permissionRepository the permission repository
	 * @param currentActorProvider provider for current actor security context
	 * @param eventPublisherProvider provider for domain event publisher
	 * @return permission management service
	 */
	@Bean
	@ConditionalOnMissingBean
	public ManagePermissionUseCase managePermissionUseCase(
			PermissionRepository permissionRepository,
			ObjectProvider<CurrentActorProvider> currentActorProvider,
			ObjectProvider<EventPublisherPort> eventPublisherProvider) {
		return new PermissionManagementService(
				permissionRepository,
				currentActorProvider.getIfAvailable(),
				eventPublisherProvider.getIfAvailable());
	}

	/**
	 * Registers the {@link ManageGroupUseCase} bean.
	 *
	 * @param groupRepository              the group repository
	 * @param groupRoleAssignmentRepository the group role assignment repository
	 * @param userGroupMembershipRepository the user group membership repository
	 * @param roleRepository               the role repository
	 * @param userRepository               the user repository
	 * @param currentActorProvider         provider for current actor security context
	 * @return group management service
	 */
	@Bean
	@ConditionalOnMissingBean
	public GroupLifecycleService groupLifecycleService(
			GroupRepository groupRepository,
			ObjectProvider<CurrentActorProvider> currentActorProvider,
			ObjectProvider<EventPublisherPort> eventPublisherProvider) {
		return new GroupLifecycleService(
				groupRepository,
				currentActorProvider.getIfAvailable(),
				eventPublisherProvider.getIfAvailable());
	}

	@Bean
	@ConditionalOnMissingBean
	public GroupRoleAssignmentService groupRoleAssignmentService(
			GroupRepository groupRepository,
			RoleRepository roleRepository,
			GroupRoleAssignmentRepository groupRoleAssignmentRepository,
			ObjectProvider<CurrentActorProvider> currentActorProvider,
			ObjectProvider<EventPublisherPort> eventPublisherProvider) {
		return new GroupRoleAssignmentService(
				groupRepository,
				roleRepository,
				groupRoleAssignmentRepository,
				currentActorProvider.getIfAvailable(),
				eventPublisherProvider.getIfAvailable());
	}

	@Bean
	@ConditionalOnMissingBean
	public ManageGroupUseCase manageGroupUseCase(
			GroupLifecycleService groupLifecycleService,
			GroupRoleAssignmentService groupRoleAssignmentService,
			UserGroupMembershipService userGroupMembershipService) {
		return new GroupManagementService(groupLifecycleService, groupRoleAssignmentService, userGroupMembershipService);
	}

	/**
	 * Auto-configuration for entity management REST controllers, enabled by default
	 * and toggleable via {@code ed-iam.management.endpoints.enabled=false}.
	 *
	 * @author edmaputra
	 * @since 0.0.1
	 */
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnProperty(name = "ed-iam.management.endpoints.enabled", havingValue = "true", matchIfMissing = true)
	@Import({UserController.class, RoleController.class, GroupController.class, ScopeController.class, PasswordPolicyController.class, RedirectUriController.class, PermissionController.class})
	public static class ManagementEndpointsConfiguration {
	}
}
