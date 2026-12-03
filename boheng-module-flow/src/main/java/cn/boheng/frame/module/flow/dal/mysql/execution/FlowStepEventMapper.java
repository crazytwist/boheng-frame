package cn.boheng.frame.module.flow.dal.mysql.execution;

import cn.boheng.frame.framework.mybatis.core.mapper.BaseMapperX;
import cn.boheng.frame.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepEventDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 节点事件表。所有查询都带「执行 + 节点 + 轮次 + 尝试」四元组，
 * 因为同一节点在循环里会有多轮、重试后会有多次尝试。
 */
@Mapper
public interface FlowStepEventMapper extends BaseMapperX<FlowStepEventDO> {

    /**
     * 按幂等键查重。落事件前先查，避免依赖唯一键异常做流程控制
     */
    default FlowStepEventDO selectByEventKey(Long executionId, String nodeId, Integer iterationNo,
                                             Integer attempt, String eventKey) {
        return selectOne(new LambdaQueryWrapperX<FlowStepEventDO>()
                .eq(FlowStepEventDO::getExecutionId, executionId)
                .eq(FlowStepEventDO::getNodeId, nodeId)
                .eq(FlowStepEventDO::getIterationNo, iterationNo)
                .eq(FlowStepEventDO::getAttempt, attempt)
                .eq(FlowStepEventDO::getEventKey, eventKey));
    }

    /**
     * 本轮已到的全部事件，按收到时间排序（业务时间可能乱序，排序只认记录时间）
     */
    default List<FlowStepEventDO> selectByRound(Long executionId, String nodeId,
                                                Integer iterationNo, Integer attempt) {
        return selectList(new LambdaQueryWrapperX<FlowStepEventDO>()
                .eq(FlowStepEventDO::getExecutionId, executionId)
                .eq(FlowStepEventDO::getNodeId, nodeId)
                .eq(FlowStepEventDO::getIterationNo, iterationNo)
                .eq(FlowStepEventDO::getAttempt, attempt)
                .orderByAsc(FlowStepEventDO::getReceivedAt)
                .orderByAsc(FlowStepEventDO::getId));
    }

}
