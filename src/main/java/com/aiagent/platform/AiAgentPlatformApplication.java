package com.aiagent.platform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** {@link EnableScheduling} backs exactly one {@code @Scheduled} task in this application -- {@code OutboundCallScheduler}'s database-backed outbound-call job queue poller (see its Javadoc). */
@SpringBootApplication
@EnableScheduling
public class AiAgentPlatformApplication {

	public static void main(String[] args) {
		SpringApplication.run(AiAgentPlatformApplication.class, args);
	}

}
