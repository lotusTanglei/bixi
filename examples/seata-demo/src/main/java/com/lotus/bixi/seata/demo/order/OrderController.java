package com.lotus.bixi.seata.demo.order;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/order")
@Profile("order")
public class OrderController {

	private final OrderService orderService;

	public OrderController(OrderService orderService) {
		this.orderService = orderService;
	}

	@PostMapping("/commit")
	public String commit() {
		orderService.place(false);
		return "committed";
	}

	@PostMapping("/rollback")
	public String rollback() {
		orderService.place(true);
		return "unexpected-success";
	}

}
