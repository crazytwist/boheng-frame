-- 存量库：flow_execution_sample.sample_id 从主键 bigint 改为样本业务编号。
-- 新建库直接执行已更新的 flow-completion-v1.sql，不必再跑本脚本。
-- 只在表为空或其中的值本身就是业务编号时执行。

ALTER TABLE `flow_execution_sample`
    MODIFY COLUMN `sample_id` varchar(64) NOT NULL COMMENT '样本业务编号 wms_sample_info.sample_id，不是表主键';
