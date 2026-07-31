package cn.datong.standard.mapper;

import cn.datong.standard.dto.DocRecycleBinItem;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class SysDocNodeMapperContractTest {

    @Test
    void restoreContractCarriesTargetWorkshopScope() {
        assertThat(Arrays.stream(SysDocNodeMapper.class.getMethods())
                .filter(method -> method.getName().equals("restoreFileNode"))
                .mapToInt(method -> method.getParameterCount()))
                .containsExactly(4);
    }

    @Test
    void recycleBinContractDoesNotExposeHistoricalSubmissionCount() {
        assertThat(Arrays.stream(DocRecycleBinItem.class.getDeclaredFields())
                .map(field -> field.getName()))
                .doesNotContain("submissionCount");
    }
}
