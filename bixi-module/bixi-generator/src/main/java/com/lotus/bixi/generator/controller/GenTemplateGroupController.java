package com.lotus.bixi.generator.controller;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.common.log.annotation.SysLog;
import com.lotus.bixi.common.security.annotation.HasPermission;
import com.lotus.bixi.generator.entity.GenTemplateGroup;
import com.lotus.bixi.generator.service.GenTemplateGroupService;
import com.pig4cloud.plugin.excel.annotation.ResponseExcel;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 模板分组关联表
 *
 * <p>gen_template_group 没有 tenant_id 列且被租户拦截器显式豁免，因此每个入口都必须先经
 * 租户过滤的 gen_group / gen_template 校验归属，禁止只按 groupId 跨租户读写模板关系。</p>
 *
 * @author 唐磊
 * @date 2025-01-01
 */
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "generator", name = "enabled", havingValue = "true", matchIfMissing = true)
@RequestMapping("/templateGroup")
@Tag(description = "templateGroup", name = "模板分组关联表管理")
@SecurityRequirement(name = HttpHeaders.AUTHORIZATION)
public class GenTemplateGroupController {

	private final GenTemplateGroupService genTemplateGroupService;

	/**
	 * 分页查询（仅当前租户拥有的分组关系）
	 * @param page 分页对象
	 * @param genTemplateGroup 模板分组关联表
	 * @return
	 */
	@Operation(summary = "分页查询", description = "分页查询")
	@GetMapping("/page")
	@HasPermission("codegen_template_group_view")
	public R getgenTemplateGroupPage(Page page, GenTemplateGroup genTemplateGroup) {
		List<Long> ownedGroups = genTemplateGroupService.ownedGroupIds();
		if (ownedGroups.isEmpty()) {
			return R.ok(new Page<>(page.getCurrent(), page.getSize()));
		}
		LambdaQueryWrapper<GenTemplateGroup> wrapper = Wrappers.<GenTemplateGroup>lambdaQuery()
			.in(GenTemplateGroup::getGroupId, ownedGroups)
			.eq(genTemplateGroup != null && genTemplateGroup.getTemplateId() != null,
				GenTemplateGroup::getTemplateId,
				genTemplateGroup == null ? null : genTemplateGroup.getTemplateId());
		return R.ok(genTemplateGroupService.page(page, wrapper));
	}

	/**
	 * 查询指定分组下的模板关系
	 * @param groupId 分组id
	 * @return
	 */
	@Operation(summary = "通过分组查询", description = "通过分组查询")
	@GetMapping("/{groupId}")
	@HasPermission("codegen_template_group_view")
	public R getById(@PathVariable("groupId") Long groupId) {
		genTemplateGroupService.assertOwnedGroup(groupId);
		return R.ok(genTemplateGroupService.list(Wrappers.<GenTemplateGroup>lambdaQuery()
			.eq(GenTemplateGroup::getGroupId, groupId)));
	}

	/**
	 * 新增模板分组关联表
	 * @param genTemplateGroup 模板分组关联表
	 * @return
	 */
	@Operation(summary = "新增模板分组关联表", description = "新增模板分组关联表")
	@SysLog("新增模板分组关联表")
	@PostMapping
	@HasPermission("codegen_template_group_add")
	public R save(@RequestBody GenTemplateGroup genTemplateGroup) {
		genTemplateGroupService.assertOwnedGroup(genTemplateGroup.getGroupId());
		genTemplateGroupService.assertOwnedTemplate(genTemplateGroup.getTemplateId());
		return R.ok(genTemplateGroupService.save(genTemplateGroup));
	}

	/**
	 * 绑定模板到分组。关联表以 (group_id, template_id) 为主键且没有 @TableId，
	 * 因此更新语义是幂等绑定：关系已存在时不重复写入。
	 * @param genTemplateGroup 模板分组关联表
	 * @return
	 */
	@Operation(summary = "修改模板分组关联表", description = "修改模板分组关联表")
	@SysLog("修改模板分组关联表")
	@PutMapping
	@HasPermission("codegen_template_group_edit")
	public R updateById(@RequestBody GenTemplateGroup genTemplateGroup) {
		genTemplateGroupService.assertOwnedGroup(genTemplateGroup.getGroupId());
		genTemplateGroupService.assertOwnedTemplate(genTemplateGroup.getTemplateId());
		boolean exists = genTemplateGroupService.exists(Wrappers.<GenTemplateGroup>lambdaQuery()
			.eq(GenTemplateGroup::getGroupId, genTemplateGroup.getGroupId())
			.eq(GenTemplateGroup::getTemplateId, genTemplateGroup.getTemplateId()));
		return R.ok(exists || genTemplateGroupService.save(genTemplateGroup));
	}

	/**
	 * 通过分组id删除模板分组关联表
	 * @param ids groupId列表
	 * @return
	 */
	@Operation(summary = "通过id删除模板分组关联表", description = "通过id删除模板分组关联表")
	@SysLog("通过id删除模板分组关联表")
	@DeleteMapping
	@HasPermission("codegen_template_group_del")
	public R removeById(@RequestBody Long[] ids) {
		List<Long> groupIds = CollUtil.toList(ids);
		if (groupIds.isEmpty()) {
			return R.ok(Boolean.FALSE);
		}
		genTemplateGroupService.assertOwnedGroups(groupIds);
		return R.ok(genTemplateGroupService.remove(Wrappers.<GenTemplateGroup>lambdaQuery()
			.in(GenTemplateGroup::getGroupId, groupIds)));
	}

	/**
	 * 导出excel 表格
	 * @param genTemplateGroup 查询条件
	 * @return excel 文件流
	 */
	@ResponseExcel
	@GetMapping("/export")
	@HasPermission("codegen_template_group_export")
	public List<GenTemplateGroup> export(GenTemplateGroup genTemplateGroup) {
		List<Long> ownedGroups = genTemplateGroupService.ownedGroupIds();
		if (ownedGroups.isEmpty()) {
			return List.of();
		}
		return genTemplateGroupService.list(Wrappers.<GenTemplateGroup>lambdaQuery()
			.in(GenTemplateGroup::getGroupId, ownedGroups));
	}

}
