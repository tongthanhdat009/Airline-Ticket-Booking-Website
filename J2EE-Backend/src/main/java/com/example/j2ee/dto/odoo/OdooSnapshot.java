package com.example.j2ee.dto.odoo;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Số tiền VND của một đơn, không chứa thông tin khách hoặc mã xác nhận. */
public record OdooSnapshot(
        int id,
        @JsonProperty("external_id") String externalId,
        @JsonProperty("ordered_at") String orderedAt,
        String status,
        long gross,
        long discount,
        long services,
        long paid,
        long refunded,
        @JsonProperty("payment_method") String paymentMethod,
        @JsonProperty("transaction_id") String transactionId) {

    public record Page(List<OdooSnapshot> items, @JsonProperty("has_more") boolean hasMore) {}
}
