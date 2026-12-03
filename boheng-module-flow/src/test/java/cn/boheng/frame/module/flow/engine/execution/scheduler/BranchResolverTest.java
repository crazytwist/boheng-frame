package cn.boheng.frame.module.flow.engine.execution.scheduler;

import cn.boheng.frame.module.flow.dal.dataobject.execution.FlowStepExecutionDO;
import cn.boheng.frame.module.flow.dal.mysql.execution.FlowStepExecutionMapper;
import cn.boheng.frame.module.flow.engine.execution.PipelineGraph;
import cn.boheng.frame.module.flow.engine.execution.RuntimeNode;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分支裁剪的边界行为。
 *
 * <p>重点是「路由节点没配出口」这一种：改造前 `branches.values()` 直接 NPE，
 * 把一次配置手误升级成运行期异常。判空之后还要保证它不会退化成另一种坏结果——
 * 下游停在 PENDING 等一个永远不会满足的前置。所以这里断言的是「下游真被裁掉」，
 * 而不只是「没抛异常」。</p>
 */
class BranchResolverTest {

    /**
     * 被裁剪的节点编码，按落库顺序记录
     */
    private final List<String> skipped = new ArrayList<>();

    /**
     * 没有任何出口声明：路由节点的全部后继都不可达，连它们各自的下游一起裁
     */
    @Test
    void nullBranchesSkipsAllDependentsInsteadOfThrowing() {
        PipelineGraph graph = graph(Map.of(
                "route1", List.of("assay", "cleanup"),
                "assay", List.of("report"),
                "cleanup", List.of("report")));
        RuntimeNode route = routeNode(null);

        assertDoesNotThrow(() -> resolver().apply(graph, route, "pass", 0, waitingRow("route1")));

        assertEquals(Set.of("assay", "cleanup", "report"), Set.copyOf(skipped));
    }

    /**
     * 选了 pass：fallback 及其下游被裁，pass 分支保持 PENDING 等就绪判定
     */
    @Test
    void selectedBranchKeepsItsTargetsAndSkipsOthers() {
        PipelineGraph graph = graph(Map.of(
                "route1", List.of("assay", "cleanup"),
                "cleanup", List.of("report")));
        Map<String, List<String>> branches = new HashMap<>();
        branches.put("pass", List.of("assay"));
        branches.put("fail", List.of("cleanup"));
        RuntimeNode route = routeNode(branches);

        resolver().apply(graph, route, "pass", 0, waitingRow("route1"));

        assertEquals(Set.of("cleanup", "report"), Set.copyOf(skipped));
        assertTrue(skipped.contains("report"), "被裁节点的下游也要连带裁掉，否则它会一直等");
    }

    /**
     * 出口存在但选中了一个不存在的 key：按全部裁剪处理，不留半悬空状态
     */
    @Test
    void unknownBranchKeySkipsEveryDeclaredTarget() {
        PipelineGraph graph = graph(Map.of());
        RuntimeNode route = routeNode(Map.of("pass", List.of("assay")));

        resolver().apply(graph, route, "unexpected", 0, waitingRow("route1"));

        assertEquals(List.of("assay"), skipped);
    }

    /**
     * 造一个装了替身 Mapper 的裁剪器：待裁剪行一律回 PENDING，落库时记下节点编码
     */
    private BranchResolver resolver() {
        FlowStepExecutionMapper mapper = (FlowStepExecutionMapper) Proxy.newProxyInstance(
                FlowStepExecutionMapper.class.getClassLoader(),
                new Class<?>[]{FlowStepExecutionMapper.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "FlowStepExecutionMapperDouble";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    if ("selectLatestAttempt".equals(method.getName())) {
                        FlowStepExecutionDO row = new FlowStepExecutionDO();
                        row.setNodeId((String) args[1]);
                        row.setStatus("PENDING");
                        return row;
                    }
                    if ("updateById".equals(method.getName())) {
                        skipped.add(((FlowStepExecutionDO) args[0]).getNodeId());
                        return 1;
                    }
                    return null;
                });
        BranchResolver resolver = new BranchResolver();
        ReflectionTestUtils.setField(resolver, "stepExecutionMapper", mapper);
        return resolver;
    }

    private static RuntimeNode routeNode(Map<String, List<String>> branches) {
        RuntimeNode node = new RuntimeNode();
        node.setNodeId("route1");
        node.setStepType("route");
        node.setBranches(branches);
        return node;
    }

    private static PipelineGraph graph(Map<String, List<String>> dependents) {
        PipelineGraph graph = new PipelineGraph();
        graph.setDependents(new HashMap<>(dependents));
        return graph;
    }

    private static FlowStepExecutionDO waitingRow(String nodeId) {
        FlowStepExecutionDO row = new FlowStepExecutionDO();
        row.setExecutionId(1L);
        row.setNodeId(nodeId);
        return row;
    }

}
