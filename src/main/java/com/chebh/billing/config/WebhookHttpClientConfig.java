package com.chebh.billing.config;

import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.chebh.billing.webhook.service.WebhookUrlValidator;

@Configuration
public class WebhookHttpClientConfig {

	@Bean(destroyMethod = "close")
	CloseableHttpClient webhookHttpClient(WebhookUrlValidator urlValidator) {
		var connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
				.setDnsResolver(new DnsResolver() {
					@Override
					public java.net.InetAddress[] resolve(String host) throws java.net.UnknownHostException {
						return urlValidator.resolvePublicAddresses(host);
					}

					@Override
					public String resolveCanonicalHostname(String host) {
						return host;
					}
				})
				.setDefaultConnectionConfig(ConnectionConfig.custom()
						.setConnectTimeout(Timeout.ofSeconds(5))
						.setSocketTimeout(Timeout.ofSeconds(15))
						.build())
				.build();
		RequestConfig requestConfig = RequestConfig.custom()
				.setConnectionRequestTimeout(Timeout.ofSeconds(5))
				.setResponseTimeout(Timeout.ofSeconds(15))
				.build();
		return HttpClients.custom()
				.setConnectionManager(connectionManager)
				.setDefaultRequestConfig(requestConfig)
				.disableRedirectHandling()
				.disableAutomaticRetries()
				.build();
	}
}
