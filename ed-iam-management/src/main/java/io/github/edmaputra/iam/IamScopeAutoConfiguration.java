package io.github.edmaputra.iam;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;

import io.github.edmaputra.iam.adapter.persistence.adapter.RelationTupleRepositoryAdapter;
import io.github.edmaputra.iam.adapter.persistence.adapter.ScopeNodeRepositoryAdapter;
import io.github.edmaputra.iam.adapter.persistence.repository.RelationTupleJpaRepository;
import io.github.edmaputra.iam.adapter.persistence.repository.ScopeNodeJpaRepository;
import io.github.edmaputra.iam.application.port.in.ManageResourceScopeUseCase;
import io.github.edmaputra.iam.application.port.in.ManageScopeUseCase;
import io.github.edmaputra.iam.application.port.out.EventPublisherPort;
import io.github.edmaputra.iam.application.service.ResourceScopeService;
import io.github.edmaputra.iam.application.service.ScopeAuthorizationModel;
import io.github.edmaputra.iam.application.service.ScopeHierarchyService;
import io.github.edmaputra.iam.application.service.ScopeSubtreeResolver;
import io.github.edmaputra.iam.application.service.ScopedAccessGuard;
import io.github.edmaputra.iam.domain.repository.RelationTupleRepository;
import io.github.edmaputra.iam.domain.repository.ScopeNodeRepository;
import io.github.edmaputra.iam.domain.scoping.AuthorizationModel;
import io.github.edmaputra.iam.domain.security.CurrentActorProvider;

/**
 * Spring Boot auto-configuration for IAM hierarchical scope tree persistence and services.
 *
 * @author edmaputra
 * @since 0.0.1
 */
@AutoConfiguration
@ConditionalOnProperty(name = "ed-iam.scope.enabled", havingValue = "true", matchIfMissing = true)
public class IamScopeAutoConfiguration {

	/**
	 * Registers the {@link ScopeNodeRepository} bean.
	 *
	 * @param repository the Spring Data JPA repository
	 * @return scope node repository adapter
	 */
	@Bean
	@ConditionalOnMissingBean
	public ScopeNodeRepository scopeNodeRepository(ScopeNodeJpaRepository repository) {
		return new ScopeNodeRepositoryAdapter(repository);
	}

	/**
	 * Registers the default {@link EventPublisherPort} bridging domain events to Spring's {@link ApplicationEventPublisher}.
	 *
	 * @param applicationEventPublisher the Spring application event publisher
	 * @return event publisher port adapter
	 */
	@Bean
	@ConditionalOnMissingBean
	public EventPublisherPort iamEventPublisher(ApplicationEventPublisher applicationEventPublisher) {
		return applicationEventPublisher::publishEvent;
	}

	/**
	 * Registers the {@link ManageScopeUseCase} bean.
	 *
	 * @param scopeNodeRepository   the scope node repository
	 * @param relationTupleRepository the relation tuple repository used for cleanup
	 * @param eventPublisher        the domain event publisher port
	 * @param currentActorProvider  provider for current actor security context
	 * @return scope hierarchy management service
	 */
	@Bean
	@ConditionalOnMissingBean
	public ManageScopeUseCase manageScopeUseCase(
			ScopeNodeRepository scopeNodeRepository,
			RelationTupleRepository relationTupleRepository,
			EventPublisherPort eventPublisher,
			ObjectProvider<CurrentActorProvider> currentActorProvider) {
		return new ScopeHierarchyService(
				scopeNodeRepository,
				eventPublisher,
				currentActorProvider.getIfAvailable(),
				relationTupleRepository);
	}

	/**
	 * Registers the {@link ScopeSubtreeResolver} bean.
	 *
	 * @param scopeNodeRepository the scope node repository
	 * @return scope subtree resolver engine
	 */
	@Bean
	@ConditionalOnMissingBean
	public ScopeSubtreeResolver scopeSubtreeResolver(ScopeNodeRepository scopeNodeRepository) {
		return new ScopeSubtreeResolver(scopeNodeRepository);
	}

	/**
	 * Registers the {@link RelationTupleRepository} bean.
	 *
	 * @param repository the Spring Data JPA repository
	 * @return relation tuple repository adapter
	 */
	@Bean
	@ConditionalOnMissingBean
	public RelationTupleRepository relationTupleRepository(RelationTupleJpaRepository repository) {
		return new RelationTupleRepositoryAdapter(repository);
	}

	/**
	 * Registers the {@link ManageResourceScopeUseCase} bean.
	 *
	 * @param relationTupleRepository the relation tuple repository
	 * @param scopeNodeRepository     the scope node repository
	 * @param eventPublisher          the domain event publisher port
	 * @param currentActorProvider    provider for current actor security context
	 * @return resource scope management service
	 */
	@Bean
	@ConditionalOnMissingBean
	public ManageResourceScopeUseCase manageResourceScopeUseCase(
			RelationTupleRepository relationTupleRepository,
			ScopeNodeRepository scopeNodeRepository,
			EventPublisherPort eventPublisher,
			ObjectProvider<CurrentActorProvider> currentActorProvider) {
		return new ResourceScopeService(
				relationTupleRepository,
				scopeNodeRepository,
				eventPublisher,
				currentActorProvider.getIfAvailable());
	}

	/**
	 * Registers the built-in {@link AuthorizationModel} bean.
	 *
	 * @param relationTupleRepository the relation tuple repository
	 * @return scope-based authorization model
	 */
	@Bean
	@ConditionalOnMissingBean
	public AuthorizationModel authorizationModel(RelationTupleRepository relationTupleRepository) {
		return new ScopeAuthorizationModel(relationTupleRepository);
	}

	/**
	 * Registers the {@link ScopedAccessGuard} bean.
	 *
	 * @param authorizationModel the configured authorization model
	 * @return scoped access guard
	 */
	@Bean
	@ConditionalOnMissingBean
	public ScopedAccessGuard scopedAccessGuard(AuthorizationModel authorizationModel) {
		return new ScopedAccessGuard(authorizationModel);
	}
}
