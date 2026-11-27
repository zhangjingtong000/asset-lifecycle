package com.yuanhang.asset.asset.entity;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

/**
 * G5 调拨记录：部门/位置变更留痕，时间线"调拨"事件的数据源。
 */
public class AssetTransfer {

    private Long id;
    private Long assetId;
    private Long fromDept;
    private Long toDept;
    private String fromLocation;
    private String toLocation;
    private String reason;
    private String operator;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    /** 关联展示字段 */
    private String assetName;
    private String toDeptName;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getAssetId() { return assetId; }
    public void setAssetId(Long assetId) { this.assetId = assetId; }

    public Long getFromDept() { return fromDept; }
    public void setFromDept(Long fromDept) { this.fromDept = fromDept; }

    public Long getToDept() { return toDept; }
    public void setToDept(Long toDept) { this.toDept = toDept; }

    public String getFromLocation() { return fromLocation; }
    public void setFromLocation(String fromLocation) { this.fromLocation = fromLocation; }

    public String getToLocation() { return toLocation; }
    public void setToLocation(String toLocation) { this.toLocation = toLocation; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getOperator() { return operator; }
    public void setOperator(String operator) { this.operator = operator; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public String getAssetName() { return assetName; }
    public void setAssetName(String assetName) { this.assetName = assetName; }

    public String getToDeptName() { return toDeptName; }
    public void setToDeptName(String toDeptName) { this.toDeptName = toDeptName; }
}
