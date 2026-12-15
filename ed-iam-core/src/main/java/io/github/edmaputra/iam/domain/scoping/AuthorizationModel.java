package io.github.edmaputra.iam.domain.scoping;

import java.util.Set;
import java.util.UUID;

/**
 * Pluggable authorization model. Implementations decide whether a subject holds a relation on a
 * resource, and which resources of a type are reachable.
 *
 * <p>The built-in implementation is scope-based. A future implementation may traverse a relation
 * graph, and an adapter may delegate to an external engine such as OpenFGA or SpiceDB.</p>
 *
 * @author edmaputra
 * @since 0.15.0
 */
public interface AuthorizationModel {

	/**
	 * Checks whether the subject holds the relation on the resource.
	 *
	 * @param request the check request
	 * @return true if the relation is held
	 */
	boolean check(CheckRequest request);

	/**
	 * Lists the resource identifiers of a type reachable by the subject.
	 *
	 * @param request the list request
	 * @return set of resource identifiers
	 */
	Set<UUID> listObjects(ListObjectsRequest request);
}
