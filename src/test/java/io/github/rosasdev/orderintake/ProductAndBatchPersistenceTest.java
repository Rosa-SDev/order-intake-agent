package io.github.rosasdev.orderintake;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;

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
 * Checks that the Flyway migration and the JPA mapping agree, against a real PostgreSQL
 * container.
 *
 * <p>Two independent layers are verified here. The mapping is verified implicitly: with
 * {@code ddl-auto=validate}, a column name or type that does not match
 * {@code V1__create_product_and_batch.sql} prevents the context from starting at all. The
 * database constraints are verified explicitly, with raw SQL that bypasses the entity
 * guards, because the unit tests only prove the guards written in Java.
 *
 * <p>Each constraint gets its own test method: a failed statement aborts the surrounding
 * PostgreSQL transaction, so several violations cannot share one.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ProductAndBatchPersistenceTest {

	private static final LocalDate BAKED_ON = LocalDate.of(2026, 3, 2);

	private static final LocalDate SELLABLE_UNTIL = LocalDate.of(2026, 3, 6);

	private static final BigDecimal SEVEN_THOUSAND_PESOS = new BigDecimal("7000");

	@Autowired
	private ProductRepository products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private TestEntityManager entityManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Nested
	@DisplayName("mapping")
	class Mapping {

		@Test
		void roundTripsAProductIncludingItsPrice() {
			Product saved = products.save(new Product("Vanilla with chocolate chips", SEVEN_THOUSAND_PESOS));
			entityManager.flush();
			entityManager.clear();

			Product found = products.findById(saved.getId()).orElseThrow();

			assertThat(found.getName()).isEqualTo("Vanilla with chocolate chips");
			assertThat(found.getUnitPrice()).isEqualByComparingTo(SEVEN_THOUSAND_PESOS);
			assertThat(found.isActive()).isTrue();
		}

		@Test
		void roundTripsABatchIncludingItsDatesAndItsProduct() {
			Product product = products.save(new Product("Chocolate", SEVEN_THOUSAND_PESOS));
			Batch saved = batches.save(new Batch(product, BAKED_ON, SELLABLE_UNTIL, 20));
			entityManager.flush();
			entityManager.clear();

			Batch found = batches.findById(saved.getId()).orElseThrow();

			assertThat(found.getBakedOn()).isEqualTo(BAKED_ON);
			assertThat(found.getSellableUntil()).isEqualTo(SELLABLE_UNTIL);
			assertThat(found.getQuantity()).isEqualTo(20);
			assertThat(found.getWrittenOff()).isZero();
			assertThat(found.getProduct().getName()).isEqualTo("Chocolate");
		}

		@Test
		void persistsAWriteOffRecordedOnTheEntity() {
			Product product = products.save(new Product("Chocolate", SEVEN_THOUSAND_PESOS));
			Batch batch = batches.save(new Batch(product, BAKED_ON, SELLABLE_UNTIL, 20));

			batch.writeOff(3, 0, 17, SELLABLE_UNTIL.plusDays(1));
			entityManager.flush();
			entityManager.clear();

			assertThat(batches.findById(batch.getId()).orElseThrow().getWrittenOff()).isEqualTo(3);
		}

	}

	@Nested
	@DisplayName("queries")
	class Queries {

		@Test
		void findByActiveTrueExcludesDeactivatedFlavors() {
			products.save(new Product("Vanilla with chocolate chips", SEVEN_THOUSAND_PESOS));
			Product discontinued = products.save(new Product("Red Velvet", new BigDecimal("6000")));
			discontinued.deactivate();
			entityManager.flush();
			entityManager.clear();

			List<Product> active = products.findByActiveTrue();

			assertThat(active).extracting(Product::getName).containsExactly("Vanilla with chocolate chips");
			assertThat(products.findAll()).hasSize(2);
		}

	}

	/**
	 * These use raw SQL on purpose: the entity constructors reject the same values, so the
	 * only way to prove the constraints exist in PostgreSQL is to go around them.
	 */
	@Nested
	@DisplayName("database constraints")
	class DatabaseConstraints {

		/**
		 * A negative control for the tests below: it proves the raw SQL in the helpers is
		 * correct, so when the other cases fail it is the constraint rejecting them and not
		 * a broken statement.
		 */
		@Test
		void acceptAValidRowInsertedWithRawSql() {
			long productId = insertProduct("Chocolate");

			insertBatch(productId, BAKED_ON, SELLABLE_UNTIL, 20, 0);

			assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM batch WHERE product_id = ?", Long.class,
					productId)).isEqualTo(1L);
		}

		@Test
		void rejectAProductPriceThatIsNotGreaterThanZero() {
			assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(() -> jdbcTemplate
					.update("INSERT INTO product (name, unit_price, active) VALUES ('Free cookie', 0, TRUE)"));
		}

		@Test
		void rejectTwoFlavorsWithTheSameNameIgnoringCase() {
			insertProduct("Chocolate");

			assertThatExceptionOfType(DataIntegrityViolationException.class)
					.isThrownBy(() -> insertProduct("chocolate"));
		}

		@Test
		void rejectABatchQuantityThatIsNotGreaterThanZero() {
			long productId = insertProduct("Chocolate");

			assertThatExceptionOfType(DataIntegrityViolationException.class)
					.isThrownBy(() -> insertBatch(productId, BAKED_ON, SELLABLE_UNTIL, 0, 0));
		}

		@Test
		void rejectABatchThatStopsBeingSellableBeforeItWasBaked() {
			long productId = insertProduct("Chocolate");

			assertThatExceptionOfType(DataIntegrityViolationException.class)
					.isThrownBy(() -> insertBatch(productId, BAKED_ON, BAKED_ON.minusDays(1), 20, 0));
		}

		@Test
		void rejectANegativeNumberOfWrittenOffUnits() {
			long productId = insertProduct("Chocolate");

			assertThatExceptionOfType(DataIntegrityViolationException.class)
					.isThrownBy(() -> insertBatch(productId, BAKED_ON, SELLABLE_UNTIL, 20, -1));
		}

		@Test
		void rejectMoreWrittenOffUnitsThanTheBatchEverHad() {
			long productId = insertProduct("Chocolate");

			assertThatExceptionOfType(DataIntegrityViolationException.class)
					.isThrownBy(() -> insertBatch(productId, BAKED_ON, SELLABLE_UNTIL, 20, 21));
		}

		@Test
		void rejectABatchThatPointsAtNoProduct() {
			assertThatExceptionOfType(DataIntegrityViolationException.class)
					.isThrownBy(() -> insertBatch(-1L, BAKED_ON, SELLABLE_UNTIL, 20, 0));
		}

	}

	private long insertProduct(String name) {
		Long id = jdbcTemplate.queryForObject(
				"INSERT INTO product (name, unit_price, active) VALUES (?, 7000, TRUE) RETURNING id", Long.class,
				name);
		return id;
	}

	private void insertBatch(long productId, LocalDate bakedOn, LocalDate sellableUntil, int quantity,
			int writtenOff) {
		jdbcTemplate.update("""
				INSERT INTO batch (product_id, baked_on, sellable_until, quantity, written_off)
				VALUES (?, ?, ?, ?, ?)
				""", productId, bakedOn, sellableUntil, quantity, writtenOff);
	}

}
