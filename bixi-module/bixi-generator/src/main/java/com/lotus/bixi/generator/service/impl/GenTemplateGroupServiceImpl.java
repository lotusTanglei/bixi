package com.lotus.bixi.generator.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.lotus.bixi.generator.entity.GenGroup;
import com.lotus.bixi.generator.entity.GenTemplate;
import com.lotus.bixi.generator.entity.GenTemplateGroup;
import com.lotus.bixi.generator.mapper.GenGroupMapper;
import com.lotus.bixi.generator.mapper.GenTemplateGroupMapper;
import com.lotus.bixi.generator.mapper.GenTemplateMapper;
import com.lotus.bixi.generator.service.GenTemplateGroupService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 模板分组关联表
 *
 * @author 唐磊
 * @date 2025-01-01
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "generator", name = "enabled", havingValue = "true", matchIfMissing = true)
public class GenTemplateGroupServiceImpl extends ServiceImpl<GenTemplateGroupMapper, GenTemplateGroup>
		implements GenTemplateGroupService {

	private final GenGroupMapper genGroupMapper;

	private final GenTemplateMapper genTemplateMapper;

	@Override
	public void assertOwnedGroup(Long groupId) {
		if (groupId == null) {
			throw new IllegalArgumentException("模板分组ID不能为空");
		}
		assertOwnedGroups(List.of(groupId));
	}

	@Override
	public void assertOwnedGroups(Collection<Long> groupIds) {
		Set<Long> requested = distinct(groupIds, "模板分组ID不能为空");
		if (requested.isEmpty()) {
			return;
		}
		Long owned = genGroupMapper.selectCount(Wrappers.<GenGroup>lambdaQuery().in(GenGroup::getId, requested));
		if (owned == null || owned.longValue() != requested.size()) {
			throw new IllegalArgumentException("模板分组不存在或不属于当前租户: " + requested);
		}
	}

	@Override
	public void assertOwnedTemplate(Long templateId) {
		if (templateId == null) {
			throw new IllegalArgumentException("模板ID不能为空");
		}
		assertOwnedTemplates(List.of(templateId));
	}

	@Override
	public void assertOwnedTemplates(Collection<Long> templateIds) {
		Set<Long> requested = distinct(templateIds, "模板ID不能为空");
		if (requested.isEmpty()) {
			return;
		}
		Long owned = genTemplateMapper.selectCount(
			Wrappers.<GenTemplate>lambdaQuery().in(GenTemplate::getId, requested));
		if (owned == null || owned.longValue() != requested.size()) {
			throw new IllegalArgumentException("模板不存在或不属于当前租户: " + requested);
		}
	}

	@Override
	public List<Long> ownedGroupIds() {
		return genGroupMapper.selectList(Wrappers.<GenGroup>lambdaQuery().select(GenGroup::getId))
			.stream()
			.map(GenGroup::getId)
			.toList();
	}

	private static Set<Long> distinct(Collection<Long> ids, String blankMessage) {
		if (ids == null) {
			return Set.of();
		}
		Set<Long> distinct = new LinkedHashSet<>();
		for (Long id : ids) {
			if (id == null) {
				throw new IllegalArgumentException(blankMessage);
			}
			distinct.add(id);
		}
		return distinct;
	}

}
