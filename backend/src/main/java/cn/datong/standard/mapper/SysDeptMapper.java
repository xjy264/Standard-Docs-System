package cn.datong.standard.mapper;

import cn.datong.standard.entity.SysDept;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface SysDeptMapper extends BaseMapper<SysDept> {
    @Select("SELECT * FROM sys_dept WHERE id = #{id} AND deleted = 0 FOR SHARE")
    SysDept selectActiveByIdForShare(@Param("id") Long id);

    @Select("SELECT * FROM sys_dept WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    SysDept selectActiveByIdForUpdate(@Param("id") Long id);

    @Select("""
            SELECT
              (SELECT COUNT(*) FROM sys_doc_category
                WHERE section_dept_id = #{id})
              + (SELECT COUNT(*) FROM sys_doc_item
                WHERE section_dept_id = #{id})
              + (SELECT COUNT(*) FROM sys_doc_node
                WHERE section_dept_id = #{id} OR workshop_dept_id = #{id})
              + (SELECT COUNT(*) FROM sys_doc_item_workshop_scope
                WHERE workshop_dept_id = #{id})
              + (SELECT COUNT(*) FROM sys_doc_node_workshop_scope
                WHERE workshop_dept_id = #{id})
              + (SELECT COUNT(*) FROM sys_doc_submission
                WHERE section_dept_id = #{id} OR workshop_dept_id = #{id} OR submitter_dept_id = #{id})
              + (SELECT COUNT(*) FROM sys_repair_project_template
                WHERE section_dept_id = #{id})
            """)
    long countBusinessReferences(@Param("id") Long id);
}
