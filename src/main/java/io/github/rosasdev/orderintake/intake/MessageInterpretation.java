package io.github.rosasdev.orderintake.intake;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.PaymentMethod;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * What the model understood from one message, and everything it is able to say.
 *
 * <p>What is missing matters as much as what is here. There is no price, no stock, no
 * reservation status and no {@code PaymentStatus}, so no wording of a message can make the
 * model set a price, confirm a reservation or grant credit: the type cannot express it
 * (ADR-0001, ADR-0002). {@code creditRequested} reports that the customer asked to pay
 * later, which the owner needs to see; accepting it remains the owner's decision.
 *
 * <p>Every detail may be absent, because most messages are incomplete and a guess is worse
 * than a gap. Blank text counts as absent.
 *
 * @param product the catalog flavor the customer named, or their own words for one that is
 * not in the catalog
 * @param location where to hand over the cookies, in the customer's words
 * @param timeWindow when, in the customer's words; resolving "jueves" to a date is not the
 * model's job
 */
public record MessageInterpretation(

		@NotNull @JsonProperty(required = true)
		@JsonPropertyDescription("What the message is for")
		Intent intent,

		@Size(max = 80) @JsonProperty(required = false)
		@JsonPropertyDescription("Flavor named by the customer: the exact catalog name if it matches one, "
				+ "otherwise the customer's own words. Omit if no flavor is named, or if several are")
		String product,

		@Positive @JsonProperty(required = false)
		@JsonPropertyDescription("Number of cookies asked for. Omit if the message does not say")
		Integer quantity,

		@JsonProperty(required = false)
		@JsonPropertyDescription("DELIVERY if the cookies are to be taken to the customer, PICKUP if the customer "
				+ "comes for them. Omit if the message does not say")
		Fulfillment fulfillment,

		@Size(max = 120) @JsonProperty(required = false)
		@JsonPropertyDescription("Place for the handover, copied from the message. Omit if absent")
		String location,

		@Size(max = 120) @JsonProperty(required = false)
		@JsonPropertyDescription("Day or time for the handover, copied from the message. Never the day of a "
				+ "payment. Omit if absent")
		String timeWindow,

		@JsonProperty(required = false)
		@JsonPropertyDescription("How the customer says they pay. Omit if the message does not say")
		PaymentMethod paymentMethod,

		@JsonProperty(required = true)
		@JsonPropertyDescription("True only if the customer asks to pay on a later day than they receive the cookies")
		boolean creditRequested) {

	public MessageInterpretation {
		product = blankToNull(product);
		location = blankToNull(location);
		timeWindow = blankToNull(timeWindow);
	}

	/** The same message with another reading of the flavor and quantity. */
	public MessageInterpretation withOrder(String product, Integer quantity) {
		return new MessageInterpretation(this.intent, product, quantity, this.fulfillment, this.location,
				this.timeWindow, this.paymentMethod, this.creditRequested);
	}

	private static String blankToNull(String text) {
		return (text == null || text.isBlank()) ? null : text.strip();
	}

}
