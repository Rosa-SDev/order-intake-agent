package io.github.rosasdev.orderintake.message;

/** Why a message was left to a person. */
public enum ReviewReason {

	/** It is about something the agent has no tool for, such as a change or a payment. */
	NOT_AN_ORDER,

	/** The model never gave a valid interpretation. */
	NOT_UNDERSTOOD,

	/** There was no model to ask, or the call failed. */
	MODEL_UNAVAILABLE,

	/** The agent finished without using any tool. */
	AGENT_DID_NOT_ACT,

	/** The agent chose to leave it to a person. */
	AGENT_HANDED_OVER,

	/** The order the agent tried to draft is not the one that was interpreted. */
	READINGS_DISAGREE,

	/** No batch can cover the order, or the units were taken in the meantime. */
	NOT_AVAILABLE,

	/** The order is still incomplete after asking the customer. */
	STILL_INCOMPLETE,

	/** Handling it stopped halfway every time it was tried, so it is not tried again. */
	HANDLING_FAILED

}
