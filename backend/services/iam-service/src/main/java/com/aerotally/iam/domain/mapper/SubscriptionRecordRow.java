package com.aerotally.iam.domain.mapper;

import java.time.OffsetDateTime;

/**
 * Admin console read model for a tenant subscription record.
 */
public class SubscriptionRecordRow {

    private Long tenantId;
    private String tenantCode;
    private String tenantName;
    private String planCode;
    private String planName;
    private Integer calcQuota;
    private Integer usedCalcCount;
    private String status;
    private OffsetDateTime startsAt;
    private OffsetDateTime endsAt;

    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getTenantCode() { return tenantCode; }
    public void setTenantCode(String tenantCode) { this.tenantCode = tenantCode; }
    public String getTenantName() { return tenantName; }
    public void setTenantName(String tenantName) { this.tenantName = tenantName; }
    public String getPlanCode() { return planCode; }
    public void setPlanCode(String planCode) { this.planCode = planCode; }
    public String getPlanName() { return planName; }
    public void setPlanName(String planName) { this.planName = planName; }
    public Integer getCalcQuota() { return calcQuota; }
    public void setCalcQuota(Integer calcQuota) { this.calcQuota = calcQuota; }
    public Integer getUsedCalcCount() { return usedCalcCount; }
    public void setUsedCalcCount(Integer usedCalcCount) { this.usedCalcCount = usedCalcCount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getStartsAt() { return startsAt; }
    public void setStartsAt(OffsetDateTime startsAt) { this.startsAt = startsAt; }
    public OffsetDateTime getEndsAt() { return endsAt; }
    public void setEndsAt(OffsetDateTime endsAt) { this.endsAt = endsAt; }
}
