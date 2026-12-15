package io.github.edmaputra.iam.application.service;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;

import io.github.edmaputra.iam.domain.repository.RelationTupleRepository;
import io.github.edmaputra.iam.domain.scoping.AuthorizationModel;
import io.github.edmaputra.iam.domain.scoping.CheckRequest;
import io.github.edmaputra.iam.domain.scoping.ListObjectsRequest;
import io.github.edmaputra.iam.domain.scoping.Relation;
import io.github.edmaputra.iam.domain.scoping.RelationTuple;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;

/**
 * Built-in {@link AuthorizationModel} implementing the library's scope behavior.
 *
 * <p>A check succeeds when the resource has a {@code scope} tuple whose scope node is covered by the
 * actor's boundary. The model does not traverse usersets; that is reserved for a future graph model.</p>
 *
 * @author edmaputra
 * @since 0.15.0
 */
@RequiredArgsConstructor
public class ScopeAuthorizationModel implements AuthorizationModel {

	private final RelationTupleRepository relationTupleRepository;

	@Override
	public boolean check(CheckRequest request) {
		Objects.requireNonNull(request, "CheckRequest must not be null.");

		ScopeBoundary boundary = request.boundary();
		if (boundary == null || boundary.isEmpty()) {
			return false;
		}
		if (boundary.unrestricted()) {
			return true;
		}
		if (!Relation.SCOPE.equals(request.relation())) {
			return false;
		}

		List<RelationTuple> tuples = relationTupleRepository.findOutbound(
				request.tenantId(),
				request.resource(),
				Relation.SCOPE);

		return tuples.stream().anyMatch(tuple ->
				ScopedResourceTypes.SCOPE_NODE.equals(tuple.getSubject().type())
						&& boundary.coversScopeNode(tuple.getSubject().id()));
	}

	@Override
	public Set<UUID> listObjects(ListObjectsRequest request) {
		Objects.requireNonNull(request, "ListObjectsRequest must not be null.");

		ScopeBoundary boundary = request.boundary();
		if (boundary == null || boundary.isEmpty()) {
			return Set.of();
		}
		if (!Relation.SCOPE.equals(request.relation())) {
			return Set.of();
		}

		return relationTupleRepository
				.findAllByResourceType(request.tenantId(), request.resourceType(), Relation.SCOPE)
				.stream()
				.filter(tuple -> ScopedResourceTypes.SCOPE_NODE.equals(tuple.getSubject().type()))
				.filter(tuple -> boundary.unrestricted() || boundary.coversScopeNode(tuple.getSubject().id()))
				.map(tuple -> tuple.getResource().id())
				.collect(Collectors.toUnmodifiableSet());
	}
}
