package cn.boheng.frame.module.transport.dal.dataobject;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 运输 DO 与 transport-v1-slim.sql 的列名对齐。只查字段在不在，不连数据库。
 */
class TransportSchemaAlignmentTest {

    @Test
    void routeConfigUsesAssignedIdAndZoneCodes() throws Exception {
        TableId id = TransportRouteConfigDO.class.getDeclaredField("id").getAnnotation(TableId.class);
        assertEquals(IdType.ASSIGN_ID, id.type());
        assertTrue(hasField(TransportRouteConfigDO.class, "sourceZoneCode"));
        assertTrue(hasField(TransportRouteConfigDO.class, "targetZoneCode"));
        assertFalse(hasField(TransportRouteConfigDO.class, "sourceAreaCode"));
        assertFalse(hasField(TransportRouteConfigDO.class, "flowDefinitionKey"));
        assertFalse(hasField(TransportRequestDO.class, "executionId"));
        assertFalse(hasField(TransportStopDO.class, "routeSegmentRef"));
        assertTrue(hasField(TransportStopDO.class, "cycleNo"));
        assertFalse(hasField(TransportHandoverSessionDO.class, "wmsMovementId"));
        assertTrue(hasField(TransportHandoverSessionDO.class, "movementBatchNo"));
        assertTrue(hasField(TransportHandoverSessionDO.class, "verifiedAt"));
        assertTrue(hasField(TransportHandoverSessionDO.class, "committedAt"));
    }

    @Test
    void orderItemOperationAndLockHaveSlimColumns() {
        Set<String> order = fieldNames(TransportOrderDO.class);
        assertTrue(order.containsAll(Set.of(
                "sequenceNo", "routeCode", "plateType", "targetItemCount", "loadedItemCount", "currentCycleNo")));
        Set<String> route = fieldNames(TransportRouteConfigDO.class);
        assertTrue(route.containsAll(Set.of("dispatchMode", "presetFlowKey", "cargoKind")));
        Set<String> item = fieldNames(TransportItemDO.class);
        assertTrue(item.containsAll(Set.of(
                "loadCycleNo", "robotAreaCode", "robotPosCode", "cargoKind", "cargoSpecCode",
                "sourceStartIndex", "targetStartIndex")));
        Set<String> operation = fieldNames(TransportOperationDO.class);
        assertTrue(operation.containsAll(Set.of("cycleNo", "waitingStationCode")));
        assertTrue(hasField(TransportLocalLockDO.class, "releaseReason"));
    }

    private static boolean hasField(Class<?> type, String name) {
        return Arrays.stream(type.getDeclaredFields()).anyMatch(field -> field.getName().equals(name));
    }

    private static Set<String> fieldNames(Class<?> type) {
        return Arrays.stream(type.getDeclaredFields()).map(Field::getName).collect(Collectors.toSet());
    }
}
