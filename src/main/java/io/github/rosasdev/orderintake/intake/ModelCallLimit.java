package io.github.rosasdev.orderintake.intake;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import io.github.rosasdev.orderintake.shared.HandlingProperties;
import jakarta.annotation.PreDestroy;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Flux;

/**
 * Puts a time limit on every call to a model, whichever provider it is (ADR-0003).
 *
 * <p>The limit covers one call with the provider's own retries in it, and nothing else: the
 * tools the agent asks for run in the caller's thread between calls, so a timeout never
 * leaves a tool half done. A call that runs out is abandoned and its thread interrupted;
 * whatever it would have answered is never read.
 */
@Component
public class ModelCallLimit {

	private final Duration timeout;

	private final ExecutorService calls = Executors.newVirtualThreadPerTaskExecutor();

	public ModelCallLimit(HandlingProperties properties) {
		this.timeout = properties.modelTimeout();
	}

	/** The same model, giving up on any call that takes longer than the timeout. */
	public ChatModel limit(ChatModel model) {
		return new TimeLimitedChatModel(model);
	}

	@PreDestroy
	void stop() {
		this.calls.shutdownNow();
	}

	private final class TimeLimitedChatModel implements ChatModel {

		private final ChatModel model;

		TimeLimitedChatModel(ChatModel model) {
			this.model = model;
		}

		@Override
		public ChatResponse call(Prompt prompt) {
			Future<ChatResponse> answer = ModelCallLimit.this.calls.submit(() -> this.model.call(prompt));
			try {
				return answer.get(ModelCallLimit.this.timeout.toMillis(), TimeUnit.MILLISECONDS);
			}
			catch (TimeoutException ex) {
				answer.cancel(true);
				throw new ModelTimeoutException(ModelCallLimit.this.timeout);
			}
			catch (ExecutionException ex) {
				if (ex.getCause() instanceof RuntimeException cause) {
					throw cause;
				}
				if (ex.getCause() instanceof Error error) {
					throw error;
				}
				throw new IllegalStateException("the call to the model failed", ex.getCause());
			}
			catch (InterruptedException ex) {
				answer.cancel(true);
				Thread.currentThread().interrupt();
				throw new IllegalStateException("interrupted while waiting for the model", ex);
			}
		}

		@Override
		public Flux<ChatResponse> stream(Prompt prompt) {
			return this.model.stream(prompt).timeout(ModelCallLimit.this.timeout);
		}

		@Override
		public ChatOptions getOptions() {
			return this.model.getOptions();
		}

		@Override
		public ChatOptions getDefaultOptions() {
			return this.model.getDefaultOptions();
		}

	}

	/** The model did not answer in time. */
	public static class ModelTimeoutException extends RuntimeException {

		ModelTimeoutException(Duration timeout) {
			super("the model did not answer within " + timeout);
		}

	}

}
