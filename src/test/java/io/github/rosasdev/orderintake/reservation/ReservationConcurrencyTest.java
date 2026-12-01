package io.github.rosasdev.orderintake.reservation;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.batch.Batch;
import io.github.rosasdev.orderintake.batch.BatchRepository;
import io.github.rosasdev.orderintake.batch.BatchService;
import io.github.rosasdev.orderintake.customer.Customer;
import io.github.rosasdev.orderintake.customer.CustomerRepository;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Business rule 2 under concurrency: two people asking for the last cookie at the same
 * moment must not both get it.
 *
 * <p>Deliberately not {@code @Transactional}. The whole point is that two real
 * transactions overlap, so the test cannot run inside one of its own, and it cleans up
 * after itself instead of relying on a rollback.
 *
 * <p>The assertion is the invariant, not the mechanism: exactly one reservation exists
 * afterwards and availability is zero. That holds whether the loser failed on the version
 * bump or on the availability check, which keeps the test from depending on thread timing.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ReservationConcurrencyTest {

	private static final BigDecimal SEVEN_THOUSAND_PESOS = new BigDecimal("7000");

	private static final int TIMEOUT_SECONDS = 20;

	@Autowired
	private ReservationService reservationService;

	@Autowired
	private BatchService batchService;

	@Autowired
	private ProductRepository products;

	@Autowired
	private BatchRepository batches;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private Clock clock;

	private Long batchId;

	private Long firstCustomerId;

	private Long secondCustomerId;

	@BeforeEach
	void givenABatchWithASingleUnitLeft() {
		LocalDate today = LocalDate.now(this.clock);
		this.batchId = this.transactionTemplate.execute(tx -> {
			Product product = this.products.save(new Product("Vanilla with chocolate chips", SEVEN_THOUSAND_PESOS));
			Batch batch = this.batches.save(new Batch(product, today.minusDays(1), today.plusDays(2), 1));
			return batch.getId();
		});
		this.firstCustomerId = newCustomer("Customer A");
		this.secondCustomerId = newCustomer("Customer B");
	}

	@AfterEach
	void cleanUp() {
		this.jdbcTemplate.update("DELETE FROM inbound_message");
		this.jdbcTemplate.update("DELETE FROM reservation_event");
		this.jdbcTemplate.update("DELETE FROM reservation");
		this.jdbcTemplate.update("DELETE FROM batch");
		this.jdbcTemplate.update("DELETE FROM customer");
		this.jdbcTemplate.update("DELETE FROM product");
	}

	private Long newCustomer(String alias) {
		return this.transactionTemplate.execute(tx -> this.customers.save(new Customer(alias, null)).getId());
	}

	/**
	 * Forces the interleaving rather than hoping for it: both transactions read the batch
	 * and pass the availability check before either commits, which is the only ordering
	 * where plain optimistic locking on an untouched row would fail to notice.
	 */
	@Test
	void onlyOneOfTwoOverlappingReservationsGetsTheLastUnit() throws Exception {
		CountDownLatch firstHasRead = new CountDownLatch(1);
		CountDownLatch secondHasRead = new CountDownLatch(1);

		Callable<Void> first = () -> this.transactionTemplate.execute(tx -> {
			this.reservationService.createDraft(this.batchId, this.firstCustomerId, 1);
			firstHasRead.countDown();
			await(secondHasRead);
			return null;
		});
		Callable<Void> second = () -> this.transactionTemplate.execute(tx -> {
			await(firstHasRead);
			this.reservationService.createDraft(this.batchId, this.secondCustomerId, 1);
			secondHasRead.countDown();
			return null;
		});

		Outcome outcome = runConcurrently(List.of(first, second));

		assertThat(outcome.succeeded()).as("exactly one reservation may win the last unit").isEqualTo(1);
		assertThat(outcome.failed()).isEqualTo(1);
		assertThat(reservationsOnTheBatch()).isEqualTo(1);
		assertThat(availability()).isZero();
	}

	/**
	 * The same invariant without any orchestration, as a second opinion: eight threads
	 * racing for one unit still leave exactly one reservation.
	 */
	@Test
	void onlyOneOfManyRacingReservationsGetsTheLastUnit() throws Exception {
		int threads = 8;
		CountDownLatch startTogether = new CountDownLatch(1);
		List<Callable<Void>> attempts = new ArrayList<>();
		for (int i = 0; i < threads; i++) {
			attempts.add(() -> {
				await(startTogether);
				return this.transactionTemplate.execute(tx -> {
					this.reservationService.createDraft(this.batchId, this.firstCustomerId, 1);
					return null;
				});
			});
		}

		Outcome outcome = runConcurrently(attempts, startTogether);

		assertThat(outcome.succeeded()).as("the batch has one unit, so one thread may win").isEqualTo(1);
		assertThat(outcome.failed()).isEqualTo(threads - 1);
		assertThat(reservationsOnTheBatch()).isEqualTo(1);
		assertThat(availability()).isZero();
	}

	@Test
	void doesNotBlockReservationsOnDifferentBatches() throws Exception {
		LocalDate today = LocalDate.now(this.clock);
		Long otherBatchId = this.transactionTemplate.execute(tx -> {
			Product product = this.products.save(new Product("Chocolate", SEVEN_THOUSAND_PESOS));
			return this.batches.save(new Batch(product, today.minusDays(1), today.plusDays(2), 1)).getId();
		});
		CountDownLatch startTogether = new CountDownLatch(1);

		Outcome outcome = runConcurrently(List.of(reserveOne(this.batchId, startTogether),
				reserveOne(otherBatchId, startTogether)), startTogether);

		assertThat(outcome.succeeded()).as("different batches do not contend").isEqualTo(2);
		assertThat(outcome.failed()).isZero();
	}

	private Callable<Void> reserveOne(Long batch, CountDownLatch startTogether) {
		return () -> {
			await(startTogether);
			return this.transactionTemplate.execute(tx -> {
				this.reservationService.createDraft(batch, this.firstCustomerId, 1);
				return null;
			});
		};
	}

	private Outcome runConcurrently(List<Callable<Void>> attempts) throws Exception {
		return runConcurrently(attempts, null);
	}

	private Outcome runConcurrently(List<Callable<Void>> attempts, CountDownLatch startTogether) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(attempts.size());
		try {
			List<Future<Void>> futures = new ArrayList<>();
			for (Callable<Void> attempt : attempts) {
				futures.add(pool.submit(attempt));
			}
			if (startTogether != null) {
				startTogether.countDown();
			}
			AtomicInteger succeeded = new AtomicInteger();
			AtomicInteger failed = new AtomicInteger();
			for (Future<Void> future : futures) {
				try {
					future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
					succeeded.incrementAndGet();
				}
				catch (Exception ex) {
					failed.incrementAndGet();
				}
			}
			return new Outcome(succeeded.get(), failed.get());
		}
		finally {
			pool.shutdownNow();
			assertThat(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
		}
	}

	private int reservationsOnTheBatch() {
		return this.jdbcTemplate.queryForObject("SELECT count(*) FROM reservation WHERE batch_id = ?", Integer.class,
				this.batchId);
	}

	private int availability() {
		return this.batchService.availability(this.batchId);
	}

	private static void await(CountDownLatch latch) {
		try {
			if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				throw new IllegalStateException("timed out waiting for the other transaction");
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	private record Outcome(int succeeded, int failed) {
	}

}
