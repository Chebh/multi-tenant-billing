package com.chebh.billing.shared.domain;

import java.util.UUID;

public interface TenantAware {

	UUID getTenantId();
}
