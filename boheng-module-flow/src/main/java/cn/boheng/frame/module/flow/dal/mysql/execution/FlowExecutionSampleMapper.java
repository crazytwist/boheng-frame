package cn.boheng.frame.module.flow.dal.mysql.execution;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowExecutionSampleDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 执行与样本关联表。
 */
@Mapper
public interface FlowExecutionSampleMapper extends BaseMapperX<FlowExecutionSampleDO> {

    /**
     * 一次执行涉及的全部样本
     */
    default List<FlowExecutionSampleDO> selectByExecution(Long executionId) {
        return selectList(new LambdaQueryWrapperX<FlowExecutionSampleDO>()
                .eq(FlowExecutionSampleDO::getExecutionId, executionId)
                .orderByAsc(FlowExecutionSampleDO::getRole)
                .orderByAsc(FlowExecutionSampleDO::getSeq));
    }

    /**
     * 一个样本经历过的全部执行。「这管做过哪些实验」的唯一入口
     */
    default List<FlowExecutionSampleDO> selectBySample(String sampleId) {
        return selectList(new LambdaQueryWrapperX<FlowExecutionSampleDO>()
                .eq(FlowExecutionSampleDO::getSampleId, sampleId)
                .orderByAsc(FlowExecutionSampleDO::getBoundAt));
    }

    /**
     * 幂等绑定：同一执行、同一样本、同一方向只允许一行
     */
    default FlowExecutionSampleDO selectByTriple(Long executionId, String sampleId, String role) {
        return selectOne(new LambdaQueryWrapperX<FlowExecutionSampleDO>()
                .eq(FlowExecutionSampleDO::getExecutionId, executionId)
                .eq(FlowExecutionSampleDO::getSampleId, sampleId)
                .eq(FlowExecutionSampleDO::getRole, role));
    }

}
