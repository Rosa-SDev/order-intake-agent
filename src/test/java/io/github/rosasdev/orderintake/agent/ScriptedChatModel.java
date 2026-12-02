package io.github.rosasdev.orderintake.agent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

/**
 * Plays both parts of the model: the interpreter, recognised by its instructions, and the
 * agent, which calls the tools it is told to. Remembers which tools it was offered.
 */
class ScriptedChatModel implements ChatModel {

	private final Deque<String> interpretations = new ArrayDeque<>();

	private Supplier<AssistantMessage> agent = () -> new AssistantMessage("I did nothing");

	private List<String> offeredTools = List.of();

	private int agentCalls;

	private volatile CountDownLatch reached;

	private volatile CountDownLatch release;

	void reset() {
		this.interpretations.clear();
		this.agent = () -> new AssistantMessage("I did nothing");
		this.offeredTools = List.of();
		this.agentCalls = 0;
		this.reached = null;
		this.release = null;
	}

	ScriptedChatModel interprets(String json) {
		this.interpretations.add(json);
		return this;
	}

	ScriptedChatModel thenCalls(String tool, String arguments) {
		return thenCalls(new ToolCall("1", "function", tool, arguments));
	}

	ScriptedChatModel thenCalls(ToolCall... calls) {
		this.agent = () -> AssistantMessage.builder().content("").toolCalls(List.of(calls)).build();
		return this;
	}

	ScriptedChatModel thenSays(String text) {
		this.agent = () -> new AssistantMessage(text);
		return this;
	}

	ScriptedChatModel thenFails() {
		this.agent = () -> {
			throw new IllegalStateException("quota exceeded");
		};
		return this;
	}

	/** Holds every reading until {@code release} opens, after counting down {@code reached}. */
	ScriptedChatModel holdsReadingsUntil(CountDownLatch reached, CountDownLatch release) {
		this.reached = reached;
		this.release = release;
		return this;
	}

	List<String> offeredTools() {
		return this.offeredTools;
	}

	int agentCalls() {
		return this.agentCalls;
	}

	@Override
	public ChatResponse call(Prompt prompt) {
		if (prompt.getSystemMessage().getText().startsWith("You interpret")) {
			hold();
			if (this.interpretations.isEmpty()) {
				throw new IllegalStateException("no model");
			}
			return respond(new AssistantMessage(
					(this.interpretations.size() > 1) ? this.interpretations.poll() : this.interpretations.peek()));
		}
		this.agentCalls++;
		if (this.agentCalls > 5) {
			throw new AssertionError("the agent is looping");
		}
		this.offeredTools = new ArrayList<>();
		if (prompt.getOptions() instanceof ToolCallingChatOptions options) {
			options.getToolCallbacks().forEach(tool -> this.offeredTools.add(tool.getToolDefinition().name()));
		}
		return respond(this.agent.get());
	}

	@Override
	public ChatOptions getOptions() {
		return ToolCallingChatOptions.builder().build();
	}

	private void hold() {
		CountDownLatch gate = this.release;
		if (gate == null) {
			return;
		}
		this.reached.countDown();
		try {
			if (!gate.await(20, TimeUnit.SECONDS)) {
				throw new AssertionError("the reading was never released");
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	private static ChatResponse respond(AssistantMessage message) {
		return new ChatResponse(List.of(new Generation(message)));
	}

}
