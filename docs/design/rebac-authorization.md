# ReBAC-Ready Resource Scoping — Design

**Status:** Implemented for Phases 1–7. Phases 1–5 (core tuples, persistence, services, guard), Phase 6 (`User` read filtering), and Phase 7 (REST endpoints) are merged. Full graph traversal, external engine adapters, and the `AuthorizationSchema` SPI remain future work.
**Owner:** edmaputra
**Target version:** 0.15.0
**Consolidates:** the former `docs/design/resource-scoping.md` draft, which this document replaces. That draft described a scope-specific `iam_resource_scope` table; the implementation stores generic relation tuples instead.
**Related components:** `ManageScopeUseCase`, `ScopeNode`, `EffectiveAccessResolver`, `CurrentActor`, `ScopeBoundary`

---

## 1. Purpose and Scope

This document specifies the design of ReBAC-ready resource scoping in `ed-iam`. It covers:

- the generic relation-tuple storage model;
- the built-in `scope` relation and its mapping onto tuples;
- the pluggable `AuthorizationModel` SPI;
- fail-closed query filtering for list endpoints;
- single-resource enforcement through `ScopedAccessGuard`;
- lifecycle, tenancy, security, performance, testing, and migration concerns.

The design deliberately stops short of a full Zanzibar-style engine. The decision rationale and the rejected alternatives are recorded in the appendices so the main body stays focused on the design itself:

- Appendix A — ReBAC levels and industry context;
- Appendix B — alternatives considered;
- Appendix C — what a full ReBAC engine would require.

## 2. Problem Statement

The library already models an organizational scope hierarchy and can determine which scopes an actor is permitted to act within. It does not, however, model which resources belong to which scope.

This produces a concrete authorization gap. Consider an administrator who has been granted the `iam:user:read` permission on scope `X1`. The endpoint `GET /api/v1/users` still returns every user in the system, because the `User` aggregate carries no scope attribute and `UserRepository.findAll` has no scope dimension. The same problem exists for single-resource endpoints: `GET /api/v1/users/{id}` performs no scope check at all.

In other words, authentication and permission checks succeed, but row-level visibility is never enforced. The result is that a scope-bounded administrator can read data outside the scope they were trusted with.

## 3. Goals and Non-Goals

### 3.1 Goals

1. Any domain resource can be associated with one or more scope nodes.
2. Any query can be filtered by the current actor's scope boundary.
3. Filtering is fail-closed: if the boundary cannot be determined, the query returns no rows.
4. The mechanism composes with the existing tenant model rather than replacing it.
5. The mechanism survives scope tree mutations, in particular the re-parenting of a subtree.
6. The storage model is generic enough that additional relations can be added later without a schema migration.

### 3.2 Non-Goals

- Implementing recursive graph traversal, schema rewrites, or consistency tokens.
- Providing a schema DSL or a policy language.
- Replacing tenant isolation. Resource scoping is an additional layer that complements tenancy.
- Requiring an external authorization service as a dependency.

## 4. Concepts and Terminology

| Term | Definition |
|---|---|
| **Relation tuple** | An authorization fact of the form `<resource>#<relation>@<subject>`. The unit of storage. |
| **Resource (object)** | The left-hand side of a tuple, identified by `ResourceRef(type, id)`. |
| **Subject** | The right-hand side of a tuple, identified by `SubjectRef(type, id, relation)`. |
| **Relation** | The named edge between a resource and a subject, for example `scope`, `owner`, or `member`. |
| **Direct subject** | A subject without a relation, for example `USER:8f3a`. |
| **Userset subject** | A subject that carries a relation, for example `GROUP:77bb#member`. Enables recursive traversal in a future graph model. |
| **Scope node** | A node in the tenant's organizational hierarchy, represented by `ScopeNode`. Each node stores a materialized path, for example `/<tenantId>/<rootId>/<childId>/`. |
| **Assignment scope** | The scope bound to a role assignment, represented by `UserRoleAssignment.scopeNodeId`. It defines what an actor is permitted to act on. |
| **Resource scope** | The scope, or scopes, that a resource row belongs to. Expressed as a `scope` relation tuple. |
| **Scope boundary** | The resolved, immutable set of scopes an actor may see. It is where the actor's assignment scope and the resource's scope meet. |
| **Bounded actor** | An actor whose visibility is restricted to an explicit set of scope nodes. |
| **Unrestricted actor** | A platform superadmin, or an actor holding at least one tenant-wide assignment. |
| **Empty boundary** | A bounded actor who has no accessible scopes. Such an actor must see nothing. |

A resource may belong to multiple scope nodes at the same time. A user, for example, may be responsible for two separate clinics. The tuple model represents this naturally as multiple `scope` tuples on the same resource.

## 5. Design Overview

### 5.1 Tuple form

A relation tuple has the form:

```
<resource_type>:<resource_id>#<relation>@<subject_type>:<subject_id>[#<subject_relation>]
```

Examples:

```
USER:8f3a#scope@SCOPE_NODE:1c2d
DOCUMENT:99aa#owner@USER:8f3a
GROUP:77bb#member@USER:8f3a
DOCUMENT:99aa#viewer@GROUP:77bb#member
```

The first two examples are direct relations. The third is a direct membership. The fourth is a userset subject, the construct that enables recursive traversal in a future graph model.

For the current release, only the first form is produced by the library. The schema and storage still accept the others.

### 5.2 Scope as the only writable relation

`scope` is the library's own built-in relation and the only relation that can be written through the public API in this release. The storage model is generic, but the public write surface and the event vocabulary stay scope-specific. This keeps the API honest about what is actually supported while leaving the storage future-proof.

### 5.3 Layering

The design follows the library's hexagonal structure. Dependencies flow `adapter -> application -> domain`.

```
adapter layer (REST / JPA)        ed-iam-management
        |
        v
application services              TupleSpecifications, ScopedAccessGuard,
        |                         ResourceScopeService, UserVisibilityPolicy
        v
ports (inbound / outbound)        ed-iam-core
        |
        v
domain (pure Java)                RelationTuple, ScopeBoundary, ResourceType
```

The domain types live in `ed-iam-core` under `io.github.edmaputra.iam.domain.scoping` and stay free of framework dependencies. The JPA specification helper, the guard, and the persistence adapter live in `ed-iam-management`.

## 6. Domain Model (`ed-iam-core`)

All types below are in `io.github.edmaputra.iam.domain.scoping`.

### 6.1 ResourceType and ScopedResourceTypes

`ResourceType` is an open value object, not an enum, so consumers can define additional types without modifying the library. It normalizes to uppercase.

```java
public record ResourceType(String value) {
    public ResourceType { /* non-null, trimmed, uppercased, non-blank */ }
    public static ResourceType of(String value);
}
```

`ScopedResourceTypes` provides the built-in constants: `USER`, `GROUP`, `ROLE`, `SESSION`, `PATIENT`, and `SCOPE_NODE`.

### 6.2 ResourceRef

```java
public record ResourceRef(ResourceType type, UUID id) {
    public static ResourceRef of(ResourceType type, UUID id);
}
```

Both components are non-null.

### 6.3 SubjectRef

```java
public record SubjectRef(ResourceType type, UUID id, String relation) {
    public static SubjectRef of(ResourceType type, UUID id);
    public static SubjectRef userset(ResourceType type, UUID id, String relation);
    public Optional<String> optionalRelation();
    public boolean isUserset();
}
```

`relation` is `null` for a direct subject. `userset(...)` rejects a blank relation.

### 6.4 Relation

`Relation` normalizes to lowercase and rejects blanks.

```java
public record Relation(String value) {
    /** Built-in relation linking a resource to its organizational scope node. */
    public static final Relation SCOPE = new Relation("scope");

    public static Relation of(String value);
}
```

`owner`, `editor`, `viewer`, `member`, and similar relations are not predefined by the library. Consumers may define them.

### 6.5 RelationTupleId

A strongly typed UUIDv7 identifier.

```java
public record RelationTupleId(UUID value) {
    public static RelationTupleId generate();
    public static RelationTupleId of(UUID value);
}
```

### 6.6 RelationTuple

```java
public class RelationTuple implements TenantOwned {
    private final RelationTupleId id;
    private final TenantId tenantId;
    private final ResourceRef resource;
    private final Relation relation;
    private final SubjectRef subject;
    private final Instant createdAt;
    private final String createdBy;

    public RelationTuple(
            RelationTupleId id,
            TenantId tenantId,
            ResourceRef resource,
            Relation relation,
            SubjectRef subject,
            Instant createdAt,
            String createdBy);

    public static RelationTuple of(
            TenantId tenantId,
            ResourceRef resource,
            Relation relation,
            SubjectRef subject,
            String createdBy);
}
```

Tuples are append-only from the domain perspective. Revocation removes the row rather than mutating it, which keeps the model compatible with a future relationship store.

### 6.7 ScopeBoundary

`ScopeBoundary` is an immutable description of what the current actor may see.

```java
public record ScopeBoundary(
        TenantId tenantId,
        boolean unrestricted,
        Set<UUID> scopeNodeIds,
        Set<String> scopePaths) {

    public static ScopeBoundary unrestricted(TenantId tenantId);
    public static ScopeBoundary of(TenantId tenantId, Set<UUID> ids, Set<String> paths);
    public static ScopeBoundary none(TenantId tenantId);
    public static ScopeBoundary from(CurrentActor actor);

    public boolean isEmpty();
    public boolean coversScopeNode(ScopeNodeId id);
    public boolean coversScopeNode(UUID id);
    public boolean coversPath(String path);
}
```

Rules:

- `from(null)` returns `none(null)`. This is the fail-closed default.
- A platform superadmin or a tenant-wide actor produces an unrestricted boundary.
- All sets are defensively copied, so the record is genuinely immutable.
- `isEmpty()` is `true` only when the boundary is not unrestricted and both the node set and the path set are empty.

### 6.8 CheckRequest and ListObjectsRequest

```java
public record CheckRequest(
        TenantId tenantId,
        ResourceRef resource,
        Relation relation,
        SubjectRef subject,
        ScopeBoundary boundary) { }

public record ListObjectsRequest(
        TenantId tenantId,
        ResourceType resourceType,
        Relation relation,
        SubjectRef subject,
        ScopeBoundary boundary) { }
```

The `boundary` component may be `null`; the authorization model treats a null boundary as fail-closed.

### 6.9 Invariants

- `tenantId`, `resource`, `relation`, and `subject` are non-null on every tuple.
- `subject.relation()` may be `null` for a direct subject.
- `ResourceType` and `Relation` are normalized at construction time.
- Domain types never import Spring, JPA, or web classes.

## 7. Persistence (`ed-iam-management`)

### 7.1 Table

Liquibase changelog: `2026120301-create-iam-relation-tuple.json`.

```sql
CREATE TABLE iam_relation_tuple (
    id                UUID PRIMARY KEY,
    tenant_id         UUID NOT NULL,
    resource_type     VARCHAR(64) NOT NULL,
    resource_id       UUID NOT NULL,
    relation          VARCHAR(64) NOT NULL,
    subject_type      VARCHAR(64) NOT NULL,
    subject_id        UUID NOT NULL,
    subject_relation  VARCHAR(64),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by        VARCHAR(255),
    CONSTRAINT uk_iam_relation_tuple
        UNIQUE (resource_type, resource_id, relation,
                subject_type, subject_id, subject_relation)
);

CREATE INDEX idx_iam_relation_tuple_forward
    ON iam_relation_tuple (tenant_id, resource_type, resource_id, relation);

CREATE INDEX idx_iam_relation_tuple_reverse
    ON iam_relation_tuple (tenant_id, subject_type, subject_id, relation);

CREATE INDEX idx_iam_relation_tuple_scope
    ON iam_relation_tuple (tenant_id, relation, subject_type, subject_id);
```

### 7.2 Schema notes

- **Null handling in the unique constraint.** PostgreSQL allows multiple nulls in a unique constraint, which would defeat uniqueness for direct subjects. The persistence adapter normalizes an absent `subject_relation` to an empty string. The domain model still uses `null`; only the adapter converts it. This keeps the constraint portable and unambiguous.
- **No foreign key to the resource.** The table is polymorphic, so a resource foreign key cannot be expressed. A foreign key to `iam_scope_node` would only apply when `subject_type = 'SCOPE_NODE'`, which is not expressible as a simple constraint. Scope cleanup therefore remains explicit.
- **Index roles.** The forward index serves resource-side reads: `check`, `findOutbound`, `findAllByResourceType` (`listObjects`), and the resource correlation in the scope predicate. The reverse index serves subject-side reads: `findInbound`. The scope index serves scope-subject lookups and scope-node cleanup (`deleteByScopeNode`).

### 7.3 JPA mapping

- `RelationTupleJpaEntity` mirrors the table using `UUID` and `String` fields and no `@ManyToOne` associations. Raw identifiers avoid lazy-loading pitfalls.
- `RelationTupleJpaRepository` extends `JpaRepository` and `JpaSpecificationExecutor`.
- `RelationTupleRepositoryAdapter` maps between the domain entity and the JPA entity, and normalizes the subject relation at the persistence boundary.

## 8. Authorization Model SPI

### 8.1 AuthorizationModel

```java
public interface AuthorizationModel {
    boolean check(CheckRequest request);
    Set<UUID> listObjects(ListObjectsRequest request);
}
```

The SPI is the seam that lets a consumer replace the built-in scope model with a richer evaluator or an external engine without reshaping the library.

### 8.2 ScopeAuthorizationModel

The built-in implementation of the current behavior:

- `check` succeeds when the resource has a `scope` tuple whose scope node is covered by the boundary.
- `check` returns `false` for any relation other than `scope`.
- `check` does not traverse usersets.
- `listObjects` is implemented as a query over `findAllByResourceType`, not a graph walk.
- A null or empty boundary yields `false` / an empty set.

### 8.3 External engine adapters

A consumer that needs full ReBAC can implement `AuthorizationModel` as an adapter to OpenFGA, SpiceDB, or another policy decision point. The interface exists so that this remains a configuration choice, not a library rewrite. The adapter is not shipped in the first release.

### 8.4 Reserved schema abstraction

A future graph evaluator will need a schema. The shape is reserved but not implemented:

```java
public interface AuthorizationSchema {
    Set<Relation> relations(ResourceType type);
    RelationRewrite rewrite(ResourceType type, Relation relation);
}
```

`RelationRewrite` would represent `this`, `union`, `intersection`, `exclusion`, `computedUserset`, and `tupleToUserset`. The first release needs none of these because `scope` is a direct relation.

## 9. Mapping Scope onto the Tuple Model

A scope assignment becomes:

```
resource_type    = <resource type>
resource_id      = <resource id>
relation         = "scope"
subject_type     = "SCOPE_NODE"
subject_id       = <scope node id>
subject_relation = null
```

The scope filter predicate is:

```sql
EXISTS (
  SELECT 1
  FROM iam_relation_tuple rt
  JOIN iam_scope_node sn ON sn.id = rt.subject_id
  WHERE rt.resource_type = :resourceType
    AND rt.resource_id   = root.id
    AND rt.relation      = 'scope'
    AND rt.subject_type  = 'SCOPE_NODE'
    AND rt.tenant_id     = :tenantId
    AND sn.tenant_id     = :tenantId
    AND ( sn.id IN :accessibleScopeNodeIds
          OR sn.path LIKE :pathPrefix || '%' ... )
)
```

This has the same query shape as the previous scope-specific design, with two additional equality predicates. Performance is unchanged because the index starts with the same leading columns and the new predicates are cheap.

## 10. Query Model — Fail-Closed Filtering

### 10.1 TupleSpecifications

The central reusable predicate lives in `io.github.edmaputra.iam.adapter.persistence.specification.TupleSpecifications`.

```java
public final class TupleSpecifications {

    public static <T> Specification<T> withinScope(
            ScopeBoundary boundary,
            ResourceType resourceType,
            String idAttribute);

    public static Specification<RelationTupleJpaEntity> relationInScope(
            TenantId tenantId,
            ResourceType resourceType,
            UUID resourceId,
            ScopeBoundary boundary);
}
```

Semantics:

- An unrestricted boundary returns `cb.conjunction()` and never touches the tuple table.
- An empty boundary, or a boundary with no tenant, returns `cb.disjunction()` and therefore matches nothing.
- A bounded boundary returns the `EXISTS` subquery shown in section 9.

`relationInScope` applies the same rules to the tuple table itself: a null or empty boundary yields `disjunction()`, an unrestricted boundary yields `conjunction()`, and a bounded boundary filters tuples whose subject is a covered scope node.

### 10.2 Enforcement points

| Path | Mechanism |
|---|---|
| Paged list | Compose `withinScope(...)` into `findAll(spec, pageable)`. The predicate also applies to the count query. |
| Single read | Load the entity, then call `ScopedAccessGuard.assertReadable(...)`. Return **404**, not 403, so existence is not revealed. |
| Update or delete | Apply the same guard used for single reads before any mutation occurs. |
| Write or assign | When the operation is scoped, validate that the target scope node lies inside the actor's boundary. |

### 10.3 Paging and counts

Because the scope predicate is part of the `Specification`, Spring Data applies it to both the content query and the count query. There is no separate count path that could leak totals.

## 11. Enforcement — ScopedAccessGuard

`ScopedAccessGuard` is retained and delegates to the configured `AuthorizationModel`.

```java
public class ScopedAccessGuard {

    public void assertReadable(
            TenantId tenantId, ResourceRef resource, SubjectRef subject, ScopeBoundary boundary);

    public boolean isReadable(
            TenantId tenantId, ResourceRef resource, SubjectRef subject, ScopeBoundary boundary);
}
```

Behavior:

- A null boundary returns `false` from `isReadable` and throws `ScopedResourceNotFoundException` from `assertReadable`.
- An empty boundary behaves the same way (fail-closed).
- An unrestricted boundary allows access.
- Otherwise the guard invokes `AuthorizationModel.check`.
- Out-of-scope single-resource reads surface as HTTP 404, not 403.

## 12. Lifecycle and Events

| Event | Action |
|---|---|
| Assign a scope | Validate that the scope node belongs to the tenant, write the tuple, publish `RESOURCE_SCOPE_ASSIGNED`. Idempotent through the unique constraint. |
| Revoke a scope | Delete the tuple and publish `RESOURCE_SCOPE_REVOKED`. A missing tuple is a no-op. |
| Revoke all scopes | Delete every tuple for the resource and publish a revocation event per removed tuple. |
| Delete a resource | The caller deletes tuples for the resource. This is a documented obligation. |
| Delete a scope node | Delete tuples whose subject is that scope node, inside the existing deletion transaction. Deletion is currently leaf-only. |
| Move a scope node | No tuple changes. The query joins the live `ScopeNode.path`, so the subtree move is absorbed automatically. |

Event constants in `IamEventTypes`:

```java
public static final String RESOURCE_SCOPE_ASSIGNED = "RESOURCE_SCOPE_ASSIGNED";
public static final String RESOURCE_SCOPE_REVOKED  = "RESOURCE_SCOPE_REVOKED";
```

These names are scope-specific even though the storage is a generic relation tuple. The event vocabulary is intentionally narrower than the storage model because only the `scope` relation can be written through the public API in this release. The event `entityType` is `RESOURCE_SCOPE`, and `entityId` is the resource ID.

## 13. Multi-Tenancy

- Every tuple carries a tenant ID.
- Every read and write filters by tenant.
- The boundary tenant must match the tuple tenant and the scope node tenant. A resource scoped in tenant A can never match an actor in tenant B, even if the same UUID values collide.
- A platform superadmin bypasses scope filtering but remains subject to upstream tenant selection.
- `ResourceScopeService` validates that every scope node being assigned belongs to the command's tenant, reusing the `checkTenantAccess` pattern already present in `ScopeHierarchyService`.

## 14. Security Considerations

- **Fail-closed default.** A null boundary, an empty boundary, or a missing boundary yields zero rows.
- **Count leak.** Prevented by placing the predicate inside the paged specification.
- **IDOR on single reads.** Prevented by the guard, which returns 404.
- **Existence leak.** The API must not distinguish between "not found" and "out of scope".
- **Empty-boundary bug class.** A future refactor that changes `disjunction` to `conjunction` would reopen the entire dataset. A dedicated test must assert that an empty boundary matches nothing.
- **Unassigned resources.** A resource with no `scope` tuple matches no bounded actor. This is the safe default.
- **Scope deletion.** Scope deletion must not leave dangling tuples. This is enforced by explicit cleanup inside the deletion transaction.
- **Graph traversal.** Depth limits and cycle detection are required only when traversal is introduced. Reserve the configuration fields now so the contract does not change later.

## 15. Performance

- The forward index `(tenant_id, resource_type, resource_id, relation)` serves `check`, `findOutbound`, `listObjects`, and the resource side of the scope filter.
- The reverse index `(tenant_id, subject_type, subject_id, relation)` serves `findInbound`.
- The `EXISTS` subquery short-circuits on the first matching tuple row.
- Path prefix predicates benefit from an index on `iam_scope_node (tenant_id, path)`. Add this index when path-prefix filtering is enabled.
- For large tenants, the path branch is preferable to the `IN` branch. The `IN` branch binds the full accessible identifier set, which can contain thousands of UUIDs for a large but bounded actor. Tenant-wide actors are unrestricted and skip the predicate entirely.
- A possible future optimization is to cache the resolved boundary per request rather than per query. Boundary resolution already happens once during token issuance on the JWT path.

## 16. Testing

The test suite covers the model end to end.

Core (`ed-iam-core`):

- `ScopeBoundaryTest` — unrestricted, bounded, and empty boundaries; null actor; `coversScopeNode`; `coversPath`; the prefix boundary case `/a/b/` must not match `/a/bc/`.
- `RelationTupleTest` — invariants, factory defaults, and tenant ownership.
- `ScopeAuthorizationModelTest` — check and list semantics, non-scope relations, and fail-closed behavior.

Management (`ed-iam-management`):

- `TupleSpecificationsTest` — unrestricted returns a conjunction, empty returns a disjunction, bounded builds the `EXISTS` subquery with both the `IN` and `LIKE` branches, and tenant predicates are present.
- `RelationTupleRepositoryAdapterTest` — mapping round-trips and delegation to the derived queries.
- `ResourceScopeServiceTest` — tenant validation, idempotent assignment, revocation, and event publishing.
- `ScopedAccessGuardTest` — unrestricted pass, empty-boundary throw, in-scope pass, out-of-scope throw, and null-boundary throw.
- `ScopedUserCreationServiceTest` and `UserAccountServiceScopeTest` — scoped user writes and visibility.

Integration:

- `ResourceScopePersistenceIT` runs against PostgreSQL. It covers tuple persistence, idempotent assignment, cross-tenant rejection, boundary filtering, fail-closed behavior, revoke-all, revoke-one, scope-node deletion cleanup, scoped user creation with tuple cleanup on deletion, and `AuthorizationModel.listObjects`.
- `RbacEffectiveAccessAndScopeHierarchyIT`, `ScopeHierarchyEdgeCasesAndEventsIT`, and `ScopeSubtreeAndMetadataIT` cover the surrounding hierarchy and event behavior.

## 17. Migration and Backfill

The tuple table is purely additive, so existing deployments only need the DDL.

The scope-specific design was never implemented, so adopting the tuple table costs nothing today. If a deployment has already created `iam_resource_scope`, the migration is mechanical:

```sql
INSERT INTO iam_relation_tuple
    (id, tenant_id, resource_type, resource_id, relation,
     subject_type, subject_id, subject_relation, created_at, created_by)
SELECT id, tenant_id, resource_type, resource_id, 'scope',
       'SCOPE_NODE', scope_node_id, '', created_at, created_by
FROM iam_resource_scope;
```

Then drop the old table.

Backfill for a resource that has no tuples is performed per resource and is out of scope for this design. For `User`, existing users remain invisible until explicitly assigned. This is fail-closed and forces an explicit decision per tenant.

## 18. Extension Points and Future Work

- **Richer relation model.** Additional relations such as `owner`, `viewer`, and `editor` can be added to the tuple table without a schema migration.
- **Graph evaluator.** A future `TupleGraphAuthorizationModel` can implement Level 2 traversal behind `AuthorizationModel` without changing callers.
- **External engine adapter.** A `DelegatingAuthorizationModel` can forward to OpenFGA, SpiceDB, or another PDP.
- **Schema abstraction.** `AuthorizationSchema` is deferred until Level 2 is actually planned. Nothing in Phases 1–7 depends on it.
- **Traversal safety.** Depth limits and cycle detection configuration should be reserved before traversal is introduced.

## 19. Implementation Status

Shipped in 0.15.0:

| Area | Component |
|---|---|
| Core primitives | `ResourceType`, `ScopedResourceTypes`, `ResourceRef`, `SubjectRef`, `Relation`, `RelationTuple`, `RelationTupleId` |
| Boundary | `ScopeBoundary`, `CheckRequest`, `ListObjectsRequest` |
| SPI | `AuthorizationModel`, `RelationTupleRepository`, `ManageResourceScopeUseCase` |
| Services | `ScopeAuthorizationModel`, `ScopedAccessGuard`, `ResourceScopeService` |
| Persistence | `RelationTupleJpaEntity`, `RelationTupleJpaRepository`, `RelationTupleRepositoryAdapter`, `TupleSpecifications` |
| Migration | `2026120301-create-iam-relation-tuple.json` |
| User wiring | `UserRepository.findAll(filter, page, boundary)`, `UserAccountService` visibility checks |
| User writes | `UserVisibilityPolicy`, `ScopedUserCreationService`, tuple cleanup on user deletion |
| REST | `GET/POST/DELETE /api/v1/users/{id}/scopes`, optional `scopeNodeIds` on `POST /api/v1/users` |

Behavioral notes:

- `UserAccountService` enforces scope only when a `CurrentActor` is present. Trusted internal calls without an actor keep the legacy path.
- An actor with no assigned scopes has an empty boundary and therefore sees no users. Grant the actor a tenant-wide role or assign scope nodes to make users visible. Permission grants alone do not widen visibility.
- User creation writes scope tuples in the same transaction as the user row. `ScopedUserCreationService` requires explicit `scopeNodeIds` when a bounded actor owns more than one scope node, defaults to the only node when exactly one exists, and rejects out-of-boundary nodes with 403. The requirement applies only while scope enforcement is active; deployments without a `ScopedAccessGuard` keep the legacy unscoped creation path. Unrestricted and actorless calls create users without tuples.
- `UserRoleAssignmentService.assignRoles` and `UserAccountService.deleteUser` resolve the user through `UserVisibilityPolicy`, so a bounded actor cannot touch an out-of-scope user.
- `UserManagementService.deleteUser` removes every tuple for the deleted user in the same transaction. No dangling tuples remain.
- `UserRepository.findAll(filter, page, boundary)` defaults to throwing `UnsupportedOperationException` for bounded boundaries. Custom implementations must override it rather than silently returning unfiltered rows.
- The new REST write endpoints require the `iam:user:assign-scope` permission. Consumers must grant it; the library does not seed permissions.
- Out-of-scope single-resource reads raise `ScopedResourceNotFoundException`, which `IamExceptionHandler` maps to HTTP 404.

## 20. Decision Record

**Decision:** Store resource scoping as generic relation tuples instead of a scope-specific association table. Implement only the `scope` relation in this release. Expose an `AuthorizationModel` SPI.

**Rationale:** The tuple model preserves the simplicity and performance of scoped access while removing the future migration barrier to ReBAC. It avoids the cost and risk of building a graph engine inside an embedded library. The full comparison is in Appendix B.

**Consequences:**

- Slightly more concepts in the public API.
- The tuple table becomes a stable compatibility surface.
- Consumers who need full ReBAC can supply their own model or delegate to an external engine.

**Revisit when:** a consumer requires ownership, sharing, delegation, or nested group traversal. At that point, evaluate an OpenFGA or SpiceDB adapter before building an evaluator.

## 21. Resolved Design Decisions

- **R1. Event naming.** The events are scope-specific: `RESOURCE_SCOPE_ASSIGNED` and `RESOURCE_SCOPE_REVOKED`. The storage model remains generic, but the event vocabulary stays narrow because only the `scope` relation is writable in this release.
- **R2. Scope relation name.** The built-in relation is named `scope`. It stays unqualified so tuples read naturally and match the existing scope vocabulary. Consumers that need to avoid collisions can namespace their own relations.
- **R3. Subject relation representation.** The domain model uses `null` for a direct subject. The persistence adapter normalizes the absent relation to an empty string, so the unique constraint stays portable and unambiguous.
- **R4. Guard subject.** `ScopedAccessGuard` accepts a `SubjectRef` from the first release. This avoids a public signature change when graph traversal is introduced.
- **R5. Schema abstraction.** The `AuthorizationSchema` interface is deferred until Level 2 is actually planned. Nothing in Phases 1–7 depends on it.
- **R6. Scope node deletion.** `ScopeHierarchyService.deleteNode` deletes dependent relation tuples inside the existing deletion transaction. Dangling tuples are a correctness bug and must not survive the delete.

---

## Appendix A — ReBAC Levels and Industry Context

"ReBAC" describes a spectrum, and the cost differs by orders of magnitude across it.

### A.1 Levels

**Level 0 — Scoped RBAC with data filtering.** Resources are tagged with a scope. Queries filter rows by the actor's scope boundary. This is simple, fast, and already represents a relation internally: a resource belongs to a scope.

**Level 1 — ReBAC-ready tuple store.** Authorization state is stored as generic relation tuples. A single evaluator handles the relations currently supported, namely `scope`. The model is general enough that `owner`, `viewer`, and `editor` can be added later without a schema migration. This is the level implemented here.

**Level 2 — ReBAC-lite.** A schema describes relations and permissions. The evaluator supports direct relations, computed relations, union, intersection, exclusion, and recursive traversal for nested subjects such as `group#member`. It offers `check`, `expand`, and `listObjects`, without a distributed consistency layer.

**Level 3 — Full Zanzibar-style engine.** This adds tuple-to-userset rewrites, wildcards, consistency tokens (zookies), watch streams, distributed caching, and a schema service. It is the model implemented by Google Zanzibar and, in open source, by SpiceDB, OpenFGA, Permify, and Ory Keto.

Levels 2 and 3 are substantial authorization products. Level 1 is a data modeling decision.

### A.2 Industry landscape

| System | Category | What it provides |
|---|---|---|
| Google Zanzibar | Internal ReBAC | Relation tuples, schema rewrites, consistency tokens, watch |
| SpiceDB | Open-source ReBAC | Zanzibar-compatible engine, schema language, `Check`, `Expand`, `LookupResources` |
| OpenFGA | Open-source ReBAC | Zanzibar-inspired, authorization model DSL, SDKs |
| Permify | Open-source ReBAC | Schema DSL, multi-tenant |
| Ory Keto | Open-source ReBAC | Relation tuples and check API |
| AWS Cedar | Policy language | Attribute-based, embeddable policy engine |
| Open Policy Agent | Policy engine | General-purpose PDP with Rego |
| Cerbos | Policy engine | YAML policies, sidecar deployment |
| PostgreSQL RLS | Database enforcement | Row-level policies as a defense-in-depth backstop |

The important distinction is between a **relationship store** and a **policy decision point**. ReBAC systems are relationship stores with a built-in evaluator. Cedar and OPA are general policy engines. Mature architectures often combine an application-level check, an external PDP, and a database-level backstop.

## Appendix B — Alternatives Considered

This appendix records why the design chose a Level 1 tuple store over the alternatives.

### B.1 Evaluation criteria

`ed-iam` is an embedded library, not a platform. The relevant criteria are:

1. **Dependency footprint.** Consumers add this library to an existing Spring Boot application. An external service dependency is a serious cost.
2. **Database portability.** The library targets JPA and must work across common relational databases, not only PostgreSQL.
3. **Operational cost.** A library cannot require a new cluster, migration pipeline, or schema service.
4. **Correctness risk.** Authorization bugs are security bugs. A hand-rolled graph evaluator is a high-risk component.
5. **Time to value.** The immediate need is row-level scoping for tenant resources, not generalized sharing.
6. **Extensibility.** The library should not block consumers who later adopt a dedicated authorization service.
7. **Maintainability.** A public library carries a long support tail. Every abstraction becomes a compatibility commitment.

### B.2 Option A — Keep the scope-specific design

Keep `iam_resource_scope(resource_type, resource_id, scope_node_id)`.

- **Advantages:** smallest surface area, fastest queries, lowest cognitive load, already aligned with the actor-side scope model.
- **Disadvantages:** encodes the assumption that the only relationship is "belongs to scope"; adding ownership, sharing, or delegation later requires a schema migration and a new evaluator; it is a dead end if the library's ambition grows.
- **Verdict:** good enough for today, but unnecessarily narrow given the low cost of Option C.

### B.3 Option B — Full ReBAC engine inside the library

Implement Levels 2 and 3: schema DSL, tuple store, recursive evaluator, `check`, `expand`, `listObjects`, cycle detection, caching, and possibly consistency tokens.

- **Advantages:** maximum expressiveness; supports document sharing, ownership, group nesting, and delegation; positions the library as a general authorization toolkit.
- **Disadvantages:** very large scope; a credible Level 2 implementation is a multi-week to multi-month effort before production hardening; recursive traversal across arbitrary relational databases is hard to make both correct and fast; schema language design, versioning, and migration become permanent compatibility obligations; the library would compete with SpiceDB, OpenFGA, and Permify; correctness risk increases sharply; most consumers of an IAM starter do not need document-sharing semantics.
- **Verdict:** not worth it.

### B.4 Option C — ReBAC-ready tuple store with a pluggable model (selected)

Store generic relation tuples now. Implement only the `scope` relation today. Define an `AuthorizationModel` SPI so a richer evaluator or an external engine adapter can be added later.

- **Advantages:** future-proof storage at almost no additional cost; the current scope use case stays simple and fast; no behavior change for scope-only consumers; the SPI seam allows an OpenFGA or SpiceDB adapter later; the tuple table is a natural extension of the existing design.
- **Disadvantages:** slightly more columns and concepts than Option A; the term "relation tuple" must be explained to consumers; a generic table is marginally harder to query, although the difference is negligible with correct indexes.
- **Verdict:** selected.

### B.5 Option D — Delegate authorization to an external engine

Do not store authorization relationships locally. Expose an SPI and provide adapters for OpenFGA or SpiceDB.

- **Advantages:** best long-term correctness and tooling; no graph engine to maintain; supports full ReBAC and policy-as-code.
- **Disadvantages:** requires an external service, which conflicts with the library's zero-dependency promise; network latency on every authorization decision; availability coupling.
- **Verdict:** not the default, but worth supporting as an optional adapter behind the same SPI. Option C makes this possible without committing to it.

### B.6 Why Option C

The difference between Option A and Option C is roughly two extra columns and one extra abstraction. The difference between Option C and Option B is several months of work and a permanent correctness burden. Option C buys most of the future flexibility at a small fraction of the cost.

The library should not pretend to be SpiceDB. It should be a well-designed embedded authorization layer that can hand off to SpiceDB when a consumer outgrows it.

## Appendix C — What a Full ReBAC Engine Would Require

This appendix records the cost of Option B so the decision is documented.

### C.1 Schema language

A model format is required. It must express resource types, relations, and permissions, for example:

```
type user {}

type group {
  relation member: user | group#member
}

type document {
  relation owner: user
  relation editor: user | group#member
  relation viewer: user | group#member

  permission edit = owner or editor
  permission view = edit or viewer
}
```

This requires a parser, a validator, a versioning scheme, and a storage or configuration strategy for the schema itself.

### C.2 Evaluator

The evaluator must support:

- direct relations;
- computed usersets;
- tuple-to-userset traversal;
- union, intersection, and exclusion;
- wildcard subjects;
- cycle detection and a maximum depth;
- batched reads to avoid N+1 queries;
- per-request memoization.

Implementing this correctly is the core difficulty. Subtle bugs in exclusion or cycle handling become authorization bypasses.

### C.3 APIs

- `check(object, relation, subject)`;
- `expand(object, relation)` returning a userset tree;
- `listObjects(subject, relation, type)`, or `lookupResources`;
- tuple CRUD with validation against the schema.

### C.4 Consistency and caching

A single relational database gives read-your-writes within a transaction. Multi-instance deployments need a caching strategy and a decision about staleness. Zanzibar solves this with zookies; a library on a shared database can avoid the problem by reading through to the database. Any cache must be invalidated on tuple writes.

### C.5 Why it is not recommended here

- It duplicates mature open-source engines with far more testing.
- It expands the compatibility surface of the library permanently.
- It serves a need most consumers of an IAM starter do not have.
- It raises the correctness risk of the most security-sensitive code in the library.

If a consumer needs Level 2 or Level 3, the right answer is to integrate OpenFGA or SpiceDB through the `AuthorizationModel` SPI, not to grow the library into an authorization server.
