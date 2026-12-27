package com.lotus.bixi.generator.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.lotus.bixi.generator.entity.GenTemplateGroup;

import java.util.Collection;
import java.util.List;

/**
 * 模板分组关联表
 *
 * @author 唐磊
 * @date 2025-01-01
 */
public interface GenTemplateGroupService extends IService<GenTemplateGroup> {

	/**
	 * 校验分组属于当前租户。gen_group 受租户拦截器过滤，跨租户分组视为不存在。
	 * @param groupId 分组ID
	 */
	void assertOwnedGroup(Long groupId);

	/**
	 * 批量校验分组归属当前租户。
	 * @param groupIds 分组ID集合
	 */
	void assertOwnedGroups(Collection<Long> groupIds);

	/**
	 * 校验模板属于当前租户。gen_template 受租户拦截器过滤，跨租户模板视为不存在。
	 * @param templateId 模板ID
	 */
	void assertOwnedTemplate(Long templateId);

	/**
	 * 批量校验模板归属当前租户。
	 * @param templateIds 模板ID集合
	 */
	void assertOwnedTemplates(Collection<Long> templateIds);

	/**
	 * 当前租户可见的分组ID（gen_template_group 自身没有租户列，只能经 gen_group 收敛）。
	 * @return 分组ID列表
	 */
	List<Long> ownedGroupIds();

}
