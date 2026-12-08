package io.github.edmaputra.iam.adapter.rest;

import java.net.URI;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import io.github.edmaputra.iam.domain.exception.AccessDeniedException;
import io.github.edmaputra.iam.domain.exception.AuthenticationException;
import io.github.edmaputra.iam.domain.exception.GroupNotFoundException;
import io.github.edmaputra.iam.domain.exception.PermissionNotFoundException;
import io.github.edmaputra.iam.domain.exception.RoleNotFoundException;
import io.github.edmaputra.iam.domain.exception.ScopeNodeNotFoundException;
import io.github.edmaputra.iam.domain.exception.ScopedResourceNotFoundException;
import io.github.edmaputra.iam.domain.exception.UserNotFoundException;

/**
 * Controller advice handling IAM domain exceptions and mapping them to RFC 9457 {@link ProblemDetail} responses.
 *
 * @author edmaputra
 * @since 0.0.1
 */
@RestControllerAdvice(basePackages = "io.github.edmaputra.iam")
public class IamExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(IamExceptionHandler.class);

	private static final List<String> SENSITIVE_FIELD_NAMES = List.of(
			"password", "secret", "token", "apikey", "api_key", "credential", "privatekey", "private_key"
	);

	/**
	 * Handles authentication exceptions and returns HTTP 401 Unauthorized.
	 *
	 * @param ex      the authentication exception
	 * @param request the optional HTTP servlet request
	 * @return RFC 9457 problem detail with HTTP 401
	 */
	@ExceptionHandler(AuthenticationException.class)
	public ProblemDetail handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, ex.getMessage());
		problem.setTitle("Authentication Failed");
		problem.setType(URI.create("https://api.edmaputra.github.io/problems/authentication-failed"));
		if (request != null) {
			problem.setInstance(URI.create(request.getRequestURI()));
		}
		return problem;
	}

	public ProblemDetail handleAuthentication(AuthenticationException ex) {
		return handleAuthentication(ex, null);
	}

	/**
	 * Handles access denied exceptions and returns HTTP 403 Forbidden.
	 *
	 * @param ex      the access denied exception
	 * @param request the optional HTTP servlet request
	 * @return RFC 9457 problem detail with HTTP 403
	 */
	@ExceptionHandler(AccessDeniedException.class)
	public ProblemDetail handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.getMessage());
		problem.setTitle("Access Denied");
		problem.setType(URI.create("https://api.edmaputra.github.io/problems/access-denied"));
		if (request != null) {
			problem.setInstance(URI.create(request.getRequestURI()));
		}
		return problem;
	}

	public ProblemDetail handleAccessDenied(AccessDeniedException ex) {
		return handleAccessDenied(ex, null);
	}

	/**
	 * Handles not found exceptions and returns HTTP 404 Not Found.
	 *
	 * @param ex      the entity not found exception
	 * @param request the optional HTTP servlet request
	 * @return RFC 9457 problem detail with HTTP 404
	 */
	@ExceptionHandler({
			UserNotFoundException.class,
			RoleNotFoundException.class,
			PermissionNotFoundException.class,
			ScopeNodeNotFoundException.class,
			ScopedResourceNotFoundException.class,
			GroupNotFoundException.class
	})
	public ProblemDetail handleNotFound(RuntimeException ex, HttpServletRequest request) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
		problem.setTitle("Resource Not Found");
		problem.setType(URI.create("https://api.edmaputra.github.io/problems/resource-not-found"));
		if (request != null) {
			problem.setInstance(URI.create(request.getRequestURI()));
		}
		return problem;
	}

	public ProblemDetail handleNotFound(RuntimeException ex) {
		return handleNotFound(ex, null);
	}

	/**
	 * Handles validation exceptions and returns RFC 9457 HTTP 422 Unprocessable Entity with structured field errors.
	 *
	 * @param ex      the method argument validation exception
	 * @param request the current HTTP servlet request
	 * @return RFC 9457 problem detail with HTTP 422 and validation errors
	 */
	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ProblemDetail handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
		List<Map<String, Object>> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
				.map(fe -> Map.<String, Object>of(
						"field", fe.getField(),
						"message", fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "",
						"rejectedValue", isSensitiveField(fe.getField())
								? "[PROTECTED]"
								: (fe.getRejectedValue() != null ? fe.getRejectedValue() : "null")
				))
				.toList();

		ProblemDetail problem = ProblemDetail.forStatusAndDetail(
				HttpStatus.UNPROCESSABLE_CONTENT,
				"Request contains %d validation errors.".formatted(fieldErrors.size())
		);
		problem.setTitle("Validation Failed");
		problem.setType(URI.create("https://api.edmaputra.github.io/problems/validation-error"));
		if (request != null) {
			problem.setInstance(URI.create(request.getRequestURI()));
		}
		problem.setProperty("errors", fieldErrors);
		return problem;
	}

	/**
	 * Handles illegal argument or state exceptions and returns HTTP 400 Bad Request.
	 *
	 * @param ex      the bad request exception
	 * @param request the optional HTTP servlet request
	 * @return RFC 9457 problem detail with HTTP 400
	 */
	@ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
	public ProblemDetail handleBadRequest(Exception ex, HttpServletRequest request) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
		problem.setTitle("Bad Request");
		problem.setType(URI.create("https://api.edmaputra.github.io/problems/bad-request"));
		if (request != null) {
			problem.setInstance(URI.create(request.getRequestURI()));
		}
		return problem;
	}

	public ProblemDetail handleBadRequest(Exception ex) {
		return handleBadRequest(ex, null);
	}

	/**
	 * Handles Spring web ResponseStatusException, preserving status code and reason.
	 *
	 * @param ex      the response status exception
	 * @param request the optional HTTP servlet request
	 * @return RFC 9457 problem detail with corresponding status
	 */
	@ExceptionHandler(ResponseStatusException.class)
	public ProblemDetail handleResponseStatus(ResponseStatusException ex, HttpServletRequest request) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatusCode(), ex.getReason());
		if (request != null) {
			problem.setInstance(URI.create(request.getRequestURI()));
		}
		return problem;
	}

	public ProblemDetail handleResponseStatus(ResponseStatusException ex) {
		return handleResponseStatus(ex, null);
	}

	/**
	 * Handles unexpected runtime exceptions and returns HTTP 500 Internal Server Error without leaking internal details.
	 *
	 * @param ex      the unexpected exception
	 * @param request the optional HTTP servlet request
	 * @return RFC 9457 problem detail with HTTP 500
	 */
	@ExceptionHandler(Exception.class)
	public ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
		log.error("An unexpected error occurred while processing request: {}", ex.getMessage(), ex);
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(
				HttpStatus.INTERNAL_SERVER_ERROR,
				"An unexpected error occurred. Please contact system support.");
		problem.setTitle("Internal Server Error");
		problem.setType(URI.create("https://api.edmaputra.github.io/problems/internal-server-error"));
		if (request != null) {
			problem.setInstance(URI.create(request.getRequestURI()));
		}
		return problem;
	}

	public ProblemDetail handleUnexpected(Exception ex) {
		return handleUnexpected(ex, null);
	}

	private static boolean isSensitiveField(String fieldName) {
		if (fieldName == null) {
			return false;
		}
		String lower = fieldName.toLowerCase();
		return SENSITIVE_FIELD_NAMES.stream().anyMatch(lower::contains);
	}
}
