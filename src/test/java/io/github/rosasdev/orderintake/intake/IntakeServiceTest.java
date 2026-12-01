package io.github.rosasdev.orderintake.intake;

import java.math.BigDecimal;

import io.github.rosasdev.orderintake.TestcontainersConfiguration;
import io.github.rosasdev.orderintake.intake.IntakeService.Intake;
import io.github.rosasdev.orderintake.product.ProductService;
import io.github.rosasdev.orderintake.reservation.ReservationService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** From free text to a draft, with the real catalog and a simulated model. */
@SpringBootTest
@Import({ TestcontainersConfiguration.class, IntakeServiceTest.SimulatedModelConfiguration.class })
@Transactional
class IntakeServiceTest {

	@Autowired
	private IntakeService intake;

	@Autowired
	private ProductService products;

	@Autowired
	private ReservationService reservations;

	@Autowired
	private SimulatedChatModel model;

	@Test
	void turnsAnOrderIntoADraftWithoutReservingAnything() {
		Long vanilla = this.products.register("Vainilla con chips", new BigDecimal("7000")).getId();
		Long discontinued = this.products.register("Red Velvet", new BigDecimal("6000")).getId();
		this.products.deactivate(discontinued);

		Intake read = this.intake.read("me guardas 2 porfa");

		assertThat(read.draft()).hasValueSatisfying(draft -> {
			assertThat(draft.productId()).isEqualTo(vanilla);
			assertThat(draft.quantity()).isEqualTo(2);
			assertThat(draft.isReadyToReserve()).isTrue();
		});
		assertThat(this.reservations.findAll()).isEmpty();
		assertThat(this.model.prompt(this.model.calls() - 1).getSystemMessage().getText()).contains("- Vainilla con chips", "- Red Velvet");
	}

	@Test
	void hasNoDraftForAQuestion() {
		Intake read = this.intake.read("cuánto valen?");

		assertThat(read.interpretation().intent()).isEqualTo(Intent.PRICE);
		assertThat(read.draft()).isEmpty();
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class SimulatedModelConfiguration {

		/** Answers by message, so the order the tests run in does not matter. */
		@Bean
		SimulatedChatModel simulatedChatModel() {
			return new SimulatedChatModel(prompt -> prompt.getUserMessage().getText().startsWith("me guardas")
					? "{\"intent\":\"RESERVE\",\"quantity\":2,\"creditRequested\":false}"
					: "{\"intent\":\"PRICE\",\"creditRequested\":false}");
		}

	}

}
