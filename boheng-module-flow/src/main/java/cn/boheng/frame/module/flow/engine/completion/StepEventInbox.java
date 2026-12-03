package cn.boheng.frame.module.flow.engine.completion;

import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepEventDO;
import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepExecutionDO;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowStepEventMapper;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowStepExecutionMapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 事件收件箱。所有「收到一个事实」的入口都走它。
 *
 * <p>两条设计约束：</p>
 * <ol>
 *   <li><b>事件表是真相源</b>：{@code flow_step_execution.received_count} 只是展示用的缓存，
 *       结算时一律以事件表条数为准。所以即使计数偶尔漏加，也不会影响完成判定。</li>
 *   <li><b>不套事务</b>：insert 与计数是两条独立语句。唯一键冲突时直接返回，
 *       不会把外层事务标记成 rollback-only（那样会让调用方收到 UnexpectedRollbackException）。</li>
 * </ol>
 */
@Component
public class StepEventInbox {

    private static final Logger log = LoggerFactory.getLogger(StepEventInbox.class);

    @Resource
    private FlowStepEventMapper eventMapper;

    @Resource
    private FlowStepExecutionMapper stepExecutionMapper;

    /**
     * 收一个事件。
     *
     * @return true = 首次到达并已落库；false = 重复事件，未做任何修改
     */
    public boolean accept(StepEvent event) {
        if (event == null || event.executionId() == null || event.nodeId() == null) {
            return false;
        }
        String eventKey = event.eventKey();
        if (eventKey == null || eventKey.isBlank()) {
            throw new IllegalArgumentException("事件缺少幂等键: node=" + event.nodeId());
        }
        if (eventMapper.selectByEventKey(event.executionId(), event.nodeId(),
                event.iterationNo(), event.attempt(), eventKey) != null) {
            return false;
        }
        FlowStepEventDO row = FlowStepEventDO.builder()
                .executionId(event.executionId())
                .nodeId(event.nodeId())
                .iterationNo(event.iterationNo())
                .attempt(event.attempt())
                .eventKey(eventKey)
                .source(event.source())
                .terminal(event.terminal())
                .success(event.success())
                .payload(event.payload())
                .occurredAt(event.occurredAt())
                .receivedAt(event.receivedAt() == null ? LocalDateTime.now() : event.receivedAt())
                .build();
        try {
            eventMapper.insert(row);
        } catch (DuplicateKeyException ex) {
            // 并发重发：另一线程刚插进去，本次视为重复
            log.info("[flow][event] 重复事件忽略: exe={} node={} iter={} attempt={} key={}",
                    event.executionId(), event.nodeId(), event.iterationNo(), event.attempt(), eventKey);
            return false;
        }
        bumpReceivedCount(event);
        return true;
    }

    /**
     * 本轮已到事件，按收到时间排序。业务时间可能乱序，排序只认记录时间
     */
    public List<StepEvent> listRound(Long executionId, String nodeId, int iterationNo, int attempt) {
        return eventMapper.selectByRound(executionId, nodeId, iterationNo, attempt)
                .stream().map(StepEventInbox::toEvent).toList();
    }

    /**
     * 本轮事件条数。以表为准，不读计数缓存
     */
    public int countRound(Long executionId, String nodeId, int iterationNo, int attempt) {
        return eventMapper.selectByRound(executionId, nodeId, iterationNo, attempt).size();
    }

    /**
     * 计数缓存 +1。用 setSql 原子自增，避免读改写丢更新
     */
    private void bumpReceivedCount(StepEvent event) {
        LambdaUpdateWrapper<FlowStepExecutionDO> update = new LambdaUpdateWrapper<FlowStepExecutionDO>()
                .eq(FlowStepExecutionDO::getExecutionId, event.executionId())
                .eq(FlowStepExecutionDO::getNodeId, event.nodeId())
                .eq(FlowStepExecutionDO::getIterationNo, event.iterationNo())
                .eq(FlowStepExecutionDO::getAttempt, event.attempt())
                .setSql("received_count = received_count + 1");
        int updated = stepExecutionMapper.update(null, update);
        if (updated == 0) {
            // 节点行还没建好（极端时序），计数留给后续补；不影响结算
            log.debug("[flow][event] 计数行未命中: exe={} node={} iter={} attempt={}",
                    event.executionId(), event.nodeId(), event.iterationNo(), event.attempt());
        }
    }

    private static StepEvent toEvent(FlowStepEventDO row) {
        return new StepEvent(row.getExecutionId(), row.getNodeId(),
                row.getIterationNo() == null ? 0 : row.getIterationNo(),
                row.getAttempt() == null ? 1 : row.getAttempt(),
                row.getEventKey(), row.getSource(),
                Boolean.TRUE.equals(row.getTerminal()),
                row.getSuccess(), row.getPayload(),
                row.getOccurredAt(), row.getReceivedAt());
    }

}
