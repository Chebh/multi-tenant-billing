package com.chebh.billing.config;

import java.net.URI;
import java.util.Base64;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import tools.jackson.databind.ObjectMapper;

@Configuration
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper objectMapper) throws Exception {
		AuthenticationEntryPoint entryPoint = (request, response, exception) ->
				writeProblem(response, objectMapper, HttpStatus.UNAUTHORIZED, "Authentication is required");
		AccessDeniedHandler deniedHandler = (request, response, exception) ->
				writeProblem(response, objectMapper, HttpStatus.FORBIDDEN, "Access is denied");

		return http
				.csrf(csrf -> csrf.disable())
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(authorize -> authorize
						.requestMatchers("/actuator/health/**").permitAll()
						.requestMatchers(HttpMethod.POST,
								"/api/v1/invoices/*/write-off", "/api/v1/invoices/*/retry-payment")
						.hasAuthority("SCOPE_billing:admin")
						.requestMatchers(HttpMethod.POST, "/api/v1/tenants")
						.hasAuthority("SCOPE_billing:admin")
						.anyRequest().authenticated())
				.oauth2ResourceServer(oauth2 -> oauth2
						.jwt(Customizer.withDefaults())
						.authenticationEntryPoint(entryPoint))
				.exceptionHandling(exceptions -> exceptions
						.authenticationEntryPoint(entryPoint)
						.accessDeniedHandler(deniedHandler))
				.build();
	}

	@Bean
	@Profile("!local")
	JwtDecoder issuerJwtDecoder(
			@Value("${billing.security.jwt.jwk-set-uri:}") String jwkSetUri,
			@Value("${billing.security.jwt.issuer}") String issuer,
			@Value("${billing.security.jwt.audience}") String audience) {
		if (jwkSetUri.isBlank()) {
			throw new IllegalStateException("JWT_JWK_SET_URI is required unless the local profile is active");
		}
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri)
				.jwsAlgorithm(SignatureAlgorithm.RS256)
				.build();
		return configureValidators(decoder, issuer, audience);
	}

	@Bean
	@Profile("local")
	JwtDecoder localJwtDecoder(
			@Value("${billing.security.jwt.secret}") String encodedSecret,
			@Value("${billing.security.jwt.issuer}") String issuer,
			@Value("${billing.security.jwt.audience}") String audience) {
		byte[] secretBytes;
		try {
			secretBytes = Base64.getDecoder().decode(encodedSecret);
		} catch (IllegalArgumentException exception) {
			throw new IllegalStateException("JWT_SECRET must be a Base64-encoded key", exception);
		}
		if (secretBytes.length < 32) {
			throw new IllegalStateException("JWT_SECRET must decode to at least 32 bytes");
		}
		SecretKey secretKey = new SecretKeySpec(secretBytes, "HmacSHA256");
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey)
				.macAlgorithm(MacAlgorithm.HS256)
				.build();
		return configureValidators(decoder, issuer, audience);
	}

	private JwtDecoder configureValidators(NimbusJwtDecoder decoder, String issuer, String audience) {
		OAuth2TokenValidator<Jwt> audienceValidator = token -> token.getAudience().contains(audience)
				? OAuth2TokenValidatorResult.success()
				: OAuth2TokenValidatorResult.failure(
						new OAuth2Error("invalid_token", "Required audience is missing", null));
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
				JwtValidators.createDefaultWithIssuer(issuer), audienceValidator));
		return decoder;
	}

	private void writeProblem(jakarta.servlet.http.HttpServletResponse response, ObjectMapper objectMapper,
			HttpStatus status, String detail) throws java.io.IOException {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setType(URI.create("about:blank"));
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		objectMapper.writeValue(response.getOutputStream(), problem);
	}
}
