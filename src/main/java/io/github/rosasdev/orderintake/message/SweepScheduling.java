package io.github.rosasdev.orderintake.message;

import java.time.Duration;

import io.github.rosasdev.orderintake.shared.HandlingProperties;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * Runs the sweep on Spring's single scheduler thread, so two sweeps of one application never
 * overlap. The first one runs a full period after starting, which recovers what a restart
 * interrupted.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SweepScheduling implements SchedulingConfigurer {

	private final InterruptedMessageSweep sweep;

	private final Duration every;

	SweepScheduling(InterruptedMessageSweep sweep, HandlingProperties properties) {
		this.sweep = sweep;
		this.every = properties.sweepEvery();
	}

	@Override
	public void configureTasks(ScheduledTaskRegistrar registrar) {
		registrar.addFixedDelayTask(new FixedDelayTask(this.sweep::sweep, this.every, this.every));
	}

}
