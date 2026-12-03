package com.chebh.billing.payment.web.dto;

import jakarta.validation.constraints.NotNull;

public record PaymentSimulationRequest(@NotNull Boolean succeed) {
}
