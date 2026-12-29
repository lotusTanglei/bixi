package com.lotus.bixi.seata.demo.order;

import java.util.UUID;

import org.apache.seata.core.context.RootContext;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Order participant. The global transaction starts here and the remote stock
 * call joins it through the TX_XID header.
 */
@Service
@Profile("order")
public class OrderService {

	private final JdbcTemplate jdbcTemplate;

	private final RestClient restClient;

	private final String stockUrl;

	public OrderService(JdbcTemplate jdbcTemplate, @Value("${demo.stock-url}") String stockUrl) {
		this.jdbcTemplate = jdbcTemplate;
		this.stockUrl = stockUrl;
		this.restClient = RestClient.create();
	}

	@GlobalTransactional(name = "seata-demo-place-order", rollbackFor = Exception.class)
	public void place(boolean failInStock) {
		jdbcTemplate.update("INSERT INTO demo_order(order_no, amount, create_time) VALUES (?, ?, NOW())",
				"ORD-" + UUID.randomUUID(), 100);
		String xid = RootContext.getXID();
		if (xid == null || xid.isBlank()) {
			throw new IllegalStateException("No global transaction XID; check seata.enabled and the TM setup");
		}
		restClient.post()
			.uri(stockUrl + "/stock/reserve?fail={fail}", failInStock)
			.header("TX_XID", xid)
			.retrieve()
			.toBodilessEntity();
	}

}
