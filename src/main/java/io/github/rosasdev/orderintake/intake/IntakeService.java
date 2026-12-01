package io.github.rosasdev.orderintake.intake;

import java.util.List;
import java.util.Optional;

import io.github.rosasdev.orderintake.product.Product;
import io.github.rosasdev.orderintake.product.ProductService;

import org.springframework.stereotype.Service;

/**
 * Takes a message from free text to a checked order draft. It only reads: nothing is
 * stored, held or confirmed here.
 *
 * <p>Deliberately not transactional. The call to the model can take seconds, and a
 * transaction around it would keep a database connection busy for all of them.
 */
@Service
public class IntakeService {

	private final MessageInterpreter interpreter;

	private final ProductService products;

	public IntakeService(MessageInterpreter interpreter, ProductService products) {
		this.interpreter = interpreter;
		this.products = products;
	}

	public Intake read(String message) {
		List<Product> catalog = this.products.findAll();
		MessageInterpretation interpretation = this.interpreter.interpret(message,
				catalog.stream().map(Product::getName).toList());
		Optional<OrderDraft> draft = (interpretation.intent() == Intent.RESERVE)
				? Optional.of(OrderDraftAssembler.assemble(interpretation, catalog)) : Optional.empty();
		return new Intake(interpretation, draft);
	}

	/** Checks a reading of an order against the catalog, with no model involved. */
	public OrderDraft check(MessageInterpretation interpretation) {
		return OrderDraftAssembler.assemble(interpretation, this.products.findAll());
	}

	/**
	 * A message that was understood.
	 *
	 * @param draft present only when the message asks for a reservation
	 */
	public record Intake(MessageInterpretation interpretation, Optional<OrderDraft> draft) {
	}

}
