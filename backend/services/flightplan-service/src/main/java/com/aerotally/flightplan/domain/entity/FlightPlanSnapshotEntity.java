package com.aerotally.flightplan.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.Instant;

@TableName("flight_plan_snapshot")
public class FlightPlanSnapshotEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long planId;
    private Long tenantId;
    private Integer version;
    private String triggerAction;
    private Long triggeredBy;
    private String navdataCycle;
    private Instant weatherSnapshotAt;
    private String inputJson;
    private String resultJson;
    private Instant calculatedAt;
    private Long durationMs;
    private Instant createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getPlanId() { return planId; }
    public void setPlanId(Long planId) { this.planId = planId; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public String getTriggerAction() { return triggerAction; }
    public void setTriggerAction(String triggerAction) { this.triggerAction = triggerAction; }
    public Long getTriggeredBy() { return triggeredBy; }
    public void setTriggeredBy(Long triggeredBy) { this.triggeredBy = triggeredBy; }
    public String getNavdataCycle() { return navdataCycle; }
    public void setNavdataCycle(String navdataCycle) { this.navdataCycle = navdataCycle; }
    public Instant getWeatherSnapshotAt() { return weatherSnapshotAt; }
    public void setWeatherSnapshotAt(Instant weatherSnapshotAt) { this.weatherSnapshotAt = weatherSnapshotAt; }
    public String getInputJson() { return inputJson; }
    public void setInputJson(String inputJson) { this.inputJson = inputJson; }
    public String getResultJson() { return resultJson; }
    public void setResultJson(String resultJson) { this.resultJson = resultJson; }
    public Instant getCalculatedAt() { return calculatedAt; }
    public void setCalculatedAt(Instant calculatedAt) { this.calculatedAt = calculatedAt; }
    public Long getDurationMs() { return durationMs; }
    public void setDurationMs(Long durationMs) { this.durationMs = durationMs; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
