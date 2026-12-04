# Generic Resource Scoping — Design

**Status:** Draft for review. No implementation has been merged.
**Superseded by:** `docs/design/rebac-authorization.md` for the storage model. The scope semantics in this document remain valid.
**Owner:** edmaputra
**Target version:** 0.15.0
**Related components:** `ManageScopeUseCase`, `ScopeNode`, `EffectiveAccessResolver`, `CurrentActor`

---

## 1. Problem Statement

The library already models an organizational scope hierarchy and can determine which scopes an actor is permitted to act within. It does not, however, model which resources belong to which scope.

This produces a concrete authorization gap. Consider an administrator who has been granted the `iam:user:read` permission on scope `X1`. The endpoint `GET /api/v1/users` still returns every user in the system, because the `User` aggregate carries no scope attribute and `UserRepository.findAll` has no scope dimension. The same problem exists for single-resource endpoints: `GET /api/v1/users/{id}` performs no scope check at all.

In other words, authentication and permission checks succeed, but row-level visibility is never enforced. The result is that a scope-bounded administrator can read data outside the scope they were trusted with.

## 2. Goals and Non-Goals

### 2.1 Goals

The design must provide a reusable, resource-agnostic mechanism with the following properties:

1. Any domain resource can be associated with one or more scope nodes.
2. Any query can be filtered by the current actor's scope boundary.
3. The filtering rule must be fail-closed: if the boundary cannot be determined, the query returns no rows.
4. The mechanism must compose with the existing tenant model rather than replace it.
5. The mechanism must survive scope tree mutations, in particular the re-parenting of a subtree.

### 2.2 Non-Goals

The following items are explicitly out of scope for this design:

- Wiring a specific resource, such as `User`, from end to end. This is planned as a separate phase.
- Changing how permissions, roles, or group memberships are resolved.
- Replacing tenant isolation. Resource scoping is an additional layer that complements tenancy.
- Providing a public REST API for managing resource scopes. This is also a separate phase.

## 3. Concepts and Terminology

The following terms are used consistently throughout this document.

| Term | Definition |
|---|---|
| **Scope node** | A node in the tenant's organizational hierarchy, represented by `ScopeNode`. Each node stores a materialized path, for example `/<tenantId>/<rootId>/<childId>/`. |
| **Assignment scope** | The scope bound to a role assignment, represented by `UserRoleAssignment.scopeNodeId`. It defines what an actor is permitted to act on. |
| **Resource scope** | The scope, or scopes, that a resource row belongs to. This is the new concern introduced by this design. |
| **Scope boundary** | The resolved and immutable set of scopes that an actor may see. It is the point where the actor's assignment scope and the resource's scope meet. |
| **Bounded actor** | An actor whose visibility is restricted to an explicit set of scope nodes. |
| **Unrestricted actor** | A platform superadmin, or an actor holding at least one tenant-wide assignment. |
| **Empty boundary** | A bounded actor who has no accessible scopes. Such an actor must see nothing. |

### 3.1 Cardinality Decision

A resource may belong to multiple scope nodes at the same time. A user, for example, may be responsible for two separate clinics. Because of this requirement, the model uses a join table rather than a single column on each resource table.

## 4. Current-State Audit

The table below records which parts of the required behavior already exist and which parts must be built.

| Concern | Location | Status |
|---|---|---|
| Scope hierarchy domain | `ed-iam-core/.../domain/model/ScopeNode.java`, `ScopeNodeId` | Exists |
| Scope tree service | `ed-iam-management/.../application/service/ScopeHierarchyService.java` | Exists |
| Subtree resolution | `ed-iam-core/.../application/service/ScopeSubtreeResolver.java` | Exists |
| Assignment scoping | `UserRoleAssignment.scopeNodeId`, `GroupRoleAssignment.scopeNodeId` | Exists |
| Boundary resolution | `ed-iam-auth/.../application/service/EffectiveAccessResolver.java` | Exists |
| Boundary transport | `JwtTokenProvider` claim `CLAIM_SCOPE_PATHS`, `SecurityContextCurrentActor` | Exists |
| Per-request check | `CurrentActor.canAccessScope(UUID)`, `IamSecurityEvaluator.canAccessScope` | Exists |
| Resource-side scope | Not present | **Missing** |
| List filtering by scope | `UserSpecifications.withFilter` contains no scope predicate | **Missing** |
| Single-row scope guard | `UserController` performs no scope check | **Missing** |
| Scope change fan-out | `ScopeHierarchyService.moveNode` rewrites `ScopeNode.path` only | Partial |

The conclusion is that the actor side of the problem is already complete. What is missing is the resource side and the enforcement side.

## 5. Alternatives Considered

Three storage strategies were evaluated before selecting the one described in this document.

### 5.1 Scope Column on Each Resource Table

This option adds a `scope_node_id` column, and optionally a denormalized `scope_path` column, to every scoped table.

**Advantages**

- Index locality is the best possible, because the scope value lives on the resource row.
- Writes are simple and require a single column update.
- A foreign key to `iam_scope_node` can enforce referential integrity.

**Disadvantages**

- A row can only belong to a single scope.
- Every scoped resource requires its own schema migration.
- A denormalized path becomes stale whenever `moveNode` rewrites the tree.

**Verdict:** Rejected because the agreed requirement allows many scopes per resource.

### 5.2 Generic Join Table

This option introduces a single `iam_resource_scope` table keyed by `(resource_type, resource_id, scope_node_id)`.

**Advantages**

- One schema serves every resource type.
- Multiple scopes per resource are supported natively.
- Resource tables remain unchanged.
- Audit fields such as `created_at` and `created_by` live in one place.

**Disadvantages**

- No foreign key can point back to the resource row, because the table is polymorphic.
- Orphan cleanup becomes an explicit obligation.
- Every list query becomes an `EXISTS` subquery.
- Query plans are heavier, particularly for paging counts.

**Verdict:** Selected.

### 5.3 Scope Derived from Role Assignments

This option infers resource visibility from `UserRoleAssignment.scopeNodeId` without introducing a new store.

**Advantages**

- No schema change is required.

**Disadvantages**

- It conflates the permission to act with the property of belonging.
- A resource becomes invisible when no role is scoped to its location.
- A resource cannot be scoped to a location where the actor holds no assignment.

**Verdict:** Rejected.

## 6. Architecture

The design follows the same three-layer hexagonal structure that the rest of the library uses, as documented in `AGENTS.md`.

```
adapter layer (REST / JPA)        ed-iam-management
        |
        v
application services              ScopeSpecifications, ScopedAccessGuard,
        |                         ResourceScopeService
        v
ports (inbound / outbound)        ed-iam-core
        |
        v
domain (pure Java)                ScopeBoundary, ResourceType, ResourceScope
```

The dependency rule is `adapter -> application -> domain`. The JPA specification helper and the access guard are placed in `ed-iam-management` because they depend on Jakarta and JPA types. The boundary, the resource type, the resource-scope entity, and the repository port are placed in `ed-iam-core` and remain free of framework dependencies.

## 7. Domain Model (`ed-iam-core`)

### 7.1 ResourceType

`ResourceType` identifies the kind of resource that carries scope assignments. It is implemented as an open value object rather than an enum so that consumers can define additional resource types without modifying the library.

```java
public record ResourceType(String value) {

    public ResourceType {
        Objects.requireNonNull(value, "ResourceType must not be null.");
        String trimmed = value.trim().toUpperCase();
        if (trimmed.isBlank()) {
            throw new IllegalArgumentException("ResourceType must not be blank.");
        }
        value = trimmed;
    }

    public static ResourceType of(String value) {
        return new ResourceType(value);
    }
}
```

The library provides built-in constants in `ScopedResourceTypes`: `USER`, `GROUP`, `ROLE`, `SESSION`, and `PATIENT`.

### 7.2 ScopeBoundary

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

The following rules apply:

- When `from` receives a null actor, it returns `none(null)`. This is the fail-closed behavior.
- A platform superadmin or a tenant-wide actor produces an unrestricted boundary.
- All sets are defensively copied during construction, so the record is genuinely immutable.
- `isEmpty()` returns `true` only when the boundary is not unrestricted and both the node set and the path set are empty.

### 7.3 ResourceScope

`ResourceScope` is the association entity. It represents one row per pair of resource and scope node.

```java
public class ResourceScope implements TenantOwned {

    private final ResourceScopeId id;
    private final TenantId tenantId;
    private final ResourceType resourceType;
    private final UUID resourceId;
    private final ScopeNodeId scopeNodeId;
    private final Instant createdAt;
    private final String createdBy;

    public static ResourceScope assign(
            TenantId tenantId,
            ResourceType resourceType,
            UUID resourceId,
            ScopeNodeId scopeNodeId,
            String createdBy);
}
```

The constructor enforces the following invariants: `tenantId`, `resourceType`, `resourceId`, and `scopeNodeId` must not be null. `createdBy` is optional.

### 7.4 ResourceScopeRepository (Outbound Port)

```java
public interface ResourceScopeRepository {

    ResourceScope save(ResourceScope scope);
    List<ResourceScope> saveAll(List<ResourceScope> scopes);

    List<ResourceScope> findByResource(TenantId tenantId, ResourceType type, UUID resourceId);
    List<ResourceScope> findAllByResourceType(TenantId tenantId, ResourceType type);

    boolean exists(TenantId tenantId, ResourceType type, UUID resourceId, ScopeNodeId scopeNodeId);
    boolean isResourceInScope(TenantId tenantId, ResourceType type, UUID resourceId, ScopeBoundary boundary);

    void deleteByResourceAndScope(TenantId tenantId, ResourceType type, UUID resourceId, ScopeNodeId scopeNodeId);
    void deleteByResource(TenantId tenantId, ResourceType type, UUID resourceId);
    void deleteByScopeNode(TenantId tenantId, ScopeNodeId scopeNodeId);
}
```

### 7.5 Inbound Port

```java
public interface ManageResourceScopeUseCase {

    List<ResourceScope> assignScopes(AssignResourceScopesCommand command, OperationContext context);
    void revokeScope(RevokeResourceScopeCommand command, OperationContext context);
    void revokeAllScopes(RevokeAllResourceScopesCommand command, OperationContext context);
    List<ResourceScope> getScopes(TenantId tenantId, ResourceType type, UUID resourceId);
    Set<UUID> findResourceIdsInScope(TenantId tenantId, ResourceType type, ScopeBoundary boundary);
}
```

The associated commands are implemented as nested records inside `ResourceScopeCommands`, which matches the style already used by `UserCommands`.

## 8. Persistence (`ed-iam-management`)

### 8.1 Table Definition

```sql
CREATE TABLE iam_resource_scope (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    resource_type   VARCHAR(64)  NOT NULL,
    resource_id     UUID         NOT NULL,
    scope_node_id   UUID         NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by      VARCHAR(255),
    CONSTRAINT uk_iam_resource_scope
        UNIQUE (resource_type, resource_id, scope_node_id)
);

CREATE INDEX idx_iam_resource_scope_lookup
    ON iam_resource_scope (resource_type, tenant_id, scope_node_id);

CREATE INDEX idx_iam_resource_scope_resource
    ON iam_resource_scope (resource_type, resource_id);

ALTER TABLE iam_resource_scope
    ADD CONSTRAINT fk_iam_resource_scope_node
    FOREIGN KEY (scope_node_id) REFERENCES iam_scope_node (id);
```

The following notes explain the schema choices:

- The unique constraint makes assignment idempotent at the database level.
- `resource_id` cannot carry a foreign key because the table is polymorphic.
- The foreign key to `iam_scope_node` provides referential integrity. Cleanup is still performed explicitly so that domain events can be published.
- The index order matches the list filter: `resource_type` first, then tenant, then scope node.

### 8.2 JPA Entity and Repository

`ResourceScopeJpaEntity` mirrors the table using `UUID` and `String` fields, Lombok accessors, and no `@ManyToOne` associations. Keeping raw identifiers avoids lazy-loading pitfalls and keeps the adapter inexpensive.

`ResourceScopeJpaRepository` extends both `JpaRepository<ResourceScopeJpaEntity, UUID>` and `JpaSpecificationExecutor<ResourceScopeJpaEntity>`. It exposes derived finders and derived deletes.

`ResourceScopeRepositoryAdapter` maps between the domain entity and the JPA entity, and delegates `isResourceInScope` to the specification helper described in the next section.

## 9. Query Model — Fail-Closed Filtering

The central reusable predicate is implemented in `ScopeSpecifications`.

```java
public final class ScopeSpecifications {

    /**
     * Generic list filter. Applies to any entity with a UUID id attribute.
     * - unrestricted boundary -> conjunction
     * - empty boundary        -> disjunction (matches nothing)
     * - bounded boundary      -> EXISTS subquery over iam_resource_scope joined to iam_scope_node
     */
    public static <T> Specification<T> withinScope(
            ScopeBoundary boundary,
            ResourceType resourceType,
            String idAttribute);

    /**
     * Single-row check for the association table.
     */
    public static Specification<ResourceScopeJpaEntity> resourceInScope(
            TenantId tenantId,
            ResourceType resourceType,
            UUID resourceId,
            ScopeBoundary boundary);
}
```

For a bounded actor, the predicate is logically equivalent to the following SQL:

```sql
EXISTS (
  SELECT 1
  FROM iam_resource_scope rs
  JOIN iam_scope_node sn ON sn.id = rs.scope_node_id
  WHERE rs.resource_type = :resourceType
    AND rs.resource_id   = root.id
    AND rs.tenant_id     = :tenantId
    AND sn.tenant_id     = :tenantId
    AND ( sn.id IN :accessibleScopeNodeIds
          OR sn.path LIKE :pathPrefix || '%' ... )
)
```

The following design choices explain the shape of that query.

- **Join to `iam_scope_node` and prefer path prefix matching.** The actor boundary already contains descendant paths produced by `EffectiveAccessResolver`, so a prefix match covers the entire subtree. Because no path is stored on the association row, nothing drifts when `moveNode` rewrites `ScopeNode.path`.
- **The `OR sn.id IN (...)` branch is retained.** It supports boundaries that were built from identifiers only, for example when a caller uses `ScopeSubtreeResolver` directly.
- **An empty boundary returns `cb.disjunction()`.** It must never return `cb.conjunction()`.
- **An unrestricted boundary returns `cb.conjunction()`.** In this case the query must not touch the join table at all.

### 9.1 Enforcement Points

| Path | Mechanism |
|---|---|
| Paged list | Compose `withinScope(...)` into `findAll(spec, pageable)`. The predicate must also apply to the count query. |
| Single read | Load the entity, then call `ScopedAccessGuard.assertReadable(...)`. Return **404** rather than 403 so that existence is not revealed. |
| Update or delete | Apply the same guard used for single reads, before any mutation occurs. |
| Write or assign | When the operation is scoped, validate that the target scope node lies inside the actor's boundary. |

### 9.2 Guard

```java
public class ScopedAccessGuard {

    public void assertReadable(
            TenantId tenantId, ResourceType type, UUID resourceId, ScopeBoundary boundary);

    public boolean isReadable(
            TenantId tenantId, ResourceType type, UUID resourceId, ScopeBoundary boundary);
}
```

The guard behaves as follows:

- If the boundary is null, it throws `ScopedResourceNotFoundException`. This is the fail-closed behavior.
- If the boundary is unrestricted, it allows access.
- If the boundary is empty, it throws.
- Otherwise, it consults `ResourceScopeRepository.isResourceInScope`.

### 9.3 Paging and Counts

Because the scope predicate is part of the `Specification`, Spring Data applies it to both the content query and the count query. There is no separate count path that could leak totals.

## 10. Lifecycle

The following table describes how each lifecycle event affects resource scopes.

| Event | Action |
|---|---|
| Assign scopes to a resource | Validate that every scope node exists and belongs to the tenant. Persist the missing pairs. Publish `RESOURCE_SCOPE_ASSIGNED`. The operation is idempotent for duplicate pairs. |
| Revoke one scope | Delete the pair and publish `RESOURCE_SCOPE_REVOKED`. A missing pair is treated as a no-op. |
| Revoke all scopes for a resource | Delete all pairs and publish `RESOURCE_SCOPE_REVOKED` for each removed pair, or publish one aggregate event. |
| Delete a scope node | Before deleting the node, call `deleteByScopeNode` and publish a revocation event for each affected resource. Deletion is currently leaf-only, because `ScopeHierarchyService.deleteNode` rejects nodes that still have children. |
| Move a scope node | No resource-scope work is required. The query joins the live `ScopeNode.path`, so the subtree move is absorbed automatically. This is a direct benefit of not denormalizing the path. |
| Delete a resource | The caller invokes `revokeAllScopes`. The library cannot know about arbitrary resources, so this remains a documented obligation. |

Two new event constants are added to `IamEventTypes`:

```java
public static final String RESOURCE_SCOPE_ASSIGNED = "RESOURCE_SCOPE_ASSIGNED";
public static final String RESOURCE_SCOPE_REVOKED  = "RESOURCE_SCOPE_REVOKED";
```

The event `entityType` is `RESOURCE_SCOPE`, and `entityId` is the resource ID.

## 11. Multi-Tenancy

- `ScopeBoundary.tenantId` is taken from the current actor.
- Both `rs.tenant_id` and `sn.tenant_id` are constrained to the boundary tenant. A resource scoped in tenant A can therefore never match an actor in tenant B, even if the same UUID values collide.
- A platform superadmin bypasses scope filtering, but remains subject to whatever tenant selection exists upstream. This design does not widen that behavior.
- `ResourceScopeService` validates that every scope node being assigned belongs to the command's tenant. It reuses the `checkTenantAccess` pattern already present in `ScopeHierarchyService`.

## 12. Security Considerations

- **Fail-closed default.** A null boundary, an empty boundary, or a missing boundary yields zero rows.
- **Count leak.** This is prevented by placing the predicate inside the paged specification.
- **IDOR on single reads.** This is prevented by the guard, which returns 404.
- **Existence leak.** The API must not distinguish between "not found" and "out of scope".
- **Empty-boundary bug class.** A future refactor that changes `disjunction` to `conjunction` would reopen the entire dataset. A dedicated test must assert that an empty boundary matches nothing.
- **Unassigned resources.** A resource with no `iam_resource_scope` row matches no bounded actor. This is the safe default; see open question Q1.
- **Scope deletion.** Scope deletion must not leave dangling associations. This is enforced both by the foreign key and by the explicit cleanup call.

## 13. Performance

- The index `(resource_type, tenant_id, scope_node_id)` serves both the join and the `IN` branch.
- The `EXISTS` subquery short-circuits on the first matching association row.
- Path prefix predicates require an index on `iam_scope_node (tenant_id, path)`. Adding this index is recommended.
- For large tenants, the path branch is preferable to the `IN` branch. The `IN` branch binds the full accessible identifier set, which can contain thousands of UUIDs for a tenant-wide actor. Tenant-wide actors are unrestricted and skip the predicate entirely, so this concern only affects large but bounded actors.
- A possible future optimization is to cache the resolved boundary per request rather than per query. Boundary resolution already happens once during token issuance on the JWT path.

## 14. Test Plan

### 14.1 Core Tests

- `ScopeBoundaryTest` covers unrestricted, bounded, and empty boundaries, a null actor, `coversScopeNode`, and `coversPath`. The path tests must include the prefix boundary case: `/a/b/` must not match `/a/bc/`.
- `ResourceScopeTest` covers invariants, factory defaults, and tenant ownership.

### 14.2 Management Tests

- `ScopeSpecificationsTest` verifies that an unrestricted boundary returns a conjunction, that an empty boundary returns a disjunction, that a bounded boundary builds the `EXISTS` subquery with both the `IN` and `LIKE` branches, and that the tenant predicates are present.
- `ResourceScopeRepositoryAdapterTest` verifies mapping round-trips and delegation to the derived queries.
- `ResourceScopeServiceTest` verifies tenant validation, idempotent assignment, revocation, and event publishing.
- `ScopedAccessGuardTest` verifies the unrestricted pass, the empty-boundary throw, the in-scope pass, the out-of-scope throw, and the null-boundary throw.

### 14.3 Integration Tests

- `ResourceScopeIT` runs against real PostgreSQL. It creates a hierarchy, assigns a synthetic resource to a child scope, and asserts that `isResourceInScope` returns true for an ancestor boundary and false for a sibling boundary. It also asserts that `moveNode` requires no resource-scope changes and that visibility follows the new path.

## 15. Migration and Backfill

The table is purely additive, so existing deployments only need the DDL.

Backfill is performed per resource and is out of scope for this design. For `User`, the open question is whether existing users should become tenant-wide, be scoped to a default root, or remain invisible until explicitly assigned. The recommendation is to leave them invisible until assigned, because that is fail-closed and forces an explicit decision for each tenant.

## 16. Implementation Plan

### Phase 1 — Core Primitives

Implement `ResourceType`, `ScopedResourceTypes`, `ScopeBoundary`, `ResourceScopeId`, `ResourceScope`, `ScopedResourceNotFoundException`, `ResourceScopeRepository`, `ResourceScopeCommands`, and `ManageResourceScopeUseCase`. Add the new event constants.

### Phase 2 — Persistence

Implement `ResourceScopeJpaEntity`, `ResourceScopeJpaRepository`, and `ResourceScopeRepositoryAdapter`. Add the DDL migration script.

### Phase 3 — Application Service

Implement `ResourceScopeService`, which provides tenant validation, idempotent assignment, revocation, and event publishing. Register its beans in `IamScopeAutoConfiguration`.

### Phase 4 — Query and Guard

Implement `ScopeSpecifications.withinScope` and `ScopeSpecifications.resourceInScope`, together with `ScopedAccessGuard`. Register their beans.

### Phase 5 — Tests

Implement the test plan described in section 14.

### Phase 6 — Wire the `User` Resource (Separate Change)

Add a `UserRepository.findAll` overload that accepts a `ScopeBoundary`. Compose the scope predicate inside `UserAccountService.getUsers`. Guard single reads in `UserAccountService`. Decide the backfill strategy.

### Phase 7 — Management API and Documentation (Separate Change)

Add REST endpoints for assigning and revoking resource scopes, and add a walkthrough guide entry.

## 17. Open Questions

- **Q1. Unassigned resources.** Should a resource with no scope row be visible to bounded actors? The recommendation is no.
- **Q2. Empty boundary semantics for tenant-wide actors.** If an actor is tenant-wide but has an empty scope list, should the boundary be treated as unrestricted? The recommendation is yes, because `EffectiveAccessResolver` already treats `isTenantWide` as full access.
- **Q3. Resource deletion cleanup.** Is a documented `revokeAllScopes` obligation acceptable, or should the library provide a listener that reacts to `RESOURCE_DELETED` events?
- **Q4. Scope node deletion.** Should the cleanup call be added inside `ScopeHierarchyService.deleteNode` in this change, or as part of Phase 6? The recommendation is this change, because dangling rows are a correctness bug.
- **Q5. Public API shape.** Should the library expose a `@Scoped` annotation with an AOP guard, or keep explicit service calls? The recommendation is explicit calls first, with an annotation added later if the pattern repeats.
- **Q6. REST surface.** Should the path be `POST /api/v1/scope-assignments` or `POST /api/v1/{resourceType}/{id}/scopes`? The recommendation is the latter, although it requires a resource-type path variable.
