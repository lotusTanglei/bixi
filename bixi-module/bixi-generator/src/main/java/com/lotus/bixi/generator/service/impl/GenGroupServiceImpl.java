package com.lotus.bixi.generator.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.lotus.bixi.generator.entity.GenGroup;
import com.lotus.bixi.generator.entity.GenTemplateGroup;
import com.lotus.bixi.generator.mapper.GenGroupMapper;
import com.lotus.bixi.generator.service.GenGroupService;
import com.lotus.bixi.generator.service.GenTemplateGroupService;
import com.lotus.bixi.generator.util.vo.GroupVO;
import com.lotus.bixi.generator.util.vo.TemplateGroupDTO;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.LinkedList;
import java.util.List;

/**
 * 模板分组
 *
 * @author 唐磊
 * @date 2025-01-01
 */
@Slf4j
@Service
@AllArgsConstructor
@ConditionalOnProperty(prefix = "generator", name = "enabled", havingValue = "true", matchIfMissing = true)
public class GenGroupServiceImpl extends ServiceImpl<GenGroupMapper, GenGroup> implements GenGroupService {

	private final GenTemplateGroupService genTemplateGroupService;

	/**
	 * 新增模板分组
	 * @param genTemplateGroup
	 */
	@Override
	public void saveGenGroup(TemplateGroupDTO genTemplateGroup) {
		// 关系表没有租户列，写入前必须确认模板属于当前租户
		genTemplateGroupService.assertOwnedTemplates(genTemplateGroup.getTemplateId());
		// 1.保存group
		GenGroup group = new GenGroup();
		BeanUtil.copyProperties(genTemplateGroup, group);
		baseMapper.insert(group);
		// 2.保存关系
		List<GenTemplateGroup> goals = new LinkedList<>();
		for (Long templateId : nullToEmpty(genTemplateGroup.getTemplateId())) {
			goals.add(new GenTemplateGroup().setTemplateId(templateId).setGroupId(group.getId()));
		}
		if (!goals.isEmpty()) {
			genTemplateGroupService.saveBatch(goals);
		}

	}

	/**
	 * 按照ids删除
	 * @param ids groupIds
	 */
	@Override
	public void delGroupAndTemplate(Long[] ids) {
		List<Long> groupIds = CollUtil.toList(ids);
		if (groupIds.isEmpty()) {
			return;
		}
		// gen_template_group 没有租户列：删除关系前必须确认分组全部属于当前租户，
		// 否则跨租户的模板关系会被一并删除。
		genTemplateGroupService.assertOwnedGroups(groupIds);
		// 删除分组
		this.removeBatchByIds(groupIds);
		// 删除关系
		genTemplateGroupService
			.remove(Wrappers.<GenTemplateGroup>lambdaQuery().in(GenTemplateGroup::getGroupId, groupIds));
	}

	/**
	 * 按照id查询
	 * @param id
	 * @return
	 */
	@Override
	public GroupVO getGroupVoById(Long id) {
		return baseMapper.getGroupVoById(id);
	}

	/**
	 * 根据id更新
	 * @param groupVo
	 */
	@Override
	public void updateGroupAndTemplateById(GroupVO groupVo) {
		// 关系表没有租户列：改写关系前必须确认分组与模板都属于当前租户
		genTemplateGroupService.assertOwnedGroup(groupVo.getId());
		List<Long> templateIds = nullToEmpty(groupVo.getTemplateId());
		genTemplateGroupService.assertOwnedTemplates(templateIds);
		// 1.更新自身
		GenGroup group = new GenGroup();
		BeanUtil.copyProperties(groupVo, group);
		this.updateById(group);
		// 2.更新模板
		// 2.1根据id删除之前的模板
		genTemplateGroupService.remove(
				Wrappers.<GenTemplateGroup>lambdaQuery().eq(GenTemplateGroup::getGroupId, groupVo.getId()));
		// 2.2根据ids创建新的模板分组赋值
		List<GenTemplateGroup> goals = new LinkedList<>();
		for (Long templateId : templateIds) {
			goals.add(new GenTemplateGroup().setGroupId(groupVo.getId()).setTemplateId(templateId));
		}
		if (!goals.isEmpty()) {
			genTemplateGroupService.saveBatch(goals);
		}
	}

	private static List<Long> nullToEmpty(List<Long> ids) {
		return ids == null ? List.of() : ids;
	}

	private static List<Long> nullToEmpty(Long[] ids) {
		return ids == null ? List.of() : java.util.Arrays.asList(ids);
	}

}
