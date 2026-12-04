# Module 04: ed-iam-management

`ed-iam-management` provides the persistence implementations, administrative domain services, isolated database schema migrations, and turnkey REST management APIs for users, roles, groups, and organizational scope hierarchies.

---

## 1. Architectural Position

`ed-iam-management` houses both inbound driving REST adapters and outbound driven persistence adapters:

```
 HTTP /api/v1/{users, roles, groups, scopes}
                     │
                     ▼
 ┌────────────────────────────────────────────────────────┐
 │ Inbound REST Adapters (@RestController)                │
 │   UserController, RoleController, GroupController,     │
 │   ScopeController, IamExceptionHandler                 │
 └───────────────────┬────────────────────────────────────┘
                     │ (Commands & Queries)
                     ▼
 ┌────────────────────────────────────────────────────────┐
 │ Application Services (Use Case Implementations)        │
 │   UserManagementService, RoleManagementService,        │
 │   GroupManagementService, ScopeHierarchyService        │
 └───────────────────┬────────────────────────────────────┘
                     │ (Domain Repositories SPI)
                     ▼
 ┌────────────────────────────────────────────────────────┐
 │ Outbound Persistence Adapters                          │
 │   UserRepositoryAdapter, RoleRepositoryAdapter, etc.   │
 └───────────────────┬────────────────────────────────────┘
                     │ (JPA Operations)
                     ▼
 ┌────────────────────────────────────────────────────────┐
 │ Spring Data JPA Repositories & Entities                │
 │   UserJpaRepository, UserJpaEntity (iam_user), etc.    │
 └───────────────────┬────────────────────────────────────┘
                     │
                     ▼
 ┌────────────────────────────────────────────────────────┐
 │ Liquibase Migrations (Isolated iam_* tables)           │
 │   IamLiquibaseAutoConfiguration (db.changelog-iam.json)│
 └────────────────────────────────────────────────────────┘
```

---

## 2. Key Mechanisms

### 2.1 Isolated Schema Migrations (`iam_*`)
`IamLiquibaseAutoConfiguration` runs module-specific changelogs (`db.changelog-iam.json`) against the database.
* All tables are prefixed with `iam_` (`iam_user`, `iam_role`, `iam_group`, `iam_scope_node`, `iam_user_role_assignment`, etc.).
* Zero foreign-key coupling to host-application tables, guaranteeing collision-free operation in shared databases.

### 2.2 Hierarchical Tree Operations (`ScopeHierarchyService`)
Manages tree manipulations for organizational units:
* Node creation automatically computes the materialized path: `/rootId/parentId/newId/`.
* Moving subtrees (`moveScopeNode`) recalculates all descendant materialized paths in a single transactional batch.
* Prevents cyclical parenting and invalid tree states.

### 2.3 Resource Scoping via Relation Tuples (`ResourceScopeService`)
Generic, resource-agnostic scoping built on a ReBAC-ready tuple store:
* A row in `iam_relation_tuple` records `<resourceType>:<resourceId>#scope@SCOPE_NODE:<scopeNodeId>`. The relation is `scope`; the storage shape accommodates future relations.
* `ScopeBoundary` (from `CurrentActor`) describes what a bounded actor can see. An empty boundary matches nothing (fail-closed); an unrestricted boundary skips filtering.
* `TupleSpecifications.withinScope` joins tuples against live `iam_scope_node` materialized paths, so moving a subtree needs no tuple rewrite.
* `ScopedAccessGuard` answers single-resource checks and raises `ScopedResourceNotFoundException`, which surfaces as HTTP 404 rather than 403.
* `ScopeHierarchyService.deleteNode` removes dependent tuples in the same transaction.
* `UserVisibilityPolicy` centralizes boundary resolution and visibility assertions for user reads, role assignment, and deletion. A bounded actor cannot touch an out-of-scope user.
* `ScopedUserCreationService` writes a new user's scope tuples in the same transaction as the user row. `POST /api/v1/users` accepts optional `scopeNodeIds`. A bounded actor with more than one scope node must supply them explicitly; a single-node boundary is used as the default; a node outside the boundary is rejected with 403. The requirement applies only while scope enforcement is active.
* `UserManagementService.deleteUser` removes every tuple for the deleted user in the same transaction, so no dangling tuples remain.

### 2.4 Management Endpoints Toggle
Host applications can disable the built-in REST controllers while retaining the underlying service and repository beans by setting:
```yaml
iam:
  management:
    endpoints:
      enabled: false  # Disables @RestController beans, keeps services active
```

---

## 3. Key Classes & Responsibilities Reference Table

### 3.1 REST Controllers & Exception Advice (`adapter.rest`)

| Class / Record | Architectural Role | Objective & Responsibility |
|---|---|---|
| `UserController` | Driving REST Controller | Exposes `/api/v1/users` for user creation, status changes, role assignments, group memberships, and resource scope assignment (`/api/v1/users/{id}/scopes`). |
| `RoleController` | Driving REST Controller | Exposes `/api/v1/roles` for creating custom tenant roles, updating permissions, and listing roles. |
| `PermissionController` | Driving REST Controller | Exposes `/api/v1/permissions` for querying the permission catalog, creating tenant-scoped custom permissions, and updating/deleting permissions. |
| `GroupController` | Driving REST Controller | Exposes `/api/v1/groups` for managing groups, group members, and group-level role assignments. |
| `ScopeController` | Driving REST Controller | Exposes `/api/v1/scopes` for tree hierarchies, creating child nodes, moving subtrees, and querying trees. |
| `IamExceptionHandler` | REST Exception Advice | `@RestControllerAdvice` mapping domain exceptions (`UserNotFoundException`, `AccessDeniedException`, etc.) to standard HTTP responses (RFC 7807 Problem Details). |
| `*ManagementDtos` | REST DTO Records | Request and response payload records: `UserManagementDtos`, `RoleManagementDtos`, `GroupManagementDtos`, `ScopeManagementDtos`, `PermissionManagementDtos`. |

### 3.2 Application Services (`application.service`)

| Class / Record | Architectural Role | Objective & Responsibility |
|---|---|---|
| `UserManagementService` | Application Service | Implements `ManageUserUseCase`. Orchestrates user lifecycle, password hashing, and user-role-group bindings. |
| `RoleManagementService` | Application Service | Implements `ManageRoleUseCase`. Manages role CRUD and prevents unauthorized modification of system-protected roles. |
| `PermissionManagementService` | Application Service | Implements `ManagePermissionUseCase`. Manages the permission catalog, custom permissions, and system permission immutability. |
| `GroupManagementService` | Application Service | Implements `ManageGroupUseCase`. Handles group CRUD, user membership additions/removals, and group roles. |
| `ScopeHierarchyService` | Application Service | Implements `ManageScopeUseCase`. Manages tree hierarchies, path generation, cyclical move prevention, tree assembly, and dependent tuple cleanup on node deletion. |
| `ResourceScopeService` | Application Service | Implements `ManageResourceScopeUseCase`. Validates tenant ownership, writes idempotent `scope` tuples, revokes assignments, and publishes scope events. |
| `ScopeAuthorizationModel` | Application Service | Built-in `AuthorizationModel`. Evaluates `check` and `listObjects` against the actor's `ScopeBoundary`. |
| `ScopedAccessGuard` | Application Service | Enforces single-resource visibility and raises `ScopedResourceNotFoundException` for out-of-scope reads. |
| `UserVisibilityPolicy` | Application Service | Resolves the current actor boundary and hides out-of-scope users from reads, role assignment, and deletion. |
| `ScopedUserCreationService` | Application Service | Creates a user and writes its scope tuples atomically, validating boundary coverage. |

### 3.3 Persistence Entities & Adapters (`adapter.persistence`)

| Class / Record | Architectural Role | Objective & Responsibility |
|---|---|---|
| `UserJpaEntity` | JPA Entity | Maps to table `iam_user`. |
| `RoleJpaEntity` | JPA Entity | Maps to table `iam_role`. |
| `PermissionJpaEntity` | JPA Entity | Maps to table `iam_permission`. |
| `GroupJpaEntity` | JPA Entity | Maps to table `iam_group`. |
| `ScopeNodeJpaEntity` | JPA Entity | Maps to table `iam_scope_node`. |
| `RelationTupleJpaEntity` | JPA Entity | Maps to table `iam_relation_tuple`; stores generic `<resource>#relation@subject` rows. |
| `*AssignmentJpaEntity` | JPA Entities | Relationship mappings: `UserRoleAssignmentJpaEntity`, `GroupRoleAssignmentJpaEntity`, `UserGroupMembershipJpaEntity`, `UserIdentityJpaEntity`. |
| `*JpaRepository` | Spring Data Repositories | Spring Data interfaces extending `JpaRepository` and `JpaSpecificationExecutor`. |
| `UserSpecifications` | Query Specification | Dynamic JPA Criteria specifications for filtering users by status, email, or creation date. |
| `TupleSpecifications` | Query Specification | Applies a `ScopeBoundary` to any entity via an `EXISTS` subquery over `iam_relation_tuple` joined to `iam_scope_node`. |
| `*RepositoryAdapter` | Driven Persistence Adapters | Implements core repository SPIs (`UserRepositoryAdapter`, `RoleRepositoryAdapter`, `PermissionRepositoryAdapter`, etc.), translating between JPA entities and pure domain models. |

### 3.4 AutoConfiguration Classes

| Class / Record | Architectural Role | Objective & Responsibility |
|---|---|---|
| `IamManagementAutoConfiguration` | Spring AutoConfiguration | Registers management services and REST controllers conditionally based on `iam.management.endpoints.enabled`. |
| `IamScopeAutoConfiguration` | Spring AutoConfiguration | Configures `ScopeHierarchyService`, `ScopeController`, `RelationTupleRepositoryAdapter`, `ResourceScopeService`, `ScopeAuthorizationModel`, and `ScopedAccessGuard`. |
| `IamLiquibaseAutoConfiguration` | Spring AutoConfiguration | Executes isolated Liquibase migrations for `iam_*` tables. |
| `IamSecurityAutoConfiguration` | Spring AutoConfiguration | Configures management security rules. |
