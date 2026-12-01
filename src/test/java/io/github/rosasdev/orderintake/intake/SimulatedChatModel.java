package io.github.rosasdev.orderintake.intake;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Answers with prepared text, in order, and remembers what it was asked. The last answer
 * repeats, so a model that never gets it right needs only one.
 */
class SimulatedChatModel implements ChatModel {

	private final Deque<String> answers;

	private final List<Prompt> prompts = new ArrayList<>();

	SimulatedChatModel(String... answers) {
		this.answers = new ArrayDeque<>(List.of(answers));
	}

	@Override
	public ChatResponse call(Prompt prompt) {
		this.prompts.add(prompt);
		String answer = (this.answers.size() > 1) ? this.answers.poll() : this.answers.peek();
		return new ChatResponse(List.of(new Generation(new AssistantMessage(answer))));
	}

	int calls() {
		return this.prompts.size();
	}

	Prompt prompt(int call) {
		return this.prompts.get(call);
	}

}
