package com.chebh.billing.shared.domain;

import java.time.OffsetDateTime;

public interface Auditable {

	OffsetDateTime getCreatedAt();

	OffsetDateTime getUpdatedAt();
}
