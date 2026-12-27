package com.lotus.bixi.generator.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.lotus.bixi.generator.entity.GenFieldType;

import java.util.Set;

/**
 * 列属性
 *
 * @author 唐磊x code generator
 * @date 2025-01-01
 */
public interface GenFieldTypeService extends IService<GenFieldType> {

	/**
	 * 根据tableId，获取包列表
	 * @param dsName 数据源名称
	 * @param tableName 表名称
	 * @return 返回包列表
	 */
	Set<String> getPackageByTableId(String dsName, String tableName);

	/**
	 * 当前租户没有字段类型字典时，从默认租户（1）复制一份初始字典。
	 * 迁移 20261227_generator_tenant_isolation.sql 会为既有租户补齐；新租户在首次访问时惰性初始化。
	 */
	void ensureTenantDictionary();

}
