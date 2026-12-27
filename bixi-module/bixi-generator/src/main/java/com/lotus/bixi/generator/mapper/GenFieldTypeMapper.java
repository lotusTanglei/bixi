package com.lotus.bixi.generator.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotus.bixi.generator.entity.GenFieldType;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Set;

/**
 * 列属性
 *
 * @author 唐磊
 * @date 2025-01-01
 */
@Mapper
public interface GenFieldTypeMapper extends BaseMapper<GenFieldType> {

	/**
	 * 根据tableId，获取包列表
	 * @param dsName 数据源名称
	 * @param tableName 表名称
	 * @return 返回包列表
	 */
	Set<String> getPackageByTableId(@Param("dsName") String dsName, @Param("tableName") String tableName);

	/**
	 * 读取默认租户（1）的字段类型字典，用于新租户首次访问时初始化自己的租户级字典。
	 * 必须显式跳过租户拦截器并限定 tenant_id = 1，不能用作普通业务查询。
	 * @return 默认租户的活动字段类型
	 */
	@InterceptorIgnore(tenantLine = "true")
	@Select("SELECT id, column_type, attr_type, package_name, remark, del_flag, status, data_status, tenant_id "
			+ "FROM gen_field_type WHERE tenant_id = 1 AND del_flag = '0'")
	List<GenFieldType> selectDefaultTenantDictionary();

}
