package com.shreenidhi.microfin;

import org.springframework.boot.SpringApplication;

public class TestMicrofinApplication {

	public static void main(String[] args) {
		SpringApplication.from(MicrofinApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
