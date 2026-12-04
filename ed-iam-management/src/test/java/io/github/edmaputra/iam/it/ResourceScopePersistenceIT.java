package io.github.edmaputra.iam.it;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.edmaputra.iam.application.port.in.CreateScopeNodeCommand;
import io.github.edmaputra.iam.application.port.in.DeleteScopeNodeCommand;
import io.github.edmaputra.iam.application.port.in.ManageResourceScopeUseCase;
import io.github.edmaputra.iam.application.port.in.ManageScopeUseCase;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.AssignResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeAllResourceScopesCommand;
import io.github.edmaputra.iam.application.port.in.ResourceScopeCommands.RevokeResourceScopeCommand;
import io.github.edmaputra.iam.application.service.ScopedAccessGuard;
import io.github.edmaputra.iam.domain.context.OperationContext;
import io.github.edmaputra.iam.domain.exception.ScopeNodeNotFoundException;
import io.github.edmaputra.iam.domain.model.ScopeNode;
import io.github.edmaputra.iam.domain.scoping.RelationTuple;
import io.github.edmaputra.iam.domain.scoping.ResourceRef;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;
import io.github.edmaputra.iam.domain.scoping.ScopedResourceTypes;
import io.github.edmaputra.iam.domain.scoping.SubjectRef;
import io.github.edmaputra.iam.domain.tenancy.TenantId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration test covering relation tuple persistence, scope assignment, and node deletion cleanup.
 *
 * @author edmaputra
 * @since 0.15.0
 */
class ResourceScopePersistenceIT extends AbstractIntegrationTest {

	@Autowired
	private ManageResourceScopeUseCase manageResourceScopeUseCase;

	@Autowired
	private ManageScopeUseCase manageScopeUseCase;

	@Autowired
	private ScopedAccessGuard scopedAccessGuard;

	@Autowired
	private io.github.edmaputra.iam.domain.scoping.AuthorizationModel scopeAuthorizationModel;

	@Test
	@DisplayName("Should persist multiple scope tuples for one resource")
	void shouldAssignMultipleScopes() {
		TenantId tenantId = TenantId.generate();
		ScopeNode wardA = createScope(tenantId, "WARD-A");
		ScopeNode wardB = createScope(tenantId, "WARD-B");
		UUID resourceId = UUID.randomUUID();

		List<RelationTuple> assigned = manageResourceScopeUseCase.assignScopes(
				new AssignResourceScopesCommand(
						tenantId,
						ScopedResourceTypes.USER,
						resourceId,
						List.of(wardA.getId(), wardB.getId()),
						"actor-1"),
				OperationContext.system(tenantId));

		assertThat(assigned).hasSize(2);
		assertThat(assigned)
				.extracting(tuple -> tuple.getSubject().id())
				.containsExactlyInAnyOrder(wardA.getId().value(), wardB.getId().value());

		List<RelationTuple> reloaded = manageResourceScopeUseCase.getScopes(
				tenantId, ScopedResourceTypes.USER, resourceId);
		assertThat(reloaded).hasSize(2);
		assertThat(reloaded)
				.allSatisfy(tuple -> assertThat(tuple.getSubject().type())
						.isEqualTo(ScopedResourceTypes.SCOPE_NODE));
	}

	@Test
	@DisplayName("Should keep assignment idempotent across repeated writes")
	void shouldKeepAssignmentIdempotent() {
		TenantId tenantId = TenantId.generate();
		ScopeNode ward = createScope(tenantId, "WARD-IDEMPOTENT");
		UUID resourceId = UUID.randomUUID();
		AssignResourceScopesCommand command = new AssignResourceScopesCommand(
				tenantId,
				ScopedResourceTypes.USER,
				resourceId,
				List.of(ward.getId()),
				"actor-1");

		manageResourceScopeUseCase.assignScopes(command, OperationContext.system(tenantId));
		List<RelationTuple> second = manageResourceScopeUseCase.assignScopes(
				command, OperationContext.system(tenantId));

		assertThat(second).hasSize(1);
		assertThat(manageResourceScopeUseCase.getScopes(tenantId, ScopedResourceTypes.USER, resourceId))
				.hasSize(1);
	}

	@Test
	@DisplayName("Should reject a scope node owned by another tenant")
	void shouldRejectForeignScopeNode() {
		TenantId tenantId = TenantId.generate();
		ScopeNode foreign = createScope(TenantId.generate(), "FOREIGN");

		assertThatThrownBy(() -> manageResourceScopeUseCase.assignScopes(
				new AssignResourceScopesCommand(
						tenantId,
						ScopedResourceTypes.USER,
						UUID.randomUUID(),
						List.of(foreign.getId()),
						"actor-1"),
				OperationContext.system(tenantId)))
				.isInstanceOf(ScopeNodeNotFoundException.class);
	}

	@Test
	@DisplayName("Should filter visible resources and allow guarded reads by boundary")
	void shouldFilterByBoundary() {
		TenantId tenantId = TenantId.generate();
		ScopeNode visibleScope = createScope(tenantId, "VISIBLE");
		ScopeNode hiddenScope = createScope(tenantId, "HIDDEN");
		UUID visibleResource = UUID.randomUUID();
		UUID hiddenResource = UUID.randomUUID();

		manageResourceScopeUseCase.assignScopes(
				new AssignResourceScopesCommand(
						tenantId, ScopedResourceTypes.USER, visibleResource,
						List.of(visibleScope.getId()), "actor-1"),
				OperationContext.system(tenantId));
		manageResourceScopeUseCase.assignScopes(
				new AssignResourceScopesCommand(
						tenantId, ScopedResourceTypes.USER, hiddenResource,
						List.of(hiddenScope.getId()), "actor-1"),
				OperationContext.system(tenantId));

		ScopeBoundary boundary = ScopeBoundary.of(
				tenantId, Set.of(visibleScope.getId().value()), Set.of());

		Set<UUID> visibleResourceIds = manageResourceScopeUseCase.findResourceIdsInScope(
				tenantId, ScopedResourceTypes.USER, boundary);

		assertThat(visibleResourceIds).contains(visibleResource).doesNotContain(hiddenResource);
		assertThat(scopedAccessGuard.isReadable(
				tenantId,
				ResourceRef.of(ScopedResourceTypes.USER, visibleResource),
				SubjectRef.of(ScopedResourceTypes.USER, UUID.randomUUID()),
				boundary)).isTrue();
		assertThat(scopedAccessGuard.isReadable(
				tenantId,
				ResourceRef.of(ScopedResourceTypes.USER, hiddenResource),
				SubjectRef.of(ScopedResourceTypes.USER, UUID.randomUUID()),
				boundary)).isFalse();
	}

	@Test
	@DisplayName("Should deny every read for an empty boundary")
	void shouldFailClosedForEmptyBoundary() {
		TenantId tenantId = TenantId.generate();
		ScopeNode scope = createScope(tenantId, "EMPTY-BOUNDARY");
		UUID resourceId = UUID.randomUUID();

		manageResourceScopeUseCase.assignScopes(
				new AssignResourceScopesCommand(
						tenantId, ScopedResourceTypes.USER, resourceId,
						List.of(scope.getId()), "actor-1"),
				OperationContext.system(tenantId));

		ScopeBoundary empty = ScopeBoundary.none(tenantId);

		assertThat(manageResourceScopeUseCase.findResourceIdsInScope(
				tenantId, ScopedResourceTypes.USER, empty)).isEmpty();
		assertThat(scopedAccessGuard.isReadable(
				tenantId,
				ResourceRef.of(ScopedResourceTypes.USER, resourceId),
				SubjectRef.of(ScopedResourceTypes.USER, UUID.randomUUID()),
				empty)).isFalse();
	}

	@Test
	@DisplayName("Should remove every tuple for a resource on revoke-all")
	void shouldRevokeAllTuples() {
		TenantId tenantId = TenantId.generate();
		ScopeNode wardA = createScope(tenantId, "REVOKE-A");
		ScopeNode wardB = createScope(tenantId, "REVOKE-B");
		UUID resourceId = UUID.randomUUID();

		manageResourceScopeUseCase.assignScopes(
				new AssignResourceScopesCommand(
						tenantId, ScopedResourceTypes.USER, resourceId,
						List.of(wardA.getId(), wardB.getId()), "actor-1"),
				OperationContext.system(tenantId));

		manageResourceScopeUseCase.revokeAllScopes(
				new RevokeAllResourceScopesCommand(tenantId, ScopedResourceTypes.USER, resourceId),
				OperationContext.system(tenantId));

		assertThat(manageResourceScopeUseCase.getScopes(tenantId, ScopedResourceTypes.USER, resourceId))
				.isEmpty();
	}

	@Test
	@DisplayName("Should remove one tuple per revoke and ignore a missing revoke")
	void shouldRevokeOneTuple() {
		TenantId tenantId = TenantId.generate();
		ScopeNode wardA = createScope(tenantId, "REVOKE-ONE-A");
		ScopeNode wardB = createScope(tenantId, "REVOKE-ONE-B");
		UUID resourceId = UUID.randomUUID();

		manageResourceScopeUseCase.assignScopes(
				new AssignResourceScopesCommand(
						tenantId, ScopedResourceTypes.USER, resourceId,
						List.of(wardA.getId(), wardB.getId()), "actor-1"),
				OperationContext.system(tenantId));

		manageResourceScopeUseCase.revokeScope(
				new RevokeResourceScopeCommand(
						tenantId, ScopedResourceTypes.USER, resourceId, wardA.getId()),
				OperationContext.system(tenantId));
		manageResourceScopeUseCase.revokeScope(
				new RevokeResourceScopeCommand(
						tenantId, ScopedResourceTypes.USER, resourceId, wardA.getId()),
				OperationContext.system(tenantId));

		List<RelationTuple> remaining = manageResourceScopeUseCase.getScopes(
				tenantId, ScopedResourceTypes.USER, resourceId);
		assertThat(remaining).hasSize(1);
		assertThat(remaining.getFirst().getSubject().id()).isEqualTo(wardB.getId().value());
	}

	@Test
	@DisplayName("Should delete dependent tuples when a scope node is deleted")
	void shouldDeleteTuplesOnScopeNodeDeletion() {
		TenantId tenantId = TenantId.generate();
		ScopeNode scope = createScope(tenantId, "DELETE-CLEANUP");
		UUID resourceId = UUID.randomUUID();

		manageResourceScopeUseCase.assignScopes(
				new AssignResourceScopesCommand(
						tenantId, ScopedResourceTypes.USER, resourceId,
						List.of(scope.getId()), "actor-1"),
				OperationContext.system(tenantId));
		assertThat(manageResourceScopeUseCase.getScopes(tenantId, ScopedResourceTypes.USER, resourceId))
				.hasSize(1);

		manageScopeUseCase.deleteNode(
				new DeleteScopeNodeCommand(tenantId, scope.getId()),
				OperationContext.system(tenantId));

		assertThat(manageResourceScopeUseCase.getScopes(tenantId, ScopedResourceTypes.USER, resourceId))
				.isEmpty();
	}

	@Test
	@DisplayName("Should evaluate the configured authorization model")
	void shouldEvaluateAuthorizationModel() {
		TenantId tenantId = TenantId.generate();
		ScopeNode scope = createScope(tenantId, "MODEL-CHECK");
		UUID resourceId = UUID.randomUUID();

		manageResourceScopeUseCase.assignScopes(
				new AssignResourceScopesCommand(
						tenantId, ScopedResourceTypes.USER, resourceId,
						List.of(scope.getId()), "actor-1"),
				OperationContext.system(tenantId));

		assertThat(scopeAuthorizationModel.listObjects(
				new io.github.edmaputra.iam.domain.scoping.ListObjectsRequest(
						tenantId,
						ScopedResourceTypes.USER,
						io.github.edmaputra.iam.domain.scoping.Relation.SCOPE,
						SubjectRef.of(ScopedResourceTypes.USER, UUID.randomUUID()),
						ScopeBoundary.of(tenantId, Set.of(scope.getId().value()), Set.of()))))
				.contains(resourceId);
	}

	@Test
	@DisplayName("Should assign scope tuples on bounded user creation and clean them up on delete")
	void shouldScopeUserOnCreationAndCleanUpOnDelete() {
		TenantId tenantId = TenantId.generate();
		ScopeNode wardA = createScope(tenantId, "CREATE-WARD-A");
		ScopeNode wardB = createScope(tenantId, "CREATE-WARD-B");
		String token = createBoundedActorToken(
				"bounded-admin@corp.com",
				tenantId.value(),
				Set.of("iam:user:create", "iam:user:read", "iam:user:delete"),
				Set.of(wardA.getId().value(), wardB.getId().value()),
				Set.of(wardA.getPath(), wardB.getPath()));

		String email = "bounded-" + UUID.randomUUID() + "@corp.com";

		// A multi-node boundary cannot default to a single scope.
		webTestClient.post()
				.uri("/api/v1/users")
				.header("Authorization", "Bearer " + token)
				.header("X-Tenant-ID", tenantId.value().toString())
				.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
				.bodyValue("""
						{"email": "%s", "password": "Password123!", "fullName": "Bounded User"}
						""".formatted(email))
				.exchange()
				.expectStatus().isBadRequest();

		byte[] body = webTestClient.post()
				.uri("/api/v1/users")
				.header("Authorization", "Bearer " + token)
				.header("X-Tenant-ID", tenantId.value().toString())
				.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
				.bodyValue("""
						{"email": "%s", "password": "Password123!", "fullName": "Bounded User",
						 "scopeNodeIds": ["%s"]}
						""".formatted(email, wardA.getId().value()))
				.exchange()
				.expectStatus().isCreated()
				.expectBody()
				.returnResult()
				.getResponseBody();
		UUID userId = UUID.fromString(com.jayway.jsonpath.JsonPath.read(new String(body), "$.id"));

		assertThat(manageResourceScopeUseCase.getScopes(tenantId, ScopedResourceTypes.USER, userId))
				.hasSize(1)
				.allSatisfy(tuple -> assertThat(tuple.getSubject().id()).isEqualTo(wardA.getId().value()));

		webTestClient.get()
				.uri("/api/v1/users/{id}", userId)
				.header("Authorization", "Bearer " + token)
				.header("X-Tenant-ID", tenantId.value().toString())
				.exchange()
				.expectStatus().isOk();

		webTestClient.delete()
				.uri("/api/v1/users/{id}", userId)
				.header("Authorization", "Bearer " + token)
				.header("X-Tenant-ID", tenantId.value().toString())
				.exchange()
				.expectStatus().isNoContent();

		assertThat(manageResourceScopeUseCase.getScopes(tenantId, ScopedResourceTypes.USER, userId)).isEmpty();
	}

	private ScopeNode createScope(TenantId tenantId, String code) {
		return manageScopeUseCase.createScopeNode(
				CreateScopeNodeCommand.root(tenantId, code, code),
				OperationContext.system(tenantId));
	}
}
