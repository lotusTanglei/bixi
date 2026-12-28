package com.lotus.bixi.seata.demo.stock;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stock participant. Seata's HTTP interceptor binds the incoming TX_XID, so the
 * insert joins the caller's global transaction. The optional failure happens
 * after the insert to prove the first participant is rolled back too.
 */
@RestController
@RequestMapping("/stock")
@Profile("stock")
public class StockController {

	private final JdbcTemplate jdbcTemplate;

	public StockController(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@PostMapping("/reserve")
	public String reserve(@RequestParam(defaultValue = "true") boolean fail) {
		jdbcTemplate.update("INSERT INTO demo_stock(sku, quantity, create_time) VALUES (?, ?, NOW())", "SKU-DEMO", 1);
		if (fail) {
			throw new IllegalStateException("Simulated stock failure after insert");
		}
		return "reserved";
	}

}
