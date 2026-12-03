package io.github.edmaputra.iam.domain.repository;

import java.util.Optional;

import io.github.edmaputra.iam.domain.model.PageQuery;
import io.github.edmaputra.iam.domain.model.PagedResult;
import io.github.edmaputra.iam.domain.model.User;
import io.github.edmaputra.iam.domain.model.UserFilter;
import io.github.edmaputra.iam.domain.model.UserId;
import io.github.edmaputra.iam.domain.scoping.ScopeBoundary;

/**
 * Domain repository port for managing {@link User} entities.
 *
 * @author edmaputra
 * @since 0.0.1
 */
public interface UserRepository {

	/**
	 * Finds a user by unique identifier.
	 *
	 * @param id the unique user ID
	 * @return optional containing the user if found
	 */
	Optional<User> findById(UserId id);

	/**
	 * Finds a user by unique email address (case-insensitive).
	 *
	 * @param email the user email address
	 * @return optional containing the user if found
	 */
	Optional<User> findByEmail(String email);

	/**
	 * Checks if a user exists with the given email address (case-insensitive).
	 *
	 * @param email the email address to check
	 * @return true if an account exists with this email
	 */
	boolean existsByEmail(String email);

	/**
	 * Saves or updates a user entity.
	 *
	 * @param user the user to persist
	 * @return the persisted user
	 */
	User save(User user);

	/**
	 * Deletes a user by unique identifier.
	 *
	 * @param id the unique user ID
	 */
	void delete(UserId id);

	/**
	 * Retrieves a paginated list of users matching the specified filter criteria.
	 *
	 * @param filter    filter criteria
	 * @param pageQuery pagination parameters
	 * @return paginated user records
	 */
	PagedResult<User> findAll(UserFilter filter, PageQuery pageQuery);

	/**
	 * Retrieves a paginated list of users matching the filter and visible inside the scope boundary.
	 *
	 * <p>Implementations must filter rows by the boundary. Callers that only need the legacy,
	 * unfiltered behavior should call {@link #findAll(UserFilter, PageQuery)}. The default
	 * implementation refuses bounded queries rather than returning rows the boundary hides.</p>
	 *
	 * @param filter    filter criteria
	 * @param pageQuery pagination parameters
	 * @param boundary  the actor's scope boundary
	 * @return paginated user records visible inside the boundary
	 * @throws UnsupportedOperationException when the implementation cannot apply a bounded scope
	 */
	default PagedResult<User> findAll(UserFilter filter, PageQuery pageQuery, ScopeBoundary boundary) {
		if (boundary != null && !boundary.unrestricted()) {
			throw new UnsupportedOperationException(
					"Scoped user queries are not supported by this UserRepository implementation.");
		}
		return findAll(filter, pageQuery);
	}
}
