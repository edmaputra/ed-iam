package io.github.edmaputra.iam.application.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.transaction.annotation.Transactional;

import io.github.edmaputra.iam.application.port.in.ManageResourceScopeUseCase;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.AssignResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeAllResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeResourceScopeCommand;
import io.github.edmaputra.iam.application.port.out.EventPublisherPort;
import io.github.edmaputra.iam.domain.context.OperationContext;
import io.github.edmaputra.iam.domain.event.IamEvent;
import io.github.edmaputra.iam.domain.event.IamEventTypes;
import io.github.edmaputra.iam.domain.exception.AccessDeniedException;
import io.github.edmaputra.iam.domain.exception.ScopeNodeNotFoundException;
import io.github.edmaputra.iam.domain.model.ScopeNode;
import io.github.edmaputra.iam.domain.model.ScopeNodeId;
import io.github.edmaputra.iam.domain.repository.RelationTupleRepository;
import io.github.edmaputra.iam.domain.repository.ScopeNodeRepository;
import io.github.edmaputra.iam.domain.scoping.Relation;
import io.github.edmaputra.iam.domain.scoping.RelationTuple;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ResourceType;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.security.CurrentActorProvider;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

/**
 * Application service implementing {@link ManageResourceScopeUseCase}.
 * Validates tenant ownership of scope nodes, writes idempotent scope tuples, and publishes audit events.
 *
 * @author edmaputra
 * @since 0.15.0
 */
public class ResourceScopeService implements ManageResourceScopeUseCase {

	private final RelationTupleRepository relationTupleRepository;
	private final ScopeNodeRepository scopeNodeRepository;
	private final EventPublisherPort eventPublisher;
	private final CurrentActorProvider currentActorProvider;

	public ResourceScopeService(
			RelationTupleRepository relationTupleRepository,
			ScopeNodeRepository scopeNodeRepository,
			EventPublisherPort eventPublisher,
			CurrentActorProvider currentActorProvider) {
		this.relationTupleRepository = Objects.requireNonNull(relationTupleRepository, "RelationTupleRepository must not be null.");
		this.scopeNodeRepository = Objects.requireNonNull(scopeNodeRepository, "ScopeNodeRepository must not be null.");
		this.eventPublisher = Objects.requireNonNull(eventPublisher, "EventPublisherPort must not be null.");
		this.currentActorProvider = currentActorProvider;
	}

	public ResourceScopeService(
			RelationTupleRepository relationTupleRepository,
			ScopeNodeRepository scopeNodeRepository,
			EventPublisherPort eventPublisher) {
		this(relationTupleRepository, scopeNodeRepository, eventPublisher, null);
	}

	@Override
	@Transactional
	public List<RelationTuple> assignScopes(AssignResourceScopesCommand command, OperationContext context) {
		Objects.requireNonNull(command, "Command must not be null.");
		checkTenantAccess(command.tenantId());

		ResourceRef resource = ResourceRef.of(command.resourceType(), command.resourceId());

		for (ScopeNodeId scopeNodeId : command.scopeNodeIds()) {
			ScopeNode node = scopeNodeRepository.findById(scopeNodeId)
					.filter(found -> found.getTenantId().equals(command.tenantId()))
					.orElseThrow(() -> new ScopeNodeNotFoundException(scopeNodeId));

			SubjectRef subject = SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, node.getId().value());
			if (relationTupleRepository.exists(command.tenantId(), resource, Relation.SCOPE, subject)) {
				continue;
			}

			relationTupleRepository.write(
					RelationTuple.of(command.tenantId(), resource, Relation.SCOPE, subject, command.createdBy()));
			publishEvent(IamEventTypes.RESOURCE_SCOPE_ASSIGNED, command.tenantId(), command.resourceId(),
					Map.of(
							"resourceType", command.resourceType().value(),
							"scopeNodeId", node.getId().value().toString()),
					context);
		}

		return getScopes(command.tenantId(), command.resourceType(), command.resourceId());
	}

	@Override
	@Transactional
	public void revokeScope(RevokeResourceScopeCommand command, OperationContext context) {
		Objects.requireNonNull(command, "Command must not be null.");
		checkTenantAccess(command.tenantId());

		ResourceRef resource = ResourceRef.of(command.resourceType(), command.resourceId());
		SubjectRef subject = SubjectRef.of(ScopedResourceTypes.SCOPE_NODE, command.scopeNodeId().value());

		boolean removed = relationTupleRepository.delete(command.tenantId(), resource, Relation.SCOPE, subject);
		if (removed) {
			publishEvent(IamEventTypes.RESOURCE_SCOPE_REVOKED, command.tenantId(), command.resourceId(),
					Map.of(
							"resourceType", command.resourceType().value(),
							"scopeNodeId", command.scopeNodeId().value().toString()),
					context);
		}
	}

	@Override
	@Transactional
	public void revokeAllScopes(RevokeAllResourceScopesCommand command, OperationContext context) {
		Objects.requireNonNull(command, "Command must not be null.");
		checkTenantAccess(command.tenantId());

		ResourceRef resource = ResourceRef.of(command.resourceType(), command.resourceId());
		relationTupleRepository.deleteByResource(command.tenantId(), resource);

		publishEvent(IamEventTypes.RESOURCE_SCOPE_REVOKED, command.tenantId(), command.resourceId(),
				Map.of("resourceType", command.resourceType().value(), "all", true),
				context);
	}

	@Override
	@Transactional(readOnly = true)
	public List<RelationTuple> getScopes(TenantId tenantId, ResourceType resourceType, UUID resourceId) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(resourceType, "ResourceType must not be null.");
		Objects.requireNonNull(resourceId, "ResourceId must not be null.");
		return relationTupleRepository.findOutbound(
				tenantId, ResourceRef.of(resourceType, resourceId), Relation.SCOPE);
	}

	@Override
	@Transactional(readOnly = true)
	public Set<UUID> findResourceIdsInScope(TenantId tenantId, ResourceType resourceType, ScopeBoundary boundary) {
		Objects.requireNonNull(tenantId, "TenantId must not be null.");
		Objects.requireNonNull(resourceType, "ResourceType must not be null.");
		if (boundary == null || boundary.isEmpty()) {
			return Set.of();
		}

		List<RelationTuple> tuples = new ArrayList<>(
				relationTupleRepository.findAllByResourceType(tenantId, resourceType, Relation.SCOPE));

		return tuples.stream()
				.filter(tuple -> ScopedResourceTypes.SCOPE_NODE.equals(tuple.getSubject().type()))
				.filter(tuple -> boundary.unrestricted() || boundary.coversScopeNode(tuple.getSubject().id()))
				.map(tuple -> tuple.getResource().id())
				.collect(Collectors.toUnmodifiableSet());
	}

	private void checkTenantAccess(TenantId targetTenantId) {
		if (targetTenantId == null || currentActorProvider == null) {
			return;
		}
		currentActorProvider.currentActor().ifPresent(actor -> {
			if (!actor.isPlatformSuperAdmin()) {
				if (actor.tenantId() == null || !actor.tenantId().equals(targetTenantId.value())) {
					throw new AccessDeniedException("Access denied: operation not permitted for a different tenant.");
				}
			}
		});
	}

	private void publishEvent(
			String eventType,
			TenantId tenantId,
			UUID resourceId,
			Map<String, Object> payload,
			OperationContext context) {
		IamEvent event = IamEvent.of(
				eventType,
				tenantId.value(),
				resourceId,
				"RESOURCE_SCOPE",
				payload,
				context);
		eventPublisher.publish(event);
	}
}
