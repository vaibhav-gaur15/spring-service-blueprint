package com.vaibhavgaur.blueprint;

import org.springframework.boot.SpringApplication;

public class TestSpringServiceBlueprintApplication {

	public static void main(String[] args) {
		SpringApplication.from(SpringServiceBlueprintApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
