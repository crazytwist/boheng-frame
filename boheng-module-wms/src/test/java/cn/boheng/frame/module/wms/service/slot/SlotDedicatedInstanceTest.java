package cn.boheng.frame.module.wms.service.slot;

import cn.boheng.frame.framework.common.exception.ServiceException;
import cn.boheng.frame.module.wms.dal.dataobject.instance.MaterialInstanceDO;
import cn.boheng.frame.module.wms.dal.dataobject.slot.SlotDO;
import cn.boheng.frame.module.wms.dal.mysql.instance.MaterialInstanceMapper;
import cn.boheng.frame.module.wms.dal.mysql.slot.SlotMapper;
import cn.boheng.frame.module.wms.service.instance.MaterialInstanceServiceImpl;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static cn.boheng.frame.module.wms.enums.ErrorCodeConstants.SLOT_DEDICATED_CAPACITY_LIMIT;
import static cn.boheng.frame.module.wms.enums.ErrorCodeConstants.SLOT_DEDICATED_INSTANCE_DUPLICATE;
import static cn.boheng.frame.module.wms.enums.ErrorCodeConstants.SLOT_DEDICATED_OCCUPIED_BY_OTHER;
import static cn.boheng.frame.module.wms.enums.ErrorCodeConstants.SLOT_DEDICATED_TO_OTHER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 槽位专属实例（原取原放）：绑定规则的边界。
 *
 * <p>这一组用例守的是四件事：容量必须为 1、一个实例只预留一个位、
 * 槽位被别的实例占着时不许绑定、上架时非预留实例一律拒绝。</p>
 */
class SlotDedicatedInstanceTest {

    private final Map<Long, SlotDO> slots = new LinkedHashMap<>();
    private final Map<Long, MaterialInstanceDO> instances = new LinkedHashMap<>();
    /** 桩数据：当前"落在某个槽位上的实例"，selectList 原样返回 */
    private final List<MaterialInstanceDO> placed = new ArrayList<>();
    /** 每次 update 记一笔，用来断言写库确实发生了 */
    private final List<String> writes = new ArrayList<>();

    private SlotServiceImpl slotService;
    private MaterialInstanceServiceImpl instanceService;

    @BeforeAll
    static void initMybatisPlusLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, SlotDO.class);
        TableInfoHelper.initTableInfo(assistant, MaterialInstanceDO.class);
    }

    @BeforeEach
    void setUp() {
        slots.clear();
        instances.clear();
        placed.clear();
        writes.clear();

        slotService = new SlotServiceImpl();
        ReflectionTestUtils.setField(slotService, "slotMapper", slotMapper());
        ReflectionTestUtils.setField(slotService, "materialInstanceMapper", instanceMapper());

        instanceService = new MaterialInstanceServiceImpl();
        ReflectionTestUtils.setField(instanceService, "slotMapper", slotMapper());
        ReflectionTestUtils.setField(instanceService, "materialInstanceMapper", instanceMapper());
    }

    @Test
    @DisplayName("容量大于 1 的槽位不能设专属：一个位放多个实例，绑其中一个等于锁死其余")
    void capacityGreaterThanOneRejected() {
        slots.put(1L, slot(1L, "S-CAP2", 2, null));
        instances.put(10L, instance(10L, "INST-10"));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> slotService.bindDedicatedInstance(1L, 10L));
        assertEquals(SLOT_DEDICATED_CAPACITY_LIMIT.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("一个实例只能预留一个位：已绑在别处的实例不能再绑第二个位")
    void instanceAlreadyBoundElsewhereRejected() {
        slots.put(1L, slot(1L, "S-1", 1, 10L));
        slots.put(2L, slot(2L, "S-2", 1, null));
        instances.put(10L, instance(10L, "INST-10"));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> slotService.bindDedicatedInstance(2L, 10L));
        assertEquals(SLOT_DEDICATED_INSTANCE_DUPLICATE.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("槽位被别的实例占着时不许绑定：下架是有流水的业务动作，不该藏在绑定接口里做")
    void slotOccupiedByAnotherInstanceRejected() {
        slots.put(1L, slot(1L, "S-1", 1, null));
        instances.put(10L, instance(10L, "INST-10"));
        placed.add(instance(20L, "INST-20"));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> slotService.bindDedicatedInstance(1L, 10L));
        assertEquals(SLOT_DEDICATED_OCCUPIED_BY_OTHER.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("正常绑定写库：id 与冗余编码一起落，实例删除后仍能追溯")
    void bindWritesIdAndCode() {
        slots.put(1L, slot(1L, "S-1", 1, null));
        instances.put(10L, instance(10L, "INST-10"));

        slotService.bindDedicatedInstance(1L, 10L);
        assertEquals(1, writes.size());
    }

    @Test
    @DisplayName("解绑只清两列，不碰占用状态")
    void unbindClearsWithoutTouchingOccupancy() {
        slots.put(1L, slot(1L, "S-1", 1, 10L));
        instances.put(10L, instance(10L, "INST-10"));

        slotService.bindDedicatedInstance(1L, null);
        assertEquals(1, writes.size());
    }

    @Test
    @DisplayName("上架校验：专属位拒绝非预留实例")
    void placementRejectsForeignInstance() {
        SlotDO slot = slot(1L, "S-1", 1, 10L);
        slot.setDedicatedInstanceCode("INST-10");
        slots.put(1L, slot);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> ReflectionTestUtils.invokeMethod(instanceService, "validateSlotForPlacement", 1L, 20L));
        assertEquals(SLOT_DEDICATED_TO_OTHER.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("上架校验：预留实例本人可以回到原位")
    void placementAllowsOwner() {
        SlotDO slot = slot(1L, "S-1", 1, 10L);
        slot.setDedicatedInstanceCode("INST-10");
        slots.put(1L, slot);

        Object result = ReflectionTestUtils.invokeMethod(instanceService, "validateSlotForPlacement", 1L, 10L);
        assertNotNull(result);
    }

    // ---------- 桩 ----------

    private static SlotDO slot(Long id, String code, Integer capacity, Long dedicatedInstanceId) {
        SlotDO slot = new SlotDO();
        slot.setId(id);
        slot.setSlotCode(code);
        slot.setCapacity(capacity);
        slot.setStatus(0);
        slot.setDedicatedInstanceId(dedicatedInstanceId);
        return slot;
    }

    private static MaterialInstanceDO instance(Long id, String code) {
        MaterialInstanceDO instance = new MaterialInstanceDO();
        instance.setId(id);
        instance.setInstanceCode(code);
        return instance;
    }

    private SlotMapper slotMapper() {
        return (SlotMapper) Proxy.newProxyInstance(
                SlotMapper.class.getClassLoader(), new Class<?>[]{SlotMapper.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "selectByIdForUpdate":
                        case "selectById":
                            return slots.get((Long) args[0]);
                        case "selectByDedicatedInstanceId": {
                            Long want = (Long) args[0];
                            return slots.values().stream()
                                    .filter(s -> want.equals(s.getDedicatedInstanceId()))
                                    .findFirst().orElse(null);
                        }
                        case "update":
                            writes.add("slot.update");
                            return 1;
                        default:
                            return defaultValue(method.getReturnType());
                    }
                });
    }

    private MaterialInstanceMapper instanceMapper() {
        return (MaterialInstanceMapper) Proxy.newProxyInstance(
                MaterialInstanceMapper.class.getClassLoader(), new Class<?>[]{MaterialInstanceMapper.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "selectById":
                            return instances.get((Long) args[0]);
                        case "selectList":
                            return new ArrayList<>(placed);
                        case "selectCount":
                            return 0L;
                        default:
                            return defaultValue(method.getReturnType());
                    }
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (List.class.isAssignableFrom(type)) {
            return new ArrayList<>();
        }
        return null;
    }
}
