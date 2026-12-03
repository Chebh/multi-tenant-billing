package com.chebh.billing.webhook.service;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

import org.springframework.stereotype.Component;

import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ErrorCode;

@Component
public class WebhookUrlValidator {

	public URI validate(String value) {
		try {
			URI uri = URI.create(value);
			String host = uri.getHost();
			if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
					|| uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)
					|| host.equalsIgnoreCase("localhost") || host.endsWith(".local")) {
				throw new IllegalArgumentException();
			}
			for (InetAddress address : InetAddress.getAllByName(host)) {
				if (isNonPublic(address)) {
					throw new IllegalArgumentException();
				}
			}
			return uri;
		} catch (IllegalArgumentException | UnknownHostException exception) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"Webhook URLs must resolve to public hosts and use HTTPS on the default port");
		}
	}

	private boolean isNonPublic(InetAddress address) {
		if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
				|| address.isSiteLocalAddress() || address.isMulticastAddress()) {
			return true;
		}
		if (address instanceof Inet6Address) {
			byte first = address.getAddress()[0];
			return (first & 0xFE) == 0xFC;
		}
		return false;
	}
}
