package cn.boheng.frame.module.flow.engine.execution.scheduler;

import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepExecutionDO;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowStepExecutionMapper;
import cn.boheng.frame.module.flow.engine.execution.PipelineGraph;
import cn.boheng.frame.module.flow.engine.execution.RuntimeNode;
import cn.boheng.frame.module.flow.enums.FlowConstants;
import cn.hutool.core.collection.CollUtil;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.StepStatus;
import static cn.boheng.frame.module.flow.enums.FlowRuntimeEnums.SkipReason;

/**
 * 分支激活与裁剪。拿路由节点已经算好的出口 key：
 * ① 查 branches 找目标节点编码；② 未选中出口的目标及其全部下游标 SKIPPED/BRANCH；
 * ③ 下游的下游（被裁剪节点挡住的）标 SKIPPED/UPSTREAM。
 * 决策求值不在这里——RouteStepType 只算 key，这里只执行图操作。
 */
@Component
public class BranchResolver {

    /**
     * 日志
     */
    private static final Logger log = LoggerFactory.getLogger(BranchResolver.class);

    /**
     * 节点执行表
     */
    @Resource
    private FlowStepExecutionMapper stepExecutionMapper;

    /**
     * 应用一次路由决策：被选中的出口目标保持 PENDING（正常等就绪判定），
     * 其余出口的目标连同下游统一裁剪
     *
     * @param graph          冻结图
     * @param routeNode      路由节点
     * @param selectedBranch 选中的出口名
     * @param iterationNo    当前迭代
     * @param routeRow       路由节点执行行（用来判断目标是否可裁剪）
     */
    public void apply(PipelineGraph graph, RuntimeNode routeNode, String selectedBranch,
                      int iterationNo, FlowStepExecutionDO routeRow) {
        Map<String, List<String>> branches = routeNode.getBranches();
        // branches 可能是 null：路由节点只配了入口、没配出口时就是这样。
        // 改造前这里直接 values() 会 NPE，把一次配置手误炸成运行期异常。
        // 但只判空还不够——空出口意味着「所有下游都到不了」，要真把它们裁掉，
        // 否则节点会停在 PENDING 等一个永远不来的前置，比 NPE 更难查。
        List<String> activated = CollUtil.isEmpty(branches) || selectedBranch == null
                ? List.of() : branches.getOrDefault(selectedBranch, List.of());
        // 收集全部出口目标
        Set<String> allTargets = new HashSet<>();
        if (CollUtil.isNotEmpty(branches)) {
            branches.values().forEach(allTargets::addAll);
        } else {
            // 没有出口声明时，下游按图的依赖关系推：路由节点的后继都到不了
            List<String> dependents = graph.getDependents().get(routeNode.getNodeId());
            if (CollUtil.isNotEmpty(dependents)) {
                allTargets.addAll(dependents);
            }
            log.warn("[flow][branch] 路由节点没有任何出口，按全部下游不可达裁剪: node={} selected={}",
                    routeNode.getNodeId(), selectedBranch);
        }
        // 未选中的目标：裁剪
        Set<String> skipped = new HashSet<>(allTargets);
        skipped.removeAll(activated);
        // 从被裁剪的目标出发，把只可能由它们到达的下游全部标 UPSTREAM
        Deque<String> queue = new ArrayDeque<>(skipped);
        Set<String> visited = new HashSet<>(skipped);
        while (!queue.isEmpty()) {
            String current = queue.poll();
            List<String> dependents = graph.getDependents().get(current);
            if (CollUtil.isEmpty(dependents)) {
                continue;
            }
            for (String next : dependents) {
                if (visited.add(next)) {
                    queue.add(next);
                }
            }
        }
        // 落库：直接目标是出口未选中（BRANCH），传导下去的是连带（UPSTREAM）
        for (String nodeId : visited) {
            FlowStepExecutionDO row = stepExecutionMapper.selectLatestAttempt(
                    routeRow.getExecutionId(), nodeId, iterationNo);
            if (row == null || !StepStatus.PENDING.name().equals(row.getStatus())) {
                continue;
            }
            row.setStatus(StepStatus.SKIPPED.name());
            row.setSkipReason(skipped.contains(nodeId)
                    ? skippedReasonOf(routeNode, nodeId) : SkipReason.UPSTREAM.name());
            row.setFinishedAt(LocalDateTime.now());
            stepExecutionMapper.updateById(row);
        }
    }

    /**
     * 直接目标按出口归属判断原因：不是本次选中出口的目标记 BRANCH
     */
    private String skippedReasonOf(RuntimeNode routeNode, String nodeId) {
        return SkipReason.BRANCH.name();
    }

}
