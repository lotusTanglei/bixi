package com.lotus.bixi.upms.controller;

import com.lotus.bixi.common.feign.sentinel.handle.GlobalBizExceptionHandler;
import com.lotus.bixi.upms.service.NoticeDeliveryReconciliationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import jakarta.validation.Valid;
import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(MockitoExtension.class)
class NoticeDeliveryReconciliationControllerTest {

    @Mock
    private NoticeDeliveryReconciliationService service;

    private MockMvc http;

    @BeforeEach
    void setUp() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        http = MockMvcBuilders.standaloneSetup(new NoticeDeliveryReconciliationController(service))
                .setValidator(validator)
                .setControllerAdvice(new GlobalBizExceptionHandler())
                .build();
    }

    @Test
    void pageRejectsInvalidPaginationBeforeCallingService() throws Exception {
        http.perform(get("/notice/delivery/page").param("current", "0"))
                .andExpect(status().isBadRequest());
        http.perform(get("/notice/delivery/page").param("size", "101"))
                .andExpect(status().isBadRequest());
        verify(service, never()).page(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void metricsRejectsInvalidPaginationBeforeCallingService() throws Exception {
        http.perform(get("/notice/delivery/metrics").param("current", "0"))
                .andExpect(status().isBadRequest());
        http.perform(get("/notice/delivery/metrics").param("size", "101"))
                .andExpect(status().isBadRequest());
        verify(service, never()).metrics(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void pagedEndpointsUseBeanValidation() throws Exception {
        Method page = NoticeDeliveryReconciliationController.class
                .getMethod("page", com.lotus.bixi.upms.api.dto.NoticeDeliveryQuery.class);
        Method metrics = NoticeDeliveryReconciliationController.class
                .getMethod("metrics", com.lotus.bixi.upms.api.dto.NoticeDeliveryQuery.class);
        assertThat(page.getParameterAnnotations()[0]).anyMatch(annotation -> annotation instanceof Valid);
        assertThat(metrics.getParameterAnnotations()[0]).anyMatch(annotation -> annotation instanceof Valid);
    }
}
