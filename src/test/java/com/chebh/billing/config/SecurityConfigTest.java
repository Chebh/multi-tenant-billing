package com.chebh.billing.config;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;

class SecurityConfigTest {

	private static final String ISSUER = "https://billing.test/";
	private static final String AUDIENCE = "billing-test";

	@Test
	void localProfileRejectsTokenSignedWithDifferentSecret() throws Exception {
		byte[] configuredSecret = "configured-key-012345678901234567890".getBytes(StandardCharsets.UTF_8);
		byte[] differentSecret = "different-key-0123456789012345678901".getBytes(StandardCharsets.UTF_8);
		String token = signToken(differentSecret);
		var decoder = new SecurityConfig().localJwtDecoder(
				Base64.getEncoder().encodeToString(configuredSecret), ISSUER, AUDIENCE);

		assertThrows(JwtException.class, () -> decoder.decode(token));
	}

	private String signToken(byte[] secret) throws Exception {
		var encoder = Base64.getUrlEncoder().withoutPadding();
		String header = encoder.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}"
				.getBytes(StandardCharsets.UTF_8));
		String payload = encoder.encodeToString(("""
				{"sub":"local-test","iss":"%s","aud":"%s","exp":%d}
				""").formatted(ISSUER, AUDIENCE, Instant.now().plusSeconds(300).getEpochSecond())
				.getBytes(StandardCharsets.UTF_8));
		String input = header + "." + payload;
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret, "HmacSHA256"));
		return input + "." + encoder.encodeToString(mac.doFinal(input.getBytes(StandardCharsets.US_ASCII)));
	}
}
