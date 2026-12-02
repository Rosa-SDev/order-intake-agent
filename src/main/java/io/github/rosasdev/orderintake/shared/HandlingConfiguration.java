package io.github.rosasdev.orderintake.shared;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(HandlingProperties.class)
public class HandlingConfiguration {

}
