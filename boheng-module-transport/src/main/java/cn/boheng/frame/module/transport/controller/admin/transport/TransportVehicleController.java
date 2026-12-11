package cn.boheng.frame.module.transport.controller.admin.transport;

import cn.boheng.frame.framework.common.pojo.CommonResult;
import cn.boheng.frame.framework.common.pojo.PageResult;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehiclePageReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleSaveReqVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleSlotRespVO;
import cn.boheng.frame.module.transport.controller.admin.transport.vo.TransportVehicleSlotSaveReqVO;
import cn.boheng.frame.module.transport.service.TransportVehicleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static cn.boheng.frame.framework.common.pojo.CommonResult.success;

/** AGV 运载车辆档案与车载库位管理接口。 */
@Tag(name = "管理后台 - AGV 运载车辆")
@RestController
@RequestMapping("/transport/vehicle")
@Validated
public class TransportVehicleController {

    @Resource
    private TransportVehicleService vehicleService;

    @GetMapping("/page")
    @Operation(summary = "获得运载车辆分页")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:query')")
    public CommonResult<PageResult<TransportVehicleRespVO>> getVehiclePage(@Valid TransportVehiclePageReqVO reqVO) {
        return success(vehicleService.getVehiclePage(reqVO));
    }

    @GetMapping("/get")
    @Operation(summary = "获得运载车辆详情")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:query')")
    public CommonResult<TransportVehicleRespVO> getVehicle(@RequestParam("id") Long id) {
        return success(vehicleService.getVehicle(id));
    }

    @PostMapping("/create")
    @Operation(summary = "新增运载车辆")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:create')")
    public CommonResult<Long> createVehicle(@Valid @RequestBody TransportVehicleSaveReqVO reqVO) {
        return success(vehicleService.createVehicle(reqVO));
    }

    @PutMapping("/update")
    @Operation(summary = "修改运载车辆")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:update')")
    public CommonResult<Boolean> updateVehicle(@Valid @RequestBody TransportVehicleSaveReqVO reqVO) {
        vehicleService.updateVehicle(reqVO);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除运载车辆")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:delete')")
    public CommonResult<Boolean> deleteVehicle(@RequestParam("id") Long id) {
        vehicleService.deleteVehicle(id);
        return success(true);
    }

    @PostMapping("/sync")
    @Operation(summary = "主动向车端查询并同步实时快照")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:update')")
    public CommonResult<TransportVehicleRespVO> syncSnapshot(@RequestParam("id") Long id) {
        return success(vehicleService.syncSnapshot(id));
    }

    @GetMapping("/slot/list")
    @Operation(summary = "获得车辆的车载库位列表")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:query')")
    public CommonResult<List<TransportVehicleSlotRespVO>> getSlotList(@RequestParam("vehicleId") Long vehicleId) {
        return success(vehicleService.getSlotList(vehicleId));
    }

    @PostMapping("/slot/create")
    @Operation(summary = "新增车载库位")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:update')")
    public CommonResult<Long> createSlot(@Valid @RequestBody TransportVehicleSlotSaveReqVO reqVO) {
        return success(vehicleService.createSlot(reqVO));
    }

    @PutMapping("/slot/update")
    @Operation(summary = "修改车载库位")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:update')")
    public CommonResult<Boolean> updateSlot(@Valid @RequestBody TransportVehicleSlotSaveReqVO reqVO) {
        vehicleService.updateSlot(reqVO);
        return success(true);
    }

    @DeleteMapping("/slot/delete")
    @Operation(summary = "删除车载库位")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:update')")
    public CommonResult<Boolean> deleteSlot(@RequestParam("id") Long id) {
        vehicleService.deleteSlot(id);
        return success(true);
    }

    @PostMapping("/slot/reset")
    @Operation(summary = "人工复位异常或残留占用的车载库位")
    @PreAuthorize("@ss.hasPermission('transport:vehicle:update')")
    public CommonResult<Boolean> resetSlot(@RequestParam("id") Long id) {
        vehicleService.resetSlot(id);
        return success(true);
    }
}
