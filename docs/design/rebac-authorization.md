# ReBAC Evaluation and Authorization Model Design

**Status:** Implemented for Phase 1–7. Phases 1–5 (core tuples, persistence, services, guard), Phase 6 (`User` read filtering), and Phase 7 (REST endpoints) are merged. Full graph traversal, external engine adapters, and the `AuthorizationSchema` SPI remain future work.
**Owner:** edmaputra
**Target version:** 0.15.0
**Supersedes:** the storage shape in `docs/design/resource-scoping.md` (section 8). The semantics in sections 9–12 of that document remain valid.
**Related components:** `ManageScopeUseCase`, `ScopeNode`, `EffectiveAccessResolver`, `CurrentActor`, `ScopeBoundary`

---

## 1. Executive Summary

The question is whether the library should abandon the scoped-resource design and implement Relationship-Based Access Control (ReBAC) instead.

My recommendation is a qualified no. A full ReBAC engine is not worth building inside an embedded Spring Boot starter library. However, the current design should be reshaped so that it stores generic relation tuples rather than scope-specific rows. That change is small, costs almost nothing today, and removes the need for a future migration if ReBAC is ever required.

In short:

- **Do not build a full Zanzibar-style engine in this library.**
- **Do build a ReBAC-ready tuple store with a pluggable authorization model.**
- **Keep scope as the first and only relation implemented now.**
- **Leave an SPI seam for an external policy or relationship engine.**

This document explains the reasoning, evaluates the alternatives, and provides the design for the recommended option.

## 2. What "Implement ReBAC" Actually Means

"ReBAC" is used loosely in the industry. It describes a spectrum, and the cost differs by orders of magnitude across that spectrum.

### 2.1 Level 0 — Scoped RBAC with Data Filtering

Resources are tagged with a scope. Queries filter rows by the actor's scope boundary. This is the current design. It is simple, fast, and already represents a relation internally: a resource belongs to a scope.

### 2.2 Level 1 — ReBAC-Ready Tuple Store

Authorization state is stored as generic relation tuples of the form `object#relation@subject`. There is a single evaluator for the relations that are currently supported, namely `scope`. The model is general enough that additional relations such as `owner`, `viewer`, and `editor` can be added later without a schema migration.

### 2.3 Level 2 — ReBAC-Lite

A schema describes relations and permissions. The evaluator supports direct relations, computed relations, union, intersection, and exclusion. It performs recursive traversal for nested subjects such as `group#member`. It offers `check`, `expand`, and `listObjects`. There is no distributed consistency layer.

### 2.4 Level 3 — Full Zanzibar-Style Engine

This level adds tuple-to-userset rewrites, wildcards, consistency tokens (zookies), watch streams, distributed caching, and a schema service. It is the model implemented by Google Zanzibar and, in open source, by SpiceDB, OpenFGA, Permify, and Ory Keto.

Levels 2 and 3 are substantial authorization products. Level 1 is a data modeling decision.

## 3. Industry Landscape

The following systems define current practice.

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

## 4. Evaluation Criteria for This Library

`ed-iam` is an embedded library, not a platform. The criteria that matter here are different from the criteria that matter for a standalone authorization service.

1. **Dependency footprint.** Consumers add this library to an existing Spring Boot application. Adding an external service dependency is a serious cost.
2. **Database portability.** The library targets JPA and must work across common relational databases, not only PostgreSQL.
3. **Operational cost.** A library cannot require a new cluster, migration pipeline, or schema service.
4. **Correctness risk.** Authorization bugs are security bugs. A hand-rolled graph evaluator is a high-risk component.
5. **Time to value.** The immediate need is row-level scoping for tenant resources, not generalized sharing.
6. **Extensibility.** The library should not block consumers who later adopt a dedicated authorization service.
7. **Maintainability.** A public library carries a long support tail. Every abstraction added becomes a compatibility commitment.

## 5. Options Evaluated

### 5.1 Option A — Keep the Scope-Specific Design

**Description:** Keep `iam_resource_scope(resource_type, resource_id, scope_node_id)` as previously designed.

**Advantages**

- Smallest surface area.
- Fastest queries.
- Lowest cognitive load for consumers.
- Already aligned with the actor-side scope model.

**Disadvantages**

- The table shape encodes the assumption that the only relationship is "belongs to scope".
- Adding ownership, sharing, or delegation later requires a schema migration and a new evaluator.
- It is a dead end if the library's ambition grows.

**Verdict:** Good enough for today, but unnecessarily narrow given the low cost of Option C.

### 5.2 Option B — Full ReBAC Engine Inside the Library

**Description:** Implement Levels 2 and 3: a schema DSL, tuple store, recursive evaluator, `check`, `expand`, `listObjects`, cycle detection, caching, and possibly consistency tokens.

**Advantages**

- Maximum expressiveness.
- Supports document sharing, ownership, group nesting, and delegation.
- Positions the library as a general authorization toolkit.

**Disadvantages**

- Very large scope. A credible Level 2 implementation is a multi-week to multi-month effort for a senior engineer, before production hardening.
- Recursive graph traversal across arbitrary relational databases is difficult to make both correct and fast.
- Schema language design, versioning, and migration become permanent compatibility obligations.
- The library would compete with SpiceDB, OpenFGA, and Permify, which have years of correctness work and dedicated teams.
- Authorization correctness risk increases sharply. Cycle handling, depth limits, exclusion semantics, and tenant isolation all become attack surfaces.
- Most consumers of an IAM starter do not need document-sharing semantics. The complexity would be paid by everyone.

**Verdict:** Not worth it.

### 5.3 Option C — ReBAC-Ready Tuple Store with a Pluggable Model (Recommended)

**Description:** Store generic relation tuples now. Implement only the `scope` relation today. Define an `AuthorizationModel` SPI so a richer evaluator, or an external engine adapter, can be added later.

**Advantages**

- The storage model is future-proof at almost no additional cost.
- The current scope use case remains simple and fast.
- No behavior change for consumers who only need scoping.
- The SPI seam allows an OpenFGA or SpiceDB adapter later without reshaping the library.
- The tuple table is a natural extension of the design that already exists.

**Disadvantages**

- Slightly more columns and concepts than Option A.
- The term "relation tuple" must be explained to consumers.
- A generic table is marginally harder to query than a purpose-built one, although the difference is negligible with correct indexes.

**Verdict:** Selected.

### 5.4 Option D — Delegate Authorization to an External Engine

**Description:** Do not store authorization relationships locally. Expose an SPI and provide adapters for OpenFGA or SpiceDB.

**Advantages**

- Best long-term correctness and tooling.
- No graph engine to maintain.
- Supports full ReBAC and policy-as-code.

**Disadvantages**

- Requires an external service, which conflicts with the library's zero-dependency promise.
- Network latency on every authorization decision.
- Availability coupling: the IAM library becomes unusable when the authorization service is down.

**Verdict:** Not as the default, but worth supporting as an optional adapter behind the same SPI. Option C makes this possible without committing to it.

## 6. Recommendation

Adopt Option C.

The reasoning is straightforward. The difference between Option A and Option C is roughly two extra columns and one extra abstraction. The difference between Option C and Option B is several months of work and a permanent correctness burden. Option C buys most of the future flexibility at a small fraction of the cost.

The library should not pretend to be SpiceDB. It should be a well-designed embedded authorization layer that can hand off to SpiceDB when a consumer outgrows it.

## 7. Design — ReBAC-Ready Tuple Store

### 7.1 Core Model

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

The first two examples are direct relations. The third is a direct membership. The fourth is a userset subject, which is the construct that enables recursive traversal at Level 2.

For the current release, only the first form is produced by the library. The schema and storage still accept the others.

### 7.2 Domain Types (`ed-iam-core`)

```java
public record ResourceRef(ResourceType type, UUID id) { }

public record SubjectRef(ResourceType type, UUID id, String relation) {
    public static SubjectRef of(ResourceType type, UUID id);
    public static SubjectRef userset(ResourceType type, UUID id, String relation);
    public Optional<String> optionalRelation();
}

public record Relation(String value) {
    /**
     * Built-in relation linking a resource to its organizational scope node.
     * The name is kept short and unqualified because it is the library's own relation.
     */
    public static final Relation SCOPE = new Relation("scope");

    // owner, editor, viewer, member, ... are not predefined by the library
}

public record RelationTupleId(UUID value) {
    public static RelationTupleId generate();
}

public class RelationTuple implements TenantOwned {
    private final RelationTupleId id;
    private final TenantId tenantId;
    private final ResourceRef resource;
    private final Relation relation;
    private final SubjectRef subject;
    private final Instant createdAt;
    private final String createdBy;

    public static RelationTuple of(
            TenantId tenantId,
            ResourceRef resource,
            Relation relation,
            SubjectRef subject,
            String createdBy);
}
```

Invariants: tenant, resource, relation, and subject are non-null. `subject.relation()` may be null for a direct subject.

### 7.3 Repository Port

```java
public interface RelationTupleRepository {

    RelationTuple write(RelationTuple tuple);
    List<RelationTuple> writeAll(List<RelationTuple> tuples);

    boolean delete(TenantId tenantId, ResourceRef resource, Relation relation, SubjectRef subject);
    void deleteByResource(TenantId tenantId, ResourceRef resource);
    void deleteBySubject(TenantId tenantId, SubjectRef subject);

    boolean exists(TenantId tenantId, ResourceRef resource, Relation relation, SubjectRef subject);

    /** Forward read: object and relation to subjects. */
    List<RelationTuple> findOutbound(TenantId tenantId, ResourceRef resource, Relation relation);

    /** Reverse read: subject and relation to objects. Requires the reverse index. */
    List<RelationTuple> findInbound(TenantId tenantId, SubjectRef subject, Relation relation);

    /** Convenience for scope cleanup. */
    void deleteByScopeNode(TenantId tenantId, ScopeNodeId scopeNodeId);
}
```

The reverse read is what makes future `listObjects` feasible and what the current scope filter uses.

### 7.4 Authorization Model SPI

```java
public interface AuthorizationModel {

    boolean check(CheckRequest request);

    Set<UUID> listObjects(ListObjectsRequest request);
}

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

Two implementations ship in the library.

**`ScopeAuthorizationModel`** implements the current behavior. A check succeeds when the resource has a `scope` tuple whose scope node is covered by the boundary. It does not traverse usersets. Its `listObjects` is implemented as a query, not a graph walk.

**`DelegatingAuthorizationModel`** is a placeholder SPI implementation that forwards to an external engine. It is not shipped in the first release; the interface exists so consumers can supply it.

A future `TupleGraphAuthorizationModel` would implement Level 2 traversal behind the same interface, without changing callers.

### 7.5 Schema Abstraction (Reserved, Not Implemented)

Level 2 requires a schema. Do not implement it now. Reserve the shape so the evaluator can be added without changing the tuple store:

```java
public interface AuthorizationSchema {
    Set<Relation> relations(ResourceType type);
    RelationRewrite rewrite(ResourceType type, Relation relation);
}
```

`RelationRewrite` would represent `this`, `union`, `intersection`, `exclusion`, `computedUserset`, and `tupleToUserset`. The first release needs none of these, because `scope` is a direct relation.

### 7.6 Persistence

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

Notes:

- The unique constraint must treat `subject_relation` nulls consistently. PostgreSQL allows multiple nulls in a unique constraint. This release normalizes the absent relation to an empty string at the persistence boundary, which is portable across databases and keeps the unique constraint simple. The domain model still uses `null` for a direct subject; only the adapter converts it.
- No foreign key exists to the resource row, because the table is polymorphic. A foreign key to `iam_scope_node` can be added through the subject only when `subject_type = 'SCOPE_NODE'`. This cannot be expressed as a simple constraint, so scope cleanup remains explicit.
- The forward index serves `check`. The reverse index serves `listObjects`. The scope index serves the list filter.

### 7.7 Mapping Scope onto the Tuple Model

A scope assignment becomes:

```
resource_type = <resource type>
resource_id   = <resource id>
relation      = "scope"
subject_type  = "SCOPE_NODE"
subject_id    = <scope node id>
subject_relation = null
```

The scope filter predicate becomes:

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

This is the same query shape as the previous design, with two additional equality predicates. Performance is unchanged because the index starts with the same leading columns and the new predicates are cheap.

### 7.8 Query Helper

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

Semantics are unchanged from the previous design:

- Unrestricted boundary returns a conjunction and never touches the tuple table.
- Empty boundary returns a disjunction.
- Bounded boundary returns the `EXISTS` subquery shown above.

### 7.9 Enforcement

`ScopedAccessGuard` is retained. Internally it delegates to the configured `AuthorizationModel`.

```java
public class ScopedAccessGuard {

    private final AuthorizationModel authorizationModel;

    public void assertReadable(
            TenantId tenantId, ResourceRef resource, SubjectRef subject, ScopeBoundary boundary);

    public boolean isReadable(
            TenantId tenantId, ResourceRef resource, SubjectRef subject, ScopeBoundary boundary);
}
```

Behavior:

- Null boundary throws `ScopedResourceNotFoundException`.
- Unrestricted boundary passes.
- Empty boundary throws.
- Otherwise the guard invokes `AuthorizationModel.check`.
- Out-of-scope reads return 404 at the REST layer, not 403.

### 7.10 Lifecycle

| Event | Action |
|---|---|
| Assign a scope | Validate the scope node belongs to the tenant, write the tuple, publish `RESOURCE_SCOPE_ASSIGNED`. Idempotent through the unique constraint. |
| Revoke a scope | Delete the tuple and publish `RESOURCE_SCOPE_REVOKED`. Missing tuple is a no-op. |
| Delete a resource | Caller deletes tuples for the resource. Documented obligation, as before. |
| Delete a scope node | Delete tuples whose subject is that scope node, inside the existing deletion transaction. |
| Move a scope node | No tuple changes. The query joins the live `ScopeNode.path`. |

New events:

```java
public static final String RESOURCE_SCOPE_ASSIGNED = "RESOURCE_SCOPE_ASSIGNED";
public static final String RESOURCE_SCOPE_REVOKED  = "RESOURCE_SCOPE_REVOKED";
```

These names are scope-specific even though the underlying storage is a generic relation tuple. The event vocabulary is intentionally narrower than the storage model, because only the scope relation can be written through the public API in this release.

### 7.11 Multi-Tenancy

- Every tuple carries a tenant ID.
- Every read and write filters by tenant.
- The boundary tenant must match the tuple tenant and the scope node tenant.
- A platform superadmin bypasses scope filtering but remains subject to upstream tenant selection.

### 7.12 Security

- Fail-closed on null, empty, or missing boundaries.
- The scope predicate is part of the paged specification, so the count query is filtered too.
- Out-of-scope reads return 404.
- Depth limits and cycle detection are required only when graph traversal is introduced. Reserve the configuration fields now so the contract does not change later.
- Decision audit logging is still recommended and is independent of the storage model.

### 7.13 Testing

The test plan from the previous design carries over with renamed classes. Add:

- Tuple round-trip and uniqueness tests.
- Reverse-index lookup tests.
- A test asserting that a non-scope relation does not affect scope filtering.
- A schema-compatibility test asserting that the table accepts userset subjects, even though the library does not produce them yet.

### 7.14 Migration

The scope-specific design has not been implemented, so adopting the tuple table costs nothing today.

If a deployment has already created `iam_resource_scope`, the migration is mechanical:

```sql
INSERT INTO iam_relation_tuple
    (id, tenant_id, resource_type, resource_id, relation,
     subject_type, subject_id, subject_relation, created_at, created_by)
SELECT id, tenant_id, resource_type, resource_id, 'scope',
       'SCOPE_NODE', scope_node_id, '', created_at, created_by
FROM iam_resource_scope;
```

Then drop the old table.

## 8. Appendix — What Full ReBAC Would Require

This appendix records the cost of Option B so the decision is documented.

### 8.1 Schema Language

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

### 8.2 Evaluator

The evaluator must support:

- Direct relations.
- Computed usersets.
- Tuple-to-userset traversal.
- Union, intersection, and exclusion.
- Wildcard subjects.
- Cycle detection and a maximum depth.
- Batched reads to avoid N+1 queries.
- Per-request memoization.

Implementing this correctly is the core difficulty. Subtle bugs in exclusion or cycle handling become authorization bypasses.

### 8.3 APIs

- `check(object, relation, subject)`.
- `expand(object, relation)` returning a userset tree.
- `listObjects(subject, relation, type)`, or `lookupResources`.
- Tuple CRUD with validation against the schema.

### 8.4 Consistency and Caching

A single relational database gives read-your-writes within a transaction. Multi-instance deployments need a caching strategy and a decision about staleness. Zanzibar solves this with zookies; a library on a shared database can avoid the problem by reading through to the database. Any cache must be invalidated on tuple writes.

### 8.5 Why This Is Not Recommended Here

- It duplicates mature open-source engines with far more testing.
- It expands the compatibility surface of the library permanently.
- It serves a need most consumers of an IAM starter do not have.
- It raises the correctness risk of the most security-sensitive code in the library.

If a consumer needs Level 2 or Level 3, the right answer is to integrate OpenFGA or SpiceDB through the `AuthorizationModel` SPI, not to grow the library into an authorization server.

## 9. Decision Record

**Decision:** Replace the scope-specific association table with a generic relation-tuple table. Implement only the `scope` relation in this release. Expose an `AuthorizationModel` SPI.

**Rationale:** It preserves the simplicity and performance of scoped access while removing the future migration barrier to ReBAC. It avoids the cost and risk of building a graph engine in an embedded library.

**Consequences:**

- Slightly more concepts in the public API.
- The tuple table becomes a stable compatibility surface.
- Consumers who need full ReBAC can supply their own model or delegate to an external engine.

**Revisit when:** a consumer requires ownership, sharing, delegation, or nested group traversal. At that point, evaluate an OpenFGA or SpiceDB adapter before building an evaluator.

## 10. Resolved Decisions

No open questions remain for Phase 1 through Phase 5.

- **R1. Event naming.** The events are scope-specific: `RESOURCE_SCOPE_ASSIGNED` and `RESOURCE_SCOPE_REVOKED`. The storage model remains generic, but the event vocabulary stays narrow because only the scope relation is writable in this release.
- **R2. Scope relation name.** The built-in relation is named `scope`. It stays unqualified so tuples read naturally and match the existing scope vocabulary. Consumers that need to avoid collisions can namespace their own relations.
- **R3. Subject relation representation.** The domain model uses `null` for a direct subject. The persistence adapter normalizes the absent relation to an empty string, so the unique constraint stays portable and unambiguous.
- **R4. Guard subject.** `ScopedAccessGuard` accepts a `SubjectRef` from the first release. This avoids a public signature change when graph traversal is introduced.
- **R5. Schema abstraction.** The `AuthorizationSchema` interface is deferred until Level 2 is actually planned. Nothing from Phase 1 through Phase 5 depends on it.
- **R6. Scope node deletion.** `ScopeHierarchyService.deleteNode` deletes dependent relation tuples inside the existing deletion transaction. Dangling tuples are a correctness bug and must not survive the delete.

## 11. Implementation Notes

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

Verification:

- Unit tests cover boundaries, tuples, the authorization model, the adapter, the specifications, the service, the guard, and scope-aware user reads.
- `ResourceScopePersistenceIT` covers Postgres persistence, idempotent assignment, cross-tenant rejection, boundary filtering, fail-closed behavior, revoke-all, revoke-one, scope-node deletion cleanup, scoped user creation with tuple cleanup on deletion, and `AuthorizationModel.listObjects`.
