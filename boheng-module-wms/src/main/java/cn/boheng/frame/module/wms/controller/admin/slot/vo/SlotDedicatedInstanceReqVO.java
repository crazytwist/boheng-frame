package cn.boheng.frame.module.wms.controller.admin.slot.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 槽位 专属实例 绑定 Request VO
 *
 * <p>只更新槽位的专属实例字段，不影响其他字段（避免前端回填全部必填字段）。
 * 单条操作：专属是「这一个位归这一瓶」的精细归属，批量绑定同一实例到多个位没有业务意义，
 * 也会立刻触发「一个实例只能预留一个位」的唯一性校验。</p>
 *
 * @author yinan
 */
@Schema(description = "管理后台 - 槽位 专属实例绑定 Request VO")
@Data
public class SlotDedicatedInstanceReqVO {

    @Schema(description = "槽位编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = "槽位编号不能为空")
    private Long id;

    @Schema(description = "专属实例编号。传空表示解绑（取消原取原放），槽位恢复为通用位", example = "2048")
    private Long instanceId;

}
