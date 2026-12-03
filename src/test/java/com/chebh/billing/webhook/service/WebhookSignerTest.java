package com.chebh.billing.webhook.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WebhookSignerTest {

	@Test
	void signsTimestampAndBodyWithHmacSha256() {
		WebhookSigner signer = new WebhookSigner();

		assertEquals("t=1700000000,v1=af784f27423c462e20039559cd4264140f7b7ed4c9090e26fd663faa5eeb8dda",
				signer.signature("secret", 1700000000, "{\"id\":\"evt_1\"}"));
	}
}
