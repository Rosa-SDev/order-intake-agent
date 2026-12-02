package io.github.rosasdev.orderintake.message;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.intake.Intent;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.reservation.Reservation;
import io.github.rosasdev.orderintake.shared.DomainRuleViolationException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class InboundMessageTest {

	private static final Instant NOW = Instant.parse("2026-12-01T15:00:00Z");

	private final Customer customer = new Customer("Customer A", null);

	private final InboundMessage message = new InboundMessage(this.customer, " me guardas unas ", NOW);

	private Reservation aReservation() {
		LocalDate day = LocalDate.of(2026, 12, 1);
		Batch batch = new Batch(new Product("Vainilla con chips", new BigDecimal("7000")), day, day.plusDays(2), 20);
		return new Reservation(batch, this.customer, 2, NOW);
	}

	@Test
	void startsReceivedAndOpen() {
		assertThat(this.message.getStatus()).isEqualTo(MessageStatus.RECEIVED);
		assertThat(this.message.getText()).isEqualTo("me guardas unas");
		assertThat(this.message.isOpen()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "  " })
	void refusesBlankText(String text) {
		assertThatIllegalArgumentException().isThrownBy(() -> new InboundMessage(this.customer, text, NOW));
	}

	@Test
	void refusesTextLongerThanTheInterpreterAccepts() {
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new InboundMessage(this.customer, "x".repeat(InboundMessage.MAX_LENGTH + 1), NOW));
	}

	@Test
	void staysOpenWhileItsDraftWaitsAndClosesWhenItIsDecided() {
		Reservation reservation = aReservation();
		this.message.drafted(reservation);
		assertThat(this.message.isOpen()).isTrue();

		reservation.reject();

		assertThat(this.message.isOpen()).isFalse();
	}

	@Test
	void cannotBeResolvedWhileItsDraftWaits() {
		this.message.drafted(aReservation());

		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(() -> this.message.resolve(NOW))
				.withMessageContaining("confirm or reject");
	}

	/** An order misread as a question must not vanish because it got an answer. */
	@Test
	void staysOpenAfterBeingAnsweredUntilAPersonResolvesIt() {
		this.message.understoodAs(Intent.PRICE, false);
		this.message.answered("Vainilla con chips: $7.000");
		assertThat(this.message.isOpen()).isTrue();

		this.message.resolve(NOW);

		assertThat(this.message.isOpen()).isFalse();
		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(() -> this.message.resolve(NOW));
	}

	@ParameterizedTest
	@EnumSource(ReviewReason.class)
	void staysOpenWhenLeftToTheOwner(ReviewReason reason) {
		this.message.leaveToOwner(reason);

		assertThat(this.message.getReviewReason()).isEqualTo(reason);
		assertThat(this.message.isOpen()).isTrue();
	}

	@Test
	void addsTheCustomersAnswerToWhatIsInterpreted() {
		this.message.askCustomer("¿Cuántas?");
		assertThat(this.message.getStatus()).isEqualTo(MessageStatus.AWAITING_CUSTOMER);

		this.message.clarify("dos", NOW);

		assertThat(this.message.getStatus()).isEqualTo(MessageStatus.RECEIVED);
		assertThat(this.message.getSuggestedReply()).isNull();
		assertThat(this.message.getText()).isEqualTo("me guardas unas");
		assertThat(this.message.fullText()).isEqualTo("me guardas unas\nAclaración del cliente: dos");
	}

	@Test
	void startsARoundWhenItArrivesAndAnotherWhenTheCustomerAnswers() {
		assertThat(this.message.getHandlingAttempts()).isZero();
		assertThat(this.message.getLastAttemptAt()).isEqualTo(NOW);
		this.message.askCustomer("¿Cuántas?");

		Instant later = NOW.plusSeconds(3600);
		this.message.clarify("dos", later);

		assertThat(this.message.getHandlingAttempts()).isZero();
		assertThat(this.message.getLastAttemptAt()).isEqualTo(later);
	}

	@Test
	void isTriedAgainWhenTheOwnerAsksAfterNoModelAnswered() {
		this.message.leaveToOwner(ReviewReason.MODEL_UNAVAILABLE);
		Instant later = NOW.plusSeconds(600);

		this.message.retry(later);

		assertThat(this.message.getStatus()).isEqualTo(MessageStatus.RECEIVED);
		assertThat(this.message.getReviewReason()).isNull();
		assertThat(this.message.getHandlingAttempts()).isZero();
		assertThat(this.message.getLastAttemptAt()).isEqualTo(later);
	}

	@ParameterizedTest
	@EnumSource(value = ReviewReason.class, names = "MODEL_UNAVAILABLE", mode = EnumSource.Mode.EXCLUDE)
	void isNotTriedAgainWhenItWasReadAndJudged(ReviewReason reason) {
		this.message.leaveToOwner(reason);

		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(() -> this.message.retry(NOW));
		assertThat(this.message.getStatus()).isEqualTo(MessageStatus.NEEDS_OWNER);
		assertThat(this.message.getReviewReason()).isEqualTo(reason);
	}

	@Test
	void isNotTriedAgainWhileReceivedOrOnceResolved() {
		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(() -> this.message.retry(NOW));

		this.message.leaveToOwner(ReviewReason.MODEL_UNAVAILABLE);
		this.message.resolve(NOW);

		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(() -> this.message.retry(NOW));
	}

	@Test
	void doesNotFailAMessageTheOwnerResolved() {
		this.message.resolve(NOW);

		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(this.message::handlingFailed);
	}

	@Test
	void doesNotGiveUpWhileAttemptsAreLeft() {
		assertThat(this.message.hasAttemptsLeft()).isTrue();

		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(this.message::handlingFailed);
		assertThat(this.message.getStatus()).isEqualTo(MessageStatus.RECEIVED);
	}

	@Test
	void keepsTheSendersIdentifierWithoutSurroundingSpaces() {
		assertThat(this.message.getExternalId()).isNull();
		assertThat(new InboundMessage(this.customer, "dos", " demo:1 ", NOW).getExternalId()).isEqualTo("demo:1");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "  " })
	void refusesABlankIdentifier(String externalId) {
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new InboundMessage(this.customer, "dos", externalId, NOW));
	}

	@Test
	void refusesAnIdentifierTooLongToStore() {
		String externalId = "x".repeat(InboundMessage.MAX_EXTERNAL_ID_LENGTH + 1);
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new InboundMessage(this.customer, "dos", externalId, NOW));
	}

	@Test
	void goesToTheOwnerInsteadOfAskingForever() {
		for (int round = 0; round < InboundMessage.MAX_CLARIFICATION_ROUNDS; round++) {
			this.message.askCustomer("¿Cuántas?");
			this.message.clarify("unas", NOW);
		}

		this.message.askCustomer("¿Cuántas?");

		assertThat(this.message.getStatus()).isEqualTo(MessageStatus.NEEDS_OWNER);
		assertThat(this.message.getReviewReason()).isEqualTo(ReviewReason.STILL_INCOMPLETE);
	}

	@Test
	void refusesAnAnswerNobodyAskedFor() {
		assertThatExceptionOfType(DomainRuleViolationException.class)
				.isThrownBy(() -> this.message.clarify("dos", NOW));
	}

	@Test
	void refusesAnAnswerAfterBeingResolved() {
		this.message.askCustomer("¿Cuántas?");
		this.message.resolve(NOW);

		assertThatExceptionOfType(DomainRuleViolationException.class)
				.isThrownBy(() -> this.message.clarify("dos", NOW));
	}

	@Test
	void refusesAnAnswerThatMakesItTooLongWithoutChangingAnything() {
		this.message.askCustomer("¿Cuántas?");

		assertThatIllegalArgumentException()
				.isThrownBy(() -> this.message.clarify("x".repeat(InboundMessage.MAX_LENGTH), NOW));

		assertThat(this.message.getStatus()).isEqualTo(MessageStatus.AWAITING_CUSTOMER);
	}

	@Test
	void isHandledOnlyOnce() {
		this.message.drafted(aReservation());

		assertThatExceptionOfType(DomainRuleViolationException.class)
				.isThrownBy(() -> this.message.drafted(aReservation()));
		assertThatExceptionOfType(DomainRuleViolationException.class).isThrownBy(() -> this.message.answered("hola"));
	}

}
