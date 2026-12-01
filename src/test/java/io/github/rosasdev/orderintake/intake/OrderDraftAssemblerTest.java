package io.github.rosasdev.orderintake.intake;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import io.github.rosasdev.orderintake.intake.OrderDraft.Issue;
import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.reservation.Fulfillment;
import io.github.rosasdev.orderintake.reservation.PaymentMethod;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.EnumSource.Mode;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** The deterministic half of the extraction: no model, no database. */
class OrderDraftAssemblerTest {

	private final Product vanilla = product(1L, "Vainilla con chips");

	private final Product chocolate = product(2L, "Chocolate");

	private final Product redVelvet = discontinued(3L, "Red Velvet");

	private static Product product(Long id, String name) {
		Product product = new Product(name, new BigDecimal("7000"));
		ReflectionTestUtils.setField(product, "id", id);
		return product;
	}

	private static Product discontinued(Long id, String name) {
		Product product = product(id, name);
		product.deactivate();
		return product;
	}

	private static MessageInterpretation reserve(String product, Integer quantity) {
		return new MessageInterpretation(Intent.RESERVE, product, quantity, null, null, null, null, false);
	}

	private OrderDraft withOneFlavor(String product, Integer quantity) {
		return OrderDraftAssembler.assemble(reserve(product, quantity), List.of(this.vanilla, this.redVelvet));
	}

	@Test
	void resolvesANamedFlavorWhateverItsCase() {
		OrderDraft draft = withOneFlavor("vainilla CON chips", 2);

		assertThat(draft.productId()).isEqualTo(1L);
		assertThat(draft.isReadyToReserve()).isTrue();
	}

	@Test
	void assumesTheFlavorWhenOnlyOneIsSold() {
		OrderDraft draft = withOneFlavor(null, 2);

		assertThat(draft.productId()).isEqualTo(1L);
		assertThat(draft.productMentioned()).isNull();
		assertThat(draft.isReadyToReserve()).isTrue();
	}

	@Test
	void doesNotAssumeTheFlavorWhenSeveralAreSold() {
		OrderDraft draft = OrderDraftAssembler.assemble(reserve(null, 2), List.of(this.vanilla, this.chocolate));

		assertThat(draft.productId()).isNull();
		assertThat(draft.issues()).containsExactly(Issue.MISSING_PRODUCT);
	}

	@Test
	void doesNotAssumeTheFlavorWhenNoneIsSold() {
		OrderDraft draft = OrderDraftAssembler.assemble(reserve(null, 2), List.of(this.redVelvet));

		assertThat(draft.issues()).containsExactly(Issue.MISSING_PRODUCT);
	}

	/** Both gaps are also how an order for several flavors arrives. */
	@Test
	void assumesNothingWhenNeitherFlavorNorQuantityIsKnown() {
		OrderDraft draft = withOneFlavor(null, null);

		assertThat(draft.productId()).isNull();
		assertThat(draft.issues()).containsExactlyInAnyOrder(Issue.MISSING_PRODUCT, Issue.MISSING_QUANTITY);
	}

	@Test
	void neverAssumesAQuantity() {
		OrderDraft draft = withOneFlavor("Vainilla con chips", null);

		assertThat(draft.quantity()).isNull();
		assertThat(draft.issues()).containsExactly(Issue.MISSING_QUANTITY);
	}

	@Test
	void reportsADiscontinuedFlavorInsteadOfReplacingIt() {
		OrderDraft draft = withOneFlavor("Red Velvet", 1);

		assertThat(draft.productId()).isNull();
		assertThat(draft.productMentioned()).isEqualTo("Red Velvet");
		assertThat(draft.issues()).containsExactly(Issue.DISCONTINUED_PRODUCT);
	}

	@Test
	void reportsAFlavorTheCatalogDoesNotHave() {
		OrderDraft draft = withOneFlavor("pistacho", 1);

		assertThat(draft.productId()).isNull();
		assertThat(draft.productMentioned()).isEqualTo("pistacho");
		assertThat(draft.issues()).containsExactly(Issue.UNKNOWN_PRODUCT);
	}

	@Test
	void carriesEveryOtherDetailUnchanged() {
		OrderDraft draft = OrderDraftAssembler.assemble(new MessageInterpretation(Intent.RESERVE, null, 3,
				Fulfillment.DELIVERY, "bloque 33", "a las 11", PaymentMethod.TRANSFER, true), List.of(this.vanilla));

		assertThat(draft).isEqualTo(new OrderDraft(1L, null, 3, Fulfillment.DELIVERY, "bloque 33", "a las 11",
				PaymentMethod.TRANSFER, true, Set.of()));
	}

	@ParameterizedTest
	@EnumSource(value = Intent.class, names = "RESERVE", mode = Mode.EXCLUDE)
	void refusesAMessageThatIsNotAnOrder(Intent intent) {
		MessageInterpretation interpretation = new MessageInterpretation(intent, null, 1, null, null, null, null,
				false);

		assertThatIllegalArgumentException()
				.isThrownBy(() -> OrderDraftAssembler.assemble(interpretation, List.of(this.vanilla)));
	}

}
