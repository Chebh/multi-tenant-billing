package com.chebh.billing.webhook.service;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

import org.springframework.stereotype.Component;

import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ErrorCode;

@Component
public class WebhookUrlValidator {

	public URI validate(String value) {
		URI uri;
		try {
			uri = URI.create(value);
		} catch (IllegalArgumentException exception) {
			throw invalidWebhookUrl(exception);
		}
		String host = uri.getHost();
		if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
				|| uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)
				|| host.equalsIgnoreCase("localhost") || host.toLowerCase(Locale.ROOT).endsWith(".local")) {
			throw invalidWebhookUrl(null);
		}
		try {
			resolvePublicAddresses(host);
			return uri;
		} catch (UnknownHostException exception) {
			throw invalidWebhookUrl(exception);
		}
	}

	public InetAddress[] resolvePublicAddresses(String host) throws UnknownHostException {
		InetAddress[] addresses = InetAddress.getAllByName(host);
		if (addresses.length == 0) {
			throw new UnknownHostException("Webhook host did not resolve");
		}
		for (InetAddress address : addresses) {
			if (isNonPublic(address)) {
				throw new UnknownHostException("Webhook host resolved to a non-public address");
			}
		}
		return addresses;
	}

	private BusinessException invalidWebhookUrl(Throwable cause) {
		String message = "Webhook URLs must resolve only to public hosts and use HTTPS on the default port";
		if (cause == null) {
			return new BusinessException(ErrorCode.VALIDATION_ERROR, message);
		}
		return new BusinessException(ErrorCode.VALIDATION_ERROR, message, cause);
	}

	private boolean isNonPublic(InetAddress address) {
		if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
				|| address.isSiteLocalAddress() || address.isMulticastAddress()) {
			return true;
		}
		byte[] bytes = address.getAddress();
		if (address instanceof Inet6Address) {
			return (bytes[0] & 0xE0) != 0x20
					|| (bytes[0] == 0x20 && bytes[1] == 0x01
							&& bytes[2] == 0x0D && bytes[3] == (byte) 0xB8);
		}
		int first = Byte.toUnsignedInt(bytes[0]);
		int second = Byte.toUnsignedInt(bytes[1]);
		int third = Byte.toUnsignedInt(bytes[2]);
		return first == 0 || first == 10 || first == 127
				|| (first == 100 && second >= 64 && second <= 127)
				|| (first == 169 && second == 254)
				|| (first == 172 && second >= 16 && second <= 31)
				|| (first == 192 && second == 168)
				|| (first == 192 && second == 0 && (third == 0 || third == 2))
				|| (first == 198 && (second == 18 || second == 19 || (second == 51 && third == 100)))
				|| (first == 203 && second == 0 && third == 113)
				|| first >= 224;
	}

}
