package com.example.invoices;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InvoiceGuestRequest(
        @JsonProperty("billing_street") String billingStreet,
        @JsonProperty("billing_city") String billingCity,
        @JsonProperty("billing_state") String billingState,
        @JsonProperty("billing_country") String billingCountry,
        @JsonProperty("billing_postal_code") String billingPostalCode,
        @JsonProperty("payment_method") String paymentMethod,
        @JsonProperty("cart_id") String cartId,
        @JsonProperty("payment_details") InvoicePaymentDetails paymentDetails,
        @JsonProperty("guest_email") String guestEmail,
        @JsonProperty("guest_first_name") String guestFirstName,
        @JsonProperty("guest_last_name") String guestLastName
) {
}
