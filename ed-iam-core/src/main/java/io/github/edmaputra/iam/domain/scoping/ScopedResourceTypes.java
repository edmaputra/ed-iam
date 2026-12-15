package io.github.edmaputra.iam.domain.scoping;

/**
 * Well-known {@link ResourceType} constants used by the built-in IAM authorization model.
 * Consumers may define additional types with {@link ResourceType#of(String)}.
 *
 * @author edmaputra
 * @since 0.15.0
 */
public final class ScopedResourceTypes {

	private ScopedResourceTypes() {}

	public static final ResourceType USER = new ResourceType("USER");
	public static final ResourceType GROUP = new ResourceType("GROUP");
	public static final ResourceType ROLE = new ResourceType("ROLE");
	public static final ResourceType SESSION = new ResourceType("SESSION");
	public static final ResourceType PATIENT = new ResourceType("PATIENT");
	public static final ResourceType SCOPE_NODE = new ResourceType("SCOPE_NODE");
}
