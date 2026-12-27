/*
 *    Copyright (c) 2018-2025, lengleng All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * Redistributions of source code must retain the above copyright notice,
 * this list of conditions and the following disclaimer.
 * Redistributions in binary form must reproduce the above copyright
 * notice, this list of conditions and the following disclaimer in the
 * documentation and/or other materials provided with the distribution.
 * Neither the name of the pig4cloud.com developer nor the names of its
 * contributors may be used to endorse or promote products derived from
 * this software without specific prior written permission.
 * Author: lengleng (wangiegie@gmail.com)
 */
package com.lotus.bixi.generator.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.generator.entity.GenFieldType;
import com.lotus.bixi.generator.mapper.GenFieldTypeMapper;
import com.lotus.bixi.generator.service.GenFieldTypeService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 列属性
 *
 * @author 唐磊x code generator
 * @date 2025-01-01
 */
@Service
@ConditionalOnProperty(prefix = "generator", name = "enabled", havingValue = "true", matchIfMissing = true)
public class GenFieldTypeServiceImpl extends ServiceImpl<GenFieldTypeMapper, GenFieldType>
		implements GenFieldTypeService {

	/**
	 * 根据tableId，获取包列表
	 * @param dsName 数据源名称
	 * @param tableName 表名称
	 * @return 返回包列表
	 */
	@Override
	public Set<String> getPackageByTableId(String dsName, String tableName) {
		Set<String> importList = baseMapper.getPackageByTableId(dsName, tableName);
		return importList.stream().filter(StrUtil::isNotBlank).collect(Collectors.toSet());
	}

	/**
	 * 字段类型字典现在按租户隔离（唯一键含 tenant_id）。迁移会为既有租户复制默认字典；
	 * 迁移后新建的租户在首次访问时从默认租户（1）复制一份，避免新租户导入/同步生成表时无映射可用。
	 * 只读默认租户数据时走显式跳过租户拦截器的专用查询，普通读写仍受拦截器约束。
	 */
	@Override
	public void ensureTenantDictionary() {
		Long tenantId = TenantContextHolder.get();
		if (tenantId == null) {
			throw new IllegalStateException("tenant_not_set");
		}
		if (tenantId == 1L || this.count() > 0) {
			return;
		}
		List<GenFieldType> defaults = baseMapper.selectDefaultTenantDictionary();
		if (defaults == null || defaults.isEmpty()) {
			return;
		}
		try {
			for (GenFieldType source : defaults) {
				GenFieldType copy = new GenFieldType();
				copy.setColumnType(source.getColumnType());
				copy.setAttrType(source.getAttrType());
				copy.setPackageName(source.getPackageName());
				copy.setRemark(source.getRemark());
				copy.setDelFlag("0");
				copy.setStatus("0");
				copy.setDataStatus("0");
				baseMapper.insert(copy);
			}
		}
		catch (DuplicateKeyException concurrentInit) {
			// 并发首访时另一请求已复制同名字段类型：只要当前租户已有字典即视为成功。
			if (this.count() <= 0) {
				throw concurrentInit;
			}
		}
	}

}
