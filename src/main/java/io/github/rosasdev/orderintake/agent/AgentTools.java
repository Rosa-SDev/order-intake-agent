package io.github.rosasdev.orderintake.agent;

import java.util.Objects;

import io.github.rosasdev.orderintake.intake.IntakeService;
import io.github.rosasdev.orderintake.intake.IntakeService.Intake;
import io.github.rosasdev.orderintake.intake.OrderDraft;
import io.github.rosasdev.orderintake.message.MessageService;
import io.github.rosasdev.orderintake.message.ReviewReason;
import io.github.rosasdev.orderintake.shared.DomainRuleViolationException;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.dao.OptimisticLockingFailureException;

/**
 * What the agent can do about one message. These are all of its powers: there is no tool
 * that confirms, rejects, releases, sets a price or says how a payment stands, and no
 * parameter that could.
 *
 * <p>Each set of tools is a separate class because the model is offered only the one that
 * fits how the message was read. Every tool ends the conversation with the model, so a
 * message costs one call and cannot loop, and only the first tool used has any effect.
 */
abstract sealed class AgentTools {

	private static final String HAND_OVER = "Leave the message to the owner, when no other tool fits it or it is unclear";

	private static final String DONE = "done";

	private final Long messageId;

	private final MessageService messages;

	private boolean acted;

	private AgentTools(Long messageId, MessageService messages) {
		this.messageId = messageId;
		this.messages = messages;
	}

	boolean hasActed() {
		return this.acted;
	}

	/**
	 * Offered in every set. Abstract so that each class declares it as a tool itself: Spring
	 * AI does not offer a tool method that is inherited.
	 */
	public abstract String handToOwner();

	final String handOver() {
		return once(() -> leaveToOwner(ReviewReason.AGENT_HANDED_OVER));
	}

	final MessageService messages() {
		return this.messages;
	}

	final Long messageId() {
		return this.messageId;
	}

	final void leaveToOwner(ReviewReason reason) {
		this.messages.leaveToOwner(this.messageId, reason);
	}

	/**
	 * Marked as done only once it worked, so that a tool that fails leaves the message to
	 * the owner instead of half handled.
	 */
	final String once(Runnable action) {
		if (this.acted) {
			return "refused: the message was already handled";
		}
		action.run();
		this.acted = true;
		return DONE;
	}

	/** For an order with everything a draft needs. */
	static final class CompleteOrder extends AgentTools {

		private final Intake intake;

		private final IntakeService intakeService;

		private final Validator validator;

		CompleteOrder(Long messageId, MessageService messages, Intake intake, IntakeService intakeService,
				Validator validator) {
			super(messageId, messages);
			this.intake = intake;
			this.intakeService = intakeService;
			this.validator = validator;
		}

		/**
		 * Drafts the order only if its flavor and quantity are the ones interpreted before.
		 * The model has then read the same order twice, under two different prompts; when
		 * the readings differ, a person decides which is right. Place, time and payment
		 * method come from the interpretation, which is the reading that is evaluated.
		 */
		@Tool(returnDirect = true, description = "Create a draft of the order, which the owner will approve or reject")
		public String createDraftOrder(
				@ToolParam(description = "Flavor, exactly as it appears in the catalog") String product,
				@ToolParam(description = "Number of cookies the customer asks for") Integer quantity) {
			return once(() -> createDraft(new DraftOrderRequest(product, quantity)));
		}

		private void createDraft(DraftOrderRequest request) {
			OrderDraft interpreted = this.intake.draft().orElseThrow();
			if (!this.validator.validate(request).isEmpty() || !agrees(request, interpreted)) {
				leaveToOwner(ReviewReason.READINGS_DISAGREE);
				return;
			}
			try {
				messages().draft(messageId(), interpreted);
			}
			catch (DomainRuleViolationException | OptimisticLockingFailureException ex) {
				leaveToOwner(ReviewReason.NOT_AVAILABLE);
			}
		}

		private boolean agrees(DraftOrderRequest request, OrderDraft interpreted) {
			OrderDraft asked = this.intakeService.check(this.intake.interpretation().withOrder(request.product(),
					request.quantity()));
			return asked.isReadyToReserve() && Objects.equals(asked.productId(), interpreted.productId())
					&& Objects.equals(asked.quantity(), interpreted.quantity());
		}

		@Override
		@Tool(returnDirect = true, description = HAND_OVER)
		public String handToOwner() {
			return handOver();
		}

	}

	/** For an order that cannot be drafted until the customer says more. */
	static final class IncompleteOrder extends AgentTools {

		private final OrderDraft order;

		private final CatalogReplies replies;

		IncompleteOrder(Long messageId, MessageService messages, OrderDraft order, CatalogReplies replies) {
			super(messageId, messages);
			this.order = order;
			this.replies = replies;
		}

		/** The model decides to ask; what is asked follows from what the order is missing. */
		@Tool(returnDirect = true, description = "Ask the customer for whatever the order is missing: the flavor, the quantity, or a flavor that is on sale")
		public String askCustomer() {
			return once(() -> {
				if (this.replies.isAnythingOnSale()) {
					messages().askCustomer(messageId(), this.replies.question(this.order.issues()));
				}
				else {
					leaveToOwner(ReviewReason.NOT_AVAILABLE);
				}
			});
		}

		@Override
		@Tool(returnDirect = true, description = HAND_OVER)
		public String handToOwner() {
			return handOver();
		}

	}

	/** For a question about what there is and what it costs. */
	static final class Question extends AgentTools {

		private final String flavor;

		private final CatalogReplies replies;

		Question(Long messageId, MessageService messages, String flavor, CatalogReplies replies) {
			super(messageId, messages);
			this.flavor = flavor;
			this.replies = replies;
		}

		@Tool(returnDirect = true, description = "Answer the customer with the flavors, prices and units left")
		public String answerFromCatalog() {
			return once(() -> messages().answer(messageId(), this.replies.answer(this.flavor)));
		}

		@Override
		@Tool(returnDirect = true, description = HAND_OVER)
		public String handToOwner() {
			return handOver();
		}

	}

	record DraftOrderRequest(@NotBlank @Size(max = 80) String product, @NotNull @Positive Integer quantity) {
	}

}
