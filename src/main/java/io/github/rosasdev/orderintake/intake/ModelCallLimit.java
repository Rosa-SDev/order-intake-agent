package io.github.rosasdev.orderintake.intake;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import io.github.rosasdev.orderintake.shared.HandlingProperties;
import jakarta.annotation.PreDestroy;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Flux;

/**
 * Puts a time limit on the model, whichever provider it is (ADR-0003).
 *
 * <p>Handling one message asks the model several times: the interpreter repeats a reading
 * that does not match the schema, and the agent loops through its tools. So the limit is one
 * budget for all of them, started by {@link #withinOneHandling}; outside a handling, each call
 * gets the whole budget. That is what makes a handling end before the sweep may take its
 * message over (ADR-0009).
 *
 * <p>The limit covers the calls with the provider's own retries in them, and nothing else: the
 * tools the agent asks for run in the caller's thread between calls, so a timeout never
 * leaves a tool half done. A call that runs out is abandoned and its thread interrupted;
 * whatever it would have answered is never read.
 */
@Component
public class ModelCallLimit {

	private final Duration timeout;

	private final ExecutorService calls = Executors.newVirtualThreadPerTaskExecutor();

	/** When the current thread's handling runs out of model time, in {@link System#nanoTime()}. */
	private final ThreadLocal<Long> deadline = new ThreadLocal<>();

	public ModelCallLimit(HandlingProperties properties) {
		this.timeout = properties.modelTimeout();
	}

	/** The same model, giving up on any call that would go past the budget. */
	public ChatModel limit(ChatModel model) {
		return new TimeLimitedChatModel(model);
	}

	/**
	 * Runs one handling of a message with a single budget for every model call in it. A
	 * handling inside another one shares the outer budget.
	 */
	public <T> T withinOneHandling(Supplier<T> handling) {
		if (this.deadline.get() != null) {
			return handling.get();
		}
		this.deadline.set(System.nanoTime() + this.timeout.toNanos());
		try {
			return handling.get();
		}
		finally {
			this.deadline.remove();
		}
	}

	/** What is left of the budget for a call starting now. */
	private Duration remaining() {
		Long end = this.deadline.get();
		return (end == null) ? this.timeout : Duration.ofNanos(end - System.nanoTime());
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
			Duration left = remaining();
			if (left.isNegative() || left.isZero()) {
				throw new ModelTimeoutException(ModelCallLimit.this.timeout);
			}
			Future<ChatResponse> answer = ModelCallLimit.this.calls.submit(() -> this.model.call(prompt));
			try {
				return answer.get(left.toNanos(), TimeUnit.NANOSECONDS);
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

		/** Nothing here streams, and a stream would need a limit on its whole length. */
		@Override
		public Flux<ChatResponse> stream(Prompt prompt) {
			throw new UnsupportedOperationException("streaming is not time-limited");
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
			super("the model did not answer within the " + timeout + " of the handling");
		}

	}

}
