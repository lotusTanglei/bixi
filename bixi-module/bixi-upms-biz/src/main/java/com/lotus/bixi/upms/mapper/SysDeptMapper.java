

package com.lotus.bixi.upms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotus.bixi.upms.api.entity.SysDept;
import com.lotus.bixi.upms.api.entity.SysDeptRelation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 部门管理 Mapper 接口
 * </p>
 *
 * @author 唐磊
 * @since 2018-01-20
 */
@Mapper
public interface SysDeptMapper extends BaseMapper<SysDept> {

    /** Active (not logically deleted) departments of one tenant used to rebuild the global closure table. */
    @Select("SELECT id, parent_id AS parentId, tenant_id AS tenantId, del_flag AS delFlag FROM sys_dept "
            + "WHERE tenant_id = #{tenantId} AND del_flag = '0'")
    List<SysDept> selectActiveDeptsForClosure(@Param("tenantId") Long tenantId);

    /**
     * sys_dept_relation is a global relation table without tenant_id. Department IDs are globally unique, so
     * rows to replace are selected through the tenant's departments (including logically deleted rows).
     */
    @Delete("DELETE FROM sys_dept_relation WHERE ancestor IN "
            + "(SELECT id FROM sys_dept WHERE tenant_id = #{tenantId}) "
            + "OR descendant IN (SELECT id FROM sys_dept WHERE tenant_id = #{tenantId})")
    int deleteClosureRowsForTenant(@Param("tenantId") Long tenantId);

    @Insert("<script>INSERT IGNORE INTO sys_dept_relation (ancestor, descendant) VALUES "
            + "<foreach collection='relations' item='relation' separator=','>"
            + "(#{relation.ancestor}, #{relation.descendant})"
            + "</foreach></script>")
    int insertClosureRows(@Param("relations") List<SysDeptRelation> relations);

}
