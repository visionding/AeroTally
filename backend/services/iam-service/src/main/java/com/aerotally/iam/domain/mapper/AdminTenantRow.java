package com.aerotally.iam.domain.mapper;

import java.time.OffsetDateTime;

/**
 * Admin console read model for a tenant with its subscription, quota and member count.
 */
public class AdminTenantRow {

    private Long id;
    private String code;
    private String name;
    private String status;
    private String planCode;
    private String planName;
    private Integer calcQuota;
    private Integer usedCalcCount;
    private Integer quotaOverride;
    private OffsetDateTime startsAt;
    private OffsetDateTime endsAt;
    private Integer memberCount;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPlanCode() { return planCode; }
    public void setPlanCode(String planCode) { this.planCode = planCode; }
    public String getPlanName() { return planName; }
    public void setPlanName(String planName) { this.planName = planName; }
    public Integer getCalcQuota() { return calcQuota; }
    public void setCalcQuota(Integer calcQuota) { this.calcQuota = calcQuota; }
    public Integer getUsedCalcCount() { return usedCalcCount; }
    public void setUsedCalcCount(Integer usedCalcCount) { this.usedCalcCount = usedCalcCount; }
    public Integer getQuotaOverride() { return quotaOverride; }
    public void setQuotaOverride(Integer quotaOverride) { this.quotaOverride = quotaOverride; }
    public OffsetDateTime getStartsAt() { return startsAt; }
    public void setStartsAt(OffsetDateTime startsAt) { this.startsAt = startsAt; }
    public OffsetDateTime getEndsAt() { return endsAt; }
    public void setEndsAt(OffsetDateTime endsAt) { this.endsAt = endsAt; }
    public Integer getMemberCount() { return memberCount; }
    public void setMemberCount(Integer memberCount) { this.memberCount = memberCount; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
