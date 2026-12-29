package com.lotus.bixi.seata.demo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Dev-only Seata AT demo entry point.
 *
 * <p>Run the same jar twice with {@code --spring.profiles.active=order} and
 * {@code --spring.profiles.active=stock}. The order service writes
 * {@code demo_order}, calls the stock service over HTTP, and the stock service
 * writes {@code demo_stock} before throwing. Both writes must be rolled back.</p>
 */
@SpringBootApplication
public class SeataDemoApplication {

	public static void main(String[] args) {
		SpringApplication.run(SeataDemoApplication.class, args);
	}

}
