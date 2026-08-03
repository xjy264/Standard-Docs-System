package cn.datong.standard.mapper;

import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SysDeptMapperContractTest {

    @Test
    void organizationReferencesUseSharedLocksAndDeleteUsesExclusiveLock() throws Exception {
        Select shared = SysDeptMapper.class
                .getMethod("selectActiveByIdForShare", Long.class)
                .getAnnotation(Select.class);
        Select exclusive = SysDeptMapper.class
                .getMethod("selectActiveByIdForUpdate", Long.class)
                .getAnnotation(Select.class);

        assertThat(String.join(" ", shared.value())).containsIgnoringCase("FOR SHARE");
        assertThat(String.join(" ", exclusive.value())).containsIgnoringCase("FOR UPDATE");
    }

    @Test
    void organizationDeleteGuardCountsRecoverableAndTemplateReferences() throws Exception {
        Select select = SysDeptMapper.class
                .getMethod("countBusinessReferences", Long.class)
                .getAnnotation(Select.class);
        String sql = String.join(" ", select.value());

        assertThat(sql).contains("sys_repair_project_template");
        assertThat(sql).contains("sys_doc_node");
        assertThat(sql).contains("sys_doc_submission");
        assertThat(sql).doesNotContain("deleted = 0");
    }
}
