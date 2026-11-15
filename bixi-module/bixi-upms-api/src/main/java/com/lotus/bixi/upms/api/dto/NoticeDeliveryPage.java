package com.lotus.bixi.upms.api.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Paged provider-neutral delivery summaries. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NoticeDeliveryPage {
    private long current;
    private long size;
    private long total;
    private List<NoticeDeliverySummary> records;
}
