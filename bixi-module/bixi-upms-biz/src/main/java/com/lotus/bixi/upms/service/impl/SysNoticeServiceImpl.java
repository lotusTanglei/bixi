package com.lotus.bixi.upms.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.core.exception.TenantNotSetException;
import com.lotus.bixi.common.security.util.SecurityUtils;
import com.lotus.bixi.upms.api.constant.NoticeChannel;
import com.lotus.bixi.upms.api.dto.NoticeMessageDTO;
import com.lotus.bixi.upms.api.entity.SysNotice;
import com.lotus.bixi.upms.api.entity.SysUser;
import com.lotus.bixi.upms.api.entity.SysUserNotice;
import com.lotus.bixi.upms.api.entity.SysUserRole;
import com.lotus.bixi.upms.api.vo.SysNoticeVO;
import com.lotus.bixi.upms.mapper.SysNoticeMapper;
import com.lotus.bixi.upms.mapper.SysUserMapper;
import com.lotus.bixi.upms.mq.NoticeDelivery;
import com.lotus.bixi.upms.service.SysNoticeService;
import com.lotus.bixi.upms.service.SysUserNoticeService;
import com.lotus.bixi.upms.service.SysUserRoleService;
import com.lotus.bixi.upms.service.SysUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 消息通知表 服务实现类
 *
 * @author bixi
 * @date 2025-01-01
 */
@Service
@RequiredArgsConstructor
public class SysNoticeServiceImpl extends ServiceImpl<SysNoticeMapper, SysNotice> implements SysNoticeService {

    private final NoticeDelivery noticeDelivery;
    private final SysUserService userService;
    private final SysUserMapper userMapper;
    private final SysUserRoleService userRoleService;
    private final SysUserNoticeService userNoticeService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean saveNotice(SysNoticeVO vo) {
        return saveWithStatus(vo, "0", SecurityUtils.getUser().getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean savePublishedNotice(SysNoticeVO vo) {
        return saveWithStatus(vo, "1", vo.getSenderId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateNotice(SysNoticeVO vo) {
        if (vo.getId() == null) {
            return false;
        }
        validateTargetSelection(vo.getTargetType(), vo.getTargetIds());
        SysNotice update = editableFields(vo);
        boolean result = super.update(update, Wrappers.<SysNotice>lambdaUpdate()
                .eq(SysNotice::getId, vo.getId())
                .eq(SysNotice::getStatus, "0"));
        if (result && StrUtil.isNotBlank(vo.getTargetType())) {
            resolveAndSaveRecipients(vo.getId(), vo.getTargetType(), vo.getTargetIds());
        }
        return result;
    }

    /** An explicitly selected target type must carry at least one target, otherwise updating would wipe recipients. */
    private void validateTargetSelection(String targetType, String targetIds) {
        if (StrUtil.isBlank(targetType)) {
            return;
        }
        String type = targetType.trim();
        if ("0".equals(type)) {
            return;
        }
        if (!"1".equals(type) && !"2".equals(type) && !"3".equals(type)) {
            throw new IllegalArgumentException("通知接收对象类型无效");
        }
        if (StrUtil.isBlank(targetIds)) {
            throw new IllegalArgumentException("通知接收对象不能为空");
        }
    }

    private boolean saveWithStatus(SysNoticeVO vo, String status, Long senderId) {
        SysNotice notice = editableFields(vo);
        notice.setStatus(status);
        notice.setSenderId(senderId);
        // Source-event identity is only persisted for trusted published notices created by the consumer;
        // manual drafts/edits cannot claim or change an idempotency key through editableFields().
        if ("1".equals(status) && StrUtil.isNotBlank(vo.getSourceEventId())) {
            notice.setSourceEventId(vo.getSourceEventId().trim());
        }
        boolean result = super.save(notice);
        if (result) {
            vo.setId(notice.getId());
            vo.setStatus(notice.getStatus());
            vo.setSenderId(notice.getSenderId());
            if (StrUtil.isNotBlank(vo.getTargetType())) {
                resolveAndSaveRecipients(notice.getId(), vo.getTargetType(), vo.getTargetIds());
            }
        }
        return result;
    }

    /** 发送人、发布状态、删除标记和审计字段不允许通过编辑改变。 */
    private SysNotice editableFields(SysNoticeVO vo) {
        SysNotice notice = new SysNotice();
        notice.setTitle(vo.getTitle());
        notice.setContent(vo.getContent());
        notice.setType(vo.getType());
        notice.setPriority(vo.getPriority());
        notice.setDeliveryChannel(NoticeChannel.parse(vo.getDeliveryChannel()).name());
        notice.setRemark(vo.getRemark());
        return notice;
    }

    /**
     * 解析通知接收人并保存到用户通知关联表
     *
     * @param noticeId 通知ID
     * @param targetType 目标类型（0=全体，1=部门，2=角色，3=指定用户）
     * @param targetIds 目标ID集合，逗号分隔
     */
    private void resolveAndSaveRecipients(Long noticeId, String targetType, String targetIds) {
        // 删除已存在的接收人
        userNoticeService.remove(Wrappers.<SysUserNotice>lambdaQuery().eq(SysUserNotice::getNoticeId, noticeId));

        Set<Long> receiverIds = new HashSet<>();

        if ("0".equals(targetType)) { // 全体用户
            List<SysUser> users = userService.list(Wrappers.<SysUser>lambdaQuery().select(SysUser::getId));
            if (users != null) {
                receiverIds.addAll(users.stream().map(SysUser::getId).collect(Collectors.toList()));
            }
        } else if (StrUtil.isNotBlank(targetIds)) {
            List<String> ids = Arrays.asList(targetIds.split(","));
            if ("1".equals(targetType)) { // 部门
                List<SysUser> users = userService.list(Wrappers.<SysUser>lambdaQuery()
                        .select(SysUser::getId)
                        .in(SysUser::getDeptId, ids));
                if (users != null) {
                    receiverIds.addAll(users.stream().map(SysUser::getId).collect(Collectors.toList()));
                }
            } else if ("2".equals(targetType)) { // 角色
                List<SysUserRole> userRoles = userRoleService.list(Wrappers.<SysUserRole>lambdaQuery()
                        .select(SysUserRole::getUserId)
                        .in(SysUserRole::getRoleId, ids));
                if (userRoles != null) {
                    receiverIds.addAll(resolveCurrentTenantUsers(
                            userRoles.stream().map(SysUserRole::getUserId).toList()));
                }
            } else if ("3".equals(targetType)) { // 指定用户
                List<Long> requestedIds = ids.stream().map(this::parseTargetId).toList();
                receiverIds.addAll(resolveCurrentTenantUsers(requestedIds));
            }
        }

        if (!receiverIds.isEmpty()) {
            List<SysUserNotice> userNotices = new ArrayList<>(receiverIds.size());
            for (Long userId : receiverIds) {
                if (userId == null) continue;
                SysUserNotice userNotice = new SysUserNotice();
                userNotice.setNoticeId(noticeId);
                userNotice.setUserId(userId);
                userNotice.setIsRead("0");
                userNotice.setDeliveryStatus(SysUserNotice.DELIVERY_PENDING);
                userNotice.setDeliveryAttempts(0);
                userNotices.add(userNotice);
            }
            userNoticeService.saveBatch(userNotices);
        }
    }

    private List<Long> resolveCurrentTenantUsers(List<Long> requestedIds) {
        if (requestedIds == null || requestedIds.isEmpty()) {
            return List.of();
        }
        // sys_user_role has no tenant column, so every candidate produced by a
        // role lookup must cross this tenant-aware user boundary before insert.
        List<SysUser> users = userMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .select(SysUser::getId)
                .eq(SysUser::getDelFlag, "0")
                .in(SysUser::getId, requestedIds));
        return users == null ? List.of() : users.stream().map(SysUser::getId).toList();
    }

    private Long parseTargetId(String raw) {
        try {
            long value = Long.parseLong(raw.trim());
            if (value > 0) {
                return value;
            }
        }
        catch (NumberFormatException ignored) {
            // Convert malformed target input into a stable client error rather
            // than allowing a partially resolved recipient set.
        }
        throw new IllegalArgumentException("通知收件人ID无效");
    }

    /**
     * 发布草稿或为已发布通知重发实时提醒，不重建通知及收件人。
     *
     * @param id 通知ID
     * @return 是否发送成功
     */
    @Override
    public boolean sendNotice(Long id) {
        // 发布状态先持久化，消费者才能读取；提醒投递失败后可以对已发布通知重试。
        this.update(Wrappers.<SysNotice>lambdaUpdate()
                .set(SysNotice::getStatus, "1")
                .eq(SysNotice::getId, id)
                .eq(SysNotice::getStatus, "0"));
        SysNotice notice = this.getById(id);
        if (notice == null || !"1".equals(notice.getStatus())) {
            return false;
        }

        deliverNotice(notice);
        return true;
    }

    @Override
    public boolean retryNoticeDelivery(Long id) {
        SysNotice notice = this.getById(id);
        if (notice == null || !"1".equals(notice.getStatus())) {
            return false;
        }
        userNoticeService.retryFailedDeliveries(id);
        deliverNotice(notice);
        return true;
    }

    private void deliverNotice(SysNotice notice) {
        Long tenantId = TenantContextHolder.get();
        if (tenantId == null || tenantId <= 0) {
            throw new TenantNotSetException();
        }
        NoticeMessageDTO dto = new NoticeMessageDTO();
        dto.setNoticeId(notice.getId());
        dto.setTenantId(tenantId);
        dto.setTitle(notice.getTitle());
        dto.setContent(notice.getContent());
        dto.setType(notice.getType());
        dto.setSenderId(notice.getSenderId());
        dto.setDeliveryChannel(NoticeChannel.parse(notice.getDeliveryChannel()).name());
        // Target info is not stored in DB anymore, and resolution is done.
        // Consumer just needs to notify.
        noticeDelivery.deliver(dto);
    }
}
