package com.lotus.bixi.upms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedger;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface NoticeDeliveryLedgerMapper extends BaseMapper<NoticeDeliveryLedger> {

    @Select("SELECT * FROM sys_notice_delivery_ledger WHERE event_id = #{eventId} AND del_flag = '0' LIMIT 1")
    NoticeDeliveryLedger selectByEventId(@Param("eventId") String eventId);

    @Select("SELECT * FROM sys_notice_delivery_ledger WHERE event_id = #{eventId} "
            + "AND tenant_id = #{tenantId} AND del_flag = '0' LIMIT 1")
    NoticeDeliveryLedger selectByEventIdAndTenant(@Param("eventId") String eventId, @Param("tenantId") Long tenantId);

    @Select("SELECT * FROM sys_notice_delivery_ledger "
            + "WHERE tenant_id = #{tenantId} AND state IN "
            + "('FAILED','UNKNOWN') AND del_flag = '0' ORDER BY last_attempt_at ASC")
    List<NoticeDeliveryLedger> selectUnresolved(@Param("tenantId") Long tenantId);

    /**
     * Compare-and-set claim.  PENDING rows are claimable only when no worker
     * currently owns the lease; FAILED/UNKNOWN are explicit retry claims.
     */
    @Update("UPDATE sys_notice_delivery_ledger SET attempt_count = COALESCE(attempt_count, 0) + 1, "
            + "first_attempt_at = COALESCE(first_attempt_at, CURRENT_TIMESTAMP), "
            + "last_attempt_at = CURRENT_TIMESTAMP, state = 'PENDING', "
            + "error_category = NULL, last_error = NULL "
            + "WHERE event_id = #{eventId} AND del_flag = '0' "
            + "AND attempt_count = #{expectedAttempts} AND attempt_count < #{maxAttempts} "
            + "AND (state IN ('FAILED','UNKNOWN') OR (state = 'PENDING' "
            + "AND (last_attempt_at IS NULL OR last_attempt_at < #{staleBefore})))")
    int claimAttempt(@Param("eventId") String eventId, @Param("expectedAttempts") int expectedAttempts,
                     @Param("maxAttempts") int maxAttempts, @Param("staleBefore") LocalDateTime staleBefore);

    @Update("UPDATE sys_notice_delivery_ledger SET state = 'SENT', error_category = NULL, last_error = NULL, "
            + "reconciliation_reason = #{reason} "
            + "WHERE event_id = #{eventId} AND del_flag = '0' AND state <> 'SENT' "
            + "AND (#{attempt} IS NULL OR attempt_count = #{attempt})")
    int markSent(@Param("eventId") String eventId, @Param("attempt") Integer attempt,
                 @Param("reason") String reason);

    @Update("UPDATE sys_notice_delivery_ledger SET state = #{state}, error_category = #{errorCategory}, "
            + "last_error = #{lastError}, reconciliation_reason = #{reason} "
            + "WHERE event_id = #{eventId} AND del_flag = '0' AND state <> 'SENT' "
            + "AND (#{attempt} IS NULL OR attempt_count = #{attempt})")
    int markOutcome(@Param("eventId") String eventId, @Param("attempt") Integer attempt,
                    @Param("state") String state,
                    @Param("errorCategory") String errorCategory, @Param("lastError") String lastError,
                    @Param("reason") String reason);

    @Update("UPDATE sys_notice_delivery_ledger SET reconciled_at = CURRENT_TIMESTAMP, "
            + "reconciled_by = #{actorId}, reconciliation_reason = #{reason} "
            + "WHERE event_id = #{eventId} AND del_flag = '0'")
    int markReconciled(@Param("eventId") String eventId, @Param("actorId") Long actorId,
                       @Param("reason") String reason);
}
