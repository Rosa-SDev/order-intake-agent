package io.github.rosasdev.orderintake;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.PaymentMethod;
import io.github.rosasdev.orderintake.reservation.PaymentStatus;
import io.github.rosasdev.orderintake.reservation.Reservation;
import io.github.rosasdev.orderintake.reservation.ReservationRepository;
import io.github.rosasdev.orderintake.reservation.ReservationStatus;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Checks that the V2 migration and the JPA mapping of customers and reservations agree,
 * against a real PostgreSQL container.
 *
 * <p>Carries the same annotations as {@code ProductAndBatchPersistenceTest} on purpose:
 * Spring caches test contexts by their configuration, so both classes share one context
 * and therefore one container instead of starting a second one.
 *
 * <p>Each constraint gets its own test method, because a failed statement aborts the
 * surrounding PostgreSQL transaction and several violations cannot share one.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ReservationPersistenceTest {

	private static final LocalDate BAKED_ON = LocalDate.of(2026, 3, 2);

	private static final LocalDate SELLABLE_UNTIL = LocalDate.of(2026, 3, 6);

	private static final Instant CREATED_AT = Instant.parse("2026-03-03T14:30:00Z");

	private static final BigDecimal SEVEN_THOUSAND_PESOS = new BigDecimal("7000");

	@Autowired
	private ProductRepository products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private ReservationRepository reservations;

	@Autowired
	private TestEntityManager entityManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private Batch givenABatch() {
		Product product = products.save(new Product("Vanilla with chocolate chips", SEVEN_THOUSAND_PESOS));
		return batches.save(new Batch(product, BAKED_ON, SELLABLE_UNTIL, 20));
	}

	@Nested
	@DisplayName("mapping")
	class Mapping {

		@Test
		void roundTripsACustomerWithoutAContact() {
			Customer saved = customers.save(new Customer("Customer A", null));
			entityManager.flush();
			entityManager.clear();

			Customer found = customers.findById(saved.getId()).orElseThrow();

			assertThat(found.getAlias()).isEqualTo("Customer A");
			assertThat(found.getContact()).isNull();
		}

		@Test
		void acceptsTwoCustomersSharingAnAlias() {
			customers.save(new Customer("Ana", "@ana_one"));
			customers.save(new Customer("Ana", "@ana_two"));

			entityManager.flush();

			assertThat(customers.findAll()).hasSize(2);
		}

		@Test
		void roundTripsADraftWithEverythingStillUnarranged() {
			Batch batch = givenABatch();
			Customer customer = customers.save(new Customer("Customer A", "@customer_a"));
			Reservation saved = reservations.save(new Reservation(batch, customer, 2, CREATED_AT));
			entityManager.flush();
			entityManager.clear();

			Reservation found = reservations.findById(saved.getId()).orElseThrow();

			assertThat(found.getStatus()).isEqualTo(ReservationStatus.DRAFT);
			assertThat(found.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
			assertThat(found.getQuantity()).isEqualTo(2);
			assertThat(found.getUnitPriceAtReservation()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
			assertThat(found.getCreatedAt()).isEqualTo(CREATED_AT);
			assertThat(found.getFulfillment()).isNull();
			assertThat(found.getLocation()).isNull();
			assertThat(found.getTimeWindow()).isNull();
			assertThat(found.getPaymentMethod()).isNull();
			assertThat(found.getBatch().getId()).isEqualTo(batch.getId());
			assertThat(found.getCustomer().getAlias()).isEqualTo("Customer A");
		}

		@Test
		void roundTripsAFullyArrangedAndDeliveredReservation() {
			Batch batch = givenABatch();
			Customer customer = customers.save(new Customer("Customer A", "@customer_a"));
			Reservation reservation = reservations.save(new Reservation(batch, customer, 3, CREATED_AT));
			reservation.arrangeFulfillment(Fulfillment.DELIVERY, "Building 33", "until 11am");
			reservation.confirm();
			reservation.deliver();
			reservation.updatePayment(PaymentMethod.TRANSFER, PaymentStatus.CREDIT);
			entityManager.flush();
			entityManager.clear();

			Reservation found = reservations.findById(reservation.getId()).orElseThrow();

			assertThat(found.getStatus()).isEqualTo(ReservationStatus.DELIVERED);
			assertThat(found.getFulfillment()).isEqualTo(Fulfillment.DELIVERY);
			assertThat(found.getLocation()).isEqualTo("Building 33");
			assertThat(found.getTimeWindow()).isEqualTo("until 11am");
			assertThat(found.getPaymentMethod()).isEqualTo(PaymentMethod.TRANSFER);
			assertThat(found.getPaymentStatus()).isEqualTo(PaymentStatus.CREDIT);
			assertThat(found.total()).isEqualByComparingTo(new BigDecimal("21000"));
		}

		/**
		 * Guards against {@code EnumType.ORDINAL}, which would store 0, 1, 2 and silently
		 * remap every existing row if the Java enum were ever reordered.
		 */
		@Test
		void storesEnumsByNameAndNotByOrdinal() {
			Batch batch = givenABatch();
			Customer customer = customers.save(new Customer("Customer A", "@customer_a"));
			Reservation reservation = reservations.save(new Reservation(batch, customer, 2, CREATED_AT));
			reservation.arrangeFulfillment(Fulfillment.PICKUP, "Cafeteria", "around noon");
			reservation.updatePayment(PaymentMethod.CASH, PaymentStatus.CREDIT);
			entityManager.flush();

			assertThat(jdbcTemplate.queryForMap("SELECT status, fulfillment, payment_method, payment_status"
					+ " FROM reservation WHERE id = ?", reservation.getId()))
					.containsEntry("status", "DRAFT")
					.containsEntry("fulfillment", "PICKUP")
					.containsEntry("payment_method", "CASH")
					.containsEntry("payment_status", "CREDIT");
		}

	}

	@Nested
	@DisplayName("queries")
	class Queries {

		@Test
		void findByStatusReturnsOnlyTheDraftsWaitingForTheOwner() {
			Batch batch = givenABatch();
			Customer customer = customers.save(new Customer("Customer A", "@customer_a"));
			reservations.save(new Reservation(batch, customer, 1, CREATED_AT));
			Reservation confirmed = reservations.save(new Reservation(batch, customer, 2, CREATED_AT));
			confirmed.confirm();
			entityManager.flush();
			entityManager.clear();

			List<Reservation> drafts = reservations.findByStatus(ReservationStatus.DRAFT);

			assertThat(drafts).extracting(Reservation::getQuantity).containsExactly(1);
			assertThat(reservations.findByStatus(ReservationStatus.CONFIRMED)).hasSize(1);
			assertThat(reservations.findByStatus(ReservationStatus.RELEASED)).isEmpty();
		}

	}

	/**
	 * These use raw SQL on purpose: the entity rejects the same values, so the only way to
	 * prove the constraints exist in PostgreSQL is to go around it.
	 */
	@Nested
	@DisplayName("database constraints")
	class DatabaseConstraints {

		/**
		 * A negative control for the tests below: it proves the raw SQL in the helper is
		 * correct, so when the other cases fail it is the constraint rejecting them and not
		 * a broken statement.
		 */
		@Test
		void acceptAValidRowInsertedWithRawSql() {
			long batchId = givenABatch().getId();
			long customerId = insertCustomer();

			insertReservation(batchId, customerId, 2, 7000, "DRAFT", "PICKUP", "CASH", "PENDING");

			assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM reservation", Long.class)).isEqualTo(1L);
		}

		@Test
		void rejectAQuantityThatIsNotGreaterThanZero() {
			long batchId = givenABatch().getId();
			long customerId = insertCustomer();

			assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(
					() -> insertReservation(batchId, customerId, 0, 7000, "DRAFT", null, null, "PENDING"));
		}

		@Test
		void rejectAFrozenPriceThatIsNotGreaterThanZero() {
			long batchId = givenABatch().getId();
			long customerId = insertCustomer();

			assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(
					() -> insertReservation(batchId, customerId, 2, 0, "DRAFT", null, null, "PENDING"));
		}

		@Test
		void rejectAnUnknownStatus() {
			long batchId = givenABatch().getId();
			long customerId = insertCustomer();

			assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(
					() -> insertReservation(batchId, customerId, 2, 7000, "CONFIRMADO", null, null, "PENDING"));
		}

		@Test
		void rejectAnUnknownFulfillment() {
			long batchId = givenABatch().getId();
			long customerId = insertCustomer();

			assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(
					() -> insertReservation(batchId, customerId, 2, 7000, "DRAFT", "COURIER", null, "PENDING"));
		}

		@Test
		void rejectAnUnknownPaymentMethod() {
			long batchId = givenABatch().getId();
			long customerId = insertCustomer();

			assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(
					() -> insertReservation(batchId, customerId, 2, 7000, "DRAFT", null, "CARD", "PENDING"));
		}

		@Test
		void rejectAnUnknownPaymentStatus() {
			long batchId = givenABatch().getId();
			long customerId = insertCustomer();

			assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(
					() -> insertReservation(batchId, customerId, 2, 7000, "DRAFT", null, null, "FIADO"));
		}

		@Test
		void rejectAMissingPaymentStatus() {
			long batchId = givenABatch().getId();
			long customerId = insertCustomer();

			assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(
					() -> insertReservation(batchId, customerId, 2, 7000, "DRAFT", null, null, null));
		}

		@Test
		void rejectAReservationThatPointsAtNoBatch() {
			long customerId = insertCustomer();

			assertThatExceptionOfType(DataIntegrityViolationException.class)
					.isThrownBy(() -> insertReservation(-1L, customerId, 2, 7000, "DRAFT", null, null, "PENDING"));
		}

		@Test
		void rejectAReservationThatPointsAtNoCustomer() {
			long batchId = givenABatch().getId();

			assertThatExceptionOfType(DataIntegrityViolationException.class)
					.isThrownBy(() -> insertReservation(batchId, -1L, 2, 7000, "DRAFT", null, null, "PENDING"));
		}

		@Test
		void rejectACustomerWithoutAnAlias() {
			assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(
					() -> jdbcTemplate.update("INSERT INTO customer (alias, contact) VALUES (NULL, '@nobody')"));
		}

	}

	private long insertCustomer() {
		return jdbcTemplate.queryForObject(
				"INSERT INTO customer (alias, contact) VALUES ('Customer A', '@customer_a') RETURNING id", Long.class);
	}

	private void insertReservation(long batchId, long customerId, int quantity, int unitPrice, String status,
			String fulfillment, String paymentMethod, String paymentStatus) {
		jdbcTemplate.update("""
				INSERT INTO reservation (batch_id, customer_id, quantity, unit_price_at_reservation,
				    status, fulfillment, payment_method, payment_status, created_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
				""", batchId, customerId, quantity, unitPrice, status, fulfillment, paymentMethod, paymentStatus,
				CREATED_AT.atZone(java.time.ZoneOffset.UTC).toOffsetDateTime());
	}

}
