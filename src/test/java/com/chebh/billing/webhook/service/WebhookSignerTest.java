package com.chebh.billing.webhook.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;

class WebhookSignerTest {

	@Test
	void signsTimestampAndBodyWithHmacSha256() {
		WebhookSigner signer = new WebhookSigner();

		assertEquals("t=1700000000,v1=af784f27423c462e20039559cd4264140f7b7ed4c9090e26fd663faa5eeb8dda",
				signer.signature("secret", 1700000000, "{\"id\":\"evt_1\"}"));
	}

	@Test
	void receiverRejectsStaleOrTamperedDelivery() throws Exception {
		long now = 1_700_000_000L;
		String body = "{\"id\":\"evt_1\"}";
		String signature = new WebhookSigner().signature("secret", now, body);

		assertTrue(verify("secret", signature, body, now));
		assertFalse(verify("secret", signature, body, now + 301));
		assertFalse(verify("secret", signature, body, now - 301));
		assertFalse(verify("secret", signature, body + " ", now));
		assertFalse(verify("wrong-secret", signature, body, now));
	}

	private boolean verify(String secret, String header, String body, long now) throws Exception {
		String[] parts = header.split(",", -1);
		if (parts.length != 2 || !parts[0].startsWith("t=") || !parts[1].startsWith("v1=")) {
			return false;
		}
		long timestamp;
		byte[] received;
		try {
			timestamp = Long.parseLong(parts[0].substring(2));
			received = HexFormat.of().parseHex(parts[1].substring(3));
		} catch (IllegalArgumentException ex) {
			return false;
		}
		if (timestamp < now - 300 || timestamp > now + 300) {
			return false;
		}
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		byte[] expected = mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8));
		return MessageDigest.isEqual(expected, received);
	}
}
