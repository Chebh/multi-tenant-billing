package com.chebh.billing.webhook.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class WebhookSecretCipher {

	private static final String PREFIX = "enc:v1:";
	private static final int NONCE_LENGTH = 12;
	private static final int TAG_LENGTH_BITS = 128;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final SecretKeySpec currentKey;
	private final SecretKeySpec previousKey;

	public WebhookSecretCipher(
			@Value("${billing.webhook.encryption-key}") String encodedCurrentKey,
			@Value("${billing.webhook.previous-encryption-key:}") String encodedPreviousKey) {
		currentKey = decodeKey(encodedCurrentKey, "WEBHOOK_ENCRYPTION_KEY");
		previousKey = encodedPreviousKey == null || encodedPreviousKey.isBlank()
				? null
				: decodeKey(encodedPreviousKey, "WEBHOOK_ENCRYPTION_KEY_PREVIOUS");
	}

	public String encrypt(String plaintext) {
		byte[] nonce = new byte[NONCE_LENGTH];
		RANDOM.nextBytes(nonce);
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, currentKey, new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
			byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
			return PREFIX + Base64.getUrlEncoder().withoutPadding()
					.encodeToString(ByteBuffer.allocate(nonce.length + encrypted.length)
							.put(nonce).put(encrypted).array());
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("Unable to encrypt webhook signing secret", exception);
		}
	}

	public String decrypt(String storedValue) {
		if (!storedValue.startsWith(PREFIX)) {
			return storedValue;
		}
		byte[] ciphertext;
		try {
			ciphertext = Base64.getUrlDecoder().decode(storedValue.substring(PREFIX.length()));
			if (ciphertext.length <= NONCE_LENGTH) {
				throw new IllegalArgumentException("Invalid encrypted webhook secret");
			}
		} catch (IllegalArgumentException exception) {
			throw new IllegalStateException("Unable to decrypt webhook signing secret", exception);
		}

		try {
			return decrypt(ciphertext, currentKey);
		} catch (AEADBadTagException currentKeyFailure) {
			if (previousKey == null) {
				throw new IllegalStateException("Unable to decrypt webhook signing secret", currentKeyFailure);
			}
			try {
				return decrypt(ciphertext, previousKey);
			} catch (GeneralSecurityException | IllegalArgumentException previousKeyFailure) {
				currentKeyFailure.addSuppressed(previousKeyFailure);
				throw new IllegalStateException("Unable to decrypt webhook signing secret", currentKeyFailure);
			}
		} catch (GeneralSecurityException | IllegalArgumentException exception) {
			throw new IllegalStateException("Unable to decrypt webhook signing secret", exception);
		}
	}

	public boolean isEncrypted(String storedValue) {
		return storedValue.startsWith(PREFIX);
	}

	private static SecretKeySpec decodeKey(String encodedKey, String environmentVariable) {
		byte[] keyBytes;
		try {
			keyBytes = Base64.getDecoder().decode(encodedKey);
		} catch (IllegalArgumentException exception) {
			throw new IllegalStateException(environmentVariable + " must be Base64 encoded", exception);
		}
		if (keyBytes.length != 32) {
			throw new IllegalStateException(environmentVariable + " must decode to exactly 32 bytes");
		}
		return new SecretKeySpec(keyBytes, "AES");
	}

	private static String decrypt(byte[] ciphertext, SecretKeySpec key) throws GeneralSecurityException {
		ByteBuffer buffer = ByteBuffer.wrap(ciphertext);
		byte[] nonce = new byte[NONCE_LENGTH];
		buffer.get(nonce);
		byte[] encrypted = new byte[buffer.remaining()];
		buffer.get(encrypted);

		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
		return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
	}
}
